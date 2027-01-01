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
    private suspend fun executeWithFailureEvidence(
        operation: String,
        affectedClipIds: Set<String>,
        block: suspend () -> TimelineView,
    ): TimelineView = withContext(Threads.commands) {
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw LegacyBatchMutationCancellation(operation, affectedClipIds, cancelled)
        } catch (failure: Exception) {
            throw LegacyBatchMutationFailure(operation, affectedClipIds, failure)
        }
    }

    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation.UpdateClipProperties,
    ): TimelineView = executeWithFailureEvidence(
        operation = "UpdateClipProperties",
        affectedClipIds = setOf(mutation.clipId),
    ) {
        active.apply(
            JSONObject().put("op", "updateClip")
                .put("clipId", mutation.clipId)
                .put("patch", mutation.properties.toLegacyJsonObject())
                .toString(),
            mutation.gestureId,
        )
    }

    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation.UpdateClipPropertiesBatch,
    ): TimelineView = executeWithFailureEvidence(
        operation = "UpdateClipPropertiesBatch",
        affectedClipIds = mutation.updates.map { it.clipId }.toSet(),
    ) {
        require(mutation.updates.isNotEmpty()) { "At least one clip update is required." }
        val batch = JSONArray()
        mutation.updates.forEach { update ->
            batch.put(
                JSONObject().put("op", "updateClip")
                    .put("clipId", update.clipId)
                    .put("patch", update.properties.toLegacyJsonObject()),
            )
        }
        active.applyBatch(batch.toString())
    }

    private fun io.github.artcraftandroid.capcraft.application.editor.EditorValue.ObjectValue.toLegacyJsonObject(): JSONObject =
        JSONObject().also { result ->
            fields.forEach { (key, value) -> result.put(key, value.toLegacyJsonValue()) }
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

private fun batchMutationFailureEffects(
    affectedClipIds: Set<String>,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> =
    listOf(
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = affectedClipIds,
            details = mapOf(
                "batchMutationFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The legacy clip-property batch failed; the native adapter does not expose an atomic rollback receipt.",
                ),
            ),
        ),
    )

private class LegacyBatchMutationFailure(
    operation: String,
    affectedClipIds: Set<String>,
    cause: Exception,
) : Exception(
    "$operation failed; affected clip state is unknown: ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = batchMutationFailureEffects(affectedClipIds)
}

private class LegacyBatchMutationCancellation(
    operation: String,
    affectedClipIds: Set<String>,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled; affected clip state is unknown",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = batchMutationFailureEffects(affectedClipIds)
    init { initCause(cause) }
}
