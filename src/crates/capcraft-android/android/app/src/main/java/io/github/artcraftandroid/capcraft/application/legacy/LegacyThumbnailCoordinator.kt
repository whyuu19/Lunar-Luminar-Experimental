package io.github.artcraftandroid.capcraft.application.legacy

import android.graphics.Bitmap
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import io.github.artcraftandroid.capcraft.core.filmstrip
import io.github.artcraftandroid.capcraft.core.still as legacyStill
import io.github.artcraftandroid.capcraft.core.waveform
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.toBitmap
import io.github.artcraftandroid.capcraft.application.media.calculateAutoAdjustments
import kotlinx.coroutines.withContext

/** Temporary media-derivative adapter; old source decoding remains isolated from timeline UI. */
class LegacyThumbnailCoordinator : ThumbnailCoordinator {
    override suspend fun filmstrip(
        path: String,
        fromMicroseconds: Long,
        toMicroseconds: Long,
        count: Int,
        height: Int,
    ): Bitmap? {
        require(fromMicroseconds >= 0L && toMicroseconds >= fromMicroseconds && count > 0 && height > 0)
        return withContext(Threads.thumbnails) {
            runCatching { filmstrip(path, fromMicroseconds, toMicroseconds, count.toUInt(), height.toUInt()).toBitmap() }
                .getOrNull()
        }
    }

    override suspend fun still(path: String, atMicroseconds: Long, width: Int): Bitmap? {
        require(atMicroseconds >= 0L && width > 0)
        return withContext(Threads.thumbnails) {
            runCatching { legacyStill(path, atMicroseconds, width.toUInt()).toBitmap() }.getOrNull()
        }
    }

    override suspend fun autoAdjustments(path: String, atMicroseconds: Long, width: Int): Map<String, Int>? {
        require(atMicroseconds >= 0L && width > 0)
        return withContext(Threads.thumbnails) {
            runCatching { legacyStill(path, atMicroseconds, width.toUInt()).toBitmap()?.let(::calculateAutoAdjustments) }.getOrNull()
        }
    }

    override suspend fun waveform(
        path: String,
        projectPath: String,
        fromMicroseconds: Long,
        toMicroseconds: Long,
        buckets: Int,
    ): FloatArray? {
        require(fromMicroseconds >= 0L && toMicroseconds >= fromMicroseconds && buckets > 0)
        return withContext(Threads.thumbnails) {
            runCatching {
                waveform(path, projectPath, fromMicroseconds, toMicroseconds, buckets.toUInt()).toFloatArray()
            }.getOrNull()
        }
    }
}
