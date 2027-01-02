package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionBoundary
import io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence
import io.github.artcraftandroid.capcraft.application.editor.MutationOrigin
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionCompletion
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationTransaction
import io.github.artcraftandroid.capcraft.application.editor.MutationIdentityDelta
import io.github.artcraftandroid.capcraft.application.editor.MutationIdentityEvidenceLevel
import io.github.artcraftandroid.capcraft.application.editor.MutationStateEvidence
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind
import io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectValue

/**
 * Owns terminal transaction transitions for callback-driven legacy processing.
 *
 * The session coordinator decides when native work starts and supplies current-session access;
 * this class handles exactly-once terminal claims and conservative transaction evidence.
 */
internal class LegacyAsyncMutationLifecycle(
    private val registry: LegacyAsyncMutationRegistry,
    private val boundary: EditorMutationExecutionBoundary,
    private val onTransaction: (EditorMutationTransaction) -> Unit,
) {
    /** Registers and opens the transaction before native callback-driven work is dispatched. */
    fun begin(request: EditorMutationExecutionRequest) {
        check(registry.register(request)) {
            "The editor coordinator is being released and cannot start asynchronous work."
        }
        try {
            boundary.begin(request, onTransaction)
        } catch (failure: Throwable) {
            if (registry.claimFailure(request.transactionId)) {
                registry.finishTerminal(request.transactionId)
            }
            throw failure
        }
    }

    fun complete(
        request: EditorMutationExecutionRequest,
        result: TimelineView?,
        currentProjectId: ProjectId?,
        hasActiveSession: Boolean,
        currentCanonicalRevision: () -> Long?,
        currentProjectSnapshot: () -> ProjectSnapshot?,
        publishResult: (TimelineView) -> Unit,
        currentTimeline: () -> TimelineView?,
        reservedClaim: LegacyAsyncMutationRegistry.TerminalClaim? = null,
    ) {
        val claim = reservedClaim ?: registry.claimTerminal(request.transactionId)
        if (claim is LegacyAsyncMutationRegistry.TerminalClaim.Missing) return

        val wasActive = claim is LegacyAsyncMutationRegistry.TerminalClaim.Active
        val cancelled = (claim as? LegacyAsyncMutationRegistry.TerminalClaim.Cancelled)?.request
        try {
            if (!registry.isFinishing(request.transactionId)) return
            if (currentProjectId != request.projectId || !hasActiveSession) {
                if (wasActive) {
                    boundary.fail(
                        request = request,
                        reason = "The editor session changed before the asynchronous result could be accepted.",
                        onTransaction = onTransaction,
                    )
                }
                return
            }

            // A late callback may still reflect committed native work. Capture the current canonical
            // baseline before publishing the live native state so overlapping async completions are
            // attributed to the latest accepted history revision, not a stale request-start snapshot.
            val canonicalBeforePublish = currentProjectSnapshot()
            val beforeProject = request.beforeProjectSnapshot?.takeIf { requested ->
                canonicalBeforePublish?.revision == requested.revision
            } ?: canonicalBeforePublish
            val reconciledRevisionsBefore = if (
                beforeProject != null &&
                request.beforeProjectSnapshot?.revision != beforeProject.revision
            ) {
                request.revisionsBefore.copy(
                    nativeBefore = null,
                    canonicalBefore = beforeProject.revision,
                )
            } else {
                request.revisionsBefore
            }

            val finalTimeline = currentTimeline() ?: result
            finalTimeline?.let(publishResult)
            val after = currentTimeline()?.toPresentation()
            val afterProject = currentProjectSnapshot()
            val fullProjectEvidence = if (beforeProject != null && afterProject != null) {
                MutationStateEvidence.CompleteProject(beforeProject, afterProject)
            } else {
                after?.let {
                    MutationStateEvidence.TimelineProjection(
                        beforeRevision = reconciledRevisionsBefore.nativeBefore,
                        afterRevision = it.revision,
                        description = "The asynchronous callback supplied a timeline projection; a complete canonical project snapshot was unavailable.",
                    )
                } ?: MutationStateEvidence.Unavailable(
                    "The asynchronous callback reported completion without a timeline snapshot.",
                )
            }
            val identities = if (beforeProject != null && afterProject != null) {
                beforeProject.toMutationIdentityDelta(afterProject)
            } else {
                MutationIdentityDelta(
                    evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
                )
            }
            val sideEffects = if (request.origin == MutationOrigin.SYSTEM) {
                listOf(
                    MutationSideEffect(
                        kind = MutationSideEffectKind.EXTERNAL_FILE_CREATED,
                        status = MutationSideEffectStatus.APPLIED,
                        details = mapOf(
                            "callback" to ProjectValue.StringValue(
                                "The application-wide system resource operation completed outside the active project history.",
                            ),
                        ),
                    ),
                )
            } else if (beforeProject != null && afterProject != null) {
                val changed = beforeProject != afterProject
                buildList {
                    if (identities.createdAssets.isNotEmpty() || identities.removedAssets.isNotEmpty() || identities.modifiedAssets.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.ASSET_DERIVED,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = (
                                    identities.createdAssets.map { it.value } +
                                        identities.removedAssets.map { it.value } +
                                        identities.modifiedAssets.map { it.value }
                                    ).toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing changed derived project assets."),
                                ),
                            ),
                        )
                    }
                    if (identities.modifiedClips.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = identities.modifiedClips.map { it.value }.toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing changed existing clip state."),
                                ),
                            ),
                        )
                    }
                    if (identities.createdClips.isNotEmpty() || identities.removedClips.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.OTHER,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = (
                                    identities.createdClips.map { it.value } +
                                        identities.removedClips.map { it.value }
                                    ).toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing created or removed timeline clips."),
                                ),
                            ),
                        )
                    }
                    if (identities.createdTracks.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.TRACK_CREATED,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = identities.createdTracks.map { it.value }.toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing created timeline tracks."),
                                ),
                            ),
                        )
                    }
                    if (identities.removedTracks.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.TRACK_REMOVED,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = identities.removedTracks.map { it.value }.toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing removed timeline tracks."),
                                ),
                            ),
                        )
                    }
                    if (identities.modifiedTracks.isNotEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                                status = MutationSideEffectStatus.APPLIED,
                                affectedIds = identities.modifiedTracks.map { it.value }.toSet(),
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue("Asynchronous processing changed track-level project resources."),
                                ),
                            ),
                        )
                    }
                    if (isEmpty()) {
                        add(
                            MutationSideEffect(
                                kind = MutationSideEffectKind.OTHER,
                                status = if (changed) MutationSideEffectStatus.APPLIED else MutationSideEffectStatus.SKIPPED,
                                details = mapOf(
                                    "callback" to ProjectValue.StringValue(
                                        if (changed) {
                                            "The complete project snapshot changed without a projected identity delta."
                                        } else {
                                            "The callback completed and the full project snapshot was unchanged."
                                        },
                                    ),
                                ),
                            ),
                        )
                    }
                }
            } else {
                listOf(
                    MutationSideEffect(
                        kind = MutationSideEffectKind.OTHER,
                        status = MutationSideEffectStatus.UNKNOWN,
                        details = mapOf(
                            "callback" to ProjectValue.StringValue(
                                "The callback completed, but the complete native project state was unavailable.",
                            ),
                        ),
                    ),
                )
            }
            val completion = EditorMutationExecutionCompletion(
                value = Unit,
                nativeRevisionAfter = after?.revision?.coerceAtLeast(0L),
                canonicalRevisionAfter = currentCanonicalRevision(),
                evidence = fullProjectEvidence,
                revisionsBefore = reconciledRevisionsBefore,
                identities = identities,
                sideEffects = sideEffects,
            )

            if (!registry.isFinishing(request.transactionId)) return
            if (wasActive) {
                boundary.complete(request, completion, onTransaction)
            } else {
                boundary.completePartially(
                    request = cancelled ?: request,
                    completion = completion,
                    reason = "A terminal callback arrived after cancellation; the backend may have committed part or all of the operation.",
                    onTransaction = onTransaction,
                )
            }
        } catch (failure: Throwable) {
            // Do not leave a terminal callback stuck as InProgress if snapshot reconciliation or
            // canonical history publication itself fails. A release may already have drained and
            // closed this claim, in which case it owns the final failure transaction.
            if (registry.isFinishing(request.transactionId)) {
                boundary.fail(
                    request = cancelled ?: request,
                    reason = "Asynchronous terminal reconciliation failed: ${failure.message ?: failure::class.simpleName}",
                    onTransaction = onTransaction,
                )
            }
        } finally {
            registry.finishTerminal(request.transactionId)
        }
    }

    fun fail(
        request: EditorMutationExecutionRequest,
        reason: String,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        if (!registry.claimFailure(request.transactionId)) return
        try {
            failClaimed(request, reason, failureEvidence)
        } finally {
            registry.finishTerminal(request.transactionId)
        }
    }

    /** Closes a request whose terminal failure claim was reserved before serialized reconciliation. */
    fun failClaimed(
        request: EditorMutationExecutionRequest,
        reason: String,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        boundary.fail(
            request = request,
            reason = reason,
            onTransaction = onTransaction,
            failureEvidence = failureEvidence,
        )
    }

    fun cancel(
        request: EditorMutationExecutionRequest,
        reason: String?,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        if (!registry.cancel(request)) return
        try {
            cancelClaimed(request, reason, failureEvidence)
        } finally {
            registry.finishTerminal(request.transactionId)
        }
    }

    /** Closes a request whose cancellation has been reserved before serialized reconciliation. */
    fun cancelClaimed(
        request: EditorMutationExecutionRequest,
        reason: String?,
        failureEvidence: MutationFailureEvidence? = null,
    ) {
        boundary.cancel(
            request = request,
            reason = reason,
            onTransaction = onTransaction,
            failureEvidence = failureEvidence,
        )
    }

    /** Called only after the corresponding native cancellation operation has completed. */
    fun cancelMatching(
        operationIds: Set<String>,
        failureEvidence: (EditorMutationExecutionRequest) -> MutationFailureEvidence? = { null },
    ) {
        registry.cancelMatching(operationIds).forEach { request ->
            try {
                cancelClaimed(
                    request = request,
                    reason = "The corresponding native cancellation operation completed.",
                    failureEvidence = failureEvidence(request),
                )
            } finally {
                registry.finishTerminal(request.transactionId)
            }
        }
    }
}
