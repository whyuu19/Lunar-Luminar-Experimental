package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.EditorValue
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.EffectKeyframeUpdate as NativeEffectKeyframeUpdate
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
    private suspend fun executeWithFailureEvidence(
        operation: String,
        affectedClipIds: Set<String>,
        timelineExtraKey: String? = null,
        block: suspend () -> TimelineView,
    ): TimelineView = withContext(Threads.commands) {
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw LegacyAnimationMutationCancellation(
                operation,
                animationFailureEffects(affectedClipIds, timelineExtraKey),
                cancelled,
            )
        } catch (failure: Exception) {
            throw LegacyAnimationMutationFailure(
                operation,
                animationFailureEffects(affectedClipIds, timelineExtraKey),
                failure,
            )
        }
    }

    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView? {
        val result = when (mutation) {
        is EditorMutation.SetClipKeyframes -> executeWithFailureEvidence(
            operation = "SetClipKeyframes",
            affectedClipIds = mutation.updates.map { it.clipId }.toSet(),
        ) {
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
            // Wrap the array in the canonical Batch command so MobileSession.apply
            // receives one typed command and keeps the pointer gesture identity.
            active.apply(
                JSONObject().put("op", "batch").put("commands", batch).toString(),
                mutation.gestureId,
            )
        }
        is EditorMutation.ClearClipKeyframes -> executeWithFailureEvidence(
            operation = "ClearClipKeyframes",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            val command = if (mutation.at == null) {
                JSONObject().put("op", "clearClipKeys")
                    .put("clipId", mutation.clipId)
                    .put("property", mutation.property)
            } else {
                JSONObject().put("op", "clearClipKey")
                    .put("clipId", mutation.clipId)
                    .put("property", mutation.property)
                    .put("at", mutation.at)
            }
            active.apply(command.toString(), mutation.gestureId)
        }
        is EditorMutation.SetEffectKeyframes -> executeWithFailureEvidence(
            operation = "SetEffectKeyframes",
            affectedClipIds = mutation.updates.map { it.clipId }.toSet(),
        ) {
            require(mutation.updates.isNotEmpty()) { "At least one effect keyframe update is required." }
            active.applyEffectKeyframes(
                mutation.updates.map { update ->
                    NativeEffectKeyframeUpdate(
                        clipId = update.clipId,
                        effectId = update.effectId,
                        parameter = update.parameter,
                        at = update.at,
                        value = update.value,
                        ease = update.ease.orEmpty(),
                        clearAll = update.clearAll,
                    )
                },
                mutation.gestureId,
            )
        }
        is EditorMutation.SetClipSpeed -> executeWithFailureEvidence(
            operation = "SetClipSpeed",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.apply(
                JSONObject().put("op", "setClipSpeed")
                    .put("clipId", mutation.clipId)
                    .put("speed", mutation.speed)
                    .toString(),
                mutation.gestureId,
            )
        }
        is EditorMutation.SetClipSpeedCurve -> executeWithFailureEvidence(
            operation = "SetClipSpeedCurve",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.apply(
                JSONObject().put("op", "setClipSpeedCurve")
                    .put("clipId", mutation.clipId)
                    .put("curve", mutation.curve.toJsonValue())
                    .toString(),
                mutation.gestureId,
            )
        }
        is EditorMutation.ToggleClipKeyframe -> executeWithFailureEvidence(
            operation = "ToggleClipKeyframe",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.toggleKeyframe(mutation.clipId, mutation.atMicroseconds)
        }
        is EditorMutation.SetClipTransform -> executeWithFailureEvidence(
            operation = "SetClipTransform",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            val payload = JSONObject().put("op", "setClipTransform")
                .put("clipId", mutation.clipId)
            mutation.properties.fields.forEach { (key, value) ->
                payload.put(key, value.toJsonValue())
            }
            active.apply(payload.toString(), mutation.gestureId)
        }
        is EditorMutation.ApplyClipAnimation -> executeWithFailureEvidence(
            operation = "ApplyClipAnimation",
            affectedClipIds = setOf(mutation.clipId),
            timelineExtraKey = mutation.timelineExtraKey,
        ) {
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
        if (result != null) recordSideEffects(animationAppliedSideEffects(mutation))
        return result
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

private fun animationFailureEffects(
    affectedClipIds: Set<String>,
    timelineExtraKey: String?,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    val effects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
    if (affectedClipIds.isNotEmpty()) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = affectedClipIds,
            details = mapOf(
                "animationFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "Animation or keyframe commands may have partially applied before failure.",
                ),
            ),
        )
    }
    if (timelineExtraKey != null) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = emptySet(),
            details = mapOf(
                "timelineExtraKey" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(timelineExtraKey),
                "animationFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The timeline-level animation resource may have partially applied.",
                ),
            ),
        )
    }
    if (effects.isEmpty()) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = emptySet(),
            details = mapOf(
                "animationFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The animation operation failed without an identified target.",
                ),
            ),
        )
    }
    return effects
}

private class LegacyAnimationMutationFailure(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: Exception,
) : Exception(
    "$operation failed; ${knownSideEffects.size} possible partial side effect(s) recorded: ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence

private class LegacyAnimationMutationCancellation(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled; ${knownSideEffects.size} possible partial side effect(s) recorded",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    init { initCause(cause) }
}


private fun animationAppliedSideEffects(
    mutation: EditorMutation,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    fun applied(
        kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
        ids: Set<String>,
        operation: String,
    ) = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
        kind = kind,
        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
        affectedIds = ids,
        details = mapOf(
            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(operation),
        ),
    )
    return when (mutation) {
        is EditorMutation.SetClipKeyframes -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                mutation.updates.map { it.clipId }.toSet(),
                "keyframe updates applied",
            ),
        )
        is EditorMutation.ClearClipKeyframes -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip keyframe(s) cleared",
            ),
        )
        is EditorMutation.SetEffectKeyframes -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                mutation.updates.map { it.clipId }.toSet(),
                "effect parameter keyframe(s) applied",
            ),
        )
        is EditorMutation.SetClipSpeed -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip speed applied",
            ),
        )
        is EditorMutation.SetClipSpeedCurve -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip speed curve applied",
            ),
        )
        is EditorMutation.ToggleClipKeyframe -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip keyframe toggled",
            ),
        )
        is EditorMutation.SetClipTransform -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip transform applied",
            ),
        )
        is EditorMutation.ApplyClipAnimation -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip animation and property batch applied",
            ),
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                emptySet(),
                "animation timeline extra applied: ${mutation.timelineExtraKey}",
            ),
        )
        else -> emptyList()
    }
}
