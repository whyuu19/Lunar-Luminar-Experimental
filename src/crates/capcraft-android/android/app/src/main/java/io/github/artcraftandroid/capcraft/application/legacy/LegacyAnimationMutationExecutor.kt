package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes keyframe batches and clip-speed changes on the active legacy session.
 *
 * The executor owns no session or editor state. LegacyEditorCoordinator remains responsible
 * for session lifetime, canonical reconciliation, and publishing the returned timeline.
 */
internal class LegacyAnimationMutationExecutor {
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
    ): TimelineView? = when (mutation) {
        is EditorMutation.SetClipKeyframes -> withContext(Threads.commands) {
            require(mutation.updates.isNotEmpty()) { "At least one keyframe update is required." }
            val batch = JSONArray()
            mutation.updates.forEach { update ->
                val command = JSONObject().put("op", "setClipKey")
                    .put("clipId", update.clipId)
                    .put("property", update.property)
                    .put("at", update.at)
                    .put("value", update.value)
                update.ease?.let { command.put("ease", JSONArray(it)) }
                batch.put(command)
            }
            active.apply(batch.toString(), mutation.gestureId)
        }
        is EditorMutation.SetClipSpeed -> withContext(Threads.commands) {
            active.apply(
                JSONObject().put("op", "setClipSpeed")
                    .put("clipId", mutation.clipId)
                    .put("speed", mutation.speed)
                    .toString(),
                mutation.gestureId,
            )
        }
        else -> null
    }
}
