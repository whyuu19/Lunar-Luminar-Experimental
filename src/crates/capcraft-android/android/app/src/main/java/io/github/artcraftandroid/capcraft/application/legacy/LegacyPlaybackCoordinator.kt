package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceState

/**
 * Owns playback-clock reconciliation for the transitional legacy editor adapter.
 *
 * Native playback access is injected by the session-owning coordinator so this class cannot
 * acquire or retain a MobileSession itself.
 */
internal class LegacyPlaybackCoordinator {
    suspend fun refreshClock(
        current: EditorWorkspaceState,
        durationUs: Long,
        readPositionUs: suspend () -> Long,
        readIsPlaying: suspend () -> Boolean,
        pausePlayback: suspend () -> Unit,
    ): EditorWorkspaceState {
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
