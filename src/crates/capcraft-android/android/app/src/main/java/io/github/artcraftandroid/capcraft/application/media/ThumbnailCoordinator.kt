package io.github.artcraftandroid.capcraft.application.media

import android.graphics.Bitmap

/** Asynchronous media derivatives consumed by the timeline presentation layer. */
interface ThumbnailCoordinator {
    suspend fun filmstrip(path: String, fromMicroseconds: Long, toMicroseconds: Long, count: Int, height: Int): Bitmap?
    suspend fun still(path: String, atMicroseconds: Long, width: Int): Bitmap?
    suspend fun waveform(path: String, projectPath: String, fromMicroseconds: Long, toMicroseconds: Long, buckets: Int): FloatArray?
    suspend fun autoAdjustments(path: String, atMicroseconds: Long, width: Int): Map<String, Int>?
}
