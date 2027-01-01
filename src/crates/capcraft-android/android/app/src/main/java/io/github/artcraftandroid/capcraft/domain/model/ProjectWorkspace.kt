package io.github.artcraftandroid.capcraft.domain.model

/**
 * Single-owner aggregate for one open canonical project.
 *
 * It coordinates snapshot replacement, command processing, and history. Callers must serialize
 * access through their session/application coordinator; this value has no hidden worker or lock.
 */
class ProjectWorkspace(initialSnapshot: ProjectSnapshot) {
    private var currentSnapshot: ProjectSnapshot = initialSnapshot
    private val history = ProjectHistory()

    init {
        val validation = ProjectValidator.validate(initialSnapshot)
        require(validation.isValid) {
            "ProjectWorkspace requires a valid snapshot: " +
                validation.errors.joinToString { "${it.code} at ${it.path}" }
        }
    }

    val snapshot: ProjectSnapshot
        get() = currentSnapshot

    val canUndo: Boolean
        get() = history.canUndo

    val canRedo: Boolean
        get() = history.canRedo

    fun dispatch(command: ProjectCommand): ProjectCommandOutcome {
        val outcome = ProjectCommandProcessor.apply(currentSnapshot, command)
        if (outcome is ProjectCommandOutcome.Applied) {
            history.record(outcome.historyEntry)
            currentSnapshot = outcome.snapshot
        }
        return outcome
    }

    fun undo(occurredAtEpochMillis: Long = System.currentTimeMillis()): ProjectHistoryOutcome {
        val outcome = history.undo(currentSnapshot, occurredAtEpochMillis)
        if (outcome is ProjectHistoryOutcome.Restored) currentSnapshot = outcome.snapshot
        return outcome
    }

    fun redo(occurredAtEpochMillis: Long = System.currentTimeMillis()): ProjectHistoryOutcome {
        val outcome = history.redo(currentSnapshot, occurredAtEpochMillis)
        if (outcome is ProjectHistoryOutcome.Restored) currentSnapshot = outcome.snapshot
        return outcome
    }

    /** Replaces the aggregate after a separately validated document has been opened. */
    fun replaceSnapshot(snapshot: ProjectSnapshot) {
        val validation = ProjectValidator.validate(snapshot)
        require(validation.isValid) { "Cannot install an invalid project snapshot." }
        require(snapshot.id == currentSnapshot.id) { "A workspace cannot change project identity." }
        require(snapshot.revision >= currentSnapshot.revision) { "A workspace cannot move to an older revision." }
        require(snapshot.revision != currentSnapshot.revision || snapshot == currentSnapshot) {
            "Different project content cannot share the same revision."
        }
        currentSnapshot = snapshot
        history.clear()
    }

    fun clearHistory() {
        history.clear()
    }
}
