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
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
    ): TimelineView? = when (mutation) {
        is EditorMutation.ReorderMainClip -> withContext(Threads.commands) {
            require(mutation.targetIndex >= 0) { "The target main-track position is invalid." }
            active.reorderMain(mutation.clipId, mutation.targetIndex.toUInt())
        }
        is EditorMutation.ArrangeClip -> withContext(Threads.commands) {
            active.arrange(mutation.clipId, mutation.targetClipId, mutation.above)
        }
        is EditorMutation.SetLayerReach -> withContext(Threads.commands) {
            active.setReach(mutation.clipId, mutation.everyVideo)
        }
        is EditorMutation.ToggleClipKeyframe -> withContext(Threads.commands) {
            active.toggleKeyframe(mutation.clipId, mutation.atMicroseconds)
        }
        is EditorMutation.SetLastingText -> withContext(Threads.commands) {
            active.lastingText(mutation.clipId)
        }
        is EditorMutation.AutoSplitText -> withContext(Threads.commands) {
            active.autoSplitText(mutation.clipId)
        }
        is EditorMutation.EnterCaptions -> withContext(Threads.commands) {
            active.enterCaptions(mutation.text, mutation.atMicroseconds)
        }
        is EditorMutation.CutTimelineRange -> withContext(Threads.commands) {
            require(mutation.startMicroseconds >= 0L && mutation.endMicroseconds > mutation.startMicroseconds) {
                "The selected transcript range is invalid."
            }
            active.cutRange(mutation.startMicroseconds, mutation.endMicroseconds)
        }
        is EditorMutation.RestackClip -> withContext(Threads.commands) {
            active.restack(mutation.clipId, mutation.amount)
        }
        is EditorMutation.SetClipBackground -> withContext(Threads.commands) {
            active.setClipBackground(mutation.clipId, mutation.backgroundJson)
        }
        is EditorMutation.SetProjectBackground -> withContext(Threads.commands) {
            active.setBackground(mutation.backgroundJson)
        }
        is EditorMutation.SetClipLoudnessMatch -> withContext(Threads.commands) {
            active.matchLoudness(mutation.clipId, mutation.enabled)
        }
        else -> null
    }
}
