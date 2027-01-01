package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Executes native timeline mutations and validates their identity/lineage receipts.
 *
 * Full native-project capture and canonical history dispatch happen once in the editor coordinator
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
}
