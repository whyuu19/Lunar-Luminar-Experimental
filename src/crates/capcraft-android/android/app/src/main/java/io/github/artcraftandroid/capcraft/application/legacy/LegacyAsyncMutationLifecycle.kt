package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionBoundary
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationTransaction

/**
 * Owns terminal transaction transitions for callback-driven legacy processing.
 *
 * The session coordinator still decides when native work starts and which callback is terminal;
 * this class centralizes the exactly-once failure/cancellation hand-off to the transaction boundary.
 */
internal class LegacyAsyncMutationLifecycle(
    private val registry: LegacyAsyncMutationRegistry,
    private val boundary: EditorMutationExecutionBoundary,
    private val onTransaction: (EditorMutationTransaction) -> Unit,
) {
    fun fail(request: EditorMutationExecutionRequest, reason: String) {
        if (!registry.claimFailure(request.transactionId)) return
        boundary.fail(
            request = request,
            reason = reason,
            onTransaction = onTransaction,
        )
    }

    fun cancel(request: EditorMutationExecutionRequest, reason: String?) {
        if (!registry.cancel(request)) return
        boundary.cancel(
            request = request,
            reason = reason,
            onTransaction = onTransaction,
        )
    }

    /** Called only after the corresponding native cancellation operation has completed. */
    fun cancelMatching(operationIds: Set<String>) {
        registry.cancelMatching(operationIds).forEach { request ->
            boundary.cancel(
                request = request,
                reason = "The corresponding native cancellation operation completed.",
                onTransaction = onTransaction,
            )
        }
    }
}
