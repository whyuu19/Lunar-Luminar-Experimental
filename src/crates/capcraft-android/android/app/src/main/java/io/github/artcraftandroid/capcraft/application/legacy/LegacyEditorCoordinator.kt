package io.github.artcraftandroid.capcraft.application.legacy

import android.content.Context
import android.net.Uri
import io.github.artcraftandroid.capcraft.application.export.ExportCoordinator
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator
import io.github.artcraftandroid.capcraft.core.importLook as legacyImportLook
import io.github.artcraftandroid.capcraft.core.removeLook as legacyRemoveLook
import io.github.artcraftandroid.capcraft.core.setLinkage as legacySetLinkage
import io.github.artcraftandroid.capcraft.core.setMuted as legacySetMuted

import io.github.artcraftandroid.capcraft.application.editor.EditorCoordinator
import io.github.artcraftandroid.capcraft.application.editor.MediaProxyStatusPresentation
import io.github.artcraftandroid.capcraft.application.editor.FontFacePresentation
import io.github.artcraftandroid.capcraft.application.editor.PackagePresentation
import io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation
import io.github.artcraftandroid.capcraft.application.editor.ProjectFontPresentation
import io.github.artcraftandroid.capcraft.application.editor.CollagePresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorProcessingCallbacks
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelCatalog
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelPresentation
import io.github.artcraftandroid.capcraft.application.editor.VoicePresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorTranscriptCallbacks
import io.github.artcraftandroid.capcraft.application.editor.TranscriptLineData
import io.github.artcraftandroid.capcraft.application.editor.EditorIntent
import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.EditorValue
import io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceState
import io.github.artcraftandroid.capcraft.application.editor.OpenEditorWorkspace
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionBoundary
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionCompletion
import io.github.artcraftandroid.capcraft.application.editor.EditorMutationTransaction
import io.github.artcraftandroid.capcraft.application.editor.MutationIntent
import io.github.artcraftandroid.capcraft.application.editor.MutationOrigin
import io.github.artcraftandroid.capcraft.application.editor.MutationHistoryGroup
import io.github.artcraftandroid.capcraft.application.editor.MutationHistoryBoundary
import io.github.artcraftandroid.capcraft.application.editor.MutationRevisionRange
import io.github.artcraftandroid.capcraft.application.editor.MutationStateEvidence
import io.github.artcraftandroid.capcraft.application.editor.MutationIdentityDelta
import io.github.artcraftandroid.capcraft.application.editor.MutationIdentityEvidenceLevel
import io.github.artcraftandroid.capcraft.application.editor.MutationClipLineage
import java.util.UUID
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.SpeechListener
import io.github.artcraftandroid.capcraft.core.TrackListener
import io.github.artcraftandroid.capcraft.core.TranscriptLine
import io.github.artcraftandroid.capcraft.core.TranscriptListener
import io.github.artcraftandroid.capcraft.core.Voice
import io.github.artcraftandroid.capcraft.core.SpeechModel
import io.github.artcraftandroid.capcraft.core.captionModels
import io.github.artcraftandroid.capcraft.core.voiceModels
import io.github.artcraftandroid.capcraft.core.downloadSpeechModel
import io.github.artcraftandroid.capcraft.core.voices
import io.github.artcraftandroid.capcraft.core.cancelTracking as legacyCancelTracking
import io.github.artcraftandroid.capcraft.core.cancelSpeech as legacyCancelSpeech
import io.github.artcraftandroid.capcraft.core.cancelIsolateVoice as legacyCancelIsolateVoice
import io.github.artcraftandroid.capcraft.core.cancelMotionBlur as legacyCancelMotionBlur
import io.github.artcraftandroid.capcraft.core.cancelEnhance as legacyCancelEnhance
import io.github.artcraftandroid.capcraft.core.cancelStabilize as legacyCancelStabilize
import io.github.artcraftandroid.capcraft.core.cancelSmoothSlowMotion as legacyCancelSmoothSlowMotion
import io.github.artcraftandroid.capcraft.core.cancelDeflicker as legacyCancelDeflicker
import io.github.artcraftandroid.capcraft.core.fontFaces as legacyFontFaces
import io.github.artcraftandroid.capcraft.core.packages as legacyPackages
import io.github.artcraftandroid.capcraft.core.detectBeats as legacyDetectBeats
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.core.clearPlayback
import io.github.artcraftandroid.capcraft.core.deleteProject
import io.github.artcraftandroid.capcraft.core.isPlaying
import io.github.artcraftandroid.capcraft.core.pause
import io.github.artcraftandroid.capcraft.core.play
import io.github.artcraftandroid.capcraft.core.positionUs
import io.github.artcraftandroid.capcraft.core.seek
import io.github.artcraftandroid.capcraft.engine.Media
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Transitional application adapter for the previous editor session.
 *
 * This class is the transitional anti-corruption adapter for the previous editor session.
 * It owns the single MobileSession, legacy timeline records, playback, command dispatch,
 * and native resource release. UI and ViewModels interact only through EditorCoordinator.
 */
class LegacyEditorCoordinator(
    private val projectPath: String,
    private val applicationContext: Context,
) : EditorCoordinator {
    private val mutableState = MutableStateFlow(EditorWorkspaceState())
    override val state: StateFlow<EditorWorkspaceState> = mutableState.asStateFlow()
    /** Serializes mutation and gesture-boundary dispatch so end/cancel cannot overtake an update. */
    private val mutationDispatchMutex = Mutex()
    /**
     * Native callbacks are not suspending. Their terminal state is reserved synchronously, then
     * snapshot reconciliation is scheduled through this scope under the same mutation mutex.
     */
    private val callbackScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeMutationGestureIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val observedMutationGestureIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val mutationJournal = io.github.artcraftandroid.capcraft.application.editor.EditorMutationJournal()

    private var ownedLegacySession: MobileSession? = null
    private var released = false

    /** The coordinator's sole native session; unavailable after release. */
    val legacySession: MobileSession?
        get() = if (released) null else ownedLegacySession

    override val hasActiveSession: Boolean
        get() = legacySession != null

    var legacyTimeline: TimelineView? = null
        private set

    /** Long-lived canonical timeline workspace bridge for the active editor session. */
    private var canonicalTimelineBridge: LegacyTimelineCommandBridge? = null

    /** Native timeline execution receipts retained for the next canonical reconciliation step. */
    private var lastTimelineExecutionResult: LegacyTimelineExecutionAdapter.Result? = null
    /** Exact or explicitly uncertain effects returned by the current composition executor call. */
    private var lastCompositionMutationSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> =
        emptyList()
    private val timelineMutationCoordinator = LegacyTimelineMutationCoordinator()
    private val mutationExecutionBoundary = EditorMutationExecutionBoundary()
    private val playbackCoordinator = LegacyPlaybackCoordinator()
    private val historyCoordinator = LegacyHistoryCoordinator()
    private val compositionMutationExecutor = LegacyCompositionMutationExecutor()
    private val clipStructureMutationExecutor = LegacyClipStructureMutationExecutor()
    private val animationMutationExecutor = LegacyAnimationMutationExecutor()
    private val clipStateMutationExecutor = LegacyClipStateMutationExecutor()
    private val batchMutationExecutor = LegacyBatchMutationExecutor()
    private val settingsMutationExecutor = LegacySettingsMutationExecutor()

    /** Latest typed mutation transaction; evidence completeness is carried by the transaction itself. */
    internal var lastMutationTransaction: EditorMutationTransaction? = null
        private set

    /** Ordered transaction history, including terminal gesture boundaries, for audit/verification. */
    internal val mutationTransactions: List<EditorMutationTransaction>
        get() = mutationJournal.snapshot()

    private val asyncMutationRegistry = LegacyAsyncMutationRegistry()

    /** Creates legacy preview/export ports without exposing the active session to the ViewModel. */
    fun createPreviewCoordinator(context: Context): PreviewCoordinator =
        LegacyPreviewCoordinator(context, sessionProvider = { legacySession })

    private var ownedExportCoordinator: ExportCoordinator? = null

    fun createExportCoordinator(context: Context): ExportCoordinator =
        LegacyExportCoordinator(context, sessionProvider = { legacySession }).also {
            ownedExportCoordinator = it
        }

    override suspend fun open(request: OpenEditorWorkspace) {
        released = false
        check(legacyTimeline == null) { "An editor workspace is already open." }
        released = false
        mutationJournal.clear()
        lastMutationTransaction = null
        activeMutationGestureIds.clear()
        observedMutationGestureIds.clear()
        asyncMutationRegistry.reopen()
        val opened = try {
            withContext(Threads.commands) {
                MobileSession.open(request.projectLocation)
            }
        } catch (failure: Throwable) {
            asyncMutationRegistry.closeAndDrain()
            released = true
            throw failure
        }
        val initialState = try {
            withContext(Threads.commands) {
                val nativeSnapshot = opened.projectSnapshot()
                val timeline = nativeSnapshot.timeline
                val presentation = timeline.toPresentation()
                val nativeProjectJson = nativeSnapshot.projectJson
                Triple(
                    timeline,
                    presentation,
                    LegacyTimelineCommandBridge(presentation, nativeProjectJson),
                )
            }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Threads.commands) {
                runCatching { opened.destroy() }
            }
            asyncMutationRegistry.closeAndDrain()
            released = true
            throw failure
        }
        ownedLegacySession = opened
        legacyTimeline = initialState.first
        canonicalTimelineBridge = initialState.third
        mutableState.value = EditorWorkspaceState(
            isOpen = true,
            timeline = initialState.second,
            canUndo = initialState.first.canUndo,
            canRedo = initialState.first.canRedo,
        )
    }

    override suspend fun dispatch(intent: EditorIntent) {
        when (intent) {
            is EditorIntent.Seek -> {
                val target = withContext(Threads.commands) {
                    playbackCoordinator.seek(
                        requestedUs = intent.positionUs,
                        durationUs = legacyTimeline?.durationUs ?: 0L,
                        seekNative = { seek(it) },
                    )
                }
                publishPlayhead(target)
            }
            EditorIntent.Play -> {
                val from = withContext(Threads.commands) {
                    playbackCoordinator.play(
                        currentUs = mutableState.value.playheadUs,
                        durationUs = legacyTimeline?.durationUs ?: 0L,
                        playNative = { play(it) },
                    )
                }
                if (from != null) {
                    mutableState.value = mutableState.value.copy(
                        playheadUs = from,
                        isPlaying = true,
                        userMessage = null,
                    )
                }
            }
            EditorIntent.Pause -> {
                withContext(Threads.commands) {
                    playbackCoordinator.pause { pause() }
                }
                publishPlaying(false)
            }
            EditorIntent.PlaybackTick -> refreshPlaybackClock()
            is EditorIntent.BeginGesture -> mutationDispatchMutex.withLock {
                activeMutationGestureIds.add(intent.gestureId)
            }
            is EditorIntent.ApplyMutation -> mutationDispatchMutex.withLock {
                applyMutation(intent.mutation)
            }
            is EditorIntent.EndGesture -> mutationDispatchMutex.withLock {
                completeMutationGesture(intent.gestureId, intent.cancelled)
                if (intent.closeNative) {
                    withContext(Threads.commands) { legacySession?.endGesture() }
                }
            }
            EditorIntent.Undo -> mutationDispatchMutex.withLock { applyHistoryStep(undo = true) }
            EditorIntent.Redo -> mutationDispatchMutex.withLock { applyHistoryStep(undo = false) }
            is EditorIntent.SelectClip -> publishSelection(intent.clipId)
            EditorIntent.Save -> save()
        }
    }

    /**
     * One application-owned boundary for all typed EditorMutation requests.
     *
     * The wrapped legacy switch remains the temporary command executor. Complete native project
     * snapshots are committed to ProjectWorkspace, which owns the only user-facing Undo/Redo stack.
     */
    private suspend fun applyMutation(mutation: EditorMutation) {
        check(!released) { "The editor coordinator has been released." }
        if (asyncMutationRegistry.hasProjectPending()) {
            mutableState.value = mutableState.value.copy(
                userMessage = "Finish or cancel the active processing task before editing the project.",
            )
            return
        }
        val active = legacySession ?: error("No editor session is open.")
        // The active UI still has a few direct legacy edit paths. Refresh from that same session
        // before every typed coordinator mutation so receipts never reconcile against stale UI data.
        val (before, beforeNativeProjectJson) = withContext(Threads.commands) {
            active.projectSnapshot().let { it.timeline to it.projectJson }
        }
        val beforePresentation = before.toPresentation()
        val bridge = canonicalTimelineBridge ?: LegacyTimelineCommandBridge(
            beforePresentation,
            beforeNativeProjectJson,
        ).also { canonicalTimelineBridge = it }
        // Preserve any native work that reached the active session before its terminal callback
        // (for example, an async operation that is still in flight) as a separate canonical
        // history entry instead of clearing all prior Undo history during a refresh.
        val beforeCanonicalSnapshot = bridge.recordNativeMutation(
            presentation = beforePresentation,
            nativeProjectJson = beforeNativeProjectJson,
            historyGroupId = null,
        ) ?: error("The active native project could not be reconciled with canonical history.")
        // The application ProjectWorkspace is now the only user-facing history owner.
        withContext(Threads.commands) { active.clearNativeHistory() }
        legacyTimeline = before
        mutableState.value = mutableState.value.copy(
            isOpen = true,
            timeline = beforePresentation,
            canUndo = bridge.canUndo,
            canRedo = bridge.canRedo,
        )
        val gestureId = when (mutation) {
            is EditorMutation.UpdateClipProperties -> mutation.gestureId
            is EditorMutation.ApplyVideoQualitySettings -> mutation.gestureId
            is EditorMutation.SetClipKeyframes -> mutation.gestureId
            is EditorMutation.ClearClipKeyframes -> mutation.gestureId
            is EditorMutation.SetEffectKeyframes -> mutation.gestureId
            is EditorMutation.SetClipSpeed -> mutation.gestureId
            is EditorMutation.SetClipSpeedCurve -> mutation.gestureId
            is EditorMutation.SetClipTransform -> mutation.gestureId
            else -> null
        }?.takeIf(String::isNotBlank)

        val transactionId = UUID.randomUUID().toString()
        val historyGroup = if (gestureId == null) {
            MutationHistoryGroup(transactionId, MutationHistoryBoundary.ATOMIC)
        } else {
            activeMutationGestureIds.add(gestureId)
            MutationHistoryGroup(
                gestureId,
                if (observedMutationGestureIds.add(gestureId)) {
                    MutationHistoryBoundary.BEGIN
                } else {
                    MutationHistoryBoundary.CONTINUE
                },
            )
        }
        val request = EditorMutationExecutionRequest(
            transactionId = transactionId,
            projectId = bridge.projectId,
            intent = MutationIntent(
                operationId = "editor.mutation.${mutation::class.simpleName ?: "unknown"}",
                mutation = mutation,
            ),
            origin = MutationOrigin.USER,
            historyGroup = historyGroup,
            revisionsBefore = MutationRevisionRange(
                nativeBefore = before.toPresentation().revision,
                nativeAfter = null,
                canonicalBefore = bridge.canonicalRevision,
                canonicalAfter = null,
            ),
            beforeProjectSnapshot = beforeCanonicalSnapshot,
        )

        mutationExecutionBoundary.execute(
            request = request,
            onTransaction = ::recordMutationTransaction,
        ) {
            try {
                executeLegacyMutation(mutation)
            } catch (failure: Throwable) {
                // Native compound operations can fail after earlier sub-steps applied. Capture
                // that exact project state as an atomic canonical entry so the partial result is
                // visible, auditable, and reversible through the same Undo owner.
                val failureEvidence = withContext(kotlinx.coroutines.NonCancellable + Threads.commands) {
                    runCatching {
                        val partialNativeSnapshot = active.projectSnapshot()
                        val partialTimeline = partialNativeSnapshot.timeline
                        val partialPresentation = partialTimeline.toPresentation()
                        val partialProjectJson = partialNativeSnapshot.projectJson
                        val partialSnapshot = bridge.recordNativeMutation(
                            presentation = partialPresentation,
                            nativeProjectJson = partialProjectJson,
                            historyGroupId = null,
                        ) ?: bridge.snapshot
                        active.clearNativeHistory()
                        legacyTimeline = partialTimeline
                        mutableState.value = mutableState.value.copy(
                            timeline = partialPresentation,
                            canUndo = bridge.canUndo,
                            canRedo = bridge.canRedo,
                        )
                        val delta = beforeCanonicalSnapshot.toMutationIdentityDelta(partialSnapshot)
                        val executorEvidence = (failure as? io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence)
                            ?.knownSideEffects.orEmpty()
                        val observedIds = (
                            delta.createdClips + delta.removedClips + delta.modifiedClips
                        ).map { it.value }.toSet()
                        val observedEffects = if (observedIds.isEmpty()) {
                            emptyList()
                        } else {
                            listOf(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                                    kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                    status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                                    affectedIds = observedIds,
                                    details = mapOf(
                                        "partialMutation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                            "Observed project identity changes were retained as a separate canonical history entry.",
                                        ),
                                    ),
                                ),
                            )
                        }
                        object : io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
                            override val knownSideEffects = executorEvidence + observedEffects
                            override val postStateEvidence =
                                io.github.artcraftandroid.capcraft.application.editor.MutationStateEvidence.CompleteProject(
                                    before = beforeCanonicalSnapshot,
                                    after = partialSnapshot,
                                )
                            override val postIdentityDelta = delta
                            override val nativeRevisionAfter = partialTimeline.revision.toRevisionLong()
                            override val canonicalRevisionAfter = partialSnapshot.revision
                        }
                    }.getOrNull()
                }
                if (failureEvidence != null && failure is kotlinx.coroutines.CancellationException) {
                    throw LegacyMutationPostStateCancellation(
                        operation = mutation::class.simpleName ?: "EditorMutation",
                        failureEvidence = failureEvidence,
                        cause = failure,
                    )
                }
                if (failureEvidence != null && failure is Exception) {
                    throw LegacyMutationPostStateFailure(
                        operation = mutation::class.simpleName ?: "EditorMutation",
                        failureEvidence = failureEvidence,
                        cause = failure,
                    )
                }
                throw failure
            }
            val afterNativeSnapshot = withContext(Threads.commands) { active.projectSnapshot() }
            val after = afterNativeSnapshot.timeline
            val afterPresentation = after.toPresentation()
            val afterNativeProjectJson = afterNativeSnapshot.projectJson
            legacyTimeline = after
            val canonicalSnapshot = bridge.recordNativeMutation(
                presentation = afterPresentation,
                nativeProjectJson = afterNativeProjectJson,
                historyGroupId = historyGroup.groupId,
            ) ?: error("The complete native project snapshot could not be committed to canonical history.")
            withContext(Threads.commands) { active.clearNativeHistory() }
            mutableState.value = mutableState.value.copy(
                canUndo = bridge.canUndo,
                canRedo = bridge.canRedo,
            )
            val acceptedReceipt = lastTimelineExecutionResult
            val identityDelta = beforeCanonicalSnapshot
                .toMutationIdentityDelta(canonicalSnapshot)
                .copy(
                    clipLineage = acceptedReceipt?.toMutationIdentityDelta()?.clipLineage.orEmpty(),
                )
                .withObservedAssetEffects(lastCompositionMutationSideEffects)
            val successSideEffects = if (canonicalSnapshot == beforeCanonicalSnapshot) {
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.SKIPPED,
                        details = mapOf(
                            "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                "The typed command completed without changing the canonical project snapshot.",
                            ),
                        ),
                    ),
                )
            } else {
                when {
                    lastCompositionMutationSideEffects.isNotEmpty() -> lastCompositionMutationSideEffects
                    acceptedReceipt != null -> acceptedReceipt.toAppliedSideEffects()
                    else -> mutation.legacyAppliedSideEffects(identityDelta)
                }
            }
            EditorMutationExecutionCompletion(
                value = Unit,
                nativeRevisionAfter = afterPresentation.revision,
                canonicalRevisionAfter = canonicalSnapshot.revision,
                evidence = MutationStateEvidence.CompleteProject(
                    before = beforeCanonicalSnapshot,
                    after = canonicalSnapshot,
                ),
                identities = identityDelta,
                sideEffects = successSideEffects,
            )
        }
    }

    /** Retains the latest receipt for each active gesture, even when gestures overlap. */
    private fun recordMutationTransaction(transaction: EditorMutationTransaction) {
        mutationJournal.record(transaction)
        lastMutationTransaction = transaction
        val groupId = transaction.historyGroup.groupId
        if (
            groupId != null &&
            transaction.historyGroup.boundary in setOf(
                MutationHistoryBoundary.BEGIN,
                MutationHistoryBoundary.CONTINUE,
            )
        ) {
        }
    }

    /** Closes a transaction gesture group without confusing it with native undo ownership. */
    private fun completeMutationGesture(gestureId: String?, cancelled: Boolean) {
        val terminalBoundary = if (cancelled) {
            MutationHistoryBoundary.CANCEL
        } else {
            MutationHistoryBoundary.END
        }
        val closingIds = if (gestureId == null) {
            activeMutationGestureIds.toList()
        } else {
            listOf(gestureId)
        }
        closingIds.forEach { id ->
            activeMutationGestureIds.remove(id)
            observedMutationGestureIds.remove(id)
            val closed = mutationJournal.closeGesture(id, terminalBoundary)
            // Closing an older overlapping gesture updates its own journal entry without moving
            // the global latest-transaction pointer backwards.
            if (closed != null && lastMutationTransaction?.transactionId == closed.transactionId) {
                lastMutationTransaction = closed
            }
        }
        if (gestureId == null) {
            observedMutationGestureIds.clear()
        }
    }

    /**
     * The transitional backend exposes no complete asset/resource receipt. Record known side-effect
     * categories as UNKNOWN rather than implying that a timeline-only receipt proves their state.
     */
    /**
     * Records exact clip identity additions/removals from the immutable native snapshots.
     * This deliberately does not infer lineage, asset identity, or track changes.
     */
    private fun TimelineView.toObservedMutationIdentityDelta(before: TimelineView): MutationIdentityDelta {
        // The UniFFI RowView contract exposes trackId (not id); ClipView exposes id.
        val beforeTrackIds: Set<String> = before.rows.map { row -> row.trackId }.toSet()
        val afterTrackIds: Set<String> = rows.map { row -> row.trackId }.toSet()
        val beforeClipIds: Set<String> = before.rows
            .flatMap { row -> row.clips }
            .map { clip -> clip.id }
            .toSet()
        val afterClipIds: Set<String> = rows
            .flatMap { row -> row.clips }
            .map { clip -> clip.id }
            .toSet()
        return MutationIdentityDelta(
            createdClips = (afterClipIds - beforeClipIds)
                .map { io.github.artcraftandroid.capcraft.domain.model.ClipId(it) }
                .toSet(),
            removedClips = (beforeClipIds - afterClipIds)
                .map { io.github.artcraftandroid.capcraft.domain.model.ClipId(it) }
                .toSet(),
            createdTracks = (afterTrackIds - beforeTrackIds)
                .map { io.github.artcraftandroid.capcraft.domain.model.TrackId(it) }
                .toSet(),
            removedTracks = (beforeTrackIds - afterTrackIds)
                .map { io.github.artcraftandroid.capcraft.domain.model.TrackId(it) }
                .toSet(),
            evidenceLevel = MutationIdentityEvidenceLevel.PARTIAL,
        )
    }

    private fun MutationIdentityDelta.withObservedAssetEffects(
        effects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    ): MutationIdentityDelta {
        val observedAssets = effects.asSequence()
            .filter {
                it.status == io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED &&
                    it.kind in setOf(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                    )
            }
            .flatMap { it.affectedIds.asSequence() }
            .filter(String::isNotBlank)
            .map { io.github.artcraftandroid.capcraft.domain.model.AssetId(it) }
            .toSet()
        return copy(createdAssets = createdAssets + observedAssets)
    }

    private fun LegacyTimelineExecutionAdapter.Result.toMutationIdentityDelta(): MutationIdentityDelta {
        val explicitLineage = lineage.mapNotNull { mapping ->
            val sourceId = mapping.sourceClipId
            val resultIds = mapping.resultClipIds
                .filterNot { it == sourceId }
                .map { io.github.artcraftandroid.capcraft.domain.model.ClipId(it) }
                .toSet()
            if (resultIds.isEmpty()) {
                null
            } else {
                MutationClipLineage(
                    kind = when (mapping.kind) {
                        LegacyTimelineExecutionAdapter.LineageKind.SPLIT -> MutationClipLineage.Kind.SPLIT
                        LegacyTimelineExecutionAdapter.LineageKind.DUPLICATE -> MutationClipLineage.Kind.DUPLICATE
                    },
                    sourceClipId = io.github.artcraftandroid.capcraft.domain.model.ClipId(sourceId),
                    resultClipIds = resultIds,
                )
            }
        }
        return MutationIdentityDelta(
            createdClips = createdClipIds.map { io.github.artcraftandroid.capcraft.domain.model.ClipId(it) }.toSet(),
            removedClips = removedClipIds.map { io.github.artcraftandroid.capcraft.domain.model.ClipId(it) }.toSet(),
            clipLineage = explicitLineage,
            evidenceLevel = MutationIdentityEvidenceLevel.PARTIAL,
        )
    }

    /** Executes the unchanged typed mutation switch against the temporary legacy backend. */
    private val mutationDispatcher by lazy {
        LegacyEditorMutationDispatcher(
            batch = batchMutationExecutor,
            animation = animationMutationExecutor,
            clipState = clipStateMutationExecutor,
            clipStructure = clipStructureMutationExecutor,
            composition = compositionMutationExecutor,
        )
    }

    private suspend fun executeLegacyMutation(mutation: EditorMutation) {
        val active = legacySession ?: error("No editor session is open.")
        // A receipt belongs only to the mutation currently being dispatched.
        lastTimelineExecutionResult = null
        lastCompositionMutationSideEffects = emptyList()
        // Timeline gestures pass through the frame-accurate domain engine before the transitional
        // adapter forwards the normalized command to the existing media/session backend.
        val normalizedMutation = canonicalTimelineBridge?.normalize(mutation) ?: mutation
        val updated = try {
            mutationDispatcher.execute(
                active = active,
                mutation = normalizedMutation,
                executeTimelineMutation = ::executeTimelineMutation,
                executeTimelineExtra = { session, setting ->
                    settingsMutationExecutor.execute(
                        active = session,
                        key = setting.key,
                        value = setting.value?.toJsonValue() ?: JSONObject.NULL,
                        recordSideEffects = { effects -> lastCompositionMutationSideEffects = effects },
                    )
                },
                executeVideoQuality = { session, quality ->
                    settingsMutationExecutor.executeVideoQualitySettings(
                        active = session,
                        clipId = quality.clipId,
                        videoEffects = quality.videoEffects.toJsonValue() as JSONArray,
                        timelineExtraKey = quality.timelineExtraKey,
                        timelineExtraValue = quality.timelineExtraValue.toJsonValue(),
                        gestureId = quality.gestureId,
                        recordSideEffects = { effects -> lastCompositionMutationSideEffects = effects },
                    )
                },
                recordCompositionSideEffects = { effects ->
                    lastCompositionMutationSideEffects = effects
                },
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            if (cancelled is io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence) {
                throw cancelled
            }
            throw LegacyMutationDispatchCancellation(
                mutation = normalizedMutation,
                knownSideEffects = normalizedMutation.legacyUnverifiedSideEffects(),
                cause = cancelled,
            )
        } catch (failure: Exception) {
            if (failure is io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence) {
                throw failure
            }
            throw LegacyMutationDispatchFailure(
                mutation = normalizedMutation,
                knownSideEffects = normalizedMutation.legacyUnverifiedSideEffects(),
                cause = failure,
            )
        }
        legacyTimeline = updated
        // Canonical full-project history is recorded once by applyMutation after this executor
        // returns. Do not create a second timeline-only entry or reset the canonical journal here.
        mutableState.value = mutableState.value.copy(
            timeline = updated.toPresentation(),
            userMessage = null,
        )
    }

    /**
     * Runs timeline-native work behind a result-bearing adapter. The receipt preserves actual
     * native-created/removed clip IDs for reconciliation; the legacy session still owns history.
     */
    /**
     * Delegates native timeline execution and failure observation to its focused adapter.
     * Canonical full-project reconciliation remains owned by applyMutation.
     */
    private suspend fun executeTimelineMutation(
        active: MobileSession,
        mutation: EditorMutation,
    ): TimelineView {
        // Never let a failed operation leave an older receipt looking like the latest execution.
        lastTimelineExecutionResult = null
        val execution = timelineMutationCoordinator.executeWithFailureEvidence(
            session = active,
            before = legacyTimeline,
            mutation = mutation,
            canonicalBridge = canonicalTimelineBridge,
        )
        lastTimelineExecutionResult = execution.acceptedReceipt
        return execution.timeline
    }

    /**
     * Builds a project-scoped transaction request from the active editor session.
     * Global resource/catalog operations may run without an open editor; those retain their
     * existing behavior and are intentionally not assigned a fabricated project identity.
     */
    private suspend fun newCoordinatorMutationRequest(
        operationId: String,
        origin: MutationOrigin,
        targetIds: Set<String> = emptySet(),
    ): EditorMutationExecutionRequest? {
        check(!released) { "The editor coordinator has been released." }
        val active = legacySession ?: return null
        val (before, nativeProjectJson) = withContext(Threads.commands) {
            active.projectSnapshot().let { it.timeline to it.projectJson }
        }
        val presentation = before.toPresentation()
        val bridge = canonicalTimelineBridge ?: LegacyTimelineCommandBridge(
            presentation,
            nativeProjectJson,
        ).also { canonicalTimelineBridge = it }
        // A native-side change may have completed before an async callback was delivered. Keep it
        // in canonical Undo history rather than treating the refresh as a destructive rebaseline.
        bridge.recordNativeMutation(
            presentation = presentation,
            nativeProjectJson = nativeProjectJson,
            historyGroupId = null,
        ) ?: error("The active native project could not be reconciled with canonical history.")
        withContext(Threads.commands) { active.clearNativeHistory() }
        return EditorMutationExecutionRequest(
            transactionId = UUID.randomUUID().toString(),
            projectId = bridge.projectId,
            intent = MutationIntent(operationId = operationId, targetIds = targetIds),
            origin = origin,
            // Direct project/resource and async operations are one atomic history action;
            // they have no pointer gesture to correlate or leave unmapped.
            historyGroup = MutationHistoryGroup(
                groupId = null,
                boundary = MutationHistoryBoundary.ATOMIC,
            ),
            revisionsBefore = MutationRevisionRange(
                nativeBefore = before.revision.toRevisionLong(),
                nativeAfter = null,
                canonicalBefore = bridge.canonicalRevision.coerceAtLeast(0L),
                canonicalAfter = null,
            ),
            beforeProjectSnapshot = bridge.snapshot,
        )
    }

    /** Wraps synchronous coordinator operations with complete native project snapshot evidence. */
    private suspend fun <T> executeCoordinatorMutation(
        operationId: String,
        origin: MutationOrigin,
        targetIds: Set<String> = emptySet(),
        sideEffectKind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind =
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
        sideEffectDetails: (T) -> Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = { emptyMap() },
        failureSideEffectDetails: (Throwable) -> Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = { emptyMap() },
        action: suspend () -> T,
    ): T = mutationDispatchMutex.withLock {
        check(!released) { "The editor coordinator has been released." }
        if (asyncMutationRegistry.hasProjectPending()) {
            val message = "Finish or cancel the active processing task before editing project resources."
            mutableState.value = mutableState.value.copy(userMessage = message)
            error(message)
        }
        val request = newCoordinatorMutationRequest(operationId, origin, targetIds) ?: return@withLock action()
        val active = legacySession ?: return@withLock action()
        val bridge = canonicalTimelineBridge ?: error("The active project has no canonical history workspace.")
        val beforeSnapshot = bridge.snapshot
        mutationExecutionBoundary.execute(
            request = request,
            onTransaction = ::recordMutationTransaction,
        ) {
            try {
                val value = action()
                val nativeSnapshot = withContext(Threads.commands) { active.projectSnapshot() }
                val timeline = nativeSnapshot.timeline
                val nativeProjectJson = nativeSnapshot.projectJson
                legacyTimeline = timeline
                val presentation = timeline.toPresentation()
                val afterSnapshot = bridge.recordNativeMutation(
                    presentation = presentation,
                    nativeProjectJson = nativeProjectJson,
                    historyGroupId = null,
                ) ?: error("The complete native project snapshot could not be committed to canonical history.")
                withContext(Threads.commands) { active.clearNativeHistory() }
                mutableState.value = mutableState.value.copy(
                    timeline = presentation,
                    canUndo = bridge.canUndo,
                    canRedo = bridge.canRedo,
                )
                val identityDelta = beforeSnapshot.toMutationIdentityDelta(afterSnapshot)
                val affectedIds = (
                    targetIds +
                        identityDelta.createdClips.map { it.value } +
                        identityDelta.removedClips.map { it.value } +
                        identityDelta.modifiedClips.map { it.value } +
                        identityDelta.createdTracks.map { it.value } +
                        identityDelta.removedTracks.map { it.value } +
                        identityDelta.modifiedTracks.map { it.value } +
                        identityDelta.createdAssets.map { it.value } +
                        identityDelta.removedAssets.map { it.value } +
                        identityDelta.modifiedAssets.map { it.value }
                    ).toSet()
                val sideEffectStatus = if (
                    afterSnapshot != beforeSnapshot ||
                    sideEffectKind in setOf(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.EXTERNAL_FILE_CREATED,
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                    )
                ) {
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED
                } else {
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.SKIPPED
                }
                EditorMutationExecutionCompletion(
                    value = value,
                    nativeRevisionAfter = presentation.revision,
                    canonicalRevisionAfter = afterSnapshot.revision,
                    evidence = MutationStateEvidence.CompleteProject(
                        before = beforeSnapshot,
                        after = afterSnapshot,
                    ),
                    identities = identityDelta,
                    sideEffects = listOf(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                            kind = sideEffectKind,
                            status = sideEffectStatus,
                            affectedIds = affectedIds,
                            details = mapOf(
                                "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(operationId),
                                "snapshot" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                    if (sideEffectStatus == io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED) {
                                        "The complete native project snapshot changed after the operation."
                                    } else {
                                        "The operation completed without changing the complete native project snapshot."
                                    },
                                ),
                            ) + sideEffectDetails(value),
                        ),
                    ),
                )
            } catch (failure: Throwable) {
                // Capture any native partial application as a canonical state transition so the
                // next Undo can return to the exact state that preceded this failed operation.
                val failureEvidence = withContext(kotlinx.coroutines.NonCancellable + Threads.commands) {
                    runCatching {
                        val nativeSnapshot = active.projectSnapshot()
                        val timeline = nativeSnapshot.timeline
                        val nativeProjectJson = nativeSnapshot.projectJson
                        val presentation = timeline.toPresentation()
                        val partialSnapshot = bridge.recordNativeMutation(
                            presentation = presentation,
                            nativeProjectJson = nativeProjectJson,
                            historyGroupId = null,
                        ) ?: bridge.snapshot
                        active.clearNativeHistory()
                        legacyTimeline = timeline
                        mutableState.value = mutableState.value.copy(
                            timeline = presentation,
                            canUndo = bridge.canUndo,
                            canRedo = bridge.canRedo,
                        )
                        val delta = beforeSnapshot.toMutationIdentityDelta(partialSnapshot)
                        val changedIds = (
                            delta.createdClips + delta.removedClips + delta.modifiedClips
                        ).map { it.value }.toSet()
                        val observedEffects = buildList {
                            if (changedIds.isNotEmpty()) {
                                add(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                                        affectedIds = changedIds,
                                        details = mapOf(
                                            "partialState" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                                "Observed native changes were captured in the canonical project snapshot.",
                                            ),
                                        ),
                                    ),
                                )
                            }
                            add(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                                    kind = sideEffectKind,
                                    status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
                                    affectedIds = targetIds,
                                    details = mapOf(
                                        "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(operationId),
                                        "failure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                            failure.message ?: failure::class.simpleName.orEmpty(),
                                        ),
                                    ) + failureSideEffectDetails(failure),
                                ),
                            )
                        }
                        object : io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
                            override val knownSideEffects = observedEffects
                            override val postStateEvidence =
                                io.github.artcraftandroid.capcraft.application.editor.MutationStateEvidence.CompleteProject(
                                    before = beforeSnapshot,
                                    after = partialSnapshot,
                                )
                            override val postIdentityDelta = delta
                            override val nativeRevisionAfter = timeline.revision.toRevisionLong()
                            override val canonicalRevisionAfter = partialSnapshot.revision
                        }
                    }.getOrNull()
                }
                if (failureEvidence != null && failure is kotlinx.coroutines.CancellationException) {
                    throw LegacyMutationPostStateCancellation(
                        operation = operationId,
                        failureEvidence = failureEvidence,
                        cause = failure,
                    )
                }
                if (failureEvidence != null && failure is Exception) {
                    throw LegacyMutationPostStateFailure(
                        operation = operationId,
                        failureEvidence = failureEvidence,
                        cause = failure,
                    )
                }
                throw failure
            }
        }
    }

    /** Starts a callback-driven operation and leaves its transaction open until a terminal callback. */
    private suspend fun beginAsyncMutationOrReport(
        operationId: String,
        targetIds: Set<String> = emptySet(),
        callbacks: EditorProcessingCallbacks,
    ): EditorMutationExecutionRequest? = try {
        beginAsyncMutation(operationId, targetIds)
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        withContext(Dispatchers.Main.immediate) {
            callbacks.onFailed(
                failure.message ?: "Another project processing operation is already active.",
            )
        }
        null
    }

    private suspend fun beginAsyncMutation(
        operationId: String,
        targetIds: Set<String> = emptySet(),
    ): EditorMutationExecutionRequest = mutationDispatchMutex.withLock {
        check(!released) { "The editor coordinator has been released." }
        check(!asyncMutationRegistry.hasProjectPending()) {
            "Another project processing task is already active."
        }
        // Capture the request baseline only between synchronous mutations. The actual long-running
        // native operation remains asynchronous and is reconciled against the latest baseline when
        // its terminal callback arrives.
        val request = newCoordinatorMutationRequest(
            operationId = operationId,
            origin = MutationOrigin.ASYNC_PROCESSING,
            targetIds = targetIds,
        ) ?: error("No editor session is open.")
        asyncMutationLifecycle.begin(request)
        request
    }

    private fun completeAsyncMutation(
        request: EditorMutationExecutionRequest,
        result: TimelineView?,
        onPublished: () -> Unit,
    ) {
        // Reserve the callback synchronously before returning to native code. Undo/Redo and new
        // mutations see the finishing request immediately, even while serialized reconciliation
        // is waiting for an already-running editor command to leave the mutation mutex.
        val terminalClaim = asyncMutationRegistry.claimTerminal(request.transactionId)
        if (terminalClaim is LegacyAsyncMutationRegistry.TerminalClaim.Missing) return
        callbackScope.launch {
            if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@launch
            try {
                mutationDispatchMutex.withLock {
                    if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@withLock
                    asyncMutationLifecycle.complete(
                        request = request,
                        result = result,
                        currentProjectId = canonicalTimelineBridge?.projectId,
                        hasActiveSession = !released && legacySession != null,
                        currentCanonicalRevision = { canonicalTimelineBridge?.canonicalRevision },
                        currentProjectSnapshot = { canonicalTimelineBridge?.snapshot },
                        publishResult = ::publishLegacyTimeline,
                        currentTimeline = { legacySession?.projectSnapshot()?.timeline ?: legacyTimeline },
                        reservedClaim = terminalClaim,
                    )
                }
                withContext(Dispatchers.Main.immediate) { onPublished() }
            } catch (failure: Throwable) {
                try {
                    asyncMutationLifecycle.failClaimed(
                        request = (terminalClaim as? LegacyAsyncMutationRegistry.TerminalClaim.Cancelled)?.request ?: request,
                        reason = "Asynchronous callback could not enter the serialized mutation boundary: ${failure.message ?: failure::class.simpleName}",
                    )
                } finally {
                    asyncMutationRegistry.finishTerminal(request.transactionId)
                }
                withContext(Dispatchers.Main.immediate) { onPublished() }
            }
        }
    }

    private val asyncMutationLifecycle = LegacyAsyncMutationLifecycle(
        registry = asyncMutationRegistry,
        boundary = mutationExecutionBoundary,
        onTransaction = ::recordMutationTransaction,
    )

    private fun captureAsyncPartialState(
        request: EditorMutationExecutionRequest,
    ): io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence? {
        val active = legacySession ?: return null
        val bridge = canonicalTimelineBridge ?: return null
        val nativeSnapshot = runCatching { active.projectSnapshot() }.getOrNull() ?: return null
        val timeline = nativeSnapshot.timeline
        val nativeProjectJson = nativeSnapshot.projectJson
        val presentation = timeline.toPresentation()
        val beforeSnapshot = bridge.snapshot
        val afterSnapshot = bridge.recordNativeMutation(
            presentation = presentation,
            nativeProjectJson = nativeProjectJson,
            historyGroupId = null,
        ) ?: bridge.snapshot
        active.clearNativeHistory()
        legacyTimeline = timeline
        mutableState.value = mutableState.value.copy(
            timeline = presentation,
            canUndo = bridge.canUndo,
            canRedo = bridge.canRedo,
        )
        val evidenceBefore = request.beforeProjectSnapshot?.takeIf {
            beforeSnapshot.revision == it.revision
        } ?: beforeSnapshot
        val reconciledRevisionsBefore = if (
            request.beforeProjectSnapshot?.revision != evidenceBefore.revision
        ) {
            request.revisionsBefore.copy(
                nativeBefore = null,
                canonicalBefore = evidenceBefore.revision,
            )
        } else {
            request.revisionsBefore
        }
        val identityDelta = evidenceBefore.toMutationIdentityDelta(afterSnapshot)
        val changedIds = (
            identityDelta.createdClips + identityDelta.removedClips + identityDelta.modifiedClips
        ).map { it.value }.toSet()
        val observedEffects = if (changedIds.isEmpty()) {
            emptyList()
        } else {
            listOf(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                    kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    affectedIds = changedIds,
                    details = mapOf(
                        "partialState" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                            "The latest native project state was captured before closing the failed/cancelled asynchronous operation.",
                        ),
                    ),
                ),
            )
        }
        return object : io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
            override val knownSideEffects = observedEffects
            override val revisionsBefore = reconciledRevisionsBefore
            override val postStateEvidence =
                io.github.artcraftandroid.capcraft.application.editor.MutationStateEvidence.CompleteProject(
                    before = evidenceBefore,
                    after = afterSnapshot,
                )
            override val postIdentityDelta = identityDelta
            override val nativeRevisionAfter = timeline.revision.toRevisionLong()
            override val canonicalRevisionAfter = afterSnapshot.revision
        }
    }

    private fun failAsyncMutation(
        request: EditorMutationExecutionRequest,
        message: String,
        onPublished: () -> Unit,
    ) {
        // Reserve the terminal failure before scheduling its snapshot reconciliation so new
        // mutations and Undo/Redo cannot overtake the callback.
        if (!asyncMutationRegistry.claimFailure(request.transactionId)) return
        callbackScope.launch {
            if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@launch
            var terminalPublished = false
            try {
                mutationDispatchMutex.withLock {
                    if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@withLock
                    asyncMutationLifecycle.failClaimed(
                        request,
                        message,
                        captureAsyncPartialState(request),
                    )
                    terminalPublished = true
                }
            } catch (failure: Throwable) {
                if (asyncMutationRegistry.isFinishing(request.transactionId)) {
                    asyncMutationLifecycle.failClaimed(
                        request,
                        "$message (partial snapshot capture failed: ${failure.message ?: failure::class.simpleName})",
                    )
                    terminalPublished = true
                }
            } finally {
                asyncMutationRegistry.finishTerminal(request.transactionId)
                if (terminalPublished) {
                    withContext(Dispatchers.Main.immediate) { onPublished() }
                }
            }
        }
    }

    private fun cancelAsyncMutation(
        request: EditorMutationExecutionRequest,
        reason: String?,
        onPublished: () -> Unit,
    ) {
        if (!asyncMutationRegistry.claimCancellation(request)) return
        callbackScope.launch {
            if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@launch
            var terminalPublished = false
            try {
                mutationDispatchMutex.withLock {
                    if (!asyncMutationRegistry.isFinishing(request.transactionId)) return@withLock
                    asyncMutationLifecycle.cancelClaimed(
                        request,
                        reason ?: "Asynchronous processing was cancelled.",
                        captureAsyncPartialState(request),
                    )
                    terminalPublished = true
                }
            } catch (failure: Throwable) {
                if (asyncMutationRegistry.isFinishing(request.transactionId)) {
                    asyncMutationLifecycle.cancelClaimed(
                        request,
                        "Asynchronous cancellation snapshot capture failed: ${failure.message ?: failure::class.simpleName}",
                    )
                    terminalPublished = true
                }
            } finally {
                asyncMutationRegistry.finishTerminal(request.transactionId)
                if (terminalPublished) {
                    withContext(Dispatchers.Main.immediate) { onPublished() }
                }
            }
        }
    }

    /** A successful native cancel call closes matching pending transactions as cancelled. */
    private suspend fun cancelAsyncMutations(vararg operationIds: String) {
        mutationDispatchMutex.withLock {
            asyncMutationLifecycle.cancelMatching(operationIds.toSet(), ::captureAsyncPartialState)
        }
    }

    private val asyncMutationListeners = LegacyAsyncMutationListeners(
        complete = ::completeAsyncMutation,
        fail = ::failAsyncMutation,
        publish = ::publishLegacyTimeline,
    )

    private fun EditorValue.ObjectValue.toJsonObject(): JSONObject =
        JSONObject().also { result ->
            fields.forEach { (key, value) -> result.put(key, value.toJsonValue()) }
        }

    private fun EditorValue.toJsonValue(): Any = when (this) {
        is EditorValue.ObjectValue -> toJsonObject()
        is EditorValue.ArrayValue -> JSONArray().also { result ->
            items.forEach { result.put(it.toJsonValue()) }
        }
        is EditorValue.StringValue -> value
        is EditorValue.NumberValue -> value
        is EditorValue.BooleanValue -> value
        EditorValue.NullValue -> JSONObject.NULL
    }

    private suspend fun applyHistoryStep(undo: Boolean) {
        val active = legacySession ?: return
        val bridge = canonicalTimelineBridge ?: return
        if (asyncMutationRegistry.hasProjectPending()) {
            mutableState.value = mutableState.value.copy(
                userMessage = "Finish or cancel the active processing task before Undo or Redo.",
            )
            return
        }
        if (if (undo) !bridge.canUndo else !bridge.canRedo) {
            mutableState.value = mutableState.value.copy(
                userMessage = if (undo) "Nothing to undo" else "Nothing to redo",
            )
            return
        }

        val beforeSnapshot = bridge.snapshot
        val beforeNativeRevision = legacyTimeline?.revision?.toRevisionLong()
        val request = EditorMutationExecutionRequest(
            transactionId = UUID.randomUUID().toString(),
            projectId = bridge.projectId,
            intent = MutationIntent(
                operationId = if (undo) "editor.history.undo" else "editor.history.redo",
            ),
            origin = MutationOrigin.USER,
            historyGroup = MutationHistoryGroup(
                groupId = null,
                boundary = MutationHistoryBoundary.ATOMIC,
            ),
            revisionsBefore = MutationRevisionRange(
                nativeBefore = beforeNativeRevision,
                nativeAfter = null,
                canonicalBefore = beforeSnapshot.revision,
                canonicalAfter = null,
            ),
            beforeProjectSnapshot = beforeSnapshot,
        )

        mutationExecutionBoundary.execute(
            request = request,
            onTransaction = ::recordMutationTransaction,
        ) {
            val result = historyCoordinator.step(
                undo = undo,
                bridge = bridge,
            ) { nativeProjectJson ->
                withContext(Threads.commands) {
                    active.restoreProjectJson(nativeProjectJson)
                }
            } ?: error(if (undo) "There is no project history entry to undo." else "There is no project history entry to redo.")

            val timeline = result.timeline
            val presentation = timeline.toPresentation()
            bridge.acceptRestoredPresentation(presentation)
            active.clearNativeHistory()
            legacyTimeline = timeline
            mutableState.value = mutableState.value.copy(
                timeline = presentation,
                canUndo = bridge.canUndo,
                canRedo = bridge.canRedo,
                userMessage = result.actionName,
            )
            val afterSnapshot = bridge.snapshot
            EditorMutationExecutionCompletion(
                value = Unit,
                nativeRevisionAfter = timeline.revision.toRevisionLong(),
                canonicalRevisionAfter = afterSnapshot.revision,
                evidence = MutationStateEvidence.CompleteProject(
                    before = beforeSnapshot,
                    after = afterSnapshot,
                ),
                identities = beforeSnapshot.toMutationIdentityDelta(afterSnapshot),
                sideEffects = listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        details = mapOf(
                            "history" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                if (undo) "Canonical project snapshot restored by Undo." else "Canonical project snapshot restored by Redo.",
                            ),
                        ),
                    ),
                ),
            )
        }
    }

    /** Reads and publishes the legacy playback clock on its owning dispatcher. */
    private suspend fun refreshPlaybackClock(): EditorWorkspaceState =
        withContext(Threads.commands) {
            playbackCoordinator.refreshClock(
                current = mutableState.value,
                durationUs = legacyTimeline?.durationUs ?: 0L,
                readPositionUs = { positionUs() },
                readIsPlaying = { isPlaying() },
                pausePlayback = { pause() },
            ).also { mutableState.value = it }
        }

    fun publishLegacyTimeline(value: TimelineView?) {
        var publishedTimeline = value
        var historyWarning: String? = null
        if (value == null) {
            legacyTimeline = null
            canonicalTimelineBridge = null
            lastTimelineExecutionResult = null
        } else {
            val active = legacySession
            val nativeSnapshot = active?.let { session ->
                runCatching { session.projectSnapshot() }.getOrNull()
            }
            val currentTimeline = nativeSnapshot?.timeline ?: value
            publishedTimeline = currentTimeline
            legacyTimeline = currentTimeline
            val nativeProjectJson = nativeSnapshot?.projectJson
            if (nativeProjectJson != null) {
                val presentation = currentTimeline.toPresentation()
                val bridge = canonicalTimelineBridge
                if (bridge == null) {
                    canonicalTimelineBridge = LegacyTimelineCommandBridge(presentation, nativeProjectJson)
                } else {
                    // Async callbacks and direct legacy-backed resource operations enter the same
                    // canonical full-project history, not a destructive timeline-only resnapshot.
                    if (
                        bridge.recordNativeMutation(
                            presentation = presentation,
                            nativeProjectJson = nativeProjectJson,
                            historyGroupId = null,
                        ) == null
                    ) {
                        // A rejected canonical snapshot must never leave Undo pointing at stale
                        // native data. Disable the invalid history stack and surface the reason.
                        bridge.synchronize(presentation, nativeProjectJson)
                        historyWarning = "Undo history was cleared because the latest project state could not be recorded."
                    }
                }
                active.clearNativeHistory()
            } else if (active != null) {
                historyWarning = "The latest project state could not be captured for Undo history."
            }
        }
        val bridge = canonicalTimelineBridge
        mutableState.value = mutableState.value.copy(
            timeline = publishedTimeline?.toPresentation(),
            canUndo = bridge?.canUndo ?: publishedTimeline?.canUndo ?: false,
            canRedo = bridge?.canRedo ?: publishedTimeline?.canRedo ?: false,
            isOpen = publishedTimeline != null || legacySession != null,
            userMessage = historyWarning ?: mutableState.value.userMessage,
        )
    }

    fun publishPlayhead(value: Long) {
        mutableState.value = mutableState.value.copy(playheadUs = value.coerceAtLeast(0L))
    }

    fun publishPlaying(value: Boolean) {
        mutableState.value = mutableState.value.copy(isPlaying = value)
    }

    fun publishSelection(value: String?) {
        mutableState.value = mutableState.value.copy(selectedClipId = value)
    }

    override suspend fun previewOverlayBoxes(playheadUs: Long): List<PreviewOverlayBoxPresentation> {
        val active = legacySession ?: return emptyList()
        return withContext(Threads.commands) {
            runCatching {
                active.clipBoxes(playheadUs).map { box ->
                    PreviewOverlayBoxPresentation(
                        clipId = box.clipId,
                        cx = box.cx,
                        cy = box.cy,
                        width = box.width,
                        height = box.height,
                        scale = box.scale,
                        rotation = box.rotation,
                        offsetX = box.offsetX,
                        offsetY = box.offsetY,
                    )
                }
            }.getOrDefault(emptyList())
        }
    }

    /** Synchronous legacy metadata read retained behind the adapter for existing UI selectors. */
    override fun readTimelineExtra(key: String): String? =
        runCatching { legacySession?.extra(key) }.getOrNull()

    override fun readClipJson(clipId: String): String? =
        legacyTimeline?.rows?.firstNotNullOfOrNull { row ->
            row.clips.firstOrNull { it.id == clipId }?.json
        }

    override suspend fun sampleClipProperty(
        clipId: String,
        property: String,
        atMicroseconds: Long,
    ): Double? = withContext(Threads.commands) {
        legacySession?.sampleClipProperty(clipId, property, atMicroseconds)
    }

    override suspend fun sampleEffectParameter(
        clipId: String,
        effectId: String,
        parameter: String,
        atMicroseconds: Long,
        fallback: Double,
    ): Double? = withContext(Threads.commands) {
        legacySession?.sampleEffectParameter(
            clipId, effectId, parameter, atMicroseconds, fallback,
        )
    }

    override fun readCaptionCount(): Int =
        runCatching { legacySession?.captionCount()?.toInt() ?: 0 }.getOrDefault(0)

    override fun readCollage(): CollagePresentation? =
        runCatching { legacySession?.collage()?.let { CollagePresentation(it.ids, it.layout) } }.getOrNull()

    override fun readProjectFonts(): List<ProjectFontPresentation> =
        runCatching { legacySession?.projectFonts().orEmpty().map { ProjectFontPresentation(it.family, it.path) } }.getOrDefault(emptyList())

    override suspend fun readBackground(clipId: String?): String? {
        val active = legacySession ?: return null
        return withContext(Threads.commands) {
            runCatching { if (clipId != null) active.clipBackground(clipId) else active.background() }.getOrNull()
        }
    }

    override suspend fun setLinkage(enabled: Boolean) {
        executeCoordinatorMutation("editor.settings.setLinkage", MutationOrigin.USER) {
            withContext(Threads.commands) { legacySetLinkage(enabled) }
        }
    }

    override suspend fun setMuted(muted: Boolean) {
        executeCoordinatorMutation("editor.settings.setMuted", MutationOrigin.USER) {
            withContext(Threads.commands) { legacySetMuted(muted) }
        }
    }

    override suspend fun setProxyEnabled(enabled: Boolean) {
        withContext(Threads.commands) {
            (legacySession ?: error("The editor session is closed.")).setProxyEnabled(enabled)
        }
    }

    override suspend fun proxyStatuses(): List<MediaProxyStatusPresentation> =
        withContext(Threads.commands) {
            legacySession?.proxyStatuses().orEmpty().map {
                MediaProxyStatusPresentation(
                    mediaId = it.mediaId,
                    name = it.name,
                    state = it.state,
                    detail = it.detail,
                )
            }
        }

    override suspend fun retryProxy(mediaId: String) {
        withContext(Threads.commands) {
            (legacySession ?: error("The editor session is closed.")).retryProxy(mediaId)
        }
    }

    override suspend fun cancelProxy(mediaId: String): Boolean =
        withContext(Threads.commands) {
            legacySession?.cancelProxy(mediaId) ?: false
        }

    override suspend fun importMedia(uri: Uri): String =
        executeCoordinatorMutation(
            operationId = "editor.media.importUri",
            origin = MutationOrigin.MEDIA_IMPORT,
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.EXTERNAL_FILE_CREATED,
            sideEffectDetails = { importedPath ->
                mapOf(
                    "importedFilePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(importedPath),
                )
            },
            failureSideEffectDetails = {
                mapOf("sourceUri" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(uri.toString()))
            },
        ) {
            withContext(Threads.commands) {
                Media.importUri(applicationContext, projectPath, uri).absolutePath
            }
        }

    override suspend fun importLookFromUri(uri: Uri): String =
        executeCoordinatorMutation(
            operationId = "editor.resources.importLookFromUri",
            origin = MutationOrigin.PROJECT_RESOURCE,
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            sideEffectDetails = { resourceId ->
                mapOf(
                    "importedLookId" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(resourceId),
                )
            },
            failureSideEffectDetails = {
                mapOf("sourceUri" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(uri.toString()))
            },
        ) {
            withContext(Threads.commands) {
                val name = Media.displayName(applicationContext.contentResolver, uri)
                require(name.endsWith(".cube", ignoreCase = true)) { "Choose a .cube file" }
                val directory = java.io.File(applicationContext.cacheDir, "looks").apply { mkdirs() }
                val file = java.io.File.createTempFile("capcraft-look-", ".cube", directory)
                try {
                    applicationContext.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    } ?: error("Could not read the file.")
                    legacyImportLook(file.absolutePath)
                } finally {
                    file.delete()
                }
            }
        }

    override suspend fun importLook(sourcePath: String): String =
        executeCoordinatorMutation(
            operationId = "editor.resources.importLook",
            origin = MutationOrigin.PROJECT_RESOURCE,
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            sideEffectDetails = { resourceId ->
                mapOf(
                    "importedLookId" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(resourceId),
                )
            },
            failureSideEffectDetails = {
                mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(sourcePath))
            },
        ) {
            withContext(Threads.commands) { legacyImportLook(sourcePath) }
        }

    override suspend fun removeLook(id: String) {
        executeCoordinatorMutation(
            operationId = "editor.resources.removeLook",
            origin = MutationOrigin.PROJECT_RESOURCE,
            targetIds = setOf(id),
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            failureSideEffectDetails = {
                mapOf("resourceId" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(id))
            },
        ) {
            withContext(Threads.commands) { legacyRemoveLook(id) }
        }
    }


    override suspend fun cancelSmoothSlowMotion() {
        withContext(Threads.commands) { legacyCancelSmoothSlowMotion() }
        cancelAsyncMutations("editor.async.smoothSlowMotion")
    }

    override suspend fun cancelDeflicker() {
        withContext(Threads.commands) { legacyCancelDeflicker() }
        cancelAsyncMutations("editor.async.removeFlicker")
    }

    override suspend fun fontFaces(): List<FontFacePresentation> = withContext(Threads.thumbnails) {
        legacyFontFaces().map { face -> FontFacePresentation(face.family, face.path) }
    }

    override suspend fun packages(kind: String): List<PackagePresentation> = withContext(Threads.thumbnails) {
        legacyPackages(kind).map { item ->
            PackagePresentation(
                id = item.id,
                name = item.name,
                category = item.category,
                intensity = item.intensity,
                params = item.params.map { parameter ->
                    PackageParameterPresentation(
                        key = parameter.key,
                        label = parameter.label,
                        min = parameter.min,
                        max = parameter.max,
                        step = parameter.step,
                        default = parameter.default,
                        kind = parameter.kind,
                        group = parameter.group,
                        unit = parameter.unit,
                        animate = parameter.animate,
                        values = parameter.values,
                        labels = parameter.labels,
                    )
                },
            )
        }
    }

    override suspend fun smoothSlowMotion(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.smoothSlowMotion", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.smoothSlowMotion(clipId, enabled, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Smooth slow motion failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun removeFlicker(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.removeFlicker", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.removeFlicker(clipId, enabled, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Flicker processing failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun autoReframe(
        clipId: String,
        canvasWidth: Int,
        canvasHeight: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        require(canvasWidth >= 2 && canvasHeight >= 2)
        val request = beginAsyncMutationOrReport("editor.async.autoReframe", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                val current = legacyTimeline ?: active.view()
                val canvasUpdated = if (current.width.toInt() != canvasWidth || current.height.toInt() != canvasHeight) {
                    active.setCanvas(canvasWidth.toUInt(), canvasHeight.toUInt())
                } else {
                    current
                }
                active.autoReframe(clipId, object : SpeechListener {
                    override fun onProgress(fraction: Float, stage: String) =
                        callbacks.onProgress(fraction, stage)

                    override fun onDone(result: TimelineView?) {
                        completeAsyncMutation(
                            request = request,
                            result = result ?: canvasUpdated,
                            onPublished = {
                                publishLegacyTimeline(legacyTimeline)
                                callbacks.onCompleted()
                            },
                        )
                    }

                    override fun onFailed(message: String) {
                        failAsyncMutation(request, message, onPublished = { publishLegacyTimeline(legacyTimeline) })
                        callbacks.onFailed(message)
                    }
                })
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Auto reframe failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelStabilize() {
        withContext(Threads.commands) { legacyCancelStabilize() }
        cancelAsyncMutations("editor.async.stabilize")
    }

    override suspend fun detectBeats(clipId: String, dense: Boolean): List<Double> {
        val clip = legacyTimeline?.rows?.firstNotNullOfOrNull { row -> row.clips.firstOrNull { it.id == clipId } }
            ?: error("The selected clip is no longer available.")
        val speed = clip.speed.takeIf { it > 0.0 } ?: 1.0
        val end = if (clip.mediaDurationUs > 0L) clip.mediaDurationUs
        else clip.sourceStartUs + (clip.durationUs * speed).toLong()
        return withContext(Threads.commands) {
            legacyDetectBeats(clip.path, projectPath, 0L, end, dense).map { it.toDouble() / 1_000_000.0 }
        }
    }

    override suspend fun stabilize(
        clipId: String,
        level: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        require(level >= 0)
        val request = beginAsyncMutationOrReport("editor.async.stabilize", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.stabilize(clipId, level.toUInt(), asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Stabilization failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun removeBackground(
        clipId: String,
        enabled: Boolean,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.removeBackground", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.removeBackground(clipId, enabled, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Background removal failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelBackground() {
        withContext(Threads.commands) { legacySession?.cancelBackground() }
        cancelAsyncMutations("editor.async.removeBackground")
    }

    override suspend fun autoCaptions(
        modelId: String,
        replaceExisting: Boolean,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.autoCaptions", callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.autoCaptions(modelId, replaceExisting, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Automatic captions failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun autoLyrics(
        modelId: String,
        replaceExisting: Boolean,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.autoLyrics", callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.autoLyrics(modelId, replaceExisting, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Automatic lyrics failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun speakText(
        text: String,
        atMicroseconds: Long,
        modelId: String,
        voiceIndex: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.speakText", callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.speakText(text, atMicroseconds, modelId, voiceIndex, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Speech generation failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun textToSpeech(
        clipId: String,
        modelId: String,
        voiceIndex: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.textToSpeech", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.textToSpeech(clipId, modelId, voiceIndex, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Text-to-speech failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelSpeech() {
        withContext(Threads.commands) { legacyCancelSpeech() }
        cancelAsyncMutations(
            "editor.async.autoCaptions",
            "editor.async.autoLyrics",
            "editor.async.speakText",
            "editor.async.textToSpeech",
            "editor.async.enterCaptionsSpoken",
        )
    }

    override suspend fun speechModels(kind: SpeechModelCatalog): List<SpeechModelPresentation> =
        withContext(Threads.thumbnails) {
            val models = when (kind) {
                SpeechModelCatalog.CAPTIONS -> captionModels()
                SpeechModelCatalog.VOICE -> voiceModels()
                else -> emptyList()
            }
            models.map { model ->
                SpeechModelPresentation(
                    id = model.id,
                    family = model.family,
                    label = model.label,
                    downloaded = model.downloaded,
                    sizeBytes = model.sizeBytes.toLong(),
                )
            }
        }

    override suspend fun availableVoices(): List<VoicePresentation> =
        withContext(Threads.thumbnails) {
            voices().map { voice -> VoicePresentation(voice.id, voice.name, voice.family) }
        }

    override suspend fun downloadSpeechModel(
        modelId: String,
        family: String,
        callbacks: EditorProcessingCallbacks,
    ) {
        // Model downloads are application-wide resources, not project edits. When an editor is
        // active, retain SYSTEM-origin observability without treating the model as a project asset.
        val request = mutationDispatchMutex.withLock {
            newCoordinatorMutationRequest(
                operationId = "editor.system.downloadSpeechModel",
                origin = MutationOrigin.SYSTEM,
            ).also { request ->
                if (request != null && asyncMutationRegistry.register(request)) {
                    mutationExecutionBoundary.begin(request, ::recordMutationTransaction)
                }
            }
        }
        try {
            withContext(Threads.commands) {
                downloadSpeechModel(modelId, family, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            request?.let { cancelAsyncMutation(it, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) }) }
            throw cancelled
        } catch (failure: Exception) {
            request?.let {
                failAsyncMutation(it, failure.message ?: "Speech model download failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            }
            throw failure
        }
    }

    override suspend fun enterCaptionsSpoken(
        text: String,
        atMicroseconds: Long,
        modelId: String,
        voiceId: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val selectedVoice = withContext(Threads.thumbnails) {
            voices().firstOrNull { it.id == voiceId } ?: error("The selected voice is unavailable.")
        }
        val request = beginAsyncMutationOrReport("editor.async.enterCaptionsSpoken", callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.enterCaptionsSpoken(
                    text,
                    atMicroseconds,
                    modelId,
                    selectedVoice.id,
                    asyncMutationListeners.speech(request, callbacks),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Spoken captions failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun transcribe(modelId: String, callbacks: EditorTranscriptCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        withContext(Threads.commands) {
            active.transcript(modelId, object : TranscriptListener {
                override fun onProgress(fraction: Float, stage: String) = callbacks.onProgress(fraction, stage)
                override fun onDone(lines: List<TranscriptLine>) {
                    callbacks.onCompleted(lines.map { TranscriptLineData(it.startUs, it.endUs, it.text) })
                }
                override fun onFailed(message: String) = callbacks.onFailed(message)
            })
        }
    }

    override suspend fun removeTranscriptPauses(
        minimumSilenceMicroseconds: Long,
        lines: List<TranscriptLineData>,
    ): List<TranscriptLineData> =
        executeCoordinatorMutation(
            operationId = "editor.transcript.removePauses",
            origin = MutationOrigin.USER,
        ) {
            val active = legacySession ?: error("No editor session is open.")
            val result = withContext(Threads.commands) {
                active.removePauses(
                    minimumSilenceMicroseconds,
                    lines.map { TranscriptLine(it.startUs, it.endUs, it.text) },
                )
            }
            publishLegacyTimeline(result.view)
            result.lines.map { TranscriptLineData(it.startUs, it.endUs, it.text) }
        }

    override suspend fun readSmartStrokes(clipId: String, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.readSmartStrokes", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.readSmartStrokes(clipId, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Smart-stroke processing failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun bodyEffect(clipId: String, kind: String, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.bodyEffect", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.bodyEffect(clipId, kind, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Body effect failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun isolateVoice(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.isolateVoice", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.isolateVoice(clipId, enabled, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Voice isolation failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelIsolateVoice() {
        withContext(Threads.commands) { legacyCancelIsolateVoice() }
        cancelAsyncMutations("editor.async.isolateVoice")
    }

    override suspend fun motionBlur(
        clipId: String,
        blur: Int,
        blend: Int,
        direction: Int,
        times: Int,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.motionBlur", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.motionBlur(
                    clipId, blur.toUInt(), blend.toUInt(), direction.toUInt(), times.toUInt(),
                    asyncMutationListeners.speech(request, callbacks),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Motion blur failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelMotionBlur() {
        withContext(Threads.commands) { legacyCancelMotionBlur() }
        cancelAsyncMutations("editor.async.motionBlur")
    }

    override suspend fun enhance(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.enhance", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.enhance(clipId, enabled, asyncMutationListeners.speech(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Enhancement failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelEnhance() {
        withContext(Threads.commands) { legacyCancelEnhance() }
        cancelAsyncMutations("editor.async.enhance")
    }

    override suspend fun track(
        clipId: String,
        x: Double,
        y: Double,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.track", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.track(clipId, x, y, asyncMutationListeners.tracking(request, callbacks, "tracking"))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Tracking failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cameraTrack(
        clipId: String,
        x: Double,
        y: Double,
        zoom: Double,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutationOrReport("editor.async.cameraTrack", setOf(clipId), callbacks = callbacks) ?: return
        try {
            withContext(Threads.commands) {
                active.cameraTrack(clipId, x, y, zoom, asyncMutationListeners.tracking(request, callbacks, "camera-tracking"))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message, onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Camera tracking failed before completion.", onPublished = { publishLegacyTimeline(legacyTimeline) })
            throw failure
        }
    }

    override suspend fun cancelTracking() {
        withContext(Threads.commands) { legacyCancelTracking() }
        cancelAsyncMutations("editor.async.track", "editor.async.cameraTrack")
    }

    override suspend fun addFontFromPath(sourcePath: String): String =
        executeCoordinatorMutation(
            operationId = "editor.resources.addFontFromPath",
            origin = MutationOrigin.PROJECT_RESOURCE,
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            sideEffectDetails = { family ->
                mapOf(
                    "fontFamily" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(family),
                    "sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(sourcePath),
                )
            },
            failureSideEffectDetails = {
                mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(sourcePath))
            },
        ) {
            val active = legacySession ?: error("No editor session is open.")
            val (family, updated) = withContext(Threads.commands) {
                val importedFamily = active.addFont(sourcePath).firstOrNull()?.family
                    ?: error("The selected file did not contain a usable font.")
                importedFamily to active.view()
            }
            publishLegacyTimeline(updated)
            family
        }

    override suspend fun exportCaptionsSrt(): String {
        val active = legacySession ?: error("No editor session is open.")
        return withContext(Threads.commands) { active.captionsSrt() }
    }

    override suspend fun save() {
        withContext(Threads.commands) { legacySession?.save() }
    }

    override suspend fun close() {
        mutationDispatchMutex.withLock {
        // Stop accepting callback completions before taking the final save snapshot. Any work
        // that may already have committed is captured as a partial canonical state transition.
        asyncMutationRegistry.closeAndDrain().forEach { request ->
            mutationExecutionBoundary.fail(
                request = request,
                reason = "The editor closed before asynchronous processing reached a terminal callback.",
                onTransaction = ::recordMutationTransaction,
                failureEvidence = captureAsyncPartialState(request),
            )
        }
        runCatching { ownedExportCoordinator?.cancel() }
        val active = legacySession
        // A borrowed coordinator may have had legacy edits applied outside its typed mutation
        // route. Refresh before deciding whether this project is empty, so close never acts on a
        // stale timeline projection.
        val latest = active?.let { session ->
            runCatching { withContext(Threads.commands) { session.view() } }.getOrNull()
        }
        if (latest != null) publishLegacyTimeline(latest)
        val empty = latest?.rows?.all { it.clips.isEmpty() } ?: false
        var closeFailure: Throwable? = null
        withContext(Threads.commands) {
            runCatching { pause() }
            runCatching { clearPlayback() }
            val persistence = if (empty) {
                runCatching { deleteProject(projectPath) }
            } else {
                runCatching { active?.save() }
            }
            closeFailure = persistence.exceptionOrNull()
        }
        mutableState.value = mutableState.value.copy(isOpen = false, isPlaying = false)
        closeFailure?.let { throw it }
        }
    }

    /** Non-suspending ViewModel cleanup; session and native resource destruction stay here. */
    override fun release() {
        if (released) return
        released = true
        runCatching { ownedExportCoordinator?.cancel() }
        ownedExportCoordinator = null
        // Atomically stop new registrations and drain pending requests. Releasing the coordinator
        // is not proof that native work was cancelled or rolled back.
        asyncMutationRegistry.closeAndDrain().forEach { request ->
            mutationExecutionBoundary.fail(
                request = request,
                reason = "The editor coordinator was released before a terminal native callback; final side effects are unknown.",
                onTransaction = ::recordMutationTransaction,
                failureEvidence = captureAsyncPartialState(request),
            )
        }
        // Saving after close could recreate a project that close intentionally deleted.
        // Save only while the workspace is still open, but always release native playback/session resources.
        val shouldSave = mutableState.value.isOpen
        completeMutationGesture(gestureId = null, cancelled = true)
        ownedLegacySession?.let { owned ->
            runCatching { owned.endGesture() }
            if (shouldSave) runCatching { owned.save() }
            runCatching { clearPlayback() }
            runCatching { owned.destroy() }
        }
        ownedLegacySession = null
        legacyTimeline = null
        canonicalTimelineBridge = null
        mutableState.value = EditorWorkspaceState()
    }


}


private class LegacyMutationDispatchFailure(
    mutation: io.github.artcraftandroid.capcraft.application.editor.EditorMutation,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: Exception,
) : Exception(
    "${mutation::class.simpleName} failed; ${knownSideEffects.size} unverified side effect(s) recorded: ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence

private class LegacyMutationDispatchCancellation(
    mutation: io.github.artcraftandroid.capcraft.application.editor.EditorMutation,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "${mutation::class.simpleName} was cancelled; ${knownSideEffects.size} unverified side effect(s) recorded",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    init {
        initCause(cause)
    }
}


private fun LegacyTimelineExecutionAdapter.Result.toAppliedSideEffects(): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    fun applied(
        kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
        ids: Set<String>,
        description: String,
    ) = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
        kind = kind,
        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
        affectedIds = ids,
        details = mapOf(
            "nativeReceipt" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(description),
        ),
    )

    val beforeClipIds = beforeTimeline.rows.flatMap { it.clips }.map { it.id }.toSet()
    val afterClipIds = timeline.rows.flatMap { it.clips }.map { it.id }.toSet()
    val beforeTrackIds = beforeTimeline.rows.map { it.trackId }.toSet()
    val afterTrackIds = timeline.rows.map { it.trackId }.toSet()
    val createdTracks = afterTrackIds - beforeTrackIds
    val removedTracks = beforeTrackIds - afterTrackIds

    val targetIds = when (val intent = mutation) {
        is EditorMutation.SplitClips -> intent.clipIds.toSet()
        is EditorMutation.DuplicateClip -> setOf(intent.clipId)
        is EditorMutation.TrimClip -> setOf(intent.clipId)
        is EditorMutation.MoveClip -> setOf(intent.clipId)
        is EditorMutation.DeleteClips -> intent.clipIds.toSet()
        is EditorMutation.ReorderMainClip -> setOf(intent.clipId)
        is EditorMutation.MoveClipToMain -> setOf(intent.clipId)
        is EditorMutation.MoveClipToOverlay -> setOf(intent.clipId)
        else -> emptySet()
    }

    return buildList {
        if (targetIds.isNotEmpty() && operation != LegacyTimelineExecutionAdapter.Operation.DELETE) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                    targetIds,
                    "native timeline mutation applied: $operation",
                ),
            )
        }
        if (createdClipIds.isNotEmpty()) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    createdClipIds,
                    "native timeline receipt confirms created clip identities",
                ),
            )
        }
        if (removedClipIds.isNotEmpty()) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    removedClipIds,
                    "native timeline receipt confirms removed clip identities",
                ),
            )
        }
        if (createdTracks.isNotEmpty()) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                    createdTracks,
                    "native timeline receipt confirms created track identities",
                ),
            )
        }
        if (removedTracks.isNotEmpty()) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_REMOVED,
                    removedTracks,
                    "native timeline receipt confirms removed track identities",
                ),
            )
        }
        if (isEmpty()) {
            add(
                applied(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    emptySet(),
                    "native timeline receipt confirms the operation returned successfully",
                ),
            )
        }
    }
}




private class LegacyMutationPostStateFailure(
    operation: String,
    failureEvidence: io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence,
    cause: Exception,
) : Exception("$operation failed after its complete post-state was captured: ${cause.message ?: cause::class.simpleName}", cause),
    io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = failureEvidence.knownSideEffects
    override val revisionsBefore = failureEvidence.revisionsBefore
    override val postStateEvidence = failureEvidence.postStateEvidence
    override val postIdentityDelta = failureEvidence.postIdentityDelta
    override val nativeRevisionAfter = failureEvidence.nativeRevisionAfter
    override val canonicalRevisionAfter = failureEvidence.canonicalRevisionAfter
}

private class LegacyMutationPostStateCancellation(
    operation: String,
    failureEvidence: io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled after its complete post-state was captured: ${cause.message ?: "cancelled"}",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = failureEvidence.knownSideEffects
    override val revisionsBefore = failureEvidence.revisionsBefore
    override val postStateEvidence = failureEvidence.postStateEvidence
    override val postIdentityDelta = failureEvidence.postIdentityDelta
    override val nativeRevisionAfter = failureEvidence.nativeRevisionAfter
    override val canonicalRevisionAfter = failureEvidence.canonicalRevisionAfter
    init { initCause(cause) }
}
