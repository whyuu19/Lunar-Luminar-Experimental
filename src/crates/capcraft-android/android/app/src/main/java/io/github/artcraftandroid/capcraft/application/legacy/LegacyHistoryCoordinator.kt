package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Coordinates the legacy history stack without owning the editor session.
 *
 * The session-owning adapter supplies the native operations and remains responsible for
 * publishing the resulting timeline snapshot.
 */
internal class LegacyHistoryCoordinator {
    data class StepResult(
        val actionName: String,
        val timeline: TimelineView,
    )

    suspend fun step(
        undo: Boolean,
        readUndoName: suspend () -> String,
        readRedoName: suspend () -> String,
        undoNative: suspend () -> TimelineView,
        redoNative: suspend () -> TimelineView,
    ): StepResult {
        val actionName = if (undo) readUndoName() else readRedoName()
        val timeline = if (undo) undoNative() else redoNative()
        return StepResult(actionName = actionName, timeline = timeline)
    }
}
