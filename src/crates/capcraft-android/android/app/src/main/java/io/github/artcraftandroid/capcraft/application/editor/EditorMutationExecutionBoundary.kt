package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.domain.model.ProjectId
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
    suspend fun <T> execute(
        request: EditorMutationExecutionRequest,
        onTransaction: (EditorMutationTransaction) -> Unit,
        action: suspend () -> EditorMutationExecutionCompletion<T>,
    ): T {
        try {
            val completion = action()
            onTransaction(
                EditorMutationTransaction(
                    transactionId = request.transactionId,
                    projectId = request.projectId,
                    intent = request.intent,
                    origin = request.origin,
                    historyGroup = request.historyGroup,
                    revisions = request.revisionsBefore.copy(
                        nativeAfter = completion.nativeRevisionAfter,
                        canonicalAfter = completion.canonicalRevisionAfter,
                    ),
                    evidence = completion.evidence,
                    identities = completion.identities,
                    sideEffects = completion.sideEffects,
                    outcome = MutationOutcome.Applied,
                ),
            )
            return completion.value
        } catch (cancelled: CancellationException) {
            onTransaction(
                request.toUncertainTransaction(
                    MutationOutcome.Cancelled(
                        cancelled.message?.takeIf(String::isNotBlank)
                            ?: "Execution was cancelled before a trusted completion receipt was available.",
                    ),
                ),
            )
            throw cancelled
        } catch (failure: Exception) {
            val detail = failure.message?.takeIf(String::isNotBlank)
                ?: failure::class.simpleName
                ?: "unknown execution failure"
            onTransaction(
                request.toUncertainTransaction(
                    MutationOutcome.PartiallyApplied(
                        "Execution failed without a verified rollback receipt: $detail",
                    ),
                ),
            )
            throw failure
        }
    }

    private fun EditorMutationExecutionRequest.toUncertainTransaction(
        outcome: MutationOutcome,
    ): EditorMutationTransaction = EditorMutationTransaction(
        transactionId = transactionId,
        projectId = projectId,
        intent = intent,
        origin = origin,
        historyGroup = historyGroup,
        revisions = revisionsBefore,
        evidence = MutationStateEvidence.Unavailable(
            "No trusted post-state or rollback receipt was returned by the legacy executor.",
        ),
        identities = MutationIdentityDelta(
            evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
        ),
        sideEffects = listOf(
            MutationSideEffect(
                kind = MutationSideEffectKind.OTHER,
                status = MutationSideEffectStatus.UNKNOWN,
                details = mapOf(
                    "execution" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                        "The backend may have applied changes before the failure or cancellation.",
                    ),
                ),
            ),
        ),
        outcome = outcome,
    )
}
