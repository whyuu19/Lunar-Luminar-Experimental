package io.github.artcraftandroid.capcraft.application.preview

import android.graphics.Bitmap

enum class PreviewMotion {
    PLAYING,
    SCRUBBING,
    STILL,
}

/**
 * UI-facing preview boundary. The UI owns request ordering and presentation; implementations own
 * engine sessions, worker scheduling, frame conversion, diagnostics, and cover persistence.
 */
interface PreviewCoordinator {
    suspend fun renderMediaFrame(atMicroseconds: Long, mediaId: String, width: Int, height: Int): Bitmap?

    suspend fun renderFrame(
        atMicroseconds: Long,
        width: Int,
        height: Int,
        motion: PreviewMotion,
        reusableBitmap: Bitmap? = null,
    ): Bitmap?

    suspend fun saveCoverBitmap(projectPath: String, bitmap: Bitmap)
    suspend fun saveCover(projectPath: String, atMicroseconds: Long, width: Int, height: Int)
    fun recordRequest()
    fun recordStaleRequest()
    fun recordFailure()
    fun recordRendered(elapsedNanos: Long)
    fun recordSkippedFrames(count: Long)
}
