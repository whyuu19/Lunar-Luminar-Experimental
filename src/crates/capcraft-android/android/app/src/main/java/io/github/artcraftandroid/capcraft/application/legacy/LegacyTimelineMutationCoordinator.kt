package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.domain.model.ProjectValue
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Executes native timeline mutations and validates their identity/lineage receipts.
 *
 * This adapter owns native timeline failure observation as well as receipt validation. Full
 * native-project capture and canonical history dispatch happen once in the editor coordinator
 * after execution; this class never writes a partial timeline-only history entry.
 */
internal class LegacyTimelineMutationCoordinator(
    private val executionAdapter: LegacyTimelineExecutionAdapter = LegacyTimelineExecutionAdapter(),
) {
    data class Execution(
        val timeline: TimelineView,
        val acceptedReceipt: LegacyTimelineExecutionAdapter.Result?,
    )

    suspend fun execute(
        session: MobileSession,
        before: TimelineView,
        mutation: EditorMutation,
        canonicalBridge: LegacyTimelineCommandBridge?,
    ): Execution {
        val result = executionAdapter.execute(session, before, mutation)
        // The bridge validates receipt freshness and explicit lineage, but full native-project
        // capture and canonical history dispatch happen once in LegacyEditorCoordinator after the
        // command has completed. Avoid adding an incomplete timeline-only history entry here.
        val accepted = canonicalBridge?.accepts(result) == true
        return Execution(
            timeline = result.timeline,
            acceptedReceipt = result.takeIf { accepted },
        )
    }

    /** Runs a timeline operation and preserves exact observed partial effects on failure. */
    suspend fun executeWithFailureEvidence(
        session: MobileSession,
        before: TimelineView?,
        mutation: EditorMutation,
        canonicalBridge: LegacyTimelineCommandBridge?,
    ): Execution {
        val baseline = before ?: withContext(Threads.commands) { session.view() }
        return try {
            execute(
                session = session,
                before = baseline,
                mutation = mutation,
                canonicalBridge = canonicalBridge,
            )
        } catch (cancelled: CancellationException) {
            throw LegacyTimelineMutationCancellation(
                operation = mutation::class.simpleName ?: "TimelineMutation",
                knownSideEffects = snapshotFailureSideEffects(baseline, session, mutation),
                cause = cancelled,
            )
        } catch (failure: Exception) {
            throw LegacyTimelineMutationFailure(
                operation = mutation::class.simpleName ?: "TimelineMutation",
                knownSideEffects = snapshotFailureSideEffects(baseline, session, mutation),
                cause = failure,
            )
        }
    }

    private suspend fun snapshotFailureSideEffects(
        before: TimelineView,
        session: MobileSession,
        mutation: EditorMutation,
    ): List<MutationSideEffect> {
        val after = withContext(NonCancellable + Threads.commands) {
            runCatching { session.view() }.getOrNull()
        }
        val effects = mutableListOf<MutationSideEffect>()
        fun record(
            kind: MutationSideEffectKind,
            status: MutationSideEffectStatus,
            ids: Set<String>,
            detail: String,
        ) {
            effects += MutationSideEffect(
                kind = kind,
                status = status,
                affectedIds = ids,
                details = mapOf(
                    "nativeSnapshotEvidence" to ProjectValue.StringValue(detail),
                ),
            )
        }
        if (after != null) {
            val beforeTrackIds = before.rows.map { it.trackId }.toSet()
            val afterTrackIds = after.rows.map { it.trackId }.toSet()
            val createdTracks = afterTrackIds - beforeTrackIds
            val removedTracks = beforeTrackIds - afterTrackIds
            if (createdTracks.isNotEmpty()) {
                record(
                    MutationSideEffectKind.TRACK_CREATED,
                    MutationSideEffectStatus.APPLIED,
                    createdTracks,
                    "Track identities were created before the timeline mutation failed.",
                )
            }
            if (removedTracks.isNotEmpty()) {
                record(
                    MutationSideEffectKind.TRACK_REMOVED,
                    MutationSideEffectStatus.APPLIED,
                    removedTracks,
                    "Track identities were removed before the timeline mutation failed.",
                )
            }
            val beforeClipIds = before.rows.flatMap { it.clips }.map { it.id }.toSet()
            val afterClipIds = after.rows.flatMap { it.clips }.map { it.id }.toSet()
            val createdClips = afterClipIds - beforeClipIds
            val removedClips = beforeClipIds - afterClipIds
            if (createdClips.isNotEmpty()) {
                record(
                    MutationSideEffectKind.OTHER,
                    MutationSideEffectStatus.APPLIED,
                    createdClips,
                    "Clip identities were created before the timeline mutation failed.",
                )
            }
            if (removedClips.isNotEmpty()) {
                record(
                    MutationSideEffectKind.OTHER,
                    MutationSideEffectStatus.APPLIED,
                    removedClips,
                    "Clip identities were removed before the timeline mutation failed.",
                )
            }
        }
        val affectedClipIds = when (mutation) {
            is EditorMutation.DuplicateClip -> setOf(mutation.clipId)
            is EditorMutation.TrimClip -> setOf(mutation.clipId)
            is EditorMutation.MoveClip -> setOf(mutation.clipId)
            is EditorMutation.ReorderMainClip -> setOf(mutation.clipId)
            is EditorMutation.MoveClipToMain -> setOf(mutation.clipId)
            is EditorMutation.MoveClipToOverlay -> setOf(mutation.clipId)
            else -> emptySet()
        }
        if (affectedClipIds.isNotEmpty()) {
            record(
                MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                MutationSideEffectStatus.UNKNOWN,
                affectedClipIds,
                "The operation failed; final clip timing, lane, or property state is not completely described by identity differences.",
            )
        }
        if (effects.isEmpty()) {
            record(
                MutationSideEffectKind.OTHER,
                MutationSideEffectStatus.UNKNOWN,
                emptySet(),
                if (after == null) {
                    "The native timeline could not be read after the failed operation."
                } else {
                    "No partial track or clip identity difference was observed."
                },
            )
        }
        return effects
    }
}

private class LegacyTimelineMutationFailure(
    operation: String,
    override val knownSideEffects: List<MutationSideEffect>,
    cause: Exception,
) : Exception(
    "$operation failed after ${knownSideEffects.size} observed side effect(s): ${cause.message ?: cause::class.simpleName}",
    cause,
), MutationFailureEvidence

private class LegacyTimelineMutationCancellation(
    operation: String,
    override val knownSideEffects: List<MutationSideEffect>,
    cause: CancellationException,
) : CancellationException(
    "$operation was cancelled after ${knownSideEffects.size} observed side effect(s): ${cause.message ?: "cancelled"}",
), MutationFailureEvidence {
    init {
        initCause(cause)
    }
}
