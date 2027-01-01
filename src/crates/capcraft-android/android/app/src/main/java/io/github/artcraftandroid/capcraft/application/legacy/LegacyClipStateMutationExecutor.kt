package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext

/**
 * Executes small clip-state operations that do not belong to timeline structure or animation.
 *
 * This is a stateless adapter over the active session; it does not own session lifetime or
 * publish editor state.
 */
internal class LegacyClipStateMutationExecutor {
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
    ): TimelineView? = when (mutation) {
        is EditorMutation.SetTrackMuted -> withContext(Threads.commands) { active.apply(
            org.json.JSONObject().put("op", "setTrackFlag")
                .put("trackId", mutation.trackId)
                .put("flag", "muted")
                .put("value", mutation.muted)
                .toString(),
        ) }
        is EditorMutation.ReattachAudio -> withContext(Threads.commands) { active.apply(
            org.json.JSONObject().put("op", "reattachAudio")
                .put("clipId", mutation.clipId)
                .toString(),
        ) }
        is EditorMutation.SetClipRotation -> withContext(Threads.commands) { active.apply(
            org.json.JSONObject().put("op", "setClipTransform")
                .put("clipId", mutation.clipId)
                .put("rotation", mutation.rotationDegrees)
                .toString(),
        ) }
        is EditorMutation.AddCutoutStroke -> withContext(Threads.commands) { active.apply(
            org.json.JSONObject().put("op", "addCutoutStroke")
                .put("clipId", mutation.clipId)
                .put("stroke", org.json.JSONObject(mutation.strokeJson))
                .toString(),
        ) }
        else -> null
    }
}
