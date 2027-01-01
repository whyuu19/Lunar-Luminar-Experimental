package io.github.artcraftandroid.capcraft.application.editor

/**
 * Ordered application-side log of mutation transaction revisions and gesture closures.
 *
 * This is transaction observability, not Undo/Redo authority. ProjectWorkspace owns canonical
 * snapshot-backed Undo/Redo; this journal retains the per-request evidence and gesture boundaries.
 */
internal class EditorMutationJournal {
    private companion object {
        // This journal is diagnostic, not history authority. Transactions can retain complete
        // native project snapshots, so keep a small recent window instead of growing with session
        // duration. Canonical Undo/Redo is independently bounded by ProjectHistory.
        const val MAX_RETAINED_TRANSACTIONS = 64
    }

    private val lock = Any()
    private val entries = linkedMapOf<String, EditorMutationTransaction>()

    fun record(transaction: EditorMutationTransaction) = synchronized(lock) {
        entries[transaction.transactionId] = transaction
        while (entries.size > MAX_RETAINED_TRANSACTIONS) {
            val oldestId = entries.keys.firstOrNull() ?: break
            entries.remove(oldestId)
        }
    }

    /** Marks the last transaction in one gesture as its terminal END/CANCEL event. */
    fun closeGesture(
        gestureId: String,
        boundary: MutationHistoryBoundary,
    ): EditorMutationTransaction? {
        require(gestureId.isNotBlank())
        require(boundary == MutationHistoryBoundary.END || boundary == MutationHistoryBoundary.CANCEL)
        return synchronized(lock) {
            val latest = entries.values.lastOrNull { transaction ->
                transaction.historyGroup.groupId == gestureId &&
                    transaction.historyGroup.boundary in setOf(
                        MutationHistoryBoundary.BEGIN,
                        MutationHistoryBoundary.CONTINUE,
                    )
            } ?: return@synchronized null
            latest.copy(
                historyGroup = latest.historyGroup.copy(boundary = boundary),
            ).also { entries[it.transactionId] = it }
        }
    }

    fun snapshot(): List<EditorMutationTransaction> = synchronized(lock) {
        entries.values.toList()
    }

    fun clear() = synchronized(lock) {
        entries.clear()
    }
}
