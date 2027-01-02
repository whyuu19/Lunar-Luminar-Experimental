package io.github.artcraftandroid.capcraft.application.export

import android.graphics.Bitmap

data class ExportDimensions(val width: Int, val height: Int) {
    init {
        require(width >= 2 && height >= 2)
    }
}

data class ExportRunRequest(
    val fileName: String,
    val isGif: Boolean,
    val resolution: Int,
    val framesPerSecond: Int,
    val bitrateKbps: Int,
    val gifSize: Int,
    val gifFramesPerSecond: Int,
) {
    init {
        require(fileName.isNotBlank() && '/' !in fileName && '\\' !in fileName)
        require(fileName.none { it.isISOControl() })
        require(fileName.endsWith(if (isGif) ".gif" else ".mp4", ignoreCase = true))
        require(resolution in setOf(480, 720, 1080, 1440, 2160))
        require(framesPerSecond in setOf(24, 25, 30, 50, 60))
        require(bitrateKbps in 1_000..120_000)
        require(gifSize in setOf(240, 320, 480))
        require(gifFramesPerSecond in setOf(8, 10, 15))
    }
}

interface ExportCallbacks {
    fun onStage(stage: String) {}
    fun onProgress(fraction: Float)
    fun onCompleted(outputPath: String)
    fun onFailed(message: String, cancelled: Boolean)
}

/**
 * Application boundary for export orchestration and export-related frame acquisition.
 *
 * The UI owns progress presentation and destination publishing. Export implementations own
 * engine/session lifecycle, media/render scheduling, background service notifications, and
 * diagnostics. No engine listener, native object, or platform codec leaks into the screen.
 */
interface ExportCoordinator {
    fun outputDimensions(canvasWidth: Int, canvasHeight: Int, resolution: Int): ExportDimensions
    fun suggestedBitrateKbps(width: Int, height: Int, framesPerSecond: Int): Int
    suspend fun renderStillFrame(atMicroseconds: Long, width: Int, height: Int): Bitmap?
    suspend fun start(request: ExportRunRequest, callbacks: ExportCallbacks)
    fun cancel()
}
