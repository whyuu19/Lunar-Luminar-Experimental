package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.EditorValue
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
        is EditorMutation.SetClipSpeedCurve -> withContext(Threads.commands) {
            active.apply(
                JSONObject().put("op", "setClipSpeedCurve")
                    .put("clipId", mutation.clipId)
                    .put("curve", mutation.curve.toJsonValue())
                    .toString(),
                mutation.gestureId,
            )
        }
        is EditorMutation.SetClipTransform -> withContext(Threads.commands) {
            val payload = JSONObject().put("op", "setClipTransform")
                .put("clipId", mutation.clipId)
            mutation.properties.fields.forEach { (key, value) ->
                payload.put(key, value.toJsonValue())
            }
            active.apply(payload.toString(), mutation.gestureId)
        }
        is EditorMutation.ApplyClipAnimation -> withContext(Threads.commands) {
            val batch = JSONArray()
            mutation.clearKeyProperties.forEach { property ->
                batch.put(JSONObject().put("op", "clearClipKeys")
                    .put("clipId", mutation.clipId).put("property", property))
            }
            mutation.keyframes.forEach { update ->
                val command = JSONObject().put("op", "setClipKey")
                    .put("clipId", update.clipId)
                    .put("property", update.property)
                    .put("at", update.at)
                    .put("value", update.value)
                update.ease?.let { command.put("ease", JSONArray(it)) }
                batch.put(command)
            }
            mutation.clipProperties?.let { properties ->
                batch.put(JSONObject().put("op", "updateClip")
                    .put("clipId", mutation.clipId)
                    .put("patch", properties.toJsonObject()))
            }
            batch.put(JSONObject().put("op", "setTimelineExtra")
                .put("key", mutation.timelineExtraKey)
                .put("value", mutation.timelineExtraValue.toJsonValue()))
            active.applyBatch(batch.toString())
        }
        else -> null
    }

    private fun EditorValue.ObjectValue.toJsonObject(): JSONObject = JSONObject().also { result ->
        fields.forEach { (key, value) -> result.put(key, value.toJsonValue()) }
    }

    private fun EditorValue.toJsonValue(): Any = when (this) {
        is EditorValue.ObjectValue -> JSONObject().also { result ->
            fields.forEach { (key, value) -> result.put(key, value.toJsonValue()) }
        }
        is EditorValue.ArrayValue -> JSONArray().also { result ->
            items.forEach { result.put(it.toJsonValue()) }
        }
        is EditorValue.StringValue -> value
        is EditorValue.NumberValue -> value
        is EditorValue.BooleanValue -> value
        EditorValue.NullValue -> JSONObject.NULL
    }
}
