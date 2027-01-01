package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Routes a normalized semantic mutation to its single legacy execution adapter.
 *
 * This dispatcher owns only mutation-family selection. It never owns the native session, canonical
 * project history, transaction publication, or editor state; those remain with the coordinator.
 */
internal class LegacyEditorMutationDispatcher(
    private val batch: LegacyBatchMutationExecutor,
    private val animation: LegacyAnimationMutationExecutor,
    private val settings: LegacySettingsMutationExecutor,
    private val clipState: LegacyClipStateMutationExecutor,
    private val clipStructure: LegacyClipStructureMutationExecutor,
    private val composition: LegacyCompositionMutationExecutor,
) {
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
        executeTimelineMutation: suspend (MobileSession, EditorMutation) -> TimelineView,
        executeTimelineExtra: suspend (MobileSession, EditorMutation.SetTimelineExtra) -> TimelineView,
        executeVideoQuality: suspend (MobileSession, EditorMutation.ApplyVideoQualitySettings) -> TimelineView,
        recordCompositionSideEffects: (List<MutationSideEffect>) -> Unit,
    ): TimelineView = when (mutation) {
        is EditorMutation.UpdateClipProperties ->
            batch.execute(active, mutation)

        is EditorMutation.UpdateClipPropertiesBatch ->
            batch.execute(active, mutation)

        is EditorMutation.SplitClips,
        is EditorMutation.DuplicateClip,
        is EditorMutation.TrimClip,
        is EditorMutation.MoveClip,
        is EditorMutation.ReorderMainClip,
        is EditorMutation.MoveClipToMain,
        is EditorMutation.MoveClipToOverlay,
        is EditorMutation.DeleteClips ->
            executeTimelineMutation(active, mutation)

        is EditorMutation.SetClipKeyframes ->
            animation.execute(active, mutation)
                ?: error("Keyframe mutation was not handled.")

        is EditorMutation.SetClipSpeed ->
            animation.execute(active, mutation)
                ?: error("Clip speed mutation was not handled.")

        is EditorMutation.SetTimelineExtra ->
            executeTimelineExtra(active, mutation)

        is EditorMutation.ApplyVideoQualitySettings ->
            executeVideoQuality(active, mutation)

        else ->
            animation.execute(active, mutation)
                ?: clipState.execute(
                    active = active,
                    mutation = mutation,
                    recordSideEffects = recordCompositionSideEffects,
                )
                ?: clipStructure.execute(active, mutation)
                ?: composition.execute(
                    active = active,
                    mutation = mutation,
                    recordSideEffects = recordCompositionSideEffects,
                )
                ?: error("Unsupported editor mutation: ${mutation::class.simpleName}")
    }
}
