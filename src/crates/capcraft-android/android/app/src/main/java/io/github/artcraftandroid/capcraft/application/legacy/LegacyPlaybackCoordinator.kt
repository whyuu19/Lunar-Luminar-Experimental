package io.github.artcraftandroid.capcraft.application.legacy

/**
 * Keeps transport policy separate from the session-owning adapter.
 *
 * Native transport functions are supplied by the owner at the call site; this coordinator never
 * stores a session or dispatcher.
 */
internal class LegacyPlaybackCoordinator {
    fun clampSeekPosition(requestedUs: Long, durationUs: Long): Long =
        requestedUs.coerceIn(0L, durationUs.coerceAtLeast(0L))

    fun playbackStartPosition(currentUs: Long, durationUs: Long): Long? {
        val end = durationUs.coerceAtLeast(0L)
        if (end <= 0L) return null
        return if (currentUs >= end - 30_000L) 0L else currentUs.coerceAtLeast(0L)
    }

    suspend fun seek(
        requestedUs: Long,
        durationUs: Long,
        seekNative: suspend (Long) -> Unit,
    ): Long {
        val target = clampSeekPosition(requestedUs, durationUs)
        seekNative(target)
        return target
    }

    suspend fun play(
        currentUs: Long,
        durationUs: Long,
        playNative: suspend (Long) -> Unit,
    ): Long? {
        val from = playbackStartPosition(currentUs, durationUs) ?: return null
        playNative(from)
        return from
    }

    suspend fun pause(pauseNative: suspend () -> Unit) {
        pauseNative()
    }

    suspend fun refreshClock(
        current: io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceState,
        durationUs: Long,
        readPositionUs: suspend () -> Long,
        readIsPlaying: suspend () -> Boolean,
        pausePlayback: suspend () -> Unit,
    ): io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceState {
        if (!current.isPlaying) return current

        val end = durationUs.coerceAtLeast(0L)
        val position = runCatching { readPositionUs() }.getOrDefault(current.playheadUs)
        val stillPlaying = runCatching { readIsPlaying() }.getOrDefault(false)
        val reachedEnd = end > 0L && position >= end
        val next = current.copy(
            playheadUs = if (reachedEnd) end else position,
            isPlaying = stillPlaying && !reachedEnd,
        )
        if (reachedEnd) runCatching { pausePlayback() }
        return next
    }
}
