package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext

/**
 * Executes clip-structure and caption-placement mutations against the active legacy session.
 *
 * This executor is deliberately stateless: session ownership and publication remain with
 * LegacyEditorCoordinator. A null result means this executor does not own the mutation type.
 */
internal class LegacyClipStructureMutationExecutor {
    private suspend fun executeWithFailureEvidence(
        active: MobileSession,
        operation: String,
        affectedClipIds: Set<String>,
        failureDetails: Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = emptyMap(),
        block: suspend () -> TimelineView,
    ): TimelineView = withContext(Threads.commands) {
        val before = active.view()
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw LegacyClipStructureCancellation(
                operation = operation,
                knownSideEffects = observeFailureSideEffects(before, active, affectedClipIds, failureDetails),
                cause = cancelled,
            )
        } catch (failure: Exception) {
            throw LegacyClipStructureFailure(
                operation = operation,
                knownSideEffects = observeFailureSideEffects(before, active, affectedClipIds, failureDetails),
                cause = failure,
            )
        }
    }

    private fun observeFailureSideEffects(
        before: TimelineView,
        active: MobileSession,
        affectedClipIds: Set<String>,
        failureDetails: Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue>,
    ): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
        val after = runCatching { active.view() }.getOrNull()
        val effects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
        fun record(
            kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
            status: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus,
            ids: Set<String>,
            detail: String,
        ) {
            effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                kind = kind,
                status = status,
                affectedIds = ids,
                details = mapOf(
                    "nativeSnapshotEvidence" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(detail),
                ) + failureDetails,
            )
        }
        if (after != null) {
            val beforeTrackIds = before.rows.map { it.trackId }.toSet()
            val afterTrackIds = after.rows.map { it.trackId }.toSet()
            val createdTracks = afterTrackIds - beforeTrackIds
            val removedTracks = beforeTrackIds - afterTrackIds
            if (createdTracks.isNotEmpty()) {
                record(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    createdTracks,
                    "New track identities were observed after the compound operation failed.",
                )
            }
            if (removedTracks.isNotEmpty()) {
                record(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_REMOVED,
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    removedTracks,
                    "Removed track identities were observed after the compound operation failed.",
                )
            }
            val beforeClipIds = before.rows.flatMap { it.clips }.map { it.id }.toSet()
            val afterClipIds = after.rows.flatMap { it.clips }.map { it.id }.toSet()
            val createdClips = afterClipIds - beforeClipIds
            val removedClips = beforeClipIds - afterClipIds
            if (createdClips.isNotEmpty()) {
                record(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    createdClips,
                    "New clip identities were observed after the compound operation failed.",
                )
            }
            if (removedClips.isNotEmpty()) {
                record(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    removedClips,
                    "Removed clip identities were observed after the compound operation failed.",
                )
            }
        }
        if (affectedClipIds.isNotEmpty()) {
            record(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
                affectedClipIds,
                if (after == null) {
                    "The native timeline could not be read after failure; target clip state is unknown."
                } else {
                    "The native operation failed; target clip property and lane state are not fully described by identity differences."
                },
            )
        }
        if (effects.isEmpty()) {
            record(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
                emptySet(),
                "No partial identity delta could be observed after the compound operation failed.",
            )
        }
        return effects
    }

    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView? {
        val result = when (mutation) {
        is EditorMutation.ArrangeClip -> executeWithFailureEvidence(
            active = active,
            operation = "ArrangeClip",
            affectedClipIds = setOf(mutation.clipId, mutation.targetClipId),
        ) {
            active.arrange(mutation.clipId, mutation.targetClipId, mutation.above)
        }
        is EditorMutation.SetLayerReach -> executeWithFailureEvidence(
            active = active,
            operation = "SetLayerReach",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.setReach(mutation.clipId, mutation.everyVideo)
        }
        is EditorMutation.SetLastingText -> executeWithFailureEvidence(
            active = active,
            operation = "SetLastingText",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.lastingText(mutation.clipId)
        }
        is EditorMutation.AutoSplitText -> executeWithFailureEvidence(
            active = active,
            operation = "AutoSplitText",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.autoSplitText(mutation.clipId)
        }
        is EditorMutation.EnterCaptions -> executeWithFailureEvidence(
            active = active,
            operation = "EnterCaptions",
            affectedClipIds = emptySet(),
        ) {
            active.enterCaptions(mutation.text, mutation.atMicroseconds)
        }
        is EditorMutation.CutTimelineRange -> {
            require(mutation.startMicroseconds >= 0L && mutation.endMicroseconds > mutation.startMicroseconds) {
                "The selected transcript range is invalid."
            }
            executeWithFailureEvidence(
                active = active,
                operation = "CutTimelineRange",
                affectedClipIds = emptySet(),
            ) {
                active.cutRange(mutation.startMicroseconds, mutation.endMicroseconds)
            }
        }
        is EditorMutation.RestackClip -> executeWithFailureEvidence(
            active = active,
            operation = "RestackClip",
            affectedClipIds = setOf(mutation.clipId),
        ) {
            active.restack(mutation.clipId, mutation.amount)
        }
        is EditorMutation.SetClipBackground -> executeWithFailureEvidence(
            active = active,
            operation = "SetClipBackground",
            affectedClipIds = setOf(mutation.clipId),
            failureDetails = mapOf(
                "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.backgroundJson),
            ),
        ) {
            active.setClipBackground(mutation.clipId, mutation.backgroundJson)
        }
        is EditorMutation.SetProjectBackground -> executeWithFailureEvidence(
            active = active,
            operation = "SetProjectBackground",
            affectedClipIds = emptySet(),
            failureDetails = mapOf(
                "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.backgroundJson),
            ),
        ) {
            active.setBackground(mutation.backgroundJson)
        }
        is EditorMutation.SetClipLoudnessMatch -> withContext(Threads.commands) {
            active.matchLoudness(mutation.clipId, mutation.enabled)
        }
        else -> null
        }
        if (result != null) recordSideEffects(clipStructureAppliedSideEffects(mutation, result))
        return result
    }
}


private fun clipStructureAppliedSideEffects(
    mutation: EditorMutation,
    result: TimelineView,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    fun applied(
        kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
        ids: Set<String>,
        operation: String,
        details: Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = emptyMap(),
    ) = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
        kind = kind,
        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
        affectedIds = ids,
        details = mapOf(
            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(operation),
        ) + details,
    )
    return when (mutation) {
        is EditorMutation.ReorderMainClip -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                setOf(mutation.clipId),
                "main-track clip reordered to index ${mutation.targetIndex}",
            ),
        )
        is EditorMutation.ArrangeClip -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId, mutation.targetClipId),
                "clip stacking order changed",
            ),
        )
        is EditorMutation.SetLayerReach -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "effect layer reach updated",
            ),
        )
        is EditorMutation.SetLastingText -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "text clip duration updated",
            ),
        )
        is EditorMutation.AutoSplitText -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "text clip automatically split",
            ),
        )
        is EditorMutation.EnterCaptions -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                result.createdId.takeIf(String::isNotBlank)?.let(::setOf) ?: emptySet(),
                "caption entries inserted into the timeline",
            ),
        )
        is EditorMutation.CutTimelineRange -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                result.createdId.takeIf(String::isNotBlank)?.let(::setOf) ?: emptySet(),
                "selected timeline range cut",
            ),
        )
        is EditorMutation.RestackClip -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip stacking position updated",
            ),
        )
        is EditorMutation.SetClipBackground -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                setOf(mutation.clipId),
                "clip background applied",
                details = mapOf(
                    "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.backgroundJson),
                ),
            ),
        )
        is EditorMutation.SetProjectBackground -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                emptySet(),
                "project background applied",
                details = mapOf(
                    "backgroundJson" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.backgroundJson),
                ),
            ),
        )
        is EditorMutation.SetClipLoudnessMatch -> listOf(
            applied(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                setOf(mutation.clipId),
                "clip loudness matching updated",
            ),
        )
        else -> emptyList()
    }
}


private class LegacyClipStructureFailure(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: Exception,
) : Exception(
    "$operation failed after ${knownSideEffects.size} observed side effect(s): ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence

private class LegacyClipStructureCancellation(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled after ${knownSideEffects.size} observed side effect(s): ${cause.message ?: "cancelled"}",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    init {
        initCause(cause)
    }
}
