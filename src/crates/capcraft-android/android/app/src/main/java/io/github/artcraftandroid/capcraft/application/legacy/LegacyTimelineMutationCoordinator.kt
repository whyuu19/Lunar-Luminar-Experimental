package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Owns the adapter-to-canonical reconciliation step for native timeline mutations.
 *
 * The editor coordinator supplies its session and current bridge; this class never retains either.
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
        val reconciled = canonicalBridge?.reconcile(result) == true
        if (!reconciled) {
            canonicalBridge?.synchronize(result.timeline.toPresentation())
        }
        return Execution(
            timeline = result.timeline,
            acceptedReceipt = result.takeIf { reconciled },
        )
    }
}
