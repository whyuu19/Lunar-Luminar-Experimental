package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes atomic batches of clip-property patches against the active legacy session.
 *
 * The executor is stateless: it validates and serializes the batch, while the coordinator
 * retains ownership of session lifetime, transaction evidence, canonical reconciliation,
 * and publication of the returned timeline.
 */
internal class LegacyBatchMutationExecutor {
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation.UpdateClipPropertiesBatch,
    ): TimelineView = withContext(Threads.commands) {
        require(mutation.updates.isNotEmpty()) { "At least one clip update is required." }
        val batch = JSONArray()
        mutation.updates.forEach { update ->
            batch.put(
                JSONObject().put("op", "updateClip")
                    .put("clipId", update.clipId)
                    .put("patch", JSONObject().also { patch ->
                        update.properties.fields.forEach { (key, value) ->
                            patch.put(key, when (value) {
                                is io.github.artcraftandroid.capcraft.application.editor.EditorValue.ObjectValue ->
                                    JSONObject().also { nested ->
                                        value.fields.forEach { (nestedKey, nestedValue) ->
                                            nested.put(nestedKey, nestedValue.toLegacyJsonValue())
                                        }
                                    }
                                is io.github.artcraftandroid.capcraft.application.editor.EditorValue.ArrayValue ->
                                    JSONArray().also { array ->
                                        value.items.forEach { array.put(it.toLegacyJsonValue()) }
                                    }
                                is io.github.artcraftandroid.capcraft.application.editor.EditorValue.StringValue -> value.value
                                is io.github.artcraftandroid.capcraft.application.editor.EditorValue.NumberValue -> value.value
                                is io.github.artcraftandroid.capcraft.application.editor.EditorValue.BooleanValue -> value.value
                                io.github.artcraftandroid.capcraft.application.editor.EditorValue.NullValue -> JSONObject.NULL
                            })
                        }
                    }),
            )
        }
        active.applyBatch(batch.toString())
    }

    private fun io.github.artcraftandroid.capcraft.application.editor.EditorValue.toLegacyJsonValue(): Any =
        when (this) {
            is io.github.artcraftandroid.capcraft.application.editor.EditorValue.ObjectValue ->
                JSONObject().also { result ->
                    fields.forEach { (key, value) -> result.put(key, value.toLegacyJsonValue()) }
                }
            is io.github.artcraftandroid.capcraft.application.editor.EditorValue.ArrayValue ->
                JSONArray().also { result -> items.forEach { result.put(it.toLegacyJsonValue()) } }
            is io.github.artcraftandroid.capcraft.application.editor.EditorValue.StringValue -> value
            is io.github.artcraftandroid.capcraft.application.editor.EditorValue.NumberValue -> value
            is io.github.artcraftandroid.capcraft.application.editor.EditorValue.BooleanValue -> value
            io.github.artcraftandroid.capcraft.application.editor.EditorValue.NullValue -> JSONObject.NULL
        }
}
