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
        require(fileName.isNotBlank())
        require(resolution > 0 && framesPerSecond > 0 && bitrateKbps > 0)
        require(gifSize > 0 && gifFramesPerSecond > 0)
    }
}

interface ExportCallbacks {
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
