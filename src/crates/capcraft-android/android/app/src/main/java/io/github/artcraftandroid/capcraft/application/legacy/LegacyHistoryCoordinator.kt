package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Coordinates canonical full-project Undo/Redo and native state restoration.
 *
 * ProjectWorkspace is the history authority. The native session is only restored from the exact
 * full-project payload held by the canonical snapshot; native undo/redo is never invoked here.
 */
internal class LegacyHistoryCoordinator {
    data class StepResult(
        val actionName: String,
        val timeline: TimelineView,
    )

    suspend fun step(
        undo: Boolean,
        bridge: LegacyTimelineCommandBridge,
        restoreNativeProject: suspend (String) -> TimelineView,
    ): StepResult? {
        val projectJson = if (undo) {
            bridge.undoNativeProjectJson()
        } else {
            bridge.redoNativeProjectJson()
        } ?: return null

        return try {
            StepResult(
                actionName = if (undo) "Undo" else "Redo",
                timeline = restoreNativeProject(projectJson),
            )
        } catch (failure: Throwable) {
            // Restore the canonical cursor if the native session cannot accept the snapshot.
            if (undo) bridge.redoNativeProjectJson() else bridge.undoNativeProjectJson()
            throw failure
        }
    }
}
