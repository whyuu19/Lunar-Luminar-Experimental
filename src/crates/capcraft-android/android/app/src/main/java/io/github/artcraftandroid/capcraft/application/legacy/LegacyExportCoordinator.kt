package io.github.artcraftandroid.capcraft.application.legacy

import android.content.Context
import android.os.SystemClock
import io.github.artcraftandroid.capcraft.application.export.ExportCallbacks
import io.github.artcraftandroid.capcraft.application.export.ExportCoordinator
import io.github.artcraftandroid.capcraft.application.export.ExportDimensions
import io.github.artcraftandroid.capcraft.application.export.ExportRunRequest
import io.github.artcraftandroid.capcraft.core.ExportListener
import io.github.artcraftandroid.capcraft.core.ExportSettings
import io.github.artcraftandroid.capcraft.core.GifSettings
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.Motion
import io.github.artcraftandroid.capcraft.core.cancelExport as legacyCancelExport
import io.github.artcraftandroid.capcraft.core.exportPath as legacyExportPath
import io.github.artcraftandroid.capcraft.core.exportSize as legacyExportSize
import io.github.artcraftandroid.capcraft.core.suggestedBitrateKbps as legacySuggestedBitrateKbps
import io.github.artcraftandroid.capcraft.core.startExport as legacyStartExport
import io.github.artcraftandroid.capcraft.core.startGifExport as legacyStartGifExport
import io.github.artcraftandroid.capcraft.engine.ExportService
import io.github.artcraftandroid.capcraft.engine.PerformanceDiagnostics
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.intoBitmap
import io.github.artcraftandroid.capcraft.engine.userMessage
import kotlinx.coroutines.withContext

/**
 * Transitional adapter around the old export implementation.
 *
 * ExportScreen and ExportSheet depend only on ExportCoordinator. Replace this adapter with the
 * new ExportEngine plus Android encoder implementation when the corresponding engine phases land.
 */
class LegacyExportCoordinator(
    private val context: Context,
    private val sessionProvider: () -> MobileSession?,
) : ExportCoordinator {
    override fun outputDimensions(canvasWidth: Int, canvasHeight: Int, resolution: Int): ExportDimensions {
        require(canvasWidth >= 2 && canvasHeight >= 2 && resolution > 0)
        val dimensions = legacyExportSize(canvasWidth.toUInt(), canvasHeight.toUInt(), resolution.toUInt())
        return ExportDimensions(dimensions[0].toInt(), dimensions[1].toInt())
    }

    override fun suggestedBitrateKbps(width: Int, height: Int, framesPerSecond: Int): Int {
        require(width >= 2 && height >= 2 && framesPerSecond > 0)
        return legacySuggestedBitrateKbps(width.toUInt(), height.toUInt(), framesPerSecond.toUInt()).toInt()
    }

    override suspend fun renderStillFrame(
        atMicroseconds: Long,
        width: Int,
        height: Int,
    ): android.graphics.Bitmap? {
        require(atMicroseconds >= 0L && width >= 2 && height >= 2)
        val activeSession = sessionProvider() ?: return null
        return withContext(Threads.preview) {
            runCatching {
                activeSession.frame(atMicroseconds, width.toUInt(), height.toUInt(), Motion.STILL).intoBitmap(null)
            }.getOrNull()
        }
    }

    override suspend fun start(request: ExportRunRequest, callbacks: ExportCallbacks) {
        val activeSession = sessionProvider()
        if (activeSession == null) {
            callbacks.onFailed("The editing session is no longer available.", false)
            return
        }

        val appContext = context.applicationContext
        val outputPath = runCatching {
            withContext(Threads.commands) { legacyExportPath(request.fileName) }
        }.getOrElse {
            callbacks.onFailed(it.userMessage, false)
            return
        }

        val startedAt = SystemClock.elapsedRealtime()
        val listener = object : ExportListener {
            override fun onStage(stage: String) {
                callbacks.onStage(stage)
            }

            override fun onProgress(fraction: Float) {
                PerformanceDiagnostics.sampleRuntime(appContext)
                ExportService.progress(appContext, fraction)
                callbacks.onProgress(fraction)
            }

            override fun onDone(path: String) {
                PerformanceDiagnostics.recordExport(SystemClock.elapsedRealtime() - startedAt, true, appContext)
                // The renderer has produced a cache file; the UI publishes it to MediaStore next.
                ExportService.finish(appContext, "Export ready to save")
                callbacks.onStage("publishing")
                callbacks.onCompleted(path)
            }

            override fun onFailed(message: String, cancelled: Boolean) {
                PerformanceDiagnostics.recordExport(SystemClock.elapsedRealtime() - startedAt, false, appContext)
                ExportService.finish(appContext, if (cancelled) null else "Export failed")
                callbacks.onFailed(message, cancelled)
            }
        }

        ExportService.start(appContext)
        val started = withContext(Threads.commands) {
            runCatching {
                if (request.isGif) {
                    legacyStartGifExport(
                        activeSession,
                        GifSettings(outputPath, request.gifSize.toUInt(), request.gifFramesPerSecond.toUInt()),
                        listener,
                    )
                } else {
                    legacyStartExport(
                        activeSession,
                        ExportSettings(
                            request.resolution.toUInt(),
                            request.framesPerSecond.toUInt(),
                            request.bitrateKbps.toUInt(),
                            false,
                            outputPath,
                        ),
                        listener,
                    )
                }
            }
        }
        started.onFailure {
            PerformanceDiagnostics.recordExport(SystemClock.elapsedRealtime() - startedAt, false, appContext)
            ExportService.finish(appContext, null)
            callbacks.onFailed(it.userMessage, false)
        }
    }

    override fun cancel() {
        runCatching { legacyCancelExport() }
    }
}
