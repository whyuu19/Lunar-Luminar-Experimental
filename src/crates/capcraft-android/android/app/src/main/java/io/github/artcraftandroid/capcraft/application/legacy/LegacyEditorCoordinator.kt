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
import io.github.artcraftandroid.capcraft.application.editor.FontFacePresentation
import io.github.artcraftandroid.capcraft.application.editor.PackagePresentation
import io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation
import io.github.artcraftandroid.capcraft.application.editor.CollagePresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorProcessingCallbacks
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelCatalog
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelPresentation
import io.github.artcraftandroid.capcraft.application.editor.VoicePresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorTranscriptCallbacks
import io.github.artcraftandroid.capcraft.application.editor.TranscriptLineData
import io.github.artcraftandroid.capcraft.application.editor.EditorIntent
import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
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
import java.util.concurrent.ConcurrentHashMap
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.RowKind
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
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineClipPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Transitional application adapter for the previous editor session.
 *
 * This class is the transitional anti-corruption adapter for the previous editor session.
 * In the normal coordinator route it owns MobileSession, legacy timeline records, playback,
 * command dispatch, and native resource release. During the staged active-UI migration it may
 * borrow the exact session already opened by the legacy ViewModel; that mode never opens or destroys
 * a second session. The ViewModel still receives the EditorCoordinator contract for typed actions.
 */
class LegacyEditorCoordinator(
    private val projectPath: String,
    private val applicationContext: Context,
    /** Optional provider for the one session still opened by the legacy ViewModel during migration. */
    private val borrowedSessionProvider: (() -> MobileSession?)? = null,
) : EditorCoordinator {
    private val mutableState = MutableStateFlow(EditorWorkspaceState())
    override val state: StateFlow<EditorWorkspaceState> = mutableState.asStateFlow()

    private var ownedLegacySession: MobileSession? = null
    private var released = false

    /** The one active session: coordinator-owned normally, or borrowed during the staged UI cutover. */
    val legacySession: MobileSession?
        get() = if (released) null else ownedLegacySession ?: borrowedSessionProvider?.invoke()

    override val hasActiveSession: Boolean
        get() = legacySession != null

    var legacyTimeline: TimelineView? = null
        private set

    /** Long-lived canonical timeline workspace bridge for the active editor session. */
    private var canonicalTimelineBridge: LegacyTimelineCommandBridge? = null

    /** Native timeline execution receipts retained for the next canonical reconciliation step. */
    private var lastTimelineExecutionResult: LegacyTimelineExecutionAdapter.Result? = null
    private val timelineExecutionAdapter = LegacyTimelineExecutionAdapter()
    private val mutationExecutionBoundary = EditorMutationExecutionBoundary()

    /** Latest typed mutation transaction; evidence completeness is carried by the transaction itself. */
    internal var lastMutationTransaction: EditorMutationTransaction? = null
        private set

    /** Correlates asynchronous native callbacks with their still-open application transactions. */
    private val activeAsyncMutationRequests =
        ConcurrentHashMap<String, EditorMutationExecutionRequest>()
    /** Keeps cancelled IDs long enough to classify a late native completion conservatively. */
    private val cancelledAsyncMutationRequests =
        ConcurrentHashMap<String, EditorMutationExecutionRequest>()

    /** Creates legacy preview/export ports without exposing the active session to the ViewModel. */
    fun createPreviewCoordinator(context: Context): PreviewCoordinator =
        LegacyPreviewCoordinator(context, sessionProvider = { legacySession })

    private var ownedExportCoordinator: ExportCoordinator? = null

    fun createExportCoordinator(context: Context): ExportCoordinator =
        LegacyExportCoordinator(context, sessionProvider = { legacySession }).also {
            ownedExportCoordinator = it
        }

    override suspend fun open(request: OpenEditorWorkspace) {
        check(legacyTimeline == null) { "An editor workspace is already open." }
        released = false
        val borrowed = borrowedSessionProvider?.invoke()
        val opened = borrowed ?: withContext(Threads.commands) {
            MobileSession.open(request.projectLocation)
        }
        if (borrowed == null) ownedLegacySession = opened
        val initialTimeline = withContext(Threads.commands) { opened.view() }
        legacyTimeline = initialTimeline
        canonicalTimelineBridge = LegacyTimelineCommandBridge(initialTimeline.toPresentation())
        mutableState.value = EditorWorkspaceState(
            isOpen = true,
            timeline = initialTimeline.toPresentation(),
            canUndo = initialTimeline.canUndo,
            canRedo = initialTimeline.canRedo,
        )
    }

    override suspend fun dispatch(intent: EditorIntent) {
        when (intent) {
            is EditorIntent.Seek -> {
                val duration = legacyTimeline?.durationUs ?: 0L
                val target = intent.positionUs.coerceIn(0L, duration.coerceAtLeast(0L))
                withContext(Threads.commands) { seek(target) }
                publishPlayhead(target)
            }
            EditorIntent.Play -> {
                val end = legacyTimeline?.durationUs ?: 0L
                if (end > 0L) {
                    val current = mutableState.value.playheadUs
                    val from = if (current >= end - 30_000L) 0L else current
                    withContext(Threads.commands) { play(from) }
                    mutableState.value = mutableState.value.copy(
                        playheadUs = from,
                        isPlaying = true,
                        userMessage = null,
                    )
                }
            }
            EditorIntent.Pause -> {
                withContext(Threads.commands) { pause() }
                publishPlaying(false)
            }
            EditorIntent.PlaybackTick -> refreshPlaybackClock()
            is EditorIntent.ApplyMutation -> applyMutation(intent.mutation)
            EditorIntent.EndGesture -> withContext(Threads.commands) {
                legacySession?.endGesture()
            }
            EditorIntent.Undo -> applyHistoryStep(undo = true)
            EditorIntent.Redo -> applyHistoryStep(undo = false)
            is EditorIntent.SelectClip -> publishSelection(intent.clipId)
            EditorIntent.Save -> save()
        }
    }

    /**
     * One application-owned boundary for all typed EditorMutation requests.
     *
     * The wrapped legacy switch remains the temporary execution backend; it is not moved into the
     * domain layer and its native history semantics are unchanged.
     */
    private suspend fun applyMutation(mutation: EditorMutation) {
        val active = legacySession ?: error("No editor session is open.")
        // The active UI still has a few direct legacy edit paths. Refresh from that same session
        // before every typed coordinator mutation so receipts never reconcile against stale UI data.
        val before = withContext(Threads.commands) { active.view() }
        val beforePresentation = before.toPresentation()
        val bridge = canonicalTimelineBridge?.also { it.synchronize(beforePresentation) }
            ?: LegacyTimelineCommandBridge(beforePresentation).also { canonicalTimelineBridge = it }
        legacyTimeline = before
        mutableState.value = mutableState.value.copy(
            isOpen = true,
            timeline = beforePresentation,
            canUndo = before.canUndo,
            canRedo = before.canRedo,
        )
        val gestureId = when (mutation) {
            is EditorMutation.UpdateClipProperties -> mutation.gestureId
            is EditorMutation.ApplyVideoQualitySettings -> mutation.gestureId
            is EditorMutation.SetClipKeyframes -> mutation.gestureId
            is EditorMutation.SetClipSpeed -> mutation.gestureId
            is EditorMutation.SetClipSpeedCurve -> mutation.gestureId
            is EditorMutation.SetClipTransform -> mutation.gestureId
            else -> null
        }?.takeIf(String::isNotBlank)

        val request = EditorMutationExecutionRequest(
            transactionId = UUID.randomUUID().toString(),
            projectId = bridge.projectId,
            intent = MutationIntent(
                operationId = "editor.mutation.${mutation::class.simpleName ?: "unknown"}",
                mutation = mutation,
            ),
            origin = MutationOrigin.USER,
            historyGroup = MutationHistoryGroup(
                groupId = gestureId,
                boundary = MutationHistoryBoundary.UNMAPPED,
            ),
            revisionsBefore = MutationRevisionRange(
                nativeBefore = before.toPresentation().revision,
                nativeAfter = null,
                canonicalBefore = bridge.canonicalRevision,
                canonicalAfter = null,
            ),
        )

        mutationExecutionBoundary.execute(
            request = request,
            onTransaction = { lastMutationTransaction = it },
        ) {
            executeLegacyMutation(mutation)
            val after = legacyTimeline ?: error("Legacy mutation completed without a timeline snapshot.")
            val afterPresentation = after.toPresentation()
            val acceptedReceipt = lastTimelineExecutionResult
            EditorMutationExecutionCompletion(
                value = Unit,
                nativeRevisionAfter = afterPresentation.revision,
                canonicalRevisionAfter = canonicalTimelineBridge?.canonicalRevision,
                evidence = MutationStateEvidence.TimelineProjection(
                    beforeRevision = before.toPresentation().revision,
                    afterRevision = afterPresentation.revision,
                    description = if (acceptedReceipt != null) {
                        "The native timeline receipt was accepted and reconciled into the canonical timeline mirror; this is not a complete project snapshot."
                    } else {
                        "Only the resulting legacy timeline projection is available. Asset/resource changes, complete clip-property deltas, and native secondary effects are not fully evidenced."
                    },
                ),
                identities = acceptedReceipt?.toMutationIdentityDelta() ?: MutationIdentityDelta(),
            )
        }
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
    private suspend fun executeLegacyMutation(mutation: EditorMutation) {
        val active = legacySession ?: error("No editor session is open.")
        // A receipt belongs only to the mutation currently being dispatched.
        lastTimelineExecutionResult = null
        // Timeline gestures pass through the frame-accurate domain engine before the transitional
        // adapter forwards the normalized command to the existing media/session backend.
        val normalizedMutation = canonicalTimelineBridge?.normalize(mutation) ?: mutation
        val updated = when (normalizedMutation) {
            is EditorMutation.UpdateClipProperties -> applyLegacyPayload(
                active,
                JSONObject().put("op", "updateClip")
                    .put("clipId", normalizedMutation.clipId)
                    .put("patch", normalizedMutation.properties.toJsonObject()),
                normalizedMutation.gestureId,
            )
            is EditorMutation.SetTrackMuted -> applyLegacyPayload(
                active,
                JSONObject().put("op", "setTrackFlag")
                    .put("trackId", normalizedMutation.trackId)
                    .put("flag", "muted")
                    .put("value", normalizedMutation.muted),
            )
            is EditorMutation.UpdateClipPropertiesBatch -> withContext(Threads.commands) {
                require(normalizedMutation.updates.isNotEmpty()) { "At least one clip update is required." }
                val batch = JSONArray()
                normalizedMutation.updates.forEach { update ->
                    batch.put(JSONObject().put("op", "updateClip")
                        .put("clipId", update.clipId)
                        .put("patch", update.properties.toJsonObject()))
                }
                active.applyBatch(batch.toString())
            }
            is EditorMutation.SplitClips -> executeTimelineMutation(active, normalizedMutation)
            is EditorMutation.DuplicateClip -> executeTimelineMutation(active, normalizedMutation)
            is EditorMutation.TrimClip -> executeTimelineMutation(active, normalizedMutation)
            is EditorMutation.ReorderMainClip -> withContext(Threads.commands) {
                require(normalizedMutation.targetIndex >= 0) { "The target main-track position is invalid." }
                active.reorderMain(normalizedMutation.clipId, normalizedMutation.targetIndex.toUInt())
            }
            is EditorMutation.MoveClip -> executeTimelineMutation(active, normalizedMutation)
            is EditorMutation.ArrangeClip -> withContext(Threads.commands) {
                active.arrange(normalizedMutation.clipId, normalizedMutation.targetClipId, normalizedMutation.above)
            }
            is EditorMutation.SetLayerReach -> withContext(Threads.commands) {
                active.setReach(normalizedMutation.clipId, normalizedMutation.everyVideo)
            }
            is EditorMutation.ToggleClipKeyframe -> withContext(Threads.commands) {
                active.toggleKeyframe(normalizedMutation.clipId, normalizedMutation.atMicroseconds)
            }
            is EditorMutation.SetLastingText -> withContext(Threads.commands) {
                active.lastingText(normalizedMutation.clipId)
            }
            is EditorMutation.AutoSplitText -> withContext(Threads.commands) {
                active.autoSplitText(normalizedMutation.clipId)
            }
            is EditorMutation.SetClipKeyframes -> withContext(Threads.commands) {
                require(normalizedMutation.updates.isNotEmpty()) { "At least one keyframe update is required." }
                val batch = JSONArray()
                normalizedMutation.updates.forEach { update ->
                    val command = JSONObject().put("op", "setClipKey")
                        .put("clipId", update.clipId)
                        .put("property", update.property)
                        .put("at", update.at)
                        .put("value", update.value)
                    update.ease?.let { command.put("ease", JSONArray(it)) }
                    batch.put(command)
                }
                active.apply(batch.toString(), normalizedMutation.gestureId)
            }
            is EditorMutation.SetClipSpeed -> applyLegacyPayload(
                active,
                JSONObject().put("op", "setClipSpeed")
                    .put("clipId", normalizedMutation.clipId)
                    .put("speed", normalizedMutation.speed),
                normalizedMutation.gestureId,
            )
            is EditorMutation.SetClipSpeedCurve -> applyLegacyPayload(
                active,
                JSONObject().put("op", "setClipSpeedCurve")
                    .put("clipId", normalizedMutation.clipId)
                    .put("curve", normalizedMutation.curve.toJsonValue()),
                normalizedMutation.gestureId,
            )
            is EditorMutation.ApplyClipAnimation -> withContext(Threads.commands) {
                val batch = JSONArray()
                normalizedMutation.clearKeyProperties.forEach { property ->
                    batch.put(JSONObject().put("op", "clearClipKeys")
                        .put("clipId", normalizedMutation.clipId).put("property", property))
                }
                normalizedMutation.keyframes.forEach { update ->
                    val command = JSONObject().put("op", "setClipKey")
                        .put("clipId", update.clipId)
                        .put("property", update.property)
                        .put("at", update.at)
                        .put("value", update.value)
                    update.ease?.let { command.put("ease", JSONArray(it)) }
                    batch.put(command)
                }
                normalizedMutation.clipProperties?.let { properties ->
                    batch.put(JSONObject().put("op", "updateClip")
                        .put("clipId", normalizedMutation.clipId)
                        .put("patch", properties.toJsonObject()))
                }
                batch.put(JSONObject().put("op", "setTimelineExtra")
                    .put("key", normalizedMutation.timelineExtraKey)
                    .put("value", normalizedMutation.timelineExtraValue.toJsonValue()))
                active.applyBatch(batch.toString())
            }
            is EditorMutation.ReattachAudio -> applyLegacyPayload(
                active,
                JSONObject().put("op", "reattachAudio").put("clipId", normalizedMutation.clipId),
            )
            is EditorMutation.SetClipRotation -> applyLegacyPayload(
                active,
                JSONObject().put("op", "setClipTransform")
                    .put("clipId", normalizedMutation.clipId)
                    .put("rotation", normalizedMutation.rotationDegrees),
            )
            is EditorMutation.SetClipTransform -> {
                val payload = JSONObject()
                    .put("op", "setClipTransform")
                    .put("clipId", normalizedMutation.clipId)
                normalizedMutation.properties.fields.forEach { (key, value) ->
                    payload.put(key, value.toJsonValue())
                }
                applyLegacyPayload(active, payload, normalizedMutation.gestureId)
            }
            is EditorMutation.SetTimelineExtra -> applyLegacyPayload(
                active,
                JSONObject().put("op", "setTimelineExtra")
                    .put("key", normalizedMutation.key)
                    .put("value", normalizedMutation.value?.toJsonValue() ?: JSONObject.NULL),
            )
            is EditorMutation.EnterCaptions -> withContext(Threads.commands) {
                active.enterCaptions(normalizedMutation.text, normalizedMutation.atMicroseconds)
            }
            is EditorMutation.CutTimelineRange -> withContext(Threads.commands) {
                require(normalizedMutation.startMicroseconds >= 0L && normalizedMutation.endMicroseconds > normalizedMutation.startMicroseconds) {
                    "The selected transcript range is invalid."
                }
                active.cutRange(normalizedMutation.startMicroseconds, normalizedMutation.endMicroseconds)
            }
            is EditorMutation.AddCutoutStroke -> applyLegacyPayload(
                active,
                JSONObject().put("op", "addCutoutStroke")
                    .put("clipId", normalizedMutation.clipId)
                    .put("stroke", JSONObject(normalizedMutation.strokeJson)),
            )
            is EditorMutation.ApplyVideoQualitySettings -> withContext(Threads.commands) {
                val batch = JSONArray()
                    .put(JSONObject().put("op", "updateClip")
                        .put("clipId", normalizedMutation.clipId)
                        .put("patch", JSONObject().put("videoEffects", normalizedMutation.videoEffects.toJsonArray())))
                    .put(JSONObject().put("op", "setTimelineExtra")
                        .put("key", normalizedMutation.timelineExtraKey)
                        .put("value", normalizedMutation.timelineExtraValue.toJsonValue()))
                active.apply(batch.toString(), normalizedMutation.gestureId)
            }
            is EditorMutation.DeleteClips -> executeTimelineMutation(active, normalizedMutation)
            is EditorMutation.RestackClip -> withContext(Threads.commands) {
                active.restack(normalizedMutation.clipId, normalizedMutation.amount)
            }
            is EditorMutation.SetClipBackground -> withContext(Threads.commands) {
                active.setClipBackground(normalizedMutation.clipId, normalizedMutation.backgroundJson)
            }
            is EditorMutation.SetProjectBackground -> withContext(Threads.commands) {
                active.setBackground(normalizedMutation.backgroundJson)
            }
            is EditorMutation.SetClipLoudnessMatch -> withContext(Threads.commands) {
                active.matchLoudness(normalizedMutation.clipId, normalizedMutation.enabled)
            }
            is EditorMutation.AddMediaToMain -> withContext(Threads.commands) {
                val assetIds = normalizedMutation.sourcePaths.map { active.import(it).id }
                active.addToMain(assetIds, normalizedMutation.positionUs)
            }
            is EditorMutation.AddOverlayFromPath -> withContext(Threads.commands) {
                active.addOverlay(active.import(normalizedMutation.sourcePath).id, normalizedMutation.positionUs)
            }
            is EditorMutation.AddAudioFromPath -> withContext(Threads.commands) {
                active.addAudio(active.importSound(normalizedMutation.sourcePath).id, normalizedMutation.positionUs)
            }
            is EditorMutation.AddStickerFromPath -> withContext(Threads.commands) {
                active.addSticker(active.import(normalizedMutation.sourcePath).id, normalizedMutation.positionUs, normalizedMutation.durationUs)
            }
            is EditorMutation.ReplaceClipMedia -> withContext(Threads.commands) {
                active.replaceMedia(normalizedMutation.clipId, normalizedMutation.sourcePath)
            }
            is EditorMutation.ReverseClip -> withContext(Threads.commands) {
                active.reverse(normalizedMutation.clipId)
            }
            is EditorMutation.SetBackgroundImage -> withContext(Threads.commands) {
                val background = JSONObject().put("kind", "image").put("path", normalizedMutation.sourcePath).toString()
                if (normalizedMutation.clipId != null) active.setClipBackground(normalizedMutation.clipId, background)
                else active.setBackground(background)
            }
            is EditorMutation.SetCanvasSize -> withContext(Threads.commands) {
                require(normalizedMutation.width >= 2 && normalizedMutation.height >= 2) {
                    "Canvas dimensions must be at least 2 × 2."
                }
                val resized = active.setCanvas(normalizedMutation.width.toUInt(), normalizedMutation.height.toUInt())
                if (normalizedMutation.reapplyCollageLayout) {
                    active.collage()?.let { active.layCollage(resized, it.ids, it.layout) } ?: resized
                } else {
                    resized
                }
            }
            is EditorMutation.SetCollageLayout -> withContext(Threads.commands) {
                val collage = active.collage() ?: error("This project has no collage layout.")
                active.layCollage(active.view(), collage.ids, normalizedMutation.layout)
            }
            is EditorMutation.ImportCaptions -> withContext(Threads.commands) {
                active.importCaptions(normalizedMutation.contents)
            }
            is EditorMutation.CreateCollageFromPaths -> withContext(Threads.commands) {
                require(normalizedMutation.sourcePaths.isNotEmpty()) { "Choose at least one photo for the collage." }
                val media = normalizedMutation.sourcePaths.take(9).map { active.import(it) }
                var view = active.addToMain(listOf(media.first().id), 0L)
                val clipIds = mutableListOf(
                    view.rows.first { it.kind == RowKind.MAIN }.clips.first().id,
                )
                // Match the existing collage workflow: make the canvas square before placing overlays.
                view = active.setCanvas(1080u, 1080u)
                media.drop(1).forEach { item ->
                    view = active.addOverlay(item.id, 0L)
                    clipIds += view.createdId
                }
                active.layCollage(view, clipIds, 0)
            }
            is EditorMutation.CreateAutoCutFromPaths -> withContext(Threads.commands) {
                require(normalizedMutation.sourcePaths.isNotEmpty()) { "Choose media to make an AutoCut video." }
                val mediaIds = normalizedMutation.sourcePaths.take(20).map { active.import(it).id }
                var view = active.addToMain(mediaIds, 0L)
                val mainOrder = view.rows.first { it.kind == RowKind.MAIN }.clips.map { it.id }
                mainOrder.forEachIndexed { index, clipId ->
                    val clip = view.rows.asSequence().flatMap { it.clips.asSequence() }
                        .firstOrNull { it.id == clipId } ?: return@forEachIndexed
                    // Photos keep a 1.5 s moment; videos alternate between 2.0 s and 1.6 s.
                    val wantedDurationUs = if (clip.kind == "image") {
                        1_500_000L
                    } else if (index % 2 == 0) {
                        2_000_000L
                    } else {
                        1_600_000L
                    }
                    val spareUs = clip.durationUs - wantedDurationUs
                    if (spareUs > 100_000L) {
                        if (clip.kind != "image") {
                            view = active.trim(clipId, true, spareUs / 2)
                        }
                        val current = view.rows.asSequence().flatMap { it.clips.asSequence() }
                            .firstOrNull { it.id == clipId } ?: return@forEachIndexed
                        view = active.trim(clipId, false, -(current.durationUs - wantedDurationUs))
                    }
                }
                val transitionIds = listOf(
                    "concat.dissolve",
                    "concat.zoom-transition",
                    "capcraft.fade-white",
                    "concat.slide",
                    "concat.blur-dissolve",
                    "concat.push",
                )
                val batch = JSONArray()
                view.rows.first { it.kind == RowKind.MAIN }.clips.drop(1).forEachIndexed { index, clip ->
                    batch.put(
                        JSONObject().put("op", "updateClip")
                            .put("clipId", clip.id)
                            .put(
                                "patch",
                                JSONObject().put(
                                    "transitionIn",
                                    JSONObject()
                                        .put("id", transitionIds[index % transitionIds.size])
                                        .put("duration", 0.4),
                                ),
                            ),
                    )
                }
                if (batch.length() > 0) view = active.applyBatch(batch.toString())
                view
            }
            is EditorMutation.AddShape -> withContext(Threads.commands) {
                active.addShape(normalizedMutation.positionUs, normalizedMutation.styleJson, normalizedMutation.name)
            }
            is EditorMutation.AddText -> withContext(Threads.commands) {
                active.addText(normalizedMutation.positionUs, normalizedMutation.durationUs, normalizedMutation.styleJson)
            }
            is EditorMutation.AddLayer -> withContext(Threads.commands) {
                active.addLayer(normalizedMutation.effectId, normalizedMutation.name, normalizedMutation.positionUs, normalizedMutation.durationUs)
            }
            is EditorMutation.MoveClipToOverlay -> withContext(Threads.commands) {
                active.toOverlay(normalizedMutation.clipId)
            }
            is EditorMutation.MoveClipToMain -> withContext(Threads.commands) {
                active.toMain(normalizedMutation.clipId)
            }
            is EditorMutation.ExtractAudio -> withContext(Threads.commands) {
                active.extractAudio(normalizedMutation.clipId)
            }
            is EditorMutation.FreezeClip -> withContext(Threads.commands) {
                active.freeze(normalizedMutation.clipId, normalizedMutation.positionUs)
            }
            is EditorMutation.SetMainClipsFill -> withContext(Threads.commands) {
                val main = legacyTimeline?.rows?.firstOrNull { it.kind == RowKind.MAIN }
                    ?: error("The main track is unavailable.")
                val batch = JSONArray()
                main.clips.forEach { clip ->
                    batch.put(JSONObject().put("op", "setClipTransform")
                        .put("clipId", clip.id)
                        .put("scale", if (normalizedMutation.fill) 1.0 else 1.0))
                }
                if (batch.length() == 0) active.view() else active.applyBatch(batch.toString())
            }
        }
        legacyTimeline = updated
        // Accepted timeline receipts have already updated the canonical mirror atomically.
        // Other legacy mutations still require a full resnapshot and intentionally clear shadow history.
        if (lastTimelineExecutionResult == null) {
            canonicalTimelineBridge?.synchronize(updated.toPresentation())
        }
        mutableState.value = mutableState.value.copy(
            timeline = updated.toPresentation(),
            canUndo = updated.canUndo,
            canRedo = updated.canRedo,
            userMessage = null,
        )
    }

    /**
     * Runs timeline-native work behind a result-bearing adapter. The receipt preserves actual
     * native-created/removed clip IDs for reconciliation; the legacy session still owns history.
     */
    private suspend fun executeTimelineMutation(
        active: MobileSession,
        mutation: EditorMutation,
    ): TimelineView {
        val before = legacyTimeline ?: withContext(Threads.commands) { active.view() }
        // Never let a failed operation leave an older receipt looking like the latest execution.
        lastTimelineExecutionResult = null
        val result = timelineExecutionAdapter.execute(active, before, mutation)
        // Consume a fresh receipt into the canonical mirror as one atomic timeline command.
        // If reconciliation cannot preserve identity/metadata, resnapshot from native state rather
        // than allowing a stale mirror to normalize the next user operation.
        val reconciled = canonicalTimelineBridge?.reconcile(result) == true
        if (!reconciled) canonicalTimelineBridge?.synchronize(result.timeline.toPresentation())
        lastTimelineExecutionResult = result.takeIf { reconciled }
        return result.timeline
    }

    private suspend fun applyLegacyPayload(
        active: MobileSession,
        payload: JSONObject,
        gestureId: String? = null,
    ): TimelineView = withContext(Threads.commands) {
        active.apply(payload.toString(), gestureId)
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
        val active = legacySession ?: return null
        val before = legacyTimeline ?: withContext(Threads.commands) { active.view() }
        val bridge = canonicalTimelineBridge
            ?: LegacyTimelineCommandBridge(before.toPresentation()).also { canonicalTimelineBridge = it }
        return EditorMutationExecutionRequest(
            transactionId = UUID.randomUUID().toString(),
            projectId = bridge.projectId,
            intent = MutationIntent(operationId = operationId, targetIds = targetIds),
            origin = origin,
            historyGroup = MutationHistoryGroup(
                groupId = null,
                boundary = MutationHistoryBoundary.UNMAPPED,
            ),
            revisionsBefore = MutationRevisionRange(
                nativeBefore = before.revision.coerceAtLeast(0L),
                nativeAfter = null,
                canonicalBefore = bridge.canonicalRevision.coerceAtLeast(0L),
                canonicalAfter = null,
            ),
        )
    }

    /** Wraps synchronous coordinator operations without inventing a complete project snapshot. */
    private suspend fun <T> executeCoordinatorMutation(
        operationId: String,
        origin: MutationOrigin,
        targetIds: Set<String> = emptySet(),
        sideEffectKind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind =
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
        action: suspend () -> T,
    ): T {
        val request = newCoordinatorMutationRequest(operationId, origin, targetIds) ?: return action()
        return mutationExecutionBoundary.execute(
            request = request,
            onTransaction = { lastMutationTransaction = it },
        ) {
            val value = action()
            EditorMutationExecutionCompletion(
                value = value,
                nativeRevisionAfter = legacyTimeline?.revision?.coerceAtLeast(0L),
                canonicalRevisionAfter = canonicalTimelineBridge?.canonicalRevision?.coerceAtLeast(0L),
                evidence = MutationStateEvidence.Unavailable(
                    "The operation completed, but the legacy coordinator does not expose a complete project snapshot or a trustworthy resource/asset delta for this operation.",
                ),
                identities = MutationIdentityDelta(
                    evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
                ),
                sideEffects = listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = sideEffectKind,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                    ),
                ),
            )
        }
    }

    /** Starts a callback-driven operation and leaves its transaction open until a terminal callback. */
    private suspend fun beginAsyncMutation(
        operationId: String,
        targetIds: Set<String> = emptySet(),
    ): EditorMutationExecutionRequest {
        val request = newCoordinatorMutationRequest(
            operationId = operationId,
            origin = MutationOrigin.ASYNC_PROCESSING,
            targetIds = targetIds,
        ) ?: error("No editor session is open.")
        activeAsyncMutationRequests[request.transactionId] = request
        mutationExecutionBoundary.begin(request) { lastMutationTransaction = it }
        return request
    }

    private fun completeAsyncMutation(request: EditorMutationExecutionRequest, result: TimelineView?) {
        val wasActive = activeAsyncMutationRequests.remove(request.transactionId) != null
        val cancelled = if (wasActive) null else cancelledAsyncMutationRequests.remove(request.transactionId)
        if (!wasActive && cancelled == null) return

        // Ignore callbacks from a released/replaced editor session; they must not resurrect stale UI.
        if (canonicalTimelineBridge?.projectId != request.projectId || legacySession == null) {
            if (wasActive) {
                mutationExecutionBoundary.fail(
                    request = request,
                    reason = "The editor session changed before the asynchronous result could be accepted.",
                    onTransaction = { lastMutationTransaction = it },
                )
            }
            return
        }

        // Publish even a late result after cancellation so the active editor timeline cannot stay stale.
        result?.let(::publishLegacyTimeline)
        val after = legacyTimeline?.toPresentation()
        val completion = EditorMutationExecutionCompletion(
            value = Unit,
            nativeRevisionAfter = after?.revision?.coerceAtLeast(0L),
            canonicalRevisionAfter = canonicalTimelineBridge?.canonicalRevision?.coerceAtLeast(0L),
            evidence = after?.let {
                MutationStateEvidence.TimelineProjection(
                    beforeRevision = request.revisionsBefore.nativeBefore,
                    afterRevision = it.revision,
                    description = "The asynchronous callback supplied a timeline projection only; project assets, resources, clip-property deltas, and backend side effects are not fully evidenced.",
                )
            } ?: MutationStateEvidence.Unavailable(
                "The asynchronous callback reported completion without returning a timeline snapshot.",
            ),
            identities = MutationIdentityDelta(
                evidenceLevel = MutationIdentityEvidenceLevel.UNAVAILABLE,
            ),
            sideEffects = listOf(
                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                    kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                    status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
                    details = mapOf(
                        "callback" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                            "The callback completed, but the native processing side-effect set was not enumerated.",
                        ),
                    ),
                ),
            ),
        )
        if (wasActive) {
            mutationExecutionBoundary.complete(
                request = request,
                completion = completion,
                onTransaction = { lastMutationTransaction = it },
            )
        } else {
            mutationExecutionBoundary.completePartially(
                request = cancelled ?: request,
                completion = completion,
                reason = "A terminal callback arrived after cancellation; the backend may have committed part or all of the operation.",
                onTransaction = { lastMutationTransaction = it },
            )
        }
    }

    private fun failAsyncMutation(request: EditorMutationExecutionRequest, message: String) {
        if (activeAsyncMutationRequests.remove(request.transactionId) == null) {
            // Preserve the prior Cancelled outcome if the cancellation already closed this request.
            cancelledAsyncMutationRequests.remove(request.transactionId)
            return
        }
        mutationExecutionBoundary.fail(
            request = request,
            reason = message,
            onTransaction = { lastMutationTransaction = it },
        )
    }

    private fun cancelAsyncMutation(
        request: EditorMutationExecutionRequest,
        reason: String?,
    ) {
        if (activeAsyncMutationRequests.remove(request.transactionId) == null) return
        cancelledAsyncMutationRequests[request.transactionId] = request
        if (cancelledAsyncMutationRequests.size > 64) {
            cancelledAsyncMutationRequests.keys.take(16).forEach(cancelledAsyncMutationRequests::remove)
        }
        mutationExecutionBoundary.cancel(
            request = request,
            reason = reason,
            onTransaction = { lastMutationTransaction = it },
        )
    }

    /** A successful native cancel call closes matching pending transactions as cancelled. */
    private fun cancelAsyncMutations(vararg operationIds: String) {
        val accepted = operationIds.toSet()
        activeAsyncMutationRequests.entries.toList().forEach { entry ->
            if (entry.value.intent.operationId !in accepted) return@forEach
            if (activeAsyncMutationRequests.remove(entry.key, entry.value)) {
                cancelledAsyncMutationRequests[entry.key] = entry.value
                if (cancelledAsyncMutationRequests.size > 64) {
                    cancelledAsyncMutationRequests.keys.take(16).forEach(cancelledAsyncMutationRequests::remove)
                }
                mutationExecutionBoundary.cancel(
                    request = entry.value,
                    reason = "The corresponding native cancellation operation completed.",
                    onTransaction = { lastMutationTransaction = it },
                )
            }
        }
    }

    private fun speechMutationListener(
        request: EditorMutationExecutionRequest?,
        callbacks: EditorProcessingCallbacks,
    ): SpeechListener = object : SpeechListener {
        override fun onProgress(fraction: Float, stage: String) = callbacks.onProgress(fraction, stage)
        override fun onDone(result: TimelineView?) {
            if (request != null) completeAsyncMutation(request, result)
            else result?.let(::publishLegacyTimeline)
            callbacks.onCompleted()
        }
        override fun onFailed(message: String) {
            request?.let { failAsyncMutation(it, message) }
            callbacks.onFailed(message)
        }
    }

    private fun trackingMutationListener(
        request: EditorMutationExecutionRequest,
        callbacks: EditorProcessingCallbacks,
        stage: String,
    ): TrackListener = object : TrackListener {
        override fun onProgress(fraction: Float) = callbacks.onProgress(fraction, stage)
        override fun onDone(result: TimelineView) {
            completeAsyncMutation(request, result)
            callbacks.onCompleted()
        }
        override fun onFailed(message: String) {
            failAsyncMutation(request, message)
            callbacks.onFailed(message)
        }
    }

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
        val result = withContext(Threads.commands) {
            val name = if (undo) active.undoName() else active.redoName()
            val updated = if (undo) active.undo() else active.redo()
            name to updated
        }
        legacyTimeline = result.second
        // Native history remains authoritative. Re-snapshotting after native Undo/Redo clears the
        // canonical shadow journal so the two independent history stacks cannot be mistaken as aligned.
        canonicalTimelineBridge?.synchronize(result.second.toPresentation())
        mutableState.value = mutableState.value.copy(
            timeline = result.second.toPresentation(),
            canUndo = result.second.canUndo,
            canRedo = result.second.canRedo,
            userMessage = result.first.takeIf(String::isNotEmpty)?.let {
                (if (undo) "Undo: " else "Redo: ") + it
            },
        )
    }

    /** Reads the legacy playback clock on its owning dispatcher. */
    private suspend fun refreshPlaybackClock(): EditorWorkspaceState =
        withContext(Threads.commands) {
            val current = mutableState.value
            if (!current.isPlaying) return@withContext current

            val end = legacyTimeline?.durationUs ?: 0L
            val position = runCatching { positionUs() }.getOrDefault(current.playheadUs)
            val stillPlaying = runCatching { isPlaying() }.getOrDefault(false)
            val reachedEnd = end > 0L && position >= end
            val next = current.copy(
                playheadUs = if (reachedEnd) end else position,
                isPlaying = stillPlaying && !reachedEnd,
            )
            mutableState.value = next
            if (reachedEnd) runCatching { pause() }
            next
        }

    fun publishLegacyTimeline(value: TimelineView?) {
        legacyTimeline = value
        if (value == null) {
            canonicalTimelineBridge = null
            lastTimelineExecutionResult = null
        }
        else if (canonicalTimelineBridge == null) canonicalTimelineBridge = LegacyTimelineCommandBridge(value.toPresentation())
        else canonicalTimelineBridge?.synchronize(value.toPresentation())
        mutableState.value = mutableState.value.copy(
            timeline = value?.toPresentation(),
            canUndo = value?.canUndo ?: false,
            canRedo = value?.canRedo ?: false,
            isOpen = value != null || legacySession != null,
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

    override fun readCaptionCount(): Int =
        runCatching { legacySession?.captionCount()?.toInt() }.getOrDefault(0)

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

    override suspend fun importMedia(uri: Uri): String =
        executeCoordinatorMutation(
            operationId = "editor.media.importUri",
            origin = MutationOrigin.MEDIA_IMPORT,
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.EXTERNAL_FILE_CREATED,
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
        ) {
            withContext(Threads.commands) {
                val name = Media.displayName(applicationContext.contentResolver, uri)
                require(name.endsWith(".cube", ignoreCase = true)) { "Choose a .cube file" }
                val file = java.io.File(
                    java.io.File(applicationContext.cacheDir, "looks").apply { mkdirs() },
                    Media.safeName(name),
                )
                applicationContext.contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Could not read the file.")
                try {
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
        ) {
            withContext(Threads.commands) { legacyImportLook(sourcePath) }
        }

    override suspend fun removeLook(id: String) {
        executeCoordinatorMutation(
            operationId = "editor.resources.removeLook",
            origin = MutationOrigin.PROJECT_RESOURCE,
            targetIds = setOf(id),
            sideEffectKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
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
                    )
                },
            )
        }
    }

    override suspend fun smoothSlowMotion(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.smoothSlowMotion", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.smoothSlowMotion(clipId, enabled, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Smooth slow motion failed before completion.")
            throw failure
        }
    }

    override suspend fun removeFlicker(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.removeFlicker", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.removeFlicker(clipId, enabled, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Flicker processing failed before completion.")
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
        val request = beginAsyncMutation("editor.async.autoReframe", setOf(clipId))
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
                        completeAsyncMutation(request, result ?: canvasUpdated)
                        callbacks.onCompleted()
                    }

                    override fun onFailed(message: String) {
                        failAsyncMutation(request, message)
                        callbacks.onFailed(message)
                    }
                })
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Auto reframe failed before completion.")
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
        val request = beginAsyncMutation("editor.async.stabilize", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.stabilize(clipId, level.toUInt(), speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Stabilization failed before completion.")
            throw failure
        }
    }

    override suspend fun removeBackground(
        clipId: String,
        enabled: Boolean,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.removeBackground", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.removeBackground(clipId, enabled, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Background removal failed before completion.")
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
        val request = beginAsyncMutation("editor.async.autoCaptions")
        try {
            withContext(Threads.commands) {
                active.autoCaptions(modelId, replaceExisting, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Automatic captions failed before completion.")
            throw failure
        }
    }

    override suspend fun autoLyrics(
        modelId: String,
        replaceExisting: Boolean,
        callbacks: EditorProcessingCallbacks,
    ) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.autoLyrics")
        try {
            withContext(Threads.commands) {
                active.autoLyrics(modelId, replaceExisting, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Automatic lyrics failed before completion.")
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
        val request = beginAsyncMutation("editor.async.speakText")
        try {
            withContext(Threads.commands) {
                active.speakText(text, atMicroseconds, modelId, voiceIndex, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Speech generation failed before completion.")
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
        val request = beginAsyncMutation("editor.async.textToSpeech", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.textToSpeech(clipId, modelId, voiceIndex, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Text-to-speech failed before completion.")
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
        val request = newCoordinatorMutationRequest(
            operationId = "editor.system.downloadSpeechModel",
            origin = MutationOrigin.SYSTEM,
        )
        if (request != null) {
            activeAsyncMutationRequests[request.transactionId] = request
            mutationExecutionBoundary.begin(request) { lastMutationTransaction = it }
        }
        try {
            withContext(Threads.commands) {
                downloadSpeechModel(modelId, family, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            request?.let { cancelAsyncMutation(it, cancelled.message) }
            throw cancelled
        } catch (failure: Exception) {
            request?.let {
                failAsyncMutation(it, failure.message ?: "Speech model download failed before completion.")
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
        val request = beginAsyncMutation("editor.async.enterCaptionsSpoken")
        try {
            withContext(Threads.commands) {
                active.enterCaptionsSpoken(
                    text,
                    atMicroseconds,
                    modelId,
                    selectedVoice,
                    speechMutationListener(request, callbacks),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Spoken captions failed before completion.")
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
        val request = beginAsyncMutation("editor.async.readSmartStrokes", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.readSmartStrokes(clipId, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Smart-stroke processing failed before completion.")
            throw failure
        }
    }

    override suspend fun bodyEffect(clipId: String, kind: String, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.bodyEffect", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.bodyEffect(clipId, kind, speechMutationListener(request, callbacks))
                publishLegacyTimeline(active.view())
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Body effect failed before completion.")
            throw failure
        }
    }

    override suspend fun isolateVoice(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.isolateVoice", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.isolateVoice(clipId, enabled, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Voice isolation failed before completion.")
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
        val request = beginAsyncMutation("editor.async.motionBlur", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.motionBlur(
                    clipId, blur.toUInt(), blend.toUInt(), direction.toUInt(), times.toUInt(),
                    speechMutationListener(request, callbacks),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Motion blur failed before completion.")
            throw failure
        }
    }

    override suspend fun cancelMotionBlur() {
        withContext(Threads.commands) { legacyCancelMotionBlur() }
        cancelAsyncMutations("editor.async.motionBlur")
    }

    override suspend fun enhance(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        val active = legacySession ?: error("No editor session is open.")
        val request = beginAsyncMutation("editor.async.enhance", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.enhance(clipId, enabled, speechMutationListener(request, callbacks))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Enhancement failed before completion.")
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
        val request = beginAsyncMutation("editor.async.track", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.track(clipId, x, y, trackingMutationListener(request, callbacks, "tracking"))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Tracking failed before completion.")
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
        val request = beginAsyncMutation("editor.async.cameraTrack", setOf(clipId))
        try {
            withContext(Threads.commands) {
                active.cameraTrack(clipId, x, y, zoom, trackingMutationListener(request, callbacks, "camera-tracking"))
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            cancelAsyncMutation(request, cancelled.message)
            throw cancelled
        } catch (failure: Exception) {
            failAsyncMutation(request, failure.message ?: "Camera tracking failed before completion.")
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
        withContext(Threads.commands) { runCatching { legacySession?.save() } }
    }

    override suspend fun close() {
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
        withContext(Threads.commands) {
            runCatching { pause() }
            runCatching { clearPlayback() }
            if (empty) runCatching { deleteProject(projectPath) }
            else runCatching { active?.save() }
        }
        mutableState.value = mutableState.value.copy(isOpen = false, isPlaying = false)
    }

    /** Non-suspending ViewModel cleanup; session and native resource destruction stay here. */
    override fun release() {
        runCatching { ownedExportCoordinator?.cancel() }
        ownedExportCoordinator = null
        // Releasing the coordinator is not proof that native work was cancelled or rolled back.
        activeAsyncMutationRequests.values.toList().forEach { request ->
            if (activeAsyncMutationRequests.remove(request.transactionId) != null) {
                mutationExecutionBoundary.fail(
                    request = request,
                    reason = "The editor coordinator was released before a terminal native callback; final side effects are unknown.",
                    onTransaction = { lastMutationTransaction = it },
                )
            }
        }
        cancelledAsyncMutationRequests.clear()
        // Saving after close could recreate a project that close intentionally deleted.
        // Save only while the workspace is still open, but always release native playback/session resources.
        val shouldSave = mutableState.value.isOpen
        ownedLegacySession?.let { owned ->
            if (shouldSave) runCatching { owned.save() }
            runCatching { clearPlayback() }
            runCatching { owned.destroy() }
        }
        ownedLegacySession = null
        released = true
        legacyTimeline = null
        canonicalTimelineBridge = null
        activeAsyncMutationRequests.clear()
        mutableState.value = EditorWorkspaceState()
    }

    private fun TimelineView.toPresentation(): TimelinePresentation =
        TimelinePresentation(
            name = name,
            width = width.toInt(),
            height = height.toInt(),
            fpsNumerator = fpsNum.coerceAtLeast(1L),
            fpsDenominator = fpsDen.coerceAtLeast(1L),
            durationUs = durationUs,
            revision = revision,
            canUndo = canUndo,
            canRedo = canRedo,
            createdId = createdId,
            rows = rows.map { row ->
                TimelineRowPresentation(
                    trackId = row.trackId,
                    kind = row.kind.toPresentationKind(),
                    muted = row.muted,
                    visible = row.visible,
                    allVideos = row.allVideos,
                    clips = row.clips.map { clip ->
                        TimelineClipPresentation(
                            id = clip.id,
                            trackId = clip.trackId,
                            mediaId = clip.mediaId,
                            kind = clip.kind,
                            path = clip.path,
                            name = clip.name,
                            text = clip.text,
                            startUs = clip.startUs,
                            durationUs = clip.durationUs,
                            sourceStartUs = clip.sourceStartUs,
                            mediaDurationUs = clip.mediaDurationUs,
                            speed = clip.speed,
                            curved = clip.curved,
                            volume = clip.volume,
                            fadeInUs = clip.fadeInUs,
                            fadeOutUs = clip.fadeOutUs,
                            keysUs = clip.keysUs,
                            audible = clip.audible,
                            muted = clip.muted,
                            effectId = clip.effectId,
                            transitionId = clip.transitionId,
                            transitionUs = clip.transitionUs,
                            mediaWidth = clip.mediaWidth.toInt(),
                            mediaHeight = clip.mediaHeight.toInt(),
                            json = clip.json,
                        )
                    },
                )
            },
        )

    private fun RowKind.toPresentationKind(): TimelineLaneKind = when (this) {
        RowKind.MAIN -> TimelineLaneKind.MAIN
        RowKind.OVERLAY -> TimelineLaneKind.OVERLAY
        RowKind.AUDIO -> TimelineLaneKind.AUDIO
        RowKind.TEXT -> TimelineLaneKind.TEXT
        RowKind.EFFECT -> TimelineLaneKind.EFFECT
        RowKind.FILTER -> TimelineLaneKind.FILTER
    }
}
