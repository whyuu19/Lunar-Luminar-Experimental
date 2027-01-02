package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.core.TimelineView
import kotlinx.coroutines.withContext

/**
 * Executes timeline mutations against the current native session and returns a reconciliation
 * receipt containing the exact before/after native snapshots, normalized intent, and identity delta.
 * The ID delta is deliberately not treated as parent/child lineage: split and duplicate lineage
 * must be established from explicit backend metadata, not guessed from set differences.
 *
 * This is an application boundary, not a canonical history owner. Native execution remains
 * authoritative until command and history migration lands.
 */
internal class LegacyTimelineExecutionAdapter {
    enum class Operation { SPLIT, DUPLICATE, TRIM, MOVE, DELETE, REORDER_MAIN, MOVE_TO_MAIN, MOVE_TO_OVERLAY }

    enum class LineageKind { SPLIT, DUPLICATE }

    /**
     * Explicit backend-declared identity relationship. Result IDs are identities returned by
     * the backend for the logical output(s), never inferred from set differences.
     */
    data class ClipLineage(
        val kind: LineageKind,
        val sourceClipId: String,
        val resultClipIds: Set<String>,
    )

    data class Result(
        val operation: Operation,
        val mutation: EditorMutation,
        val beforeTimeline: TimelineView,
        val timeline: TimelineView,
        val createdClipIds: Set<String>,
        val removedClipIds: Set<String>,
        /** UniFFI TimelineView.createdId: explicit ID minted by the native command, when any. */
        val backendCreatedClipId: String?,
        /** Relationships grounded in the backend's explicit createdId contract. */
        val lineage: List<ClipLineage> = emptyList(),
    )

    suspend fun execute(
        session: MobileSession,
        before: TimelineView,
        mutation: EditorMutation,
    ): Result = withContext(Threads.commands) {
        val beforeIds = before.rows.asSequence().flatMap { it.clips.asSequence() }
            .map { it.id }.toSet()
        var explicitLineage = emptyList<ClipLineage>()

        val (operation, updated) = when (mutation) {
            is EditorMutation.SplitClips -> {
                require(mutation.clipIds.isNotEmpty()) { "Choose at least one clip to split." }
                val split = session.splitWithLineage(mutation.clipIds, mutation.atMicroseconds)
                explicitLineage = split.lineage.map { mapping ->
                    ClipLineage(
                        kind = LineageKind.SPLIT,
                        sourceClipId = mapping.sourceClipId,
                        resultClipIds = setOf(mapping.sourceClipId, mapping.createdTailClipId),
                    )
                }
                Operation.SPLIT to split.timeline
            }
            is EditorMutation.DuplicateClip ->
                Operation.DUPLICATE to session.duplicate(mutation.clipId)
            is EditorMutation.TrimClip ->
                Operation.TRIM to session.trim(
                    mutation.clipId,
                    mutation.leadingEdge,
                    mutation.deltaMicroseconds,
                )
            is EditorMutation.MoveClip ->
                Operation.MOVE to session.moveClip(
                    mutation.clipId,
                    mutation.trackId,
                    mutation.startMicroseconds,
                )
            is EditorMutation.DeleteClips -> {
                require(mutation.clipIds.isNotEmpty()) { "Choose at least one clip to delete." }
                Operation.DELETE to session.delete(mutation.clipIds)
            }
            is EditorMutation.ReorderMainClip -> {
                require(mutation.clipId.isNotBlank()) { "Choose a clip to reorder." }
                require(mutation.targetIndex >= 0) { "The destination index cannot be negative." }
                Operation.REORDER_MAIN to session.reorderMain(mutation.clipId, mutation.targetIndex.toUInt())
            }
            is EditorMutation.MoveClipToMain ->
                Operation.MOVE_TO_MAIN to session.toMain(mutation.clipId)
            is EditorMutation.MoveClipToOverlay ->
                Operation.MOVE_TO_OVERLAY to session.toOverlay(mutation.clipId)
            else -> error("Unsupported timeline mutation: ${mutation::class.simpleName}")
        }

        val afterIds = updated.rows.asSequence().flatMap { it.clips.asSequence() }
            .map { it.id }.toSet()
        val createdId = updated.createdId.takeIf { it.isNotBlank() }
        val lineage = when {
            operation == Operation.DUPLICATE &&
                mutation is EditorMutation.DuplicateClip &&
                createdId != null &&
                createdId in afterIds &&
                mutation.clipId in beforeIds &&
                mutation.clipId in afterIds ->
                listOf(ClipLineage(LineageKind.DUPLICATE, mutation.clipId, setOf(createdId)))
            operation == Operation.SPLIT -> explicitLineage
            else -> emptyList()
        }
        Result(
            operation = operation,
            mutation = mutation,
            beforeTimeline = before,
            timeline = updated,
            createdClipIds = afterIds - beforeIds,
            removedClipIds = beforeIds - afterIds,
            backendCreatedClipId = createdId,
            lineage = lineage,
        )
    }
}
