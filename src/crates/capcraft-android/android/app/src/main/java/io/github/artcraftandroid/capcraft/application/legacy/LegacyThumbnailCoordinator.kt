package io.github.artcraftandroid.capcraft.application.legacy

import android.graphics.Bitmap
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import io.github.artcraftandroid.capcraft.core.filmstrip
import io.github.artcraftandroid.capcraft.core.still
import io.github.artcraftandroid.capcraft.core.waveform
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.toBitmap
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
            runCatching { still(path, atMicroseconds, width.toUInt()).toBitmap() }.getOrNull()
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
