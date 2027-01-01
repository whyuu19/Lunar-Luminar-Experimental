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
    private suspend fun executeWithFailureEvidence(
        operation: String,
        affectedIds: Set<String>,
        kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
        block: suspend () -> TimelineView,
    ): TimelineView = withContext(Threads.commands) {
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw LegacyClipStateMutationCancellation(operation, affectedIds, kind, cancelled)
        } catch (failure: Exception) {
            throw LegacyClipStateMutationFailure(operation, affectedIds, kind, failure)
        }
    }

    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView? = when (mutation) {
        is EditorMutation.SetTrackMuted -> executeWithFailureEvidence(
            operation = "SetTrackMuted",
            affectedIds = setOf(mutation.trackId),
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
        ).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(mutation.trackId),
                        details = mapOf(
                            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("track mute state applied"),
                        ),
                    ),
                ),
            )
        } {
            active.apply(
                org.json.JSONObject().put("op", "setTrackFlag")
                    .put("trackId", mutation.trackId)
                    .put("flag", "muted")
                    .put("value", mutation.muted)
                    .toString(),
            )
        }
        is EditorMutation.ReattachAudio -> executeWithFailureEvidence(
            operation = "ReattachAudio",
            affectedIds = setOf(mutation.clipId),
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
        ).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(mutation.clipId),
                        details = mapOf(
                            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("audio reattached to the target clip"),
                        ),
                    ),
                ),
            )
        } {
            active.apply(
                org.json.JSONObject().put("op", "reattachAudio")
                    .put("clipId", mutation.clipId)
                    .toString(),
            )
        }
        is EditorMutation.SetClipRotation -> executeWithFailureEvidence(
            operation = "SetClipRotation",
            affectedIds = setOf(mutation.clipId),
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
        ).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(mutation.clipId),
                        details = mapOf(
                            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("clip rotation applied"),
                        ),
                    ),
                ),
            )
        } {
            active.apply(
                org.json.JSONObject().put("op", "setClipTransform")
                    .put("clipId", mutation.clipId)
                    .put("rotation", mutation.rotationDegrees)
                    .toString(),
            )
        }
        is EditorMutation.AddCutoutStroke -> executeWithFailureEvidence(
            operation = "AddCutoutStroke",
            affectedIds = setOf(mutation.clipId),
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
        ).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(mutation.clipId),
                        details = mapOf(
                            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("cutout stroke added"),
                        ),
                    ),
                ),
            )
        } {
            active.apply(
                org.json.JSONObject().put("op", "addCutoutStroke")
                    .put("clipId", mutation.clipId)
                    .put("stroke", org.json.JSONObject(mutation.strokeJson))
                    .toString(),
            )
        }
        else -> null
    }
}

private fun clipStateFailureEffects(
    affectedIds: Set<String>,
    kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> =
    listOf(
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = kind,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = affectedIds,
            details = mapOf(
                "clipStateFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The native clip/track state operation failed without an explicit rollback receipt.",
                ),
            ),
        ),
    )

private class LegacyClipStateMutationFailure(
    operation: String,
    affectedIds: Set<String>,
    kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
    cause: Exception,
) : Exception(
    "$operation failed; target state is unknown: ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = clipStateFailureEffects(affectedIds, kind)
}

private class LegacyClipStateMutationCancellation(
    operation: String,
    affectedIds: Set<String>,
    kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled; target state is unknown",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = clipStateFailureEffects(affectedIds, kind)
    init { initCause(cause) }
}
