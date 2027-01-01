package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest

/**
 * Owns correlation state for callback-driven editor mutations.
 *
 * All state transitions are synchronized so a terminal callback and a cancellation cannot both
 * claim the same active request. Cancelled requests are retained briefly to classify late native
 * completions without pretending that cancellation rolled back native side effects.
 */
internal class LegacyAsyncMutationRegistry {
    sealed interface TerminalClaim {
        object Active : TerminalClaim
        data class Cancelled(val request: EditorMutationExecutionRequest) : TerminalClaim
        object Missing : TerminalClaim
    }

    private val active = LinkedHashMap<String, EditorMutationExecutionRequest>()
    private val cancelled = LinkedHashMap<String, EditorMutationExecutionRequest>()

    @Synchronized
    fun register(request: EditorMutationExecutionRequest) {
        cancelled.remove(request.transactionId)
        active[request.transactionId] = request
    }

    @Synchronized
    fun claimTerminal(transactionId: String): TerminalClaim {
        if (active.remove(transactionId) != null) return TerminalClaim.Active
        val cancelledRequest = cancelled.remove(transactionId)
        return if (cancelledRequest != null) {
            TerminalClaim.Cancelled(cancelledRequest)
        } else {
            TerminalClaim.Missing
        }
    }

    /** Returns true only when this call claimed an active request. */
    @Synchronized
    fun claimFailure(transactionId: String): Boolean {
        if (active.remove(transactionId) != null) return true
        cancelled.remove(transactionId)
        return false
    }

    @Synchronized
    fun cancel(request: EditorMutationExecutionRequest): Boolean {
        if (active.remove(request.transactionId) != request) return false
        retainCancelled(request)
        return true
    }

    @Synchronized
    fun cancelMatching(operationIds: Set<String>): List<EditorMutationExecutionRequest> {
        if (operationIds.isEmpty()) return emptyList()
        val cancelledRequests = mutableListOf<EditorMutationExecutionRequest>()
        active.values.toList().forEach { request ->
            if (request.intent.operationId in operationIds &&
                active.remove(request.transactionId, request)
            ) {
                retainCancelled(request)
                cancelledRequests += request
            }
        }
        return cancelledRequests
    }

    @Synchronized
    fun activeRequests(): List<EditorMutationExecutionRequest> = active.values.toList()

    @Synchronized
    fun removeActive(transactionId: String): Boolean = active.remove(transactionId) != null

    @Synchronized
    fun clearCancelled() {
        cancelled.clear()
    }

    @Synchronized
    fun clear() {
        active.clear()
        cancelled.clear()
    }

    private fun retainCancelled(request: EditorMutationExecutionRequest) {
        cancelled[request.transactionId] = request
        while (cancelled.size > MAX_CANCELLED_REQUESTS) {
            val oldest = cancelled.keys.firstOrNull() ?: break
            cancelled.remove(oldest)
        }
    }

    private companion object {
        const val MAX_CANCELLED_REQUESTS = 64
    }
}
