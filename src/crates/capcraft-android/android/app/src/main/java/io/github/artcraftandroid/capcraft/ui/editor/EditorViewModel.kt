package io.github.artcraftandroid.capcraft.ui.editor

import android.app.Application
import android.net.Uri
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.capcraft.CapCraftApplication
import io.github.artcraftandroid.capcraft.application.editor.EditorIntent
import io.github.artcraftandroid.capcraft.application.editor.MediaProxyStatusPresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorProcessingCallbacks
import io.github.artcraftandroid.capcraft.application.editor.EditorTranscriptCallbacks
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelCatalog
import io.github.artcraftandroid.capcraft.application.editor.SpeechModelPresentation
import io.github.artcraftandroid.capcraft.application.editor.VoicePresentation
import io.github.artcraftandroid.capcraft.application.editor.TranscriptLineData
import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.editorUserMessage
import io.github.artcraftandroid.capcraft.application.editor.EditorValue
import io.github.artcraftandroid.capcraft.application.editor.ClipKeyframeUpdate
import io.github.artcraftandroid.capcraft.application.editor.EffectParameterKeyframeUpdate
import io.github.artcraftandroid.capcraft.application.editor.ClipPropertiesUpdate
import io.github.artcraftandroid.capcraft.application.editor.OpenEditorWorkspace
import io.github.artcraftandroid.capcraft.application.export.ExportCallbacks
import io.github.artcraftandroid.capcraft.application.export.ExportDimensions
import io.github.artcraftandroid.capcraft.application.export.ExportRunRequest
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator
import io.github.artcraftandroid.capcraft.application.preview.PreviewQuality
import io.github.artcraftandroid.capcraft.application.diagnostics.PerformanceDiagnosticsPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation
import io.github.artcraftandroid.capcraft.application.preview.PreviewMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject

/** Which tools the bottom bar shows. */
sealed interface DockLevel {
    /** Nothing selected: the top level. */
    data object Root : DockLevel
    /** A group of the top level opened (Audio, Text, Effects...). */
    data class Group(val id: String) : DockLevel
}

/** A tool panel over the timeline. */
sealed interface Panel {
    /** Normal speed, or the speed curves. */
    data class Speed(val curve: Boolean = false) : Panel
    data object Volume : Panel
    data object Opacity : Panel
    data object Ratio : Panel
    /** The canvas background: 0 colour, 1 picture, 2 blur. */
    data class Background(val tab: Int = 0) : Panel
    data class Packages(val kind: String, val target: Target) : Panel
    data object Adjust : Panel
    /** The text panel on [clipId] (a new title when null), opening on tab [tab] (3, Styles, by default). */
    data class Text(val clipId: String?, val tab: Int = 3) : Panel
    data class Transition(val clipId: String) : Panel
    data object Fade : Panel
    data object Animation : Panel
    data object Crop : Panel
    data object Stickers : Panel
    data object Voiceover : Panel
    data object SoundFx : Panel
    data object Transcript : Panel
    data object Draw : Panel
    data object Tracking : Panel
    data object Enhance : Panel
    data object Quality : Panel
    data object Captions : Panel
    data class Speech(val clipId: String?) : Panel
    data object RemoveBg : Panel
    data object Chroma : Panel
    data object Blend : Panel
    data object Mask : Panel
    data object Basic : Panel
    data object Sounds : Panel
    data object CameraTracking : Panel
    data object MotionBlur : Panel
    data object BodyEffects : Panel
    data object IsolateVoice : Panel
    data object AutoReframe : Panel
    data object Retouch : Panel
    data object CustomCutout : Panel
    data object ShapeStyle : Panel
    data object CaptionTemplates : Panel
    data object Collage : Panel
    data object Relight : Panel
    data object Lyrics : Panel
    data object Graphs : Panel
    data object Layer : Panel
    /** What an effect on the timeline treats: the main track alone, or every picture. */
    data object EffectObject : Panel
    /** An effect's own settings on the timeline. */
    data object LayerAdjust : Panel
    /** A script typed in, a caption a line, read aloud or not. */
    data object EnterCaptions : Panel
    data object BatchEdit : Panel
    data object Beats : Panel
    data object Stabilize : Panel

    /** What a package picker applies to. */
    enum class Target { Clip, Layer }
}

/** Where the timeline keeps beat marks, by media id. */
private const val BEATS = "capcraftBeats"

/** The app's settings file, and the linkage switch in it. */
private const val SETTINGS = "capcraft-settings"
private const val LINKAGE_KEY = "linkage"
private const val PROXY_ENABLED_KEY = "playbackProxiesEnabled"
private const val PREVIEW_QUALITY_KEY = "interactivePreviewQuality"

/** Where the timeline keeps its linkage note (the bridge's `LINKAGE`). */
private const val LINKAGE_EXTRA = "capcraftLinkage"

/** The file in a project's folder that marks it a photo project. */
const val PHOTO_MARK = "photo.txt"

class EditorViewModel(app: Application, val path: String) : AndroidViewModel(app) {
    private val appSettings = app.getSharedPreferences(SETTINGS, Application.MODE_PRIVATE)

    /** Playback proxies are enabled by default for large source media; the choice persists locally. */
    var proxyEnabled by mutableStateOf(appSettings.getBoolean(PROXY_ENABLED_KEY, true))
        private set

    /** Interactive frame resolution is independent from export and persists on this device. */
    var previewQuality by mutableStateOf(
        PreviewQuality.fromStorage(appSettings.getString(PREVIEW_QUALITY_KEY, PreviewQuality.MAX.name)),
    )
        private set

    /** Recoverable preview failure shown over the last valid frame. */
    var previewError by mutableStateOf<String?>(null)
        private set

    /** Incremented to explicitly re-request the current playhead frame after a recoverable failure. */
    var previewRetryToken by mutableLongStateOf(0L)
        private set

    private val previewRequestSequence = AtomicLong(0L)

    var previewDiagnostics by mutableStateOf<PerformanceDiagnosticsPresentation?>(null)
        private set

    fun refreshPreviewDiagnostics() {
        previewDiagnostics = runCatching {
            (getApplication<Application>() as CapCraftApplication).performanceDiagnostics.snapshot()
        }.getOrNull()
        if (previewDiagnostics == null) message = "Preview diagnostics are unavailable."
    }

    fun dismissPreviewDiagnostics() {
        previewDiagnostics = null
    }

    var proxyStatuses by mutableStateOf<List<MediaProxyStatusPresentation>>(emptyList())
        private set

    val proxySummary: String
        get() {
            if (!proxyEnabled) return "Proxies off"
            val needed = proxyStatuses.filter { it.state != "notNeeded" && it.state != "disabled" }
            val ready = needed.count { it.state == "ready" }
            val busy = needed.count { it.state == "queued" || it.state == "generating" }
            val failed = needed.count { it.state == "failed" }
            val cancelled = needed.count { it.state == "cancelled" }
            return when {
                needed.isEmpty() -> "Proxy on"
                failed > 0 -> "$failed proxy error"
                busy > 0 -> "Preparing $busy"
                cancelled > 0 -> "$cancelled proxy cancelled"
                ready > 0 -> "$ready proxy ready"
                else -> "Proxy on"
            }
        }

    var timeline: TimelineView? by mutableStateOf(null)
        private set

    /** The configured workspace is the sole owner of the project's native session. */
    private val editorWorkspace = (app as CapCraftApplication).createEditorWorkspace(path)
    private val editorCoordinator = editorWorkspace.editor
    private val previewCoordinator: PreviewCoordinator = editorWorkspace.preview

    val hasOpenSession: Boolean
        get() = editorCoordinator.hasActiveSession

    suspend fun readPreviewOverlayBoxes(
        atMicroseconds: Long,
    ): List<PreviewOverlayBoxPresentation> = editorCoordinator.previewOverlayBoxes(atMicroseconds)

    suspend fun readClipTransform(
        clipId: String,
        atMicroseconds: Long,
    ): PreviewOverlayBoxPresentation? =
        editorCoordinator.previewOverlayBoxes(atMicroseconds).firstOrNull { it.clipId == clipId }

    suspend fun readBackgroundJson(clipId: String?): String? =
        editorCoordinator.readBackground(clipId)

    /** Per-project metadata reads stay behind the application coordinator. */
    fun readTimelineExtra(key: String): String? =
        runCatching { editorCoordinator.readTimelineExtra(key) }.getOrNull()

    /** Caption count is a read-model query, not a UI-facing native session call. */
    fun readCaptionCount(): Int =
        runCatching { editorCoordinator.readCaptionCount() }.getOrDefault(0)


    suspend fun renderPreviewFrame(
        atMicroseconds: Long,
        width: Int,
        height: Int,
        motion: PreviewMotion,
        reusableBitmap: Bitmap? = null,
    ): Bitmap? {
        val request = previewRequestSequence.incrementAndGet()
        return try {
            val bitmap = previewCoordinator.renderFrame(
                atMicroseconds = atMicroseconds,
                width = width,
                height = height,
                motion = motion,
                reusableBitmap = reusableBitmap,
            )
            if (previewRequestSequence.get() == request) {
                previewError = if (bitmap == null) "The preview frame could not be rendered. Try again or lower preview quality." else null
            }
            bitmap
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (previewRequestSequence.get() == request) {
                previewError = failure.editorUserMessage.takeIf(String::isNotBlank)
                    ?: "The preview frame could not be rendered. Try again or lower preview quality."
            }
            null
        }
    }

    fun updatePreviewQuality(quality: PreviewQuality) {
        if (previewQuality == quality) return
        previewQuality = quality
        appSettings.edit().putString(PREVIEW_QUALITY_KEY, quality.name).apply()
        previewError = null
    }

    fun retryPreview() {
        previewError = null
        previewRetryToken += 1L
    }

    /** Feeds playback drops into the same process-local diagnostics as frame timings. */
    fun recordPreviewSkippedFrames(count: Long) {
        previewCoordinator.recordSkippedFrames(count)
    }

    suspend fun renderMediaPreviewFrame(
        atMicroseconds: Long,
        mediaId: String,
        width: Int,
        height: Int,
    ): Bitmap? = previewCoordinator.renderMediaFrame(atMicroseconds, mediaId, width, height)

    /** Reads media analysis through the configured thumbnail port, not a UI/native helper. */
    suspend fun readAutoAdjustments(
        sourcePath: String,
        atMicroseconds: Long,
        width: Int,
    ): Map<String, Int>? =
        (getApplication<Application>() as CapCraftApplication)
            .thumbnailCoordinator
            .autoAdjustments(sourcePath, atMicroseconds, width)

    /** Loads immutable font-face metadata through the application coordinator. */
    suspend fun fontFaces() = editorCoordinator.fontFaces()

    /** Loads effect/filter package metadata through the application coordinator. */
    suspend fun packages(kind: String) = editorCoordinator.packages(kind)


    suspend fun saveCoverFrame(atMicroseconds: Long, width: Int, height: Int) {
        previewCoordinator.saveCover(path, atMicroseconds, width, height)
    }

    /** Saves a user-selected Bitmap through the same preview/cover persistence port. */
    suspend fun saveCoverBitmap(bitmap: Bitmap) {
        previewCoordinator.saveCoverBitmap(path, bitmap)
    }

    /** Export configuration and execution stay behind the workspace export port. */
    fun exportOutputDimensions(canvasWidth: Int, canvasHeight: Int, resolution: Int): ExportDimensions =
        editorWorkspace.export.outputDimensions(canvasWidth, canvasHeight, resolution)

    fun suggestedExportBitrateKbps(width: Int, height: Int, framesPerSecond: Int): Int =
        editorWorkspace.export.suggestedBitrateKbps(width, height, framesPerSecond)

    suspend fun renderExportStillFrame(atMicroseconds: Long, width: Int, height: Int): Bitmap? =
        editorWorkspace.export.renderStillFrame(atMicroseconds, width, height)

    suspend fun startExport(request: ExportRunRequest, callbacks: ExportCallbacks) {
        editorWorkspace.export.start(request, callbacks)
    }

    fun cancelExport() {
        editorWorkspace.export.cancel()
    }

    /**
     * Async editor feature calls are exposed as semantic ViewModel actions. Native listener types,
     * session ownership, and cancellation correlation stay inside the coordinator adapter.
     */
    private fun runProcessing(
        callbacks: EditorProcessingCallbacks,
        operation: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            runCatching { operation() }.onFailure { callbacks.onFailed(it.editorUserMessage) }
        }
    }

    fun loadSpeechModels(kind: SpeechModelCatalog, onFailed: (String) -> Unit = { message = it }, onLoaded: (List<SpeechModelPresentation>) -> Unit) {
        viewModelScope.launch {
            runCatching { editorCoordinator.speechModels(kind) }
                .onSuccess(onLoaded)
                .onFailure { onFailed(it.editorUserMessage) }
        }
    }

    fun loadAvailableVoices(onFailed: (String) -> Unit = { message = it }, onLoaded: (List<VoicePresentation>) -> Unit) {
        viewModelScope.launch {
            runCatching { editorCoordinator.availableVoices() }
                .onSuccess(onLoaded)
                .onFailure { onFailed(it.editorUserMessage) }
        }
    }

    fun downloadSpeechModel(modelId: String, family: String, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.downloadSpeechModel(modelId, family, callbacks) }

    fun runAutoCaptions(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.autoCaptions(modelId, replaceExisting, callbacks) }

    fun runAutoLyrics(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.autoLyrics(modelId, replaceExisting, callbacks) }

    fun runAutoReframe(clipId: String, canvasWidth: Int, canvasHeight: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.autoReframe(clipId, canvasWidth, canvasHeight, callbacks) }

    fun runBodyEffect(clipId: String, kind: String, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.bodyEffect(clipId, kind, callbacks) }

    fun runBackgroundRemoval(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.removeBackground(clipId, enabled, callbacks) }

    fun runEnhance(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.enhance(clipId, enabled, callbacks) }

    fun runVoiceIsolation(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.isolateVoice(clipId, enabled, callbacks) }

    fun runMotionBlur(clipId: String, blur: Int, blend: Int, direction: Int, times: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.motionBlur(clipId, blur, blend, direction, times, callbacks) }

    fun runStabilize(clipId: String, level: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.stabilize(clipId, level, callbacks) }

    fun runTracking(clipId: String, x: Double, y: Double, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.track(clipId, x, y, callbacks) }

    fun runCameraTracking(clipId: String, x: Double, y: Double, zoom: Double, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.cameraTrack(clipId, x, y, zoom, callbacks) }

    fun runSmartStrokeRead(clipId: String, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.readSmartStrokes(clipId, callbacks) }

    fun runSmoothSlowMotion(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.smoothSlowMotion(clipId, enabled, callbacks) }

    fun runRemoveFlicker(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.removeFlicker(clipId, enabled, callbacks) }

    fun runSpeakText(text: String, atMicroseconds: Long, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.speakText(text, atMicroseconds, modelId, voiceIndex, callbacks) }

    fun runTextToSpeech(clipId: String, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.textToSpeech(clipId, modelId, voiceIndex, callbacks) }

    fun runEnterCaptionsSpoken(text: String, atMicroseconds: Long, modelId: String, voiceId: Int, callbacks: EditorProcessingCallbacks) =
        runProcessing(callbacks) { editorCoordinator.enterCaptionsSpoken(text, atMicroseconds, modelId, voiceId, callbacks) }

    fun addEnteredCaptions(text: String, atMicroseconds: Long) {
        dispatchMutation(EditorMutation.EnterCaptions(text, atMicroseconds))
    }

    fun runTranscription(modelId: String, callbacks: EditorTranscriptCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.transcribe(modelId, callbacks) }
                .onFailure { callbacks.onFailed(it.editorUserMessage) }
        }
    }

    fun cancelSpeechProcessing() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelSpeech() }.onFailure(::fail) }
    }
    fun cancelBackgroundRemoval() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelBackground() }.onFailure(::fail) }
    }
    fun cancelVoiceIsolation() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelIsolateVoice() }.onFailure(::fail) }
    }
    fun cancelMotionBlurProcessing() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelMotionBlur() }.onFailure(::fail) }
    }
    fun cancelEnhancement() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelEnhance() }.onFailure(::fail) }
    }
    fun cancelStabilization() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelStabilize() }.onFailure(::fail) }
    }
    fun cancelTrackingProcessing() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelTracking() }.onFailure(::fail) }
    }
    fun cancelSmoothSlowMotionProcessing() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelSmoothSlowMotion() }.onFailure(::fail) }
    }
    fun cancelFlickerRemoval() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelDeflicker() }.onFailure(::fail) }
    }

    fun findBeats(clipId: String, dense: Boolean, onFound: (List<Double>?) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { editorCoordinator.detectBeats(clipId, dense) }
            onFound(result.getOrNull())
            result.exceptionOrNull()?.let { fail(it) }
        }
    }

    fun cutTranscriptRange(startUs: Long, endUs: Long) {
        dispatchMutation(EditorMutation.CutTimelineRange(startUs, endUs))
    }

    fun removeTranscriptPauses(minimumSilenceUs: Long, lines: List<TranscriptLineData>) {
        viewModelScope.launch {
            runCatching { editorCoordinator.removeTranscriptPauses(minimumSilenceUs, lines) }
                .onSuccess { transcript = it }
                .onFailure(::fail)
        }
    }

    fun currentCollage(): io.github.artcraftandroid.capcraft.application.editor.CollagePresentation? =
        editorCoordinator.readCollage()

    fun currentProjectFonts(): List<io.github.artcraftandroid.capcraft.application.editor.ProjectFontPresentation> =
        editorCoordinator.readProjectFonts()

    fun setCollageLayout(layout: Int) {
        dispatchMutation(EditorMutation.SetCollageLayout(layout))
    }

    /** The time under the playhead, in microseconds. */
    var playhead by mutableLongStateOf(0L)
    var playing by mutableStateOf(false)
        private set
    var selected: String? by mutableStateOf(null)
    var dock: List<DockLevel> by mutableStateOf(listOf(DockLevel.Root))
    /** The second level a selected clip's tool opened in the bottom bar ("speed", "transform"), or none. */
    var clipLevel: String? by mutableStateOf(null)

    /**
     * Linkage: what sits over a main clip follows it along the main track. The switch is the same for
     * every project and kept on the phone; the engine is told at once.
     */
    var linkageOn by mutableStateOf(
        app.getSharedPreferences(SETTINGS, android.content.Context.MODE_PRIVATE).getBoolean(LINKAGE_KEY, true),
    )
        private set

    fun toggleLinkage() {
        val on = !linkageOn
        linkageOn = on
        getApplication<Application>().getSharedPreferences(SETTINGS, android.content.Context.MODE_PRIVATE).edit().putBoolean(LINKAGE_KEY, on).apply()
        viewModelScope.launch {
            runCatching { editorCoordinator.setLinkage(on) }.onFailure(::fail)
        }
        message = if (on) "Elements follow the main track" else "Elements stay where they are"
    }
    var panel: Panel? by mutableStateOf(null)
    var message: String? by mutableStateOf(null)
    /** A long operation in progress, shown over the editor ("Importing"). */
    var busy: String? by mutableStateOf(null)
    var fullscreen by mutableStateOf(false)
    /** The cover editor is open. */
    var editingCover by mutableStateOf(false)
    /** The time the cover was chosen at (the first frame until one is), kept beside the project. */
    var coverAt by mutableLongStateOf(
        runCatching { java.io.File(path, "cover-time.txt").readText().trim().toLong() }.getOrDefault(0L),
    )
    /** How tall the timeline is drawn: panels cover it and the bottom bar. */
    var timelineHeight by mutableStateOf(EditorMetrics.TimelineHeight)
    /** The height the preview, the play bar and the timeline share, under the top bar. */
    var areaHeight by mutableStateOf(androidx.compose.ui.unit.Dp(0f))
    /** While set, a tap on the preview picks a colour (RGB) for it instead of selecting. */
    var pickColor: ((Int) -> Unit)? by mutableStateOf(null)
    /** The last frame the preview showed, for picking colours from. */
    @Volatile var lastFrame: android.graphics.Bitmap? = null

    private var saveJob: Job? = null

    /**
     * Preserves invocation order for pointer begin, mutation updates, and end/cancel. Without one
     * queue, independent ViewModel coroutines could let END overtake the final slider update.
     */
    private val editorIntentDispatchMutex = Mutex()

    private suspend fun dispatchEditorIntent(intent: EditorIntent) {
        editorIntentDispatchMutex.withLock {
            editorCoordinator.dispatch(intent)
        }
    }

    /** Stable identity for each active UI gesture label until its release boundary. */
    private val activeGestureIds = mutableMapOf<String, String>()

    private fun gestureTransactionId(label: String): String =
        activeGestureIds.getOrPut(label) {
            java.util.UUID.randomUUID().toString().also(::dispatchGestureBegin)
        }


    fun open(incoming: List<Uri>, then: String? = null) {
        if (editorCoordinator.hasActiveSession) return
        viewModelScope.launch {
            val opened = runCatching { editorCoordinator.open(OpenEditorWorkspace(path)) }
            opened.onFailure { fail(it); return@launch }
            runCatching { editorCoordinator.setProxyEnabled(proxyEnabled) }
                .onFailure { fail(it) }
            refreshProxyStatuses()
            runCatching { editorCoordinator.setLinkage(linkageOn) }.onFailure(::fail)
            // A photo project opened again exports a picture, as it did when it was made.
            if (java.io.File(path, PHOTO_MARK).exists()) {
                photoTab = true
                exportPhoto = true
                exportGif = false
            }
            when {
                incoming.isEmpty() -> {}
                then == "collage" -> startCollage(incoming)
                then == "autocut" -> startAutoCut(incoming)
                else -> addToMain(incoming, atEnd = true) { openTool(then) }
            }
        }
    }

    /**
     * A collage of [uris] (the first nine): the frame square, the first on the main track and the rest
     * over it from the start, each cropped into a cell of the first layout, with Layout open. All
     * photos, it exports a photo.
     */
    private fun startCollage(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Importing"
            val result = runCatching {
                uris.take(9).map { uri -> editorCoordinator.importMedia(uri) }
            }
            result.onSuccess { sourcePaths ->
                dispatchMutation(
                    EditorMutation.CreateCollageFromPaths(sourcePaths),
                    onApplied = { view ->
                        busy = null
                        if (view.rows.flatMap { it.clips }.all { it.kind == "image" }) {
                            markPhoto()
                            exportPhoto = true
                            exportGif = false
                        }
                        panel = Panel.Collage
                    },
                    onFailed = { busy = null },
                )
            }.onFailure { busy = null; fail(it) }
        }
    }

    /** Marks this project a photo project, for the Projects list's Photo shelf and its icon. */
    private fun markPhoto() {
        photoTab = true
        runCatching { java.io.File(path, PHOTO_MARK).writeText("photo") }
    }

    /**
     * AutoCut: [uris] (the first twenty) cut into a short video - each video's middle two seconds,
     * or a second and a half of a photo, one after another on the main track, a short transition
     * of a different kind into each.
     */
    private fun startAutoCut(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Making your video"
            val result = runCatching {
                uris.take(20).map { uri -> editorCoordinator.importMedia(uri) }
            }
            result.onSuccess { sourcePaths ->
                dispatchMutation(
                    EditorMutation.CreateAutoCutFromPaths(sourcePaths),
                    onApplied = {
                        busy = null
                        message = "Your video is ready - change anything you like"
                    },
                    onFailed = { busy = null },
                )
            }.onFailure { busy = null; fail(it) }
        }
    }

    /** The frame shaped to the photo at the playhead, the longer side at 1920, and the export a picture. */
    private fun photoFrame() {
        markPhoto()
        exportPhoto = true
        exportGif = false
        mainClipAtPlayhead()?.let { c ->
            val w = c.mediaWidth.toInt()
            val h = c.mediaHeight.toInt()
            if (w > 0 && h > 0) {
                // the longer side at 1920, both even, as the engine's frames are
                val k = 1920.0 / maxOf(w, h)
                val fw = ((w * k).toInt() / 2 * 2).coerceAtLeast(2)
                val fh = ((h * k).toInt() / 2 * 2).coerceAtLeast(2)
                dispatchMutation(EditorMutation.SetCanvasSize(fw, fh))
            }
        }
    }

    /**
     * Smart lighting: the photo's light worked out from it as Auto adjust works it out - its
     * exposure, contrast and ends - and set on its Adjust, its colour left as it is.
     */
    private fun lightUp() {
        val c = mainClipAtPlayhead() ?: return
        selected = c.id
        viewModelScope.launch {
            val adjustments = runCatching {
                readAutoAdjustments(c.path, c.sourceStartUs, 160)
            }.getOrNull()
            if (adjustments == null) {
                message = "Could not read the photo"
                return@launch
            }
            val light = JSONObject()
            listOf("brightness", "contrast", "highlights", "shadows").forEach { key ->
                adjustments[key]?.let { light.put(key, it) }
            }
            if (light.length() == 0) {
                message = "The photo is already well lit"
                return@launch
            }
            val chain = clipJson(c.id)?.optJSONArray("videoEffects") ?: org.json.JSONArray()
            val next = org.json.JSONArray()
            var merged = false
            for (i in 0 until chain.length()) {
                val link = JSONObject(chain.getJSONObject(i).toString())
                if (!merged && link.optString("id") == "concat.adjust") {
                    val p = link.optJSONObject("params") ?: JSONObject()
                    light.keys().forEach { p.put(it, light.get(it)) }
                    link.put("params", p)
                    merged = true
                }
                next.put(link)
            }
            if (!merged) next.put(JSONObject().put("id", "concat.adjust").put("params", light))
            patch(c.id, JSONObject().put("videoEffects", next))
            message = "Lighting fixed"
        }
    }



    /** Routes Undo/Redo through the coordinator; its state flow supplies the new snapshot. */
    fun step(back: Boolean) {
        viewModelScope.launch {
            runCatching {
                dispatchEditorIntent(if (back) EditorIntent.Undo else EditorIntent.Redo)
            }.onSuccess {
                if (selected != null && clip(selected!!) == null) selected = null
                scheduleSave()
                editorCoordinator.state.value.userMessage?.let { message = it }
            }.onFailure(::fail)
        }
    }

    /** A `.cube` table picked on the phone made a filter of the user's own, named after the file; [then] gets its id. */
    fun importLook(uri: Uri, then: (String) -> Unit) {
        viewModelScope.launch {
            busy = "Importing"
            val result = runCatching { editorCoordinator.importLookFromUri(uri) }
            busy = null
            result.onSuccess(then).onFailure(::fail)
        }
    }

    /** Removes the imported look [id]; clips that use it draw without it. */
    fun removeLook(id: String, then: () -> Unit) {
        viewModelScope.launch {
            runCatching { editorCoordinator.removeLook(id) }
                .onSuccess { then() }
                .onFailure(::fail)
        }
    }

    /** Copies a font file into the project and adds the families it carries; [then] gets the first. */
    fun importFont(uri: Uri, then: (String) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                val sourcePath = editorCoordinator.importMedia(uri)
                val family = editorCoordinator.addFontFromPath(sourcePath)
                scheduleSave()
                family
            }
            result.onSuccess(then).onFailure(::fail)
        }
    }

    /** A shape of the engine's own ([kind] as it names them) at the playhead for three seconds, selected. */
    fun addShape(kind: String, name: String) {
        val style = JSONObject().put("kind", kind).put("size", 0.25).put("fill", "#ffffff")
        if (kind == "line" || kind == "arrow") style.put("fill", "").put("stroke", "#ffffff").put("strokeWidth", 0.01)
        dispatchMutation(
            EditorMutation.AddShape(playhead, style.toString(), name),
            selectCreated = { it.createdId.ifEmpty { null } },
        )
    }

    /** Copies picked files into the project and adds them through the typed media mutation port. */
    fun addToMain(uris: List<Uri>, atEnd: Boolean = false, after: () -> Unit = {}) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Importing"
            val result = runCatching { uris.map { uri -> editorCoordinator.importMedia(uri) } }
            result.onSuccess { sourcePaths ->
                val at = if (atEnd) (timeline?.durationUs ?: 0L) else playhead
                dispatchMutation(
                    EditorMutation.AddMediaToMain(sourcePaths, at),
                    onApplied = { busy = null; after() },
                    onFailed = { busy = null },
                )
            }.onFailure { busy = null; fail(it) }
        }
    }

    /** Opens a tool the home screen's shortcut asked for. */
    private fun openTool(then: String?) {
        when (then) {
            "captions" -> panel = Panel.Captions
            "removebg" -> mainClipAtPlayhead()?.let { selected = it.id; panel = Panel.RemoveBg }
            "speed" -> mainClipAtPlayhead()?.let { selected = it.id; panel = Panel.Speed(curve = false) }
            "stabilize" -> mainClipAtPlayhead()?.let { selected = it.id; panel = Panel.Stabilize }
            "cover" -> editingCover = true
            "ratio" -> panel = Panel.Ratio
            "reverse" -> mainClipAtPlayhead()?.let { selected = it.id; reverse(it) }
            "noise" -> mainClipAtPlayhead()?.let { selected = it.id; toggleCleaner(it, "concat.denoise", "Noise reduction") }
            "enhancevoice" -> mainClipAtPlayhead()?.let { selected = it.id; toggleCleaner(it, "concat.enhance-voice", "Voice enhancement") }
            "extract" -> mainClipAtPlayhead()?.let { extractAudio(it) }
            "enhance" -> mainClipAtPlayhead()?.let { selected = it.id; panel = Panel.Quality }
            "transcript" -> panel = Panel.Transcript
            "soundfx" -> panel = Panel.SoundFx
            "retouch" -> mainClipAtPlayhead()?.let { selected = it.id; panel = Panel.Retouch }
            // a photo to edit: the frame its own shape, and the export a picture
            "photo" -> photoFrame()
            "lighting" -> {
                photoFrame()
                lightUp()
            }
            // a still from a video: the export a picture of the frame under the playhead
            "framecapture" -> {
                photoTab = true
                exportPhoto = true
                exportGif = false
                message = "Stop on the frame you want, then Export"
            }
            "record" -> panel = Panel.Voiceover
        }
    }

    /** Copies a picked file into the project and adds it as an overlay or as sound through a typed mutation. */
    fun addFile(uri: Uri, asAudio: Boolean) {
        viewModelScope.launch {
            busy = "Importing"
            val result = runCatching { editorCoordinator.importMedia(uri) }
            result.onSuccess { sourcePath ->
                val mutation = if (asAudio) EditorMutation.AddAudioFromPath(sourcePath, playhead)
                    else EditorMutation.AddOverlayFromPath(sourcePath, playhead)
                dispatchMutation(
                    mutation,
                    selectCreated = { it.createdId.ifEmpty { null } },
                    onApplied = { busy = null },
                    onFailed = { busy = null },
                )
            }.onFailure { busy = null; fail(it) }
        }
    }

    fun clip(id: String): ClipView? = timeline?.rows?.firstNotNullOfOrNull { row -> row.clips.firstOrNull { it.id == id } }

    fun rowOf(id: String): RowView? = timeline?.rows?.firstOrNull { row -> row.clips.any { it.id == id } }

    val selectedClip: ClipView? get() = selected?.let { clip(it) }

    val selectedRow: RowKind? get() = selected?.let { rowOf(it)?.kind }

    /** The main-track clip under the playhead. */
    fun mainClipAtPlayhead(): ClipView? {
        val main = timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN } ?: return null
        val t = playhead
        return main.clips.firstOrNull { t >= it.startUs && t < it.startUs + it.durationUs }
            ?: main.clips.lastOrNull { t >= it.startUs + it.durationUs }
    }

    /** The clips chosen together in multi-select, which taps on the timeline add and take away; null when not choosing several. */
    var chosen: Set<String>? by mutableStateOf(null)

    fun select(id: String?) {
        if (id != selected) clipLevel = null
        selected = id
        panel = null
        if (id == null && dock.lastOrNull() !is DockLevel.Group) dock = listOf(DockLevel.Root)
    }

    fun togglePlay() {
        if (playing) stop() else start()
    }

    fun start() {
        if ((timeline?.durationUs ?: 0L) <= 0L) return
        viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.Play) }
                .onSuccess {
                    playhead = editorCoordinator.state.value.playheadUs
                    playing = editorCoordinator.state.value.isPlaying
                }
                .onFailure(::fail)
        }
    }

    fun stop() {
        playing = false
        viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.Pause) }
                .onFailure(::fail)
        }
    }

    /** Follows the playback clock through the application coordinator; called once per display frame. */
    suspend fun tick() {
        if (!playing) return
        runCatching { editorCoordinator.dispatch(EditorIntent.PlaybackTick) }
            .onSuccess {
                val state = editorCoordinator.state.value
                playhead = state.playheadUs
                playing = state.isPlaying
            }
            .onFailure(::fail)
    }

    /** When the playhead was last scrubbed ([android.os.SystemClock.uptimeMillis]): the monitor reads the light scrub copies until it rests. */
    var scrubbedAt = 0L
        private set

    /** Moves the playhead (scrubbing): playback stops, the player follows. */
    fun scrub(to: Long) {
        scrubbedAt = android.os.SystemClock.uptimeMillis()
        val wasPlaying = playing
        playing = false
        val end = timeline?.durationUs ?: 0L
        val target = to.coerceIn(0L, end.coerceAtLeast(0L))
        playhead = target
        viewModelScope.launch {
            runCatching {
                if (wasPlaying) editorCoordinator.dispatch(EditorIntent.Pause)
                editorCoordinator.dispatch(EditorIntent.Seek(target))
            }.onFailure(::fail)
        }
    }

    /** The export settings (the top bar's chip shows the resolution). */
    var exportResolution: Int? by mutableStateOf(null)
    var exportFps by mutableStateOf(30)
    /** The bitrate chosen, megabits a second, or null for the one suggested for the video. */
    var exportMbps: Int? by mutableStateOf(null)
    /** The export settings sheet is down. */
    var exportSheet by mutableStateOf(false)
    /** The export makes a GIF rather than a video. */
    var exportGif by mutableStateOf(false)
    /** The export a still of the frame under the playhead, as a picture, rather than a video or GIF. */
    var exportPhoto by mutableStateOf(false)
    /** The export sheet offers Photo: in a photo project or one opened to capture a frame, as the reference's video projects offer only video and GIF. */
    var photoTab by mutableStateOf(false)
    /** The sound clip the Sounds page's choice takes the place of, when it was opened by Replace. */
    var replacingSound by mutableStateOf<String?>(null)
    /** A GIF's short side in pixels. */
    var gifSize by mutableStateOf(320)
    /** A GIF's pictures per second. */
    var gifFps by mutableStateOf(10)

    /**
     * Converts supported compatibility payloads into semantic application mutations.
     * Unsupported or partially mapped payloads fail explicitly; no generic native-session
     * command fallback or receiver lambda crosses the UI boundary.
     */
    fun command(json: JSONObject, gesture: String? = null) {
        val clipId = json.optString("clipId")
        val transactionGesture = gesture?.let(::gestureTransactionId)
        val mutation = when (json.optString("op")) {
            "updateClip" -> json.optJSONObject("patch")?.let { patch ->
                EditorMutation.UpdateClipProperties(clipId, patch.toEditorObjectValue(), transactionGesture)
            }
            "setClipTransform" -> {
                val properties = JSONObject()
                json.keys().forEach { key ->
                    if (key != "op" && key != "clipId") properties.put(key, json.opt(key))
                }
                if (clipId.isBlank() || properties.length() == 0) null
                else EditorMutation.SetClipTransform(clipId, properties.toEditorObjectValue(), transactionGesture)
            }
            "setClipKey" -> {
                val property = json.optString("property")
                if (clipId.isBlank() || property.isBlank() || !json.has("at") || !json.has("value")) null
                else {
                    val ease = json.optJSONArray("ease")?.let { array ->
                        (0 until array.length()).map { index -> array.optDouble(index) }
                    }
                    EditorMutation.SetClipKeyframes(
                        listOf(
                            ClipKeyframeUpdate(
                                clipId = clipId,
                                property = property,
                                at = json.optDouble("at"),
                                value = json.optDouble("value"),
                                ease = ease,
                            ),
                        ),
                        transactionGesture,
                    )
                }
            }
            "setClipSpeed" -> {
                if (clipId.isBlank() || !json.has("speed")) null
                else EditorMutation.SetClipSpeed(clipId, json.optDouble("speed"), transactionGesture)
            }
            "setClipSpeedCurve" -> {
                if (clipId.isBlank() || !json.has("curve")) null
                else EditorMutation.SetClipSpeedCurve(clipId, json.opt("curve").toEditorValue(), transactionGesture)
            }
            "setTimelineExtra" -> {
                val key = json.optString("key")
                if (key.isBlank()) null
                else EditorMutation.SetTimelineExtra(
                    key,
                    json.opt("value").takeUnless { it == JSONObject.NULL }?.toEditorValue(),
                )
            }
            "setTrackFlag" -> {
                val trackId = json.optString("trackId")
                if (trackId.isBlank() || json.optString("flag") != "muted" || !json.has("value")) null
                else EditorMutation.SetTrackMuted(trackId, json.optBoolean("value"))
            }
            "reattachAudio" -> if (clipId.isBlank()) null else EditorMutation.ReattachAudio(clipId)
            "batch" -> json.optJSONArray("commands")?.let { commands ->
                val updates = (0 until commands.length()).mapNotNull { index ->
                    val entry = commands.optJSONObject(index) ?: return@mapNotNull null
                    if (entry.optString("op") != "updateClip") return@mapNotNull null
                    val id = entry.optString("clipId")
                    val patch = entry.optJSONObject("patch")
                    if (id.isBlank() || patch == null) return@mapNotNull null
                    ClipPropertiesUpdate(id, patch.toEditorObjectValue())
                }
                updates.takeIf { it.size == commands.length() && it.isNotEmpty() }
                    ?.let { EditorMutation.UpdateClipPropertiesBatch(it) }
            }
            else -> null
        }
        if (mutation != null) {
            dispatchMutation(mutation)
        } else {
            fail(IllegalArgumentException("This editor command has not been mapped to an application mutation yet: ${json.optString("op")}"))
        }
    }

    /** Routes loudness-match changes through the active typed mutation boundary. */
    fun setClipLoudnessMatch(clipId: String, enabled: Boolean) {
        dispatchMutation(EditorMutation.SetClipLoudnessMatch(clipId, enabled))
    }

    /** Sets playback speed while preserving the native speed gesture grouping key. */
    fun setClipSpeed(clipId: String, speed: Double) {
        require(speed > 0.0 && speed.isFinite())
        dispatchMutation(EditorMutation.SetClipSpeed(clipId, speed, gestureId = gestureTransactionId("speed")))
    }

    /** Stores or clears a speed curve from immutable points; JSON encoding stays in the ViewModel. */
    fun setClipSpeedCurve(
        clipId: String,
        points: List<Pair<Double, Double>>?,
        gestureId: String? = null,
    ) {
        val transactionGesture = gestureId?.let(::gestureTransactionId)
        val curve: EditorValue = points?.let { values ->
            EditorValue.ArrayValue(values.map { (at, speed) ->
                EditorValue.ObjectValue(
                    mapOf(
                        "at" to EditorValue.NumberValue(at),
                        "speed" to EditorValue.NumberValue(speed),
                    ),
                )
            })
        } ?: EditorValue.NullValue
        dispatchMutation(EditorMutation.SetClipSpeedCurve(clipId, curve, transactionGesture))
    }

    /** Changes the project canvas and reapplies the existing collage layout as one legacy edit flow. */
    fun setCanvasSizeAndRelayoutCollage(width: Int, height: Int) {
        require(width >= 2 && height >= 2)
        dispatchMutation(EditorMutation.SetCanvasSize(width, height, reapplyCollageLayout = true))
    }

    /** Applies transition updates through the shared typed-batch translator. */
    fun applyTransitionBatch(batch: JSONArray) {
        if (batch.length() == 0) return
        command(JSONObject().put("op", "batch").put("commands", batch))
    }

    /** Applies the complete transform shown by the preview overlay, as one native gesture group. */
    fun setPreviewTransform(box: PreviewOverlayBoxPresentation, gestureId: String) {
        val transactionId = gestureTransactionId(gestureId)
        val item = clip(box.clipId) ?: return
        val values = listOf(
            "offsetX" to box.offsetX,
            "offsetY" to box.offsetY,
            "scale" to box.scale,
            "rotation" to normalizeRotation(box.rotation),
        )
        if (item.keysUs.isNotEmpty()) {
            val at = ((playhead - item.startUs).toDouble() / item.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
            dispatchMutation(
                EditorMutation.SetClipKeyframes(
                    values.map { (property, value) -> ClipKeyframeUpdate(box.clipId, property, at, value) },
                    transactionId,
                ),
            )
        } else {
            dispatchMutation(
                EditorMutation.SetClipTransform(
                    box.clipId,
                    EditorValue.ObjectValue(values.associate { (key, value) ->
                        key to EditorValue.NumberValue(value)
                    }),
                    transactionId,
                ),
            )
        }
    }

    /** Deletes selected timeline clips through the active typed mutation boundary. */
    fun deleteClips(clipIds: List<String>) {
        val targets = clipIds.filter(String::isNotBlank).distinct()
        if (targets.isNotEmpty()) dispatchMutation(EditorMutation.DeleteClips(targets))
    }

    /** Duplicates a clip and selects the backend-created copy. */
    fun duplicateClip(clipId: String) {
        if (clipId.isBlank()) return
        dispatchMutation(EditorMutation.DuplicateClip(clipId), selectCreated = { it.createdId.ifEmpty { null } })
    }

    /** Splits one clip at an absolute timeline position. */
    fun splitClip(clipId: String, atMicroseconds: Long) {
        if (clipId.isBlank() || atMicroseconds < 0L) return
        dispatchMutation(EditorMutation.SplitClips(listOf(clipId), atMicroseconds))
    }

    fun moveClip(clipId: String, trackId: String, startMicroseconds: Long) {
        if (clipId.isBlank() || startMicroseconds < 0L) return
        dispatchMutation(EditorMutation.MoveClip(clipId, trackId, startMicroseconds))
    }

    fun setLastingText(clipId: String) {
        if (clipId.isNotBlank()) dispatchMutation(EditorMutation.SetLastingText(clipId))
    }

    fun autoSplitText(clipId: String) {
        if (clipId.isNotBlank()) dispatchMutation(EditorMutation.AutoSplitText(clipId))
    }

    /** Trims the leading or trailing edge by the supplied timeline delta. */
    fun trimClip(clipId: String, leadingEdge: Boolean, deltaMicroseconds: Long) {
        if (clipId.isBlank() || deltaMicroseconds == 0L) return
        dispatchMutation(EditorMutation.TrimClip(clipId, leadingEdge, deltaMicroseconds))
    }

    /** Reorders a clip on the main track to the requested zero-based index. */
    fun reorderMainClip(clipId: String, targetIndex: Int) {
        if (clipId.isBlank() || targetIndex < 0) return
        dispatchMutation(EditorMutation.ReorderMainClip(clipId, targetIndex))
    }

    /** Moves an overlay one or more positions in its current stacking order. */
    fun restackClip(clipId: String, amount: Int) {
        if (clipId.isBlank() || amount == 0) return
        dispatchMutation(EditorMutation.RestackClip(clipId, amount))
    }

    fun arrangeClip(movingClipId: String, targetClipId: String, above: Boolean) {
        if (movingClipId.isBlank() || targetClipId.isBlank() || movingClipId == targetClipId) return
        dispatchMutation(EditorMutation.ArrangeClip(movingClipId, targetClipId, above))
    }

    fun setLayerReach(clipId: String, everyVideo: Boolean) {
        dispatchMutation(EditorMutation.SetLayerReach(clipId, everyVideo))
    }

    fun addCutoutStroke(clipId: String, strokeJson: String) {
        dispatchMutation(EditorMutation.AddCutoutStroke(clipId, strokeJson))
    }

    /** Applies prepared clip updates through the shared typed-batch translator where supported. */
    fun applyTimelineBatch(batch: JSONArray) {
        if (batch.length() == 0) return
        command(JSONObject().put("op", "batch").put("commands", batch))
    }

    /** Applies a clip's effect chain and its project note as one compound transaction. */
    fun applyVideoQualitySettings(
        clipId: String,
        videoEffects: JSONArray,
        timelineExtraKey: String,
        timelineExtraValue: JSONObject?,
        gestureId: String? = null,
    ) {
        if (clipId.isBlank() || timelineExtraKey.isBlank()) return
        val transactionGesture = gestureId?.let(::gestureTransactionId)
        val effects = EditorValue.ArrayValue(
            (0 until videoEffects.length()).map { index -> videoEffects.opt(index).toEditorValue() },
        )
        val note = timelineExtraValue?.toEditorObjectValue() ?: EditorValue.NullValue
        dispatchMutation(
            EditorMutation.ApplyVideoQualitySettings(
                clipId = clipId,
                videoEffects = effects,
                timelineExtraKey = timelineExtraKey,
                timelineExtraValue = note,
                gestureId = transactionGesture,
            ),
        )
    }

    /**
     * Sends a semantic mutation through the workspace boundary. The coordinator publishes the
     * immutable TimelinePresentation to its state flow; this helper applies only panel selection
     * and completion behavior required by existing UI call sites.
     */
    private fun dispatchMutation(
        mutation: EditorMutation,
        selectCreated: ((TimelineView) -> String?)? = null,
        onApplied: ((TimelineView) -> Unit)? = null,
        onFailed: ((Throwable) -> Unit)? = null,
    ) {
        if (!editorCoordinator.hasActiveSession) return
        // Start undispatched so this intent queues on the FIFO mutex in the same order
        // as the originating pointer callback. A normal launch can let a later END/UPDATE
        // acquire the mutex before an earlier BEGIN/UPDATE has even attempted to lock it.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                dispatchEditorIntent(EditorIntent.ApplyMutation(mutation))
            }.onSuccess {
                val view = editorCoordinator.state.value.timeline ?: timeline
                if (view != null) {
                    timeline = view
                    if (selectCreated != null) selected = selectCreated(view)
                    if (selected != null && clip(selected!!) == null) selected = null
                    onApplied?.invoke(view)
                }
                scheduleSave()
            }.onFailure { error ->
                onFailed?.invoke(error)
                fail(error)
            }
        }
    }

    private fun JSONObject.toEditorObjectValue(): EditorValue.ObjectValue =
        EditorValue.ObjectValue(
            keys().asSequence().associateWith { key -> opt(key).toEditorValue() },
        )

    private fun Any?.toEditorValue(): EditorValue = when (this) {
        null, JSONObject.NULL -> EditorValue.NullValue
        is JSONObject -> toEditorObjectValue()
        is JSONArray -> EditorValue.ArrayValue(
            (0 until length()).map { index -> opt(index).toEditorValue() },
        )
        is Number -> EditorValue.NumberValue(toDouble())
        is Boolean -> EditorValue.BooleanValue(this)
        else -> EditorValue.StringValue(toString())
    }

    private fun normalizeRotation(value: Double): Double {
        var result = value % 360.0
        if (result > 180.0) result -= 360.0
        if (result <= -180.0) result += 360.0
        return result
    }

    private fun clipFractionAt(clip: ClipView, atMicroseconds: Long = playhead): Double =
        ((atMicroseconds - clip.startUs).toDouble() / clip.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)

    private fun clipKeyTrack(clipId: String, property: String): org.json.JSONArray {
        val keys = clipJson(clipId)?.optJSONArray("keys") ?: return org.json.JSONArray()
        val result = org.json.JSONArray()
        for (index in 0 until keys.length()) {
            val key = keys.optJSONObject(index) ?: continue
            if (key.optString("property") == property) result.put(key)
        }
        return result
    }

    fun setClipKeyframe(
        clipId: String,
        property: String,
        at: Double,
        value: Double,
        ease: List<Double>? = null,
        gestureId: String? = null,
    ) {
        if (clipId.isBlank() || property.isBlank() || !at.isFinite() || !value.isFinite()) return
        dispatchMutation(
            EditorMutation.SetClipKeyframes(
                listOf(ClipKeyframeUpdate(clipId, property, at.coerceIn(0.0, 1.0), value, ease)),
                gestureId?.let(::gestureTransactionId),
            ),
        )
    }

    fun clearClipKeyframe(
        clipId: String,
        property: String,
        at: Double,
        gestureId: String? = null,
    ) {
        if (clipId.isBlank() || property.isBlank() || !at.isFinite()) return
        dispatchMutation(
            EditorMutation.ClearClipKeyframes(
                clipId, property, at.coerceIn(0.0, 1.0), gestureId?.let(::gestureTransactionId),
            ),
        )
    }

    fun clearClipKeyframeTrack(clipId: String, property: String) {
        if (clipId.isBlank() || property.isBlank()) return
        dispatchMutation(EditorMutation.ClearClipKeyframes(clipId, property))
    }

    /** Sets Volume/Opacity as a static property until its first key exists, then edits the playhead key. */
    fun setAnimatedClipProperty(
        clipId: String,
        property: String,
        value: Double,
        gestureId: String? = null,
    ) {
        val item = clip(clipId) ?: return
        val gesture = gestureId?.let(::gestureTransactionId)
        val keys = clipKeyTrack(clipId, property)
        if (keys.length() > 0) {
            val at = clipFractionAt(item)
            val current = (0 until keys.length()).mapNotNull { keys.optJSONObject(it) }
                .filter { kotlin.math.abs(it.optDouble("at") - at) <= 0.002 }
                .lastOrNull()
            val ease = current?.optJSONArray("ease")?.let { array ->
                (0 until array.length()).map { array.optDouble(it) }
            }
            dispatchMutation(
                EditorMutation.SetClipKeyframes(
                    listOf(ClipKeyframeUpdate(clipId, property, at, value, ease)),
                    gesture,
                ),
            )
        } else {
            patch(clipId, JSONObject().put(property, value), gestureId)
        }
    }

    private fun effectParameterKeys(clipId: String, effectId: String, parameter: String): org.json.JSONArray {
        val chain = clipJson(clipId)?.optJSONArray("videoEffects") ?: return org.json.JSONArray()
        for (index in 0 until chain.length()) {
            val link = chain.optJSONObject(index) ?: continue
            if (link.optString("id") == effectId) {
                return link.optJSONObject("keys")?.optJSONArray(parameter) ?: org.json.JSONArray()
            }
        }
        return org.json.JSONArray()
    }

    fun setEffectKeyframe(
        clipId: String,
        effectId: String,
        parameter: String,
        at: Double,
        value: Double,
        ease: List<Double>? = null,
        gestureId: String? = null,
    ) {
        if (clipId.isBlank() || effectId.isBlank() || parameter.isBlank() || !at.isFinite() || !value.isFinite()) return
        dispatchMutation(
            EditorMutation.SetEffectKeyframes(
                listOf(
                    EffectParameterKeyframeUpdate(
                        clipId, effectId, parameter, at.coerceIn(0.0, 1.0), value, ease,
                    ),
                ),
                gestureId?.let(::gestureTransactionId),
            ),
        )
    }

    fun clearEffectKeyframe(
        clipId: String,
        effectId: String,
        parameter: String,
        at: Double,
    ) {
        if (clipId.isBlank() || effectId.isBlank() || parameter.isBlank() || !at.isFinite()) return
        dispatchMutation(
            EditorMutation.SetEffectKeyframes(
                listOf(EffectParameterKeyframeUpdate(clipId, effectId, parameter, at.coerceIn(0.0, 1.0))),
            ),
        )
    }

    fun clearEffectKeyframeTrack(
        clipId: String,
        effectId: String,
        parameter: String,
        gestureId: String? = null,
    ) {
        if (clipId.isBlank() || effectId.isBlank() || parameter.isBlank()) return
        dispatchMutation(
            EditorMutation.SetEffectKeyframes(
                listOf(EffectParameterKeyframeUpdate(clipId, effectId, parameter, 0.0, clearAll = true)),
                gestureId?.let(::gestureTransactionId),
            ),
        )
    }

    /** Slider edits follow an existing parameter track; otherwise they update its static parameter. */
    fun setEffectParameter(
        clipId: String,
        effectId: String,
        parameter: String,
        value: Double,
        gestureId: String? = null,
    ) {
        if (!value.isFinite()) return
        val track = effectParameterKeys(clipId, effectId, parameter)
        if (track.length() > 0) {
            val at = clip(clipId)?.let { clipFractionAt(it) } ?: return
            val current = (0 until track.length()).mapNotNull { track.optJSONObject(it) }
                .filter { kotlin.math.abs(it.optDouble("at") - at) <= 0.002 }
                .lastOrNull()
            val ease = current?.optJSONArray("ease")?.let { array ->
                (0 until array.length()).map { array.optDouble(it) }
            }
            setEffectKeyframe(clipId, effectId, parameter, at, value, ease, gestureId)
            return
        }
        val source = clipJson(clipId)?.optJSONArray("videoEffects") ?: return
        val next = JSONArray()
        var updated = false
        for (index in 0 until source.length()) {
            val link = JSONObject(source.getJSONObject(index).toString())
            if (link.optString("id") == effectId) {
                val params = JSONObject(link.optJSONObject("params")?.toString() ?: "{}")
                params.put(parameter, value)
                link.put("params", params)
                updated = true
            }
            next.put(link)
        }
        if (updated) patch(clipId, JSONObject().put("videoEffects", next), gestureId)
    }

    /** Sets one 2D transform property, editing the active key when the clip is animated. */
    fun setTransformProperty(clipId: String, property: String, value: Double, gestureId: String? = null) {
        val item = clip(clipId) ?: return
        val transactionGesture = gestureId?.let(::gestureTransactionId)
        if (item.keysUs.isNotEmpty()) {
            val at = ((playhead - item.startUs).toDouble() / item.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
            dispatchMutation(
                EditorMutation.SetClipKeyframes(
                    listOf(ClipKeyframeUpdate(clipId, property, at, value)),
                    transactionGesture,
                ),
            )
        } else {
            dispatchMutation(
                EditorMutation.SetClipTransform(
                    clipId,
                    EditorValue.ObjectValue(mapOf(property to EditorValue.NumberValue(value))),
                    transactionGesture,
                ),
            )
        }
    }

    /** Resets all supported 2D transforms, setting the current key when the clip is animated. */
    fun resetClipTransform(clipId: String) {
        val item = clip(clipId) ?: return
        val properties = listOf("offsetX", "offsetY", "scale", "rotation")
        if (item.keysUs.isNotEmpty()) {
            val at = ((playhead - item.startUs).toDouble() / item.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
            dispatchMutation(
                EditorMutation.SetClipKeyframes(
                    properties.map { property ->
                        ClipKeyframeUpdate(clipId, property, at, if (property == "scale") 1.0 else 0.0)
                    },
                ),
            )
        } else {
            dispatchMutation(
                EditorMutation.SetClipTransform(
                    clipId,
                    EditorValue.ObjectValue(
                        mapOf(
                            "offsetX" to EditorValue.NumberValue(0.0),
                            "offsetY" to EditorValue.NumberValue(0.0),
                            "scale" to EditorValue.NumberValue(1.0),
                            "rotation" to EditorValue.NumberValue(0.0),
                        ),
                    ),
                ),
            )
        }
    }

    /** Named timeline action so Compose never supplies a backend receiver lambda. */
    fun toggleClipKeyframe(clipId: String, atMicroseconds: Long) {
        dispatchMutation(EditorMutation.ToggleClipKeyframe(clipId, atMicroseconds))
    }

    /** Starts one pointer/slider gesture and registers the exact ID with the application coordinator. */
    fun beginGesture(label: String) {
        require(label.isNotBlank())
        gestureTransactionId(label)
    }

    /** Ends or cancels one labelled gesture while preserving other overlapping gesture groups. */
    fun endGesture(label: String, cancelled: Boolean = false) {
        require(label.isNotBlank())
        val gestureId = activeGestureIds.remove(label) ?: return
        dispatchGestureEnd(
            gestureId = gestureId,
            closeNative = activeGestureIds.isEmpty(),
            cancelled = cancelled,
        )
    }

    /** Ends all active gestures at a normal pointer release. */
    fun endGesture() = endGesture(cancelled = false)

    /** Ends/cancels all active gestures owned by this editor interaction surface. */
    fun endGesture(cancelled: Boolean) {
        val gestureIds = activeGestureIds.values.toList()
        activeGestureIds.clear()
        if (gestureIds.isEmpty()) {
            dispatchGestureEnd(gestureId = null, closeNative = true, cancelled = cancelled)
        } else {
            gestureIds.forEachIndexed { index, gestureId ->
                dispatchGestureEnd(
                    gestureId = gestureId,
                    closeNative = index == gestureIds.lastIndex,
                    cancelled = cancelled,
                )
            }
        }
    }

    private suspend fun cancelActiveGesturesForClose() {
        val gestureIds = activeGestureIds.values.toList()
        activeGestureIds.clear()
        if (gestureIds.isEmpty()) {
            dispatchEditorIntent(
                EditorIntent.EndGesture(
                    gestureId = null,
                    closeNative = true,
                    cancelled = true,
                ),
            )
        } else {
            gestureIds.forEachIndexed { index, gestureId ->
                dispatchEditorIntent(
                    EditorIntent.EndGesture(
                        gestureId = gestureId,
                        closeNative = index == gestureIds.lastIndex,
                        cancelled = true,
                    ),
                )
            }
        }
    }

    private fun dispatchGestureBegin(gestureId: String) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching { dispatchEditorIntent(EditorIntent.BeginGesture(gestureId)) }
                .onFailure(::fail)
        }
    }

    private fun dispatchGestureEnd(
        gestureId: String?,
        closeNative: Boolean,
        cancelled: Boolean,
    ) {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            runCatching {
                dispatchEditorIntent(
                    EditorIntent.EndGesture(
                        gestureId = gestureId,
                        closeNative = closeNative,
                        cancelled = cancelled,
                    ),
                )
            }.onFailure(::fail)
        }
    }

    /** Changes clip properties: [patch] holds the engine's field names (volume, opacity, flipH...). */
    fun patch(clipId: String, patch: JSONObject, gesture: String? = null) {
        command(JSONObject().put("op", "updateClip").put("clipId", clipId).put("patch", patch), gesture)
    }

    private var beatsRead: Pair<Long?, Map<String, List<Double>>> = null to emptyMap()

    /** Beat marks by media id, as times in the file in seconds; kept on the timeline, so undo covers them. */
    val beats: Map<String, List<Double>>
        get() {
            val revision = timeline?.revision
            if (beatsRead.first == revision && revision != null) return beatsRead.second
            val read = runCatching {
                val json = readTimelineExtra(BEATS)?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: JSONObject()
                json.keys().asSequence().associateWith { id ->
                    json.optJSONArray(id)?.let { a -> (0 until a.length()).map { a.optDouble(it) } }.orEmpty()
                }
            }.getOrDefault(emptyMap())
            beatsRead = revision to read
            return read
        }

    private var captionsRead: Pair<Long?, Set<String>> = null to emptySet()

    /** The titles that are the timeline's captions, by id: made by Auto captions, Enter captions or a caption file. */
    val captions: Set<String>
        get() {
            val revision = timeline?.revision
            if (captionsRead.first == revision && revision != null) return captionsRead.second
            val read = runCatching {
                val ids = readTimelineExtra("capcraftCaptions")?.takeIf { it.isNotBlank() }?.let { JSONArray(it) } ?: JSONArray()
                (0 until ids.length()).map { ids.optString(it) }.toSet()
            }.getOrDefault(emptySet<String>())
            captionsRead = revision to read
            return read
        }

    /** Where [clip]'s beats fall on the timeline, those inside the clip. */
    fun beatTimes(clip: ClipView): List<Long> {
        val marks = beats[clip.mediaId] ?: return emptyList()
        val speed = clip.speed.takeIf { it > 0 } ?: 1.0
        return marks.map { clip.startUs + ((it * 1e6 - clip.sourceStartUs) / speed).toLong() }
            .filter { it >= clip.startUs && it <= clip.startUs + clip.durationUs }
    }

    /** Every beat on the timeline, for edges to snap to. */
    fun allBeatTimes(): List<Long> = timeline?.rows.orEmpty().flatMap { r -> r.clips.flatMap { beatTimes(it) } }

    /** Sets the beats of the file behind a clip (null or empty takes them off), as one undo step. */
    fun setBeats(mediaId: String, marks: List<Double>?) {
        val fields = buildMap<String, EditorValue> {
            beats.forEach { (id, list) ->
                if (id != mediaId) put(id, EditorValue.ArrayValue(list.map { EditorValue.NumberValue(it) }))
            }
            if (!marks.isNullOrEmpty()) {
                put(mediaId, EditorValue.ArrayValue(marks.sorted().map { EditorValue.NumberValue(it) }))
            }
        }
        dispatchMutation(
            EditorMutation.SetTimelineExtra(
                BEATS,
                fields.takeIf { it.isNotEmpty() }?.let { EditorValue.ObjectValue(it) },
            ),
        )
    }

    /** Puts the sound package [id] on [clip]'s sound, or takes it off, saying which. */
    fun toggleCleaner(clip: ClipView, id: String, name: String) {
        val j = clipJson(clip.id) ?: return
        val old = j.optJSONArray("filters") ?: org.json.JSONArray()
        val next = org.json.JSONArray()
        var had = false
        for (i in 0 until old.length()) {
            val link = old.getJSONObject(i)
            if (link.optString("id") == id) had = true else next.put(link)
        }
        if (!had) {
            val all = org.json.JSONArray().put(JSONObject().put("id", id).put("params", JSONObject()))
            for (i in 0 until next.length()) all.put(next.getJSONObject(i))
            patch(clip.id, JSONObject().put("filters", all))
        } else {
            patch(clip.id, JSONObject().put("filters", next))
        }
        message = if (had) "$name off" else "$name on"
    }

    /** The clip as the engine holds it. */
    fun clipJson(id: String): JSONObject? = clip(id)?.json?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** Samples one clip property from the native cubic-Bezier evaluator. */
    suspend fun sampleClipProperty(
        clipId: String,
        property: String,
        atMicroseconds: Long = playhead,
    ): Double? = runCatching {
        editorCoordinator.sampleClipProperty(clipId, property, atMicroseconds)
    }.getOrNull()

    /** Samples one effect knob from the native parameter-track evaluator. */
    suspend fun sampleEffectParameter(
        clipId: String,
        effectId: String,
        parameter: String,
        fallback: Double,
        atMicroseconds: Long = playhead,
    ): Double? = runCatching {
        editorCoordinator.sampleEffectParameter(clipId, effectId, parameter, atMicroseconds, fallback)
    }.getOrNull()

    fun toggleMainSound() {
        val main = timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN } ?: return
        dispatchMutation(EditorMutation.SetTrackMuted(main.trackId, !main.muted))
        message = if (main.muted) "Clip audio on" else "Clip audio muted"
    }

    fun switchToOverlay(clip: ClipView) =
        dispatchMutation(EditorMutation.MoveClipToOverlay(clip.id), selectCreated = { clip.id })

    fun switchToMain(clip: ClipView) =
        dispatchMutation(EditorMutation.MoveClipToMain(clip.id), selectCreated = { clip.id })

    fun extractAudio(clip: ClipView) =
        dispatchMutation(EditorMutation.ExtractAudio(clip.id), selectCreated = { it.createdId.ifEmpty { null } })

    /** Whether [clip]'s sound was pulled out onto a track of its own and is still there. */
    fun extracted(clip: ClipView): Boolean {
        val mark = "\"detachedFrom\":\"${clip.id}\""
        return timeline?.rows?.any { row -> row.clips.any { it.json.contains(mark) } } == true
    }

    /** Takes [clip]'s extracted sound back into it, the sound's track clip gone. */
    fun recoverAudio(clip: ClipView) = dispatchMutation(EditorMutation.ReattachAudio(clip.id))

    /** The project's linkage note: the main clips whose followers stay put. */
    private fun linkageNote(): JSONObject =
        runCatching { readTimelineExtra(LINKAGE_EXTRA)?.takeIf { it.isNotBlank() }?.let(::JSONObject) }.getOrNull() ?: JSONObject()

    /** Whether what sits over main clip [clip] stays put when it moves. */
    fun unlinked(clip: ClipView): Boolean {
        val ids = linkageNote().optJSONArray("unlinked") ?: return false
        return (0 until ids.length()).any { ids.optString(it) == clip.id }
    }

    /** Frees what sits over main clip [clip] from it, or ties it back, as one undo step. */
    fun toggleUnlinked(clip: ClipView) {
        val note = linkageNote()
        val ids = note.optJSONArray("unlinked") ?: org.json.JSONArray()
        val next = org.json.JSONArray()
        var had = false
        for (i in 0 until ids.length()) ids.optString(i).let { if (it == clip.id) had = true else next.put(it) }
        if (!had) next.put(clip.id)
        if (next.length() == 0) note.remove("unlinked") else note.put("unlinked", next)
        dispatchMutation(
            EditorMutation.SetTimelineExtra(
                LINKAGE_EXTRA,
                note.takeIf { it.length() > 0 }?.toEditorObjectValue(),
            ),
        )
        message = if (had) "Linked to this clip" else "Unlinked from this clip"
    }

    fun freeze(clip: ClipView) =
        dispatchMutation(EditorMutation.FreezeClip(clip.id, playhead), selectCreated = { it.createdId.ifEmpty { clip.id } })

    fun mirror(clip: ClipView) {
        val flipped = clipJson(clip.id)?.optBoolean("flipH", false) ?: false
        patch(clip.id, JSONObject().put("flipH", !flipped))
    }

    fun rotate(clip: ClipView) {
        val now = clipJson(clip.id)?.optDouble("rotation", 0.0) ?: 0.0
        var next = now + 90.0
        if (next > 180.0) next -= 360.0
        dispatchMutation(EditorMutation.SetClipRotation(clip.id, next))
    }

    fun replace(clip: ClipView, uri: Uri) {
        viewModelScope.launch {
            busy = "Importing"
            val result = runCatching { editorCoordinator.importMedia(uri) }
            result.onSuccess { sourcePath ->
                dispatchMutation(
                    EditorMutation.ReplaceClipMedia(clip.id, sourcePath),
                    onApplied = { busy = null },
                    onFailed = { busy = null },
                )
            }.onFailure { busy = null; fail(it) }
        }
    }

    fun reverse(clip: ClipView) {
        busy = "Reversing"
        dispatchMutation(
            EditorMutation.ReverseClip(clip.id),
            onApplied = { busy = null },
            onFailed = { busy = null },
        )
    }

    /** Adds a title at the playhead, selects it and hands its id to [onCreated]. */
    fun addText(style: JSONObject, durationUs: Long = 3_000_000, onCreated: (String) -> Unit = {}) {
        dispatchMutation(
            EditorMutation.AddText(playhead, durationUs, style.toString()),
            selectCreated = { view -> view.createdId.ifEmpty { null }?.also(onCreated) },
        )
    }

    /** Adds a filter or effect layer at the playhead and selects it. */
    fun addLayer(effectId: String, name: String, durationUs: Long = 3_000_000) {
        dispatchMutation(
            EditorMutation.AddLayer(effectId, name, playhead, durationUs),
            selectCreated = { it.createdId.ifEmpty { null } },
        )
    }

    /** Applies a serialized background to the selected clip or to the project canvas. */
    fun setBackgroundJson(clipId: String?, json: String?) {
        if (!clipId.isNullOrBlank()) {
            dispatchMutation(
                EditorMutation.SetClipBackground(
                    clipId,
                    json ?: JSONObject().put("kind", "none").toString(),
                ),
            )
        } else {
            dispatchMutation(EditorMutation.SetProjectBackground(json ?: ""))
        }
    }

    /** Applies the selected background to the project canvas for all clips. */
    fun setProjectBackgroundJson(json: String?) {
        dispatchMutation(EditorMutation.SetProjectBackground(json ?: ""))
    }

    /** A picked picture copied into the project and used as [clipId]'s background (the whole project's when null). */
    fun setBackgroundImage(uri: Uri, clipId: String?) {
        viewModelScope.launch {
            val result = runCatching { editorCoordinator.importMedia(uri) }
            result.onSuccess { sourcePath ->
                dispatchMutation(EditorMutation.SetBackgroundImage(clipId, sourcePath))
            }.onFailure(::fail)
        }
    }

    /** A sticker picture (already in the project's media folder) placed at the playhead and selected. */
    fun addSticker(file: java.io.File) {
        dispatchMutation(
            EditorMutation.AddStickerFromPath(file.absolutePath, playhead, 3_000_000L),
            selectCreated = { it.createdId.ifEmpty { null } },
        )
    }

    /** A drawing (a frame-sized picture) placed over the video at the playhead, where it was drawn. */
    fun addDrawing(file: java.io.File) {
        dispatchMutation(
            EditorMutation.AddOverlayFromPath(file.absolutePath, playhead),
            selectCreated = { it.createdId.ifEmpty { null } },
        )
    }

    /** A picture of the user's own, copied into the project and placed as a sticker. */
    fun addStickerFrom(uri: Uri) {
        viewModelScope.launch {
            val sourcePath = runCatching { editorCoordinator.importMedia(uri) }.getOrNull()
            if (sourcePath == null) message = "Could not add that picture" else {
                dispatchMutation(
                    EditorMutation.AddStickerFromPath(sourcePath, playhead, 3_000_000L),
                    selectCreated = { it.createdId.ifEmpty { null } },
                )
            }
        }
    }

    /**
     * A finished voice-over recording (or any sound file, its sound alone) placed on an audio row at
     * [atUs]; [then] gets the new clip's id once it is on the timeline.
     */
    fun addRecording(file: java.io.File, atUs: Long, then: ((String) -> Unit)? = null) {
        dispatchMutation(
            EditorMutation.AddAudioFromPath(file.absolutePath, atUs),
            selectCreated = { it.createdId.ifEmpty { null } },
            onApplied = { view -> view.createdId.takeIf { it.isNotEmpty() }?.let { then?.invoke(it) } },
        )
    }

    /** The teleprompter's script, shown over the preview while a voice-over records. */
    var prompter by mutableStateOf("")

    /** The tool finder is open over the editor. */
    var toolSearch by mutableStateOf(false)

    /** A voice-over is being recorded. */
    var recording by mutableStateOf(false)

    /** The transcript heard for this project, kept while it is open; null until one is made. */
    var transcript: List<TranscriptLineData>? by mutableStateOf(null)

    /** Persists the playback proxy preference and cancels active generation when disabled. */
    fun updateProxyEnabled(enabled: Boolean) {
        if (proxyEnabled == enabled) return
        proxyEnabled = enabled
        appSettings.edit().putBoolean(PROXY_ENABLED_KEY, enabled).apply()
        viewModelScope.launch {
            runCatching { editorCoordinator.setProxyEnabled(enabled) }
                .onFailure { fail(it) }
            refreshProxyStatuses()
        }
    }

    suspend fun refreshProxyStatuses() {
        runCatching { editorCoordinator.proxyStatuses() }
            .onSuccess { proxyStatuses = it }
    }

    fun retryProxy(mediaId: String) {
        viewModelScope.launch {
            runCatching { editorCoordinator.retryProxy(mediaId) }
                .onFailure(::fail)
            refreshProxyStatuses()
        }
    }

    fun retryFailedProxies() {
        viewModelScope.launch {
            val failed = proxyStatuses.filter { it.state == "failed" }
            failed.forEach { status ->
                runCatching { editorCoordinator.retryProxy(status.mediaId) }
            }
            refreshProxyStatuses()
        }
    }

    fun cancelProxyGeneration() {
        viewModelScope.launch {
            proxyStatuses.filter { it.state == "queued" || it.state == "generating" }
                .forEach { runCatching { editorCoordinator.cancelProxy(it.mediaId) } }
            refreshProxyStatuses()
        }
    }

    /** Silences the timeline's sound through the application media control port. */
    fun setMuted(muted: Boolean) {
        viewModelScope.launch {
            runCatching { editorCoordinator.setMuted(muted) }.onFailure(::fail)
        }
    }

    /** The first main-track picture's frame, 1080 on its short side: the "original" ratio. */
    val originalSize: Pair<Int, Int>?
        get() {
            val first = timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN }?.clips?.firstOrNull() ?: return null
            val w = first.mediaWidth.toInt()
            val h = first.mediaHeight.toInt()
            if (w <= 0 || h <= 0) return null
            val short = minOf(w, h)
            val scale = if (short > 1080) 1080.0 / short else 1.0
            return ((w * scale).toInt() / 2 * 2) to ((h * scale).toInt() / 2 * 2)
        }

    /** Every picture on the main track scaled to fill the frame (cropping), or back to fitting it. */
    fun fillAll(fill: Boolean) {
        if (timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN } == null) return
        dispatchMutation(EditorMutation.SetMainClipsFill(fill))
    }

    // the captions as SubRip, between being written and the user saying where they go
    private var captionsOut: String? = null

    /**
     * The timeline's captions written as SubRip; [save] then asks where, from a name made as an
     * export's is. A timeline with no captions says so instead.
     */
    fun exportCaptions(save: (String) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { editorCoordinator.exportCaptionsSrt() }
            result.onSuccess { text ->
                captionsOut = text
                save("CapCraft_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".srt")
            }.onFailure(::fail)
        }
    }

    /** Writes the captions [exportCaptions] made to the file the user chose. */
    fun saveCaptions(uri: Uri) {
        val text = captionsOut ?: return
        captionsOut = null
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        ?: error("Could not write the file.")
                }
            }
            result.onSuccess { message = "Captions saved" }.onFailure { fail(it) }
        }
    }

    /** Reads a SubRip or WebVTT file and places its captions on a text row. */
    fun importCaptions(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read the file.")
                    // caption files are small; anything big is not one
                    if (bytes.size > 4 shl 20) error("That file is too big to be captions.")
                    String(bytes, Charsets.UTF_8)
                }
            }
            result.onSuccess { contents ->
                dispatchMutation(
                    EditorMutation.ImportCaptions(contents),
                    onApplied = { message = "Captions added" },
                )
            }.onFailure(::fail)
        }
    }

    /** Takes a view an engine job (captions, a reading) finished with. */
    fun applyView(view: TimelineView, select: String? = null) {
        timeline = view
        if (select != null) selected = select
        scheduleSave()
    }

    /** Shows a failure and logs it. */
    private fun fail(error: Throwable) {
        android.util.Log.w("CapCraft", "edit failed", error)
        message = error.editorUserMessage
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(800)
            runCatching { editorCoordinator.dispatch(EditorIntent.Save) }.onFailure(::fail)
        }
    }

    /** Writes the project through the application coordinator. */
    suspend fun saveNow() {
        saveJob?.cancel()
        runCatching { editorCoordinator.dispatch(EditorIntent.Save) }.onFailure(::fail)
    }

    /** Saves and closes the active project through its single coordinator/session route. */
    suspend fun close() {
        saveJob?.cancel()
        playing = false
        runCatching { cancelActiveGesturesForClose() }.onFailure(::fail)
        runCatching { editorCoordinator.close() }.onFailure(::fail)
    }

    init {
        viewModelScope.launch {
            editorCoordinator.state.collect { state ->
                if (state.isOpen || state.timeline != null) timeline = state.timeline
                playhead = state.playheadUs
                playing = state.isPlaying
                state.selectedClipId?.let { selected = it }
                state.userMessage?.let { message = it }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        // The workspace coordinator owns the one native session and releases its native resources.
        runCatching { editorCoordinator.release() }
    }

    class Factory(private val app: Application, private val path: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = EditorViewModel(app, path) as T
    }
}
