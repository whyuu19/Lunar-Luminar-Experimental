package io.github.artcraftandroid.capcraft.application.editor

/**
 * Ordered application-side log of mutation transaction revisions and gesture closures.
 *
 * This is transaction observability, not Undo/Redo authority. The legacy backend remains the
 * source of native history until every project/resource mutation has a complete canonical command.
 */
internal class EditorMutationJournal {
    private val lock = Any()
    private val entries = linkedMapOf<String, EditorMutationTransaction>()

    fun record(transaction: EditorMutationTransaction) = synchronized(lock) {
        entries[transaction.transactionId] = transaction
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
