package io.github.artcraftandroid.capcraft.ui.editor

import android.graphics.Bitmap
import android.util.LruCache
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import androidx.compose.runtime.mutableIntStateOf
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The timeline's pictures and waveforms, made off the main thread and kept in memory. A miss starts
 * the work and returns null; [version] changes when anything arrives, so the timeline redraws.
 */
object Thumbs {
    val version = mutableIntStateOf(0)
    @Volatile private var coordinator: ThumbnailCoordinator? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Installs the platform-backed derivative service from the application composition root. */
    fun configure(value: ThumbnailCoordinator) {
        coordinator = value
        strips.evictAll()
        waves.evictAll()
        pending.clear()
        version.intValue++
    }
    private val strips = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val waves = LruCache<String, FloatArray>(256)
    private val pending = ConcurrentHashMap.newKeySet<String>()

    /** A strip of [count] frames of [path] between two source times, [height] pixels tall. */
    fun strip(path: String, fromUs: Long, toUs: Long, count: Int, height: Int): Bitmap? {
        val key = "s|$path|$fromUs|$toUs|$count|$height"
        strips.get(key)?.let { return it }
        val service = coordinator ?: return null
        if (pending.add(key)) {
            scope.launch {
                runCatching { service.filmstrip(path, fromUs, toUs, count, height) }
                    .getOrNull()?.let { strips.put(key, it) }
                pending.remove(key)
                version.intValue++
            }
        }
        return null
    }

    /** A still (a photo, or a frame of a video at [atUs]) [width] pixels across. */
    fun still(path: String, atUs: Long, width: Int): Bitmap? {
        val key = "p|$path|$atUs|$width"
        strips.get(key)?.let { return it }
        val service = coordinator ?: return null
        if (pending.add(key)) {
            scope.launch {
                runCatching { service.still(path, atUs, width) }.getOrNull()?.let { strips.put(key, it) }
                pending.remove(key)
                version.intValue++
            }
        }
        return null
    }

    /** [buckets] peaks of [path] between two source times, 0..1. */
    fun wave(path: String, project: String, fromUs: Long, toUs: Long, buckets: Int): FloatArray? {
        val key = "w|$path|$fromUs|$toUs|$buckets"
        waves.get(key)?.let { return it }
        val service = coordinator ?: return null
        if (pending.add(key)) {
            scope.launch {
                runCatching { service.waveform(path, project, fromUs, toUs, buckets) }
                    .getOrNull()?.let { waves.put(key, it) }
                pending.remove(key)
                version.intValue++
            }
        }
        return null
    }
}
