package io.github.artcraftandroid.capcraft.application.editor

import android.net.Uri
import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import kotlinx.coroutines.flow.StateFlow

/**
 * Application-facing editor workspace boundary.
 *
 * Compose observes immutable workspace state and sends intents through this port. The coordinator
 * owns session lifecycle, command serialization, persistence scheduling, and translation between
 * canonical project snapshots and UI presentation. It must not expose MobileSession, TimelineView,
 * native handles, Bitmap, or backend-specific objects.
 *
 * The current ViewModel is wired through a transitional legacy adapter. That adapter is not the
 * replacement engine: it isolates the previous session while typed project/feature commands are
 * migrated behind this contract.
 */
interface EditorCoordinator {
    val state: StateFlow<EditorWorkspaceState>
    val hasActiveSession: Boolean

    suspend fun open(request: OpenEditorWorkspace)
    suspend fun dispatch(intent: EditorIntent)
    suspend fun previewOverlayBoxes(playheadUs: Long): List<PreviewOverlayBoxPresentation>
    fun readTimelineExtra(key: String): String?
    fun readClipJson(clipId: String): String?
    suspend fun sampleClipProperty(clipId: String, property: String, atMicroseconds: Long): Double?
    suspend fun sampleEffectParameter(
        clipId: String,
        effectId: String,
        parameter: String,
        atMicroseconds: Long,
        fallback: Double,
    ): Double?
    fun readCaptionCount(): Int
    fun readCollage(): CollagePresentation?
    fun readProjectFonts(): List<ProjectFontPresentation>
    suspend fun readBackground(clipId: String?): String?
    suspend fun setLinkage(enabled: Boolean)
    suspend fun setMuted(muted: Boolean)
    suspend fun setProxyEnabled(enabled: Boolean)
    suspend fun proxyStatuses(): List<MediaProxyStatusPresentation>
    suspend fun retryProxy(mediaId: String)
    suspend fun cancelProxy(mediaId: String): Boolean
    suspend fun smoothSlowMotion(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun cancelSmoothSlowMotion()
    suspend fun cancelDeflicker()
    suspend fun fontFaces(): List<FontFacePresentation>
    suspend fun packages(kind: String): List<PackagePresentation>
    suspend fun removeFlicker(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun autoReframe(clipId: String, canvasWidth: Int, canvasHeight: Int, callbacks: EditorProcessingCallbacks)
    suspend fun stabilize(clipId: String, level: Int, callbacks: EditorProcessingCallbacks)
    suspend fun cancelStabilize()
    suspend fun detectBeats(clipId: String, dense: Boolean): List<Double>
    suspend fun removeBackground(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun cancelBackground()
    suspend fun bodyEffect(clipId: String, kind: String, callbacks: EditorProcessingCallbacks)
    suspend fun isolateVoice(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun cancelIsolateVoice()
    suspend fun motionBlur(clipId: String, blur: Int, blend: Int, direction: Int, times: Int, callbacks: EditorProcessingCallbacks)
    suspend fun cancelMotionBlur()
    suspend fun enhance(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun cancelEnhance()
    suspend fun autoCaptions(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun autoLyrics(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks)
    suspend fun speakText(text: String, atMicroseconds: Long, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks)
    suspend fun textToSpeech(clipId: String, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks)
    suspend fun cancelSpeech()
    suspend fun speechModels(kind: SpeechModelCatalog): List<SpeechModelPresentation>
    suspend fun availableVoices(): List<VoicePresentation>
    suspend fun downloadSpeechModel(modelId: String, family: String, callbacks: EditorProcessingCallbacks)
    suspend fun enterCaptionsSpoken(text: String, atMicroseconds: Long, modelId: String, voiceId: Int, callbacks: EditorProcessingCallbacks)
    suspend fun transcribe(modelId: String, callbacks: EditorTranscriptCallbacks)
    suspend fun removeTranscriptPauses(minimumSilenceMicroseconds: Long, lines: List<TranscriptLineData>): List<TranscriptLineData>
    suspend fun readSmartStrokes(clipId: String, callbacks: EditorProcessingCallbacks)
    suspend fun track(clipId: String, x: Double, y: Double, callbacks: EditorProcessingCallbacks)
    suspend fun cameraTrack(clipId: String, x: Double, y: Double, zoom: Double, callbacks: EditorProcessingCallbacks)
    suspend fun cancelTracking()
    suspend fun importMedia(uri: Uri): String
    suspend fun importLookFromUri(uri: Uri): String
    suspend fun importLook(sourcePath: String): String
    suspend fun removeLook(id: String)
    suspend fun addFontFromPath(sourcePath: String): String
    suspend fun exportCaptionsSrt(): String
    suspend fun save()
    suspend fun close()

    /** Non-suspending final cleanup invoked when the owning ViewModel is cleared. */
    fun release()
}

/** Opaque request data; path interpretation belongs to the application/platform adapter. */
data class CollagePresentation(val ids: List<String>, val layout: Int)
data class ProjectFontPresentation(val family: String, val path: String)
data class MediaProxyStatusPresentation(
    val mediaId: String,
    val name: String,
    val state: String,
    val detail: String? = null,
)
data class FontFacePresentation(val family: String, val path: String)
data class PackageParameterPresentation(
    val key: String,
    val label: String,
    val min: Double,
    val max: Double,
    val step: Double,
    val default: Double,
    val kind: String = "float",
    val group: String = "",
    val unit: String = "",
    val animate: Boolean = false,
    val values: List<Double> = emptyList(),
    val labels: List<String> = emptyList(),
)
data class PackagePresentation(
    val id: String,
    val name: String,
    val category: String,
    val intensity: String,
    val params: List<PackageParameterPresentation>,
)

data class OpenEditorWorkspace(
    val projectLocation: String,
    val incomingMedia: List<String> = emptyList(),
    val initialTool: String? = null,
)

/** Immutable state rendered by the editor UI. */
data class EditorWorkspaceState(
    val isOpen: Boolean = false,
    val timeline: TimelinePresentation? = null,
    val playheadUs: Long = 0L,
    val isPlaying: Boolean = false,
    val selectedClipId: String? = null,
    val overlayBoxes: List<PreviewOverlayBoxPresentation> = emptyList(),
    val busyMessage: String? = null,
    val userMessage: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
)

/**
 * JSON-compatible immutable values used by command contracts. Platform JSON types stay in adapters.
 */
sealed interface EditorValue {
    data class ObjectValue(val fields: Map<String, EditorValue>) : EditorValue
    data class ArrayValue(val items: List<EditorValue>) : EditorValue
    data class StringValue(val value: String) : EditorValue
    data class NumberValue(val value: Double) : EditorValue
    data class BooleanValue(val value: Boolean) : EditorValue
    data object NullValue : EditorValue
}

/** Typed editor mutations accepted by the application coordinator. */
data class SpeechModelCatalog(val value: String) {
    companion object {
        val CAPTIONS = SpeechModelCatalog("captions")
        val VOICE = SpeechModelCatalog("voice")
    }
}

data class SpeechModelPresentation(
    val id: String,
    val family: String,
    val label: String,
    val downloaded: Boolean,
    val sizeBytes: Long,
)

data class VoicePresentation(val id: Int, val name: String, val family: String)

data class TranscriptLineData(val startUs: Long, val endUs: Long, val text: String)

interface EditorTranscriptCallbacks {
    fun onProgress(fraction: Float, stage: String)
    fun onCompleted(lines: List<TranscriptLineData>)
    fun onFailed(message: String)
}

/** UI-neutral callbacks for asynchronous editor processing operations. */
interface EditorProcessingCallbacks {
    fun onProgress(fraction: Float, stage: String)
    fun onCompleted()
    fun onFailed(message: String)
}

sealed interface EditorMutation {
    data class UpdateClipProperties(
        val clipId: String,
        val properties: EditorValue.ObjectValue,
        val gestureId: String? = null,
    ) : EditorMutation

    data class SetTrackMuted(val trackId: String, val muted: Boolean) : EditorMutation
    data class DeleteClips(val clipIds: List<String>) : EditorMutation
    data class RestackClip(val clipId: String, val amount: Int) : EditorMutation
    data class SetClipBackground(val clipId: String, val backgroundJson: String) : EditorMutation
    data class SetProjectBackground(val backgroundJson: String) : EditorMutation
    data class SetClipLoudnessMatch(val clipId: String, val enabled: Boolean) : EditorMutation
    data class EnterCaptions(val text: String, val atMicroseconds: Long) : EditorMutation
    data class CutTimelineRange(val startMicroseconds: Long, val endMicroseconds: Long) : EditorMutation
    data class AddCutoutStroke(val clipId: String, val strokeJson: String) : EditorMutation
    data class ApplyVideoQualitySettings(
        val clipId: String,
        val videoEffects: EditorValue.ArrayValue,
        val timelineExtraKey: String,
        val timelineExtraValue: EditorValue,
        val gestureId: String? = null,
    ) : EditorMutation
    data class UpdateClipPropertiesBatch(val updates: List<ClipPropertiesUpdate>) : EditorMutation
    data class SetClipKeyframes(val updates: List<ClipKeyframeUpdate>, val gestureId: String? = null) : EditorMutation
    data class ClearClipKeyframes(
        val clipId: String,
        val property: String,
        val at: Double? = null,
        val gestureId: String? = null,
    ) : EditorMutation
    data class SetEffectKeyframes(
        val updates: List<EffectParameterKeyframeUpdate>,
        val gestureId: String? = null,
    ) : EditorMutation
    data class SplitClips(val clipIds: List<String>, val atMicroseconds: Long) : EditorMutation
    data class DuplicateClip(val clipId: String) : EditorMutation
    data class TrimClip(val clipId: String, val leadingEdge: Boolean, val deltaMicroseconds: Long) : EditorMutation
    data class ReorderMainClip(val clipId: String, val targetIndex: Int) : EditorMutation
    data class MoveClip(val clipId: String, val trackId: String, val startMicroseconds: Long) : EditorMutation
    data class ArrangeClip(val clipId: String, val targetClipId: String, val above: Boolean) : EditorMutation
    data class SetLayerReach(val clipId: String, val everyVideo: Boolean) : EditorMutation
    data class ToggleClipKeyframe(val clipId: String, val atMicroseconds: Long) : EditorMutation
    data class SetLastingText(val clipId: String) : EditorMutation
    data class AutoSplitText(val clipId: String) : EditorMutation
    data class SetClipSpeed(val clipId: String, val speed: Double, val gestureId: String? = null) : EditorMutation
    data class SetClipSpeedCurve(val clipId: String, val curve: EditorValue, val gestureId: String? = null) : EditorMutation
    data class ApplyClipAnimation(
        val clipId: String,
        val clearKeyProperties: List<String>,
        val keyframes: List<ClipKeyframeUpdate>,
        val clipProperties: EditorValue.ObjectValue?,
        val timelineExtraKey: String,
        val timelineExtraValue: EditorValue,
    ) : EditorMutation
    data class ReattachAudio(val clipId: String) : EditorMutation
    data class SetClipRotation(val clipId: String, val rotationDegrees: Double) : EditorMutation
    /** Applies one or more transform properties using the engine's transform-specific operation. */
    data class SetClipTransform(
        val clipId: String,
        val properties: EditorValue.ObjectValue,
        val gestureId: String? = null,
    ) : EditorMutation
    data class SetTimelineExtra(val key: String, val value: EditorValue?) : EditorMutation

    data class AddMediaToMain(val sourcePaths: List<String>, val positionUs: Long) : EditorMutation
    data class AddOverlayFromPath(val sourcePath: String, val positionUs: Long) : EditorMutation
    data class AddAudioFromPath(val sourcePath: String, val positionUs: Long) : EditorMutation
    data class AddStickerFromPath(val sourcePath: String, val positionUs: Long, val durationUs: Long) : EditorMutation
    data class ReplaceClipMedia(val clipId: String, val sourcePath: String) : EditorMutation
    data class ReverseClip(val clipId: String) : EditorMutation
    data class SetBackgroundImage(val clipId: String?, val sourcePath: String) : EditorMutation
    data class SetCanvasSize(val width: Int, val height: Int, val reapplyCollageLayout: Boolean = false) : EditorMutation
    data class SetCollageLayout(val layout: Int) : EditorMutation
    data class ImportCaptions(val contents: String) : EditorMutation
    /** Creates a layout-driven collage from prepared project-local media paths. */
    data class CreateCollageFromPaths(val sourcePaths: List<String>) : EditorMutation
    data class AddShape(val positionUs: Long, val styleJson: String, val name: String, val durationUs: Long = 3_000_000L) : EditorMutation
    data class AddText(val positionUs: Long, val durationUs: Long, val styleJson: String) : EditorMutation
    data class AddLayer(val effectId: String, val name: String, val positionUs: Long, val durationUs: Long) : EditorMutation
    data class MoveClipToOverlay(val clipId: String) : EditorMutation
    data class MoveClipToMain(val clipId: String) : EditorMutation
    data class ExtractAudio(val clipId: String) : EditorMutation
    data class FreezeClip(val clipId: String, val positionUs: Long) : EditorMutation
    data class SetMainClipsFill(val fill: Boolean) : EditorMutation
    /** Builds an AutoCut sequence, trims its source clips, and applies alternating transitions. */
    data class CreateAutoCutFromPaths(val sourcePaths: List<String>) : EditorMutation
}

data class ClipPropertiesUpdate(val clipId: String, val properties: EditorValue.ObjectValue)

data class ClipKeyframeUpdate(
    val clipId: String,
    val property: String,
    val at: Double,
    val value: Double,
    val ease: List<Double>? = null,
)

data class EffectParameterKeyframeUpdate(
    val clipId: String,
    val effectId: String,
    val parameter: String,
    val at: Double,
    val value: Double? = null,
    val ease: List<Double>? = null,
    val clearAll: Boolean = false,
)

/**
 * UI intents are deliberately semantic rather than backend JSON. Feature phases will extend this
 * sealed hierarchy with typed operations as the canonical command model is implemented.
 */
sealed interface EditorIntent {
    data class Seek(val positionUs: Long) : EditorIntent
    data object Play : EditorIntent
    data object Pause : EditorIntent
    data object Undo : EditorIntent
    data object Redo : EditorIntent
    data class SelectClip(val clipId: String?) : EditorIntent
    data object Save : EditorIntent
    data object PlaybackTick : EditorIntent
    data class ApplyMutation(val mutation: EditorMutation) : EditorIntent
    data class BeginGesture(val gestureId: String) : EditorIntent {
        init { require(gestureId.isNotBlank()) }
    }
    data class EndGesture(
        val gestureId: String? = null,
        val closeNative: Boolean = true,
        val cancelled: Boolean = false,
    ) : EditorIntent
}
