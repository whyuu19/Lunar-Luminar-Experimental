package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import kotlinx.coroutines.CancellationException

/**
 * Immutable input to the application-owned mutation boundary.
 *
 * The revision range contains only pre-execution values. A legacy adapter must not manufacture
 * after-revisions when it cannot prove that the native operation completed.
 */
data class EditorMutationExecutionRequest(
    val transactionId: String,
    val projectId: ProjectId,
    val intent: MutationIntent,
    val origin: MutationOrigin,
    val historyGroup: MutationHistoryGroup,
    val revisionsBefore: MutationRevisionRange,
    /** Exact canonical project snapshot captured when this request entered the boundary, if available. */
    val beforeProjectSnapshot: ProjectSnapshot? = null,
) {
    init {
        require(transactionId.isNotBlank())
        require(revisionsBefore.nativeAfter == null)
        require(revisionsBefore.canonicalAfter == null)
    }
}

/** Result supplied by an executor only after it has obtained its best available post-state evidence. */
data class EditorMutationExecutionCompletion<T>(
    val value: T,
    val nativeRevisionAfter: Long?,
    val canonicalRevisionAfter: Long?,
    val evidence: MutationStateEvidence,
    /** Overrides request-start revisions when async work must reconcile against a newer baseline. */
    val revisionsBefore: MutationRevisionRange? = null,
    val identities: MutationIdentityDelta = MutationIdentityDelta(),
    val sideEffects: List<MutationSideEffect> = emptyList(),
)

/**
 * Single application boundary for mutation execution.
 *
 * It owns transaction stamping and outcome recording, not the backend command implementation or
 * history stack. The executor remains responsible for reporting evidence at the level it actually
 * possesses. Failures are conservatively recorded as partial/unknown because no rollback receipt is
 * available here; the original exception or cancellation is always rethrown to preserve behavior.
 */
class EditorMutationExecutionBoundary {
    /** Emits a transaction start without claiming that the asynchronous work has completed. */
    fun begin(
        request: EditorMutationExecutionRequest,
        onTransaction: (EditorMutationTransaction) -> Unit,
    ) {
        onTransaction(
            EditorMutationTransaction(
                transactionId = request.transactionId,
                projectId = request.projectId,
                intent = request.intent,
                origin = request.origin,
                historyGroup = request.historyGroup,
                revisions = request.revisionsBefore,
                evidence = MutationStateEvidence.Unavailable(
                    "Asynchronous mutation has started; no completion snapshot is available yet.",
                ),
                identities = MutationIdentityDelta(
                    evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
                ),
                sideEffects = listOf(unknownAsyncSideEffect("Asynchronous work is still running.")),
                outcome = MutationOutcome.InProgress,
            ),
        )
    }

    /** Completes an asynchronous transaction using only the evidence returned by its callback. */
    fun <T> complete(
        request: EditorMutationExecutionRequest,
        completion: EditorMutationExecutionCompletion<T>,
        onTransaction: (EditorMutationTransaction) -> Unit,
    ) {
        onTransaction(
            EditorMutationTransaction(
                transactionId = request.transactionId,
                projectId = request.projectId,
                intent = request.intent,
                origin = request.origin,
                historyGroup = request.historyGroup,
                revisions = (completion.revisionsBefore ?: request.revisionsBefore).copy(
                    nativeAfter = completion.nativeRevisionAfter,
                    canonicalAfter = completion.canonicalRevisionAfter,
                ),
                evidence = completion.evidence,
                identities = completion.identities,
                sideEffects = completion.sideEffects,
                outcome = MutationOutcome.Applied,
            ),
        )
    }

    /** Records a completion that arrived after cancellation; the result may already be applied. */
    fun <T> completePartially(
        request: EditorMutationExecutionRequest,
        completion: EditorMutationExecutionCompletion<T>,
        reason: String,
        onTransaction: (EditorMutationTransaction) -> Unit,
    ) {
        onTransaction(
            EditorMutationTransaction(
                transactionId = request.transactionId,
                projectId = request.projectId,
                intent = request.intent,
                origin = request.origin,
                historyGroup = request.historyGroup,
                revisions = (completion.revisionsBefore ?: request.revisionsBefore).copy(
                    nativeAfter = completion.nativeRevisionAfter,
                    canonicalAfter = completion.canonicalRevisionAfter,
                ),
                evidence = completion.evidence,
                identities = completion.identities,
                sideEffects = completion.sideEffects + unknownAsyncSideEffect(
                    "A terminal callback arrived after cancellation; backend side effects may have completed.",
                ),
                outcome = MutationOutcome.PartiallyApplied(
                    reason.takeIf(String::isNotBlank)
                        ?: "A late completion arrived after cancellation and the final native outcome is uncertain.",
                ),
            ),
        )
    }

    /** Records callback failure; without a backend rollback receipt partial application is possible. */
    fun fail(
        request: EditorMutationExecutionRequest,
        reason: String,
        onTransaction: (EditorMutationTransaction) -> Unit,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        onTransaction(
            request.toUncertainTransaction(
                outcome = MutationOutcome.PartiallyApplied(
                    reason.takeIf(String::isNotBlank)
                        ?: "Asynchronous processing failed without a verified rollback receipt.",
                ),
                failureEvidence = failureEvidence,
            ),
        )
    }

    /** Records explicit cancellation while preserving the distinction from a successful completion. */
    fun cancel(
        request: EditorMutationExecutionRequest,
        reason: String?,
        onTransaction: (EditorMutationTransaction) -> Unit,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        onTransaction(
            request.toUncertainTransaction(
                outcome = MutationOutcome.Cancelled(
                    reason?.takeIf(String::isNotBlank)
                        ?: "Asynchronous processing was cancelled before a verified final snapshot.",
                ),
                failureEvidence = failureEvidence,
            ),
        )
    }

    suspend fun <T> execute(
        request: EditorMutationExecutionRequest,
        onTransaction: (EditorMutationTransaction) -> Unit,
        action: suspend () -> EditorMutationExecutionCompletion<T>,
    ): T {
        try {
            val completion = action()
            complete(request, completion, onTransaction)
            return completion.value
        } catch (cancelled: CancellationException) {
            val failureEvidence = cancelled as? MutationFailureEvidence
            onTransaction(
                request.toUncertainTransaction(
                    outcome = MutationOutcome.Cancelled(
                        cancelled.message?.takeIf(String::isNotBlank)
                            ?: "Execution was cancelled before a trusted completion receipt was available.",
                    ),
                    failureEvidence = failureEvidence,
                ),
            )
            throw cancelled
        } catch (failure: Exception) {
            val detail = failure.message?.takeIf(String::isNotBlank)
                ?: failure::class.simpleName
                ?: "unknown execution failure"
            val failureEvidence = failure as? MutationFailureEvidence
            onTransaction(
                request.toUncertainTransaction(
                    outcome = MutationOutcome.PartiallyApplied(
                        "Execution failed without a verified rollback receipt: $detail",
                    ),
                    failureEvidence = failureEvidence,
                ),
            )
            throw failure
        }
    }

    private fun unknownAsyncSideEffect(description: String): MutationSideEffect =
        MutationSideEffect(
            kind = MutationSideEffectKind.OTHER,
            status = MutationSideEffectStatus.UNKNOWN,
            details = mapOf(
                "async" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(description),
            ),
        )

    private fun EditorMutationExecutionRequest.toUncertainTransaction(
        outcome: MutationOutcome,
        failureEvidence: MutationFailureEvidence? = null,
    ): EditorMutationTransaction = EditorMutationTransaction(
        transactionId = transactionId,
        projectId = projectId,
        intent = intent,
        origin = origin,
        historyGroup = historyGroup,
        revisions = (failureEvidence?.revisionsBefore ?: revisionsBefore).copy(
            nativeAfter = failureEvidence?.nativeRevisionAfter,
            canonicalAfter = failureEvidence?.canonicalRevisionAfter,
        ),
        evidence = failureEvidence?.postStateEvidence ?: MutationStateEvidence.Unavailable(
            "No trusted post-state or rollback receipt was returned by the legacy executor.",
        ),
        identities = failureEvidence?.postIdentityDelta ?: MutationIdentityDelta(
            evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
        ),
        sideEffects = failureEvidence?.knownSideEffects.orEmpty() + listOf(
            MutationSideEffect(
                kind = MutationSideEffectKind.OTHER,
                status = MutationSideEffectStatus.UNKNOWN,
                details = mapOf(
                    "execution" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                        if (failureEvidence?.postStateEvidence != null) {
                            "A post-failure project snapshot was captured, but rollback and the full side-effect classification remain unknown."
                        } else {
                            "The backend may have applied changes before the failure or cancellation."
                        },
                    ),
                ),
            ),
        ),
        outcome = outcome,
    )
}
