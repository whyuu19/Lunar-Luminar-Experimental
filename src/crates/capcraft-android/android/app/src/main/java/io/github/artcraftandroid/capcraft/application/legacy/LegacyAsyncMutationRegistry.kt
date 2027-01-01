package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest
import io.github.artcraftandroid.capcraft.application.editor.MutationOrigin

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
    private val finishing = LinkedHashMap<String, EditorMutationExecutionRequest>()
    private val terminalClaimCounts = LinkedHashMap<String, Int>()
    private val cancelled = LinkedHashMap<String, EditorMutationExecutionRequest>()
    private var closed = false

    /** Opens a fresh registry generation for a newly opened editor coordinator session. */
    @Synchronized
    fun reopen() {
        active.clear()
        finishing.clear()
        terminalClaimCounts.clear()
        cancelled.clear()
        closed = false
    }

    /** Returns false after release has atomically closed registration. */
    @Synchronized
    fun register(request: EditorMutationExecutionRequest): Boolean {
        if (closed) return false
        cancelled.remove(request.transactionId)
        active[request.transactionId] = request
        return true
    }

    @Synchronized
    fun claimTerminal(transactionId: String): TerminalClaim {
        val activeRequest = active.remove(transactionId)
        if (activeRequest != null) {
            beginFinishing(transactionId, activeRequest)
            return TerminalClaim.Active
        }
        val cancelledRequest = cancelled.remove(transactionId)
        return if (cancelledRequest != null) {
            beginFinishing(transactionId, cancelledRequest)
            TerminalClaim.Cancelled(cancelledRequest)
        } else {
            TerminalClaim.Missing
        }
    }

    /** A terminal callback remains pending until its project snapshot and transaction are published. */
    @Synchronized
    fun finishTerminal(transactionId: String) {
        val remaining = (terminalClaimCounts[transactionId] ?: return) - 1
        if (remaining <= 0) {
            terminalClaimCounts.remove(transactionId)
            finishing.remove(transactionId)
        } else {
            terminalClaimCounts[transactionId] = remaining
        }
    }

    /** Undo/Redo must not race native work or a terminal callback that is still reconciling state. */
    @Synchronized
    fun hasPending(): Boolean = active.isNotEmpty() || terminalClaimCounts.isNotEmpty()

    /**
     * Project-scoped processing must be exclusive because callbacks expose full snapshots, not
     * per-operation native deltas. System resource downloads do not mutate the active project.
     */
    @Synchronized
    fun hasProjectPending(): Boolean =
        (active.values + finishing.values).any { it.origin != MutationOrigin.SYSTEM }

    @Synchronized
    fun isFinishing(transactionId: String): Boolean =
        (terminalClaimCounts[transactionId] ?: 0) > 0

    /** Returns true only when this call claimed an active request. */
    @Synchronized
    fun claimFailure(transactionId: String): Boolean {
        val request = active.remove(transactionId) ?: cancelled.remove(transactionId) ?: return false
        beginFinishing(transactionId, request)
        return true
    }

    /** Reserves a cancellation terminal while retaining the request to classify a late callback. */
    @Synchronized
    fun claimCancellation(request: EditorMutationExecutionRequest): Boolean {
        if (active.remove(request.transactionId) != request) return false
        retainCancelled(request)
        beginFinishing(request.transactionId, request)
        return true
    }

    @Synchronized
    fun cancel(request: EditorMutationExecutionRequest): Boolean =
        claimCancellation(request)

    @Synchronized
    fun cancelMatching(operationIds: Set<String>): List<EditorMutationExecutionRequest> {
        if (operationIds.isEmpty()) return emptyList()
        val cancelledRequests = mutableListOf<EditorMutationExecutionRequest>()
        active.values.toList().forEach { request ->
            if (request.intent.operationId in operationIds &&
                active.remove(request.transactionId, request)
            ) {
                retainCancelled(request)
                beginFinishing(request.transactionId, request)
                cancelledRequests += request
            }
        }
        return cancelledRequests
    }

    /**
     * Closes registration and drains active requests in one atomic transition. A concurrent
     * callback/cancellation can claim a request either before or after this operation, never both.
     */
    @Synchronized
    fun closeAndDrain(): List<EditorMutationExecutionRequest> {
        closed = true
        val pending = (active.values + finishing.values).distinctBy { it.transactionId }
        active.clear()
        finishing.clear()
        terminalClaimCounts.clear()
        cancelled.clear()
        return pending
    }

    private fun beginFinishing(
        transactionId: String,
        request: EditorMutationExecutionRequest,
    ) {
        finishing[transactionId] = request
        terminalClaimCounts[transactionId] = (terminalClaimCounts[transactionId] ?: 0) + 1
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
