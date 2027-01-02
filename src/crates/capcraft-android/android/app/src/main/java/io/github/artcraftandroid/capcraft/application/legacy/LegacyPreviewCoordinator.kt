package io.github.artcraftandroid.capcraft.application.legacy

import android.content.Context
import android.graphics.Bitmap
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator
import io.github.artcraftandroid.capcraft.application.preview.PreviewMotion
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.Motion
import io.github.artcraftandroid.capcraft.engine.Media
import io.github.artcraftandroid.capcraft.engine.PerformanceDiagnostics
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.intoBitmap
import io.github.artcraftandroid.capcraft.engine.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Temporary adapter containing direct native frame and preview diagnostics integration. */
class LegacyPreviewCoordinator(
    private val context: Context,
    private val sessionProvider: () -> MobileSession?,
) : PreviewCoordinator {
    override suspend fun renderMediaFrame(
        atMicroseconds: Long,
        mediaId: String,
        width: Int,
        height: Int,
    ): Bitmap? {
        require(atMicroseconds >= 0L && width >= 2 && height >= 2)
        val activeSession = sessionProvider() ?: return null
        return try {
            withContext(Threads.thumbnails) {
                activeSession.frameWith(atMicroseconds, mediaId, width.toUInt(), height.toUInt()).toBitmap()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun renderFrame(
        atMicroseconds: Long,
        width: Int,
        height: Int,
        motion: PreviewMotion,
        reusableBitmap: Bitmap?,
    ): Bitmap? {
        require(atMicroseconds >= 0L && width >= 2 && height >= 2)
        recordRequest()
        val activeSession = sessionProvider() ?: run {
            recordFailure()
            return null
        }
        val started = System.nanoTime()
        return try {
            val bitmap = withContext(Threads.preview) {
                activeSession.frame(
                    atMicroseconds,
                    width.toUInt(),
                    height.toUInt(),
                    when (motion) {
                        PreviewMotion.PLAYING -> Motion.PLAYING
                        PreviewMotion.SCRUBBING -> Motion.SCRUBBING
                        PreviewMotion.STILL -> Motion.STILL
                    },
                ).intoBitmap(reusableBitmap)
            }
            currentCoroutineContext().ensureActive()
            if (bitmap == null) {
                recordFailure()
            } else {
                recordRendered(System.nanoTime() - started)
            }
            bitmap
        } catch (cancelled: CancellationException) {
            recordStaleRequest()
            throw cancelled
        } catch (failure: Exception) {
            recordFailure()
            throw failure
        }
    }

    override suspend fun saveCoverBitmap(projectPath: String, bitmap: Bitmap) {
        withContext(Threads.preview) { Media.saveCover(projectPath, bitmap) }
    }

    override suspend fun saveCover(projectPath: String, atMicroseconds: Long, width: Int, height: Int) {
        val bitmap = renderFrame(atMicroseconds, width, height, PreviewMotion.STILL) ?: return
        saveCoverBitmap(projectPath, bitmap)
    }

    override fun recordRequest() = PerformanceDiagnostics.recordPreviewRequest()
    override fun recordStaleRequest() = PerformanceDiagnostics.recordStalePreviewRequest()
    override fun recordFailure() = PerformanceDiagnostics.recordPreviewFailure()
    override fun recordRendered(elapsedNanos: Long) =
        PerformanceDiagnostics.recordPreview(elapsedNanos, context.applicationContext)
    override fun recordSkippedFrames(count: Long) = PerformanceDiagnostics.recordSkippedFrames(count)
}
