package io.github.artcraftandroid.capcraft.ui.editor

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.artcraftandroid.capcraft.core.ClipView
import io.github.artcraftandroid.capcraft.core.RowKind
import io.github.artcraftandroid.capcraft.core.RowView
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Media
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.userMessage
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineClipPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorIntent
import io.github.artcraftandroid.capcraft.application.editor.EditorProcessingCallbacks
import io.github.artcraftandroid.capcraft.application.editor.EditorTranscriptCallbacks
import io.github.artcraftandroid.capcraft.application.editor.TranscriptLineData
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import io.github.artcraftandroid.capcraft.LunarLuminarApplication
import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.CollagePresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorValue
import io.github.artcraftandroid.capcraft.application.editor.OpenEditorWorkspace
import io.github.artcraftandroid.capcraft.application.legacy.LegacyEditorCoordinator
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator
import io.github.artcraftandroid.capcraft.application.export.ExportCoordinator
import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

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

/** Where the timeline keeps its linkage note (the bridge's `LINKAGE`). */
private const val LINKAGE_EXTRA = "capcraftLinkage"

/** The file in a project's folder that marks it a photo project. */
const val PHOTO_MARK = "photo.txt"

class EditorViewModel(app: Application, val path: String) : AndroidViewModel(app) {
    /** Export application boundary; the implementation is replaceable independently from UI. */
    val exportCoordinator: ExportCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        editorCoordinator.createExportCoordinator(getApplication())
    }

    /** Preview adapter; native session/frame access stays outside Compose. */
    val previewCoordinator: PreviewCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        editorCoordinator.createPreviewCoordinator(getApplication())
    }

    val hasSession: Boolean
        get() = editorCoordinator.hasActiveSession

    suspend fun saveCover() {
        val snapshot = timelinePresentation ?: return
        if (snapshot.durationUs <= 0L || coverAt < 0L) return
        val width = 240
        val height = (width * snapshot.height.toFloat() / snapshot.width.toFloat())
            .roundToInt() / 2 * 2
        val at = coverAt.coerceIn(0L, (snapshot.durationUs - 1L).coerceAtLeast(0L))
        previewCoordinator.saveCover(path, at, width, height.coerceAtLeast(2))
    }

    /** Owns session lifecycle and playback; all editor writes use typed coordinator mutations. */
    private val editorCoordinator = LegacyEditorCoordinator(path)

    private val thumbnailCoordinator: ThumbnailCoordinator
        get() = (getApplication<Application>() as LunarLuminarApplication).thumbnailCoordinator

    fun readTimelineExtra(key: String): String? = editorCoordinator.readTimelineExtra(key)

    fun captionCount(): Int = editorCoordinator.readCaptionCount()

    fun collagePresentation(): CollagePresentation? = editorCoordinator.readCollage()

    fun projectFonts(): List<ProjectFontPresentation> = editorCoordinator.readProjectFonts()

    fun setCanvasSize(width: Int, height: Int, reapplyCollageLayout: Boolean = false) {
        dispatchMutation(EditorMutation.SetCanvasSize(width, height, reapplyCollageLayout))
    }

    fun setCollageLayout(layout: Int) {
        dispatchMutation(EditorMutation.SetCollageLayout(layout))
    }

    suspend fun readBackground(clipId: String?): String? = editorCoordinator.readBackground(clipId)

    suspend fun photoAdjustments(sourcePath: String, atMicroseconds: Long): JSONObject? {
        val values = runCatching { thumbnailCoordinator.autoAdjustments(sourcePath, atMicroseconds, 160) }.getOrNull() ?: return null
        return JSONObject().also { result -> values.forEach { (key, value) -> result.put(key, value) } }
    }

    private fun bridgeProcessingCallbacks(callbacks: EditorProcessingCallbacks): EditorProcessingCallbacks =
        object : EditorProcessingCallbacks {
            override fun onProgress(fraction: Float, stage: String) = callbacks.onProgress(fraction, stage)
            override fun onCompleted() {
                viewModelScope.launch {
                    editorCoordinator.legacyTimeline?.let { timeline = it }
                    scheduleSave()
                    callbacks.onCompleted()
                }
            }
            override fun onFailed(message: String) = callbacks.onFailed(message)
        }

    fun smoothSlowMotion(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.smoothSlowMotion(clipId, enabled, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not smooth the motion") }
        }
    }

    fun removeFlicker(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.removeFlicker(clipId, enabled, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not remove flickers") }
        }
    }

    fun autoReframe(clipId: String, canvasWidth: Int, canvasHeight: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching {
                editorCoordinator.autoReframe(clipId, canvasWidth, canvasHeight, bridgeProcessingCallbacks(callbacks))
            }.onFailure { callbacks.onFailed(it.message ?: "Could not reframe the clip") }
        }
    }

    fun stabilize(clipId: String, level: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.stabilize(clipId, level, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not stabilize the clip") }
        }
    }

    fun cancelStabilize() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelStabilize() }.onFailure { fail(it) } }
    }

    suspend fun detectBeats(clipId: String, dense: Boolean): List<Double> =
        editorCoordinator.detectBeats(clipId, dense)

    fun autoCaptions(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.autoCaptions(modelId, replaceExisting, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not generate captions") }
        }
    }

    fun autoLyrics(modelId: String, replaceExisting: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.autoLyrics(modelId, replaceExisting, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not generate lyrics") }
        }
    }

    fun speakText(text: String, atMicroseconds: Long, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.speakText(text, atMicroseconds, modelId, voiceIndex, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not generate speech") }
        }
    }

    fun textToSpeech(clipId: String, modelId: String, voiceIndex: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.textToSpeech(clipId, modelId, voiceIndex, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not generate speech") }
        }
    }

    fun cancelSpeech() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelSpeech() }.onFailure { fail(it) } }
    }

    suspend fun speechModels(kind: SpeechModelCatalog): List<SpeechModelPresentation> =
        editorCoordinator.speechModels(kind)

    suspend fun availableVoices(): List<VoicePresentation> =
        editorCoordinator.availableVoices()

    fun downloadSpeechModel(modelId: String, family: String, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.downloadSpeechModel(modelId, family, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not download the speech model") }
        }
    }

    fun enterCaptionsSpoken(text: String, atMicroseconds: Long, modelId: String, voiceId: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.enterCaptionsSpoken(text, atMicroseconds, modelId, voiceId, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not create voiced captions") }
        }
    }

    fun transcribe(modelId: String, callbacks: EditorTranscriptCallbacks) {
        viewModelScope.launch {
            runCatching {
                editorCoordinator.transcribe(modelId, object : EditorTranscriptCallbacks {
                    override fun onProgress(fraction: Float, stage: String) = callbacks.onProgress(fraction, stage)
                    override fun onCompleted(lines: List<TranscriptLineData>) {
                        transcript = lines
                        callbacks.onCompleted(lines)
                    }
                    override fun onFailed(message: String) = callbacks.onFailed(message)
                })
            }.onFailure { callbacks.onFailed(it.message ?: "Could not transcribe the audio") }
        }
    }

    fun removeTranscriptPauses(minimumSilenceMicroseconds: Long, lines: List<TranscriptLineData>) {
        viewModelScope.launch {
            runCatching { editorCoordinator.removeTranscriptPauses(minimumSilenceMicroseconds, lines) }
                .onSuccess { transcript = it; timeline = editorCoordinator.legacyTimeline; scheduleSave() }
                .onFailure { fail(it) }
        }
    }

    fun readSmartStrokes(clipId: String, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.readSmartStrokes(clipId, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not read the brush stroke") }
        }
    }

    fun addCutoutStroke(clipId: String, stroke: JSONObject) {
        dispatchMutation(EditorMutation.AddCutoutStroke(clipId, stroke.toString()))
    }

    fun applyVideoQualitySettings(
        clipId: String,
        videoEffects: JSONArray,
        timelineExtraKey: String,
        timelineExtraValue: JSONObject?,
        gestureId: String? = null,
    ) {
        dispatchMutation(EditorMutation.ApplyVideoQualitySettings(
            clipId = clipId,
            videoEffects = videoEffects.toEditorArrayValue(),
            timelineExtraKey = timelineExtraKey,
            timelineExtraValue = timelineExtraValue.toEditorValue(),
            gestureId = gestureId,
        ))
    }

    fun enhance(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.enhance(clipId, enabled, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not enhance the clip") }
        }
    }

    fun cancelEnhance() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelEnhance() }.onFailure { fail(it) } }
    }

    fun bodyEffect(clipId: String, kind: String, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.bodyEffect(clipId, kind, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not apply the body effect") }
        }
    }

    fun isolateVoice(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.isolateVoice(clipId, enabled, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not isolate the voice") }
        }
    }

    fun cancelIsolateVoice() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelIsolateVoice() }.onFailure { fail(it) } }
    }

    fun motionBlur(clipId: String, blur: Int, blend: Int, direction: Int, times: Int, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.motionBlur(clipId, blur, blend, direction, times, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not apply motion blur") }
        }
    }

    fun cancelMotionBlur() {
        viewModelScope.launch { runCatching { editorCoordinator.cancelMotionBlur() }.onFailure { fail(it) } }
    }

    fun removeBackground(clipId: String, enabled: Boolean, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.removeBackground(clipId, enabled, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not remove the background") }
        }
    }

    fun cancelBackground() {
        viewModelScope.launch {
            runCatching { editorCoordinator.cancelBackground() }.onFailure { fail(it) }
        }
    }

    fun track(clipId: String, x: Double, y: Double, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.track(clipId, x, y, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not track the subject") }
        }
    }

    fun cameraTrack(clipId: String, x: Double, y: Double, zoom: Double, callbacks: EditorProcessingCallbacks) {
        viewModelScope.launch {
            runCatching { editorCoordinator.cameraTrack(clipId, x, y, zoom, bridgeProcessingCallbacks(callbacks)) }
                .onFailure { callbacks.onFailed(it.message ?: "Could not track the camera") }
        }
    }

    fun cancelTracking() {
        viewModelScope.launch {
            runCatching { editorCoordinator.cancelTracking() }
                .onFailure { fail(it) }
        }
    }

    private val timelineState = mutableStateOf<TimelineView?>(null)
    private val timelinePresentationState = mutableStateOf<TimelinePresentation?>(null)
    var timeline: TimelineView?
        get() = timelineState.value
        private set(value) {
            timelineState.value = value
            editorCoordinator.publishLegacyTimeline(value)
            timelinePresentationState.value = editorCoordinator.state.value.timeline
        }

    /** Immutable timeline projection published by the application coordinator. */
    val timelinePresentation: TimelinePresentation?
        get() = timelinePresentationState.value

    fun timelineClip(id: String): TimelineClipPresentation? =
        timelinePresentation?.rows?.firstNotNullOfOrNull { row -> row.clips.firstOrNull { it.id == id } }

    fun timelineRowOf(id: String): TimelineRowPresentation? =
        timelinePresentation?.rows?.firstOrNull { row -> row.clips.any { it.id == id } }

    val selectedTimelineLane: TimelineLaneKind?
        get() = selected?.let(::timelineRowOf)?.kind

    val selectedClipPresentation: TimelineClipPresentation?
        get() = selected?.let(::timelineClip)


    fun timelineBeatTimes(clip: TimelineClipPresentation): List<Long> {
        val marks = beats[clip.mediaId] ?: return emptyList()
        val speed = clip.speed.takeIf { it > 0 } ?: 1.0
        return marks.map { mark ->
            clip.startUs + ((mark * 1_000_000.0 - clip.sourceStartUs) / speed).toLong()
        }.filter { it >= clip.startUs && it <= clip.startUs + clip.durationUs }
    }

    /**
     * Reads overlay hit-test/transform geometry for the current playhead and maps it into
     * UI-owned immutable values. Legacy engine box types and scheduling stay inside this adapter.
     */
    suspend fun previewOverlayBoxes(): List<PreviewOverlayBoxPresentation> =
        editorCoordinator.previewOverlayBoxes(playhead)

    /** The time under the playhead, in microseconds. */
    private val playheadState = mutableLongStateOf(0L)
    var playhead: Long
        get() = playheadState.longValue
        set(value) {
            playheadState.longValue = value
            editorCoordinator.publishPlayhead(value)
        }

    private val playingState = mutableStateOf(false)
    var playing: Boolean
        get() = playingState.value
        private set(value) {
            playingState.value = value
            editorCoordinator.publishPlaying(value)
        }

    private val selectedState = mutableStateOf<String?>(null)
    var selected: String?
        get() = selectedState.value
        set(value) {
            selectedState.value = value
            editorCoordinator.publishSelection(value)
        }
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

    init {
        val initialLinkage = linkageOn
        viewModelScope.launch {
            runCatching { editorCoordinator.setLinkage(initialLinkage) }
                .onFailure { fail(it) }
        }
    }

    fun toggleLinkage() {
        val on = !linkageOn
        linkageOn = on
        getApplication<Application>().getSharedPreferences(SETTINGS, android.content.Context.MODE_PRIVATE).edit().putBoolean(LINKAGE_KEY, on).apply()
        viewModelScope.launch {
            runCatching { editorCoordinator.setLinkage(on) }
                .onFailure { fail(it) }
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
    private var seekJob: Job? = null
    private var playbackTickJob: Job? = null

    fun open(incoming: List<Uri>, then: String? = null) {
        if (hasSession) return
        viewModelScope.launch {
            runCatching {
                editorCoordinator.open(OpenEditorWorkspace(projectLocation = path))
            }.onFailure { fail(it); return@launch }

            timeline = editorCoordinator.legacyTimeline
            playhead = 0L
            playing = false
            selected = null

            // a photo project opened again exports a picture, as it did when it was made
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
        if (!hasSession || uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Importing"
            val sourcePaths = withContext(Threads.commands) {
                runCatching {
                    uris.take(9).map { uri ->
                        Media.importUri(getApplication(), path, uri).absolutePath
                    }
                }
            }.getOrElse {
                busy = null
                fail(it)
                return@launch
            }
            val updated = applyMutationNow(EditorMutation.CreateCollageFromPaths(sourcePaths))
            busy = null
            if (updated != null) {
                if (updated.rows.flatMap { it.clips }.all { it.kind == "image" }) {
                    markPhoto()
                    exportPhoto = true
                    exportGif = false
                }
                panel = Panel.Collage
            }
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
        if (!hasSession || uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Making your video"
            val sourcePaths = withContext(Threads.commands) {
                runCatching {
                    uris.take(20).map { uri ->
                        Media.importUri(getApplication(), path, uri).absolutePath
                    }
                }
            }.getOrElse {
                busy = null
                fail(it)
                return@launch
            }
            val updated = applyMutationNow(EditorMutation.CreateAutoCutFromPaths(sourcePaths))
            busy = null
            if (updated != null) {
                message = "Your video is ready - change anything you like"
            }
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
            val found = photoAdjustments(c.path, c.sourceStartUs)
            if (found == null) {
                message = "Could not read the photo"
                return@launch
            }
            val light = JSONObject()
            listOf("brightness", "contrast", "highlights", "shadows").forEach { k -> if (found.has(k)) light.put(k, found.get(k)) }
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

    /** Undoes one step, or redoes one ([back] false), and says which, as the reference does ("Undo: Split"). */
    fun step(back: Boolean) {
        if (!hasSession) return
        viewModelScope.launch {
            runCatching {
                editorCoordinator.dispatch(if (back) EditorIntent.Undo else EditorIntent.Redo)
            }.onSuccess {
                timeline = editorCoordinator.legacyTimeline
                if (selected != null && clip(selected!!) == null) selected = null
                scheduleSave()
                message = editorCoordinator.state.value.userMessage
            }.onFailure { fail(it) }
        }
    }

    /** A `.cube` table picked on the phone made a filter of the user's own, named after the file; [then] gets its id. */
    fun importLook(uri: Uri, then: (String) -> Unit) {
        viewModelScope.launch {
            busy = "Importing"
            val result = withContext(Threads.commands) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = Media.displayName(app.contentResolver, uri)
                    if (!name.endsWith(".cube", ignoreCase = true)) throw IllegalArgumentException("Choose a .cube file")
                    // copied under its own name, which the look takes; the engine keeps its own copy
                    val file = java.io.File(java.io.File(app.cacheDir, "looks").apply { mkdirs() }, Media.safeName(name))
                    app.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
                        ?: throw IllegalStateException("Could not read the file.")
                    try {
                        editorCoordinator.importLook(file.absolutePath)
                    } finally {
                        file.delete()
                    }
                }
            }
            busy = null
            result.onSuccess(then).onFailure { fail(it) }
        }
    }

    /** Removes the imported look [id]; clips that use it draw without it. */
    fun removeLook(id: String, then: () -> Unit) {
        viewModelScope.launch {
            val result = runCatching { editorCoordinator.removeLook(id) }
            result.onSuccess { then() }.onFailure { fail(it) }
        }
    }

    /** Copies a font file into the project and adds the families it carries; [then] gets the first. */
    fun importFont(uri: Uri, then: (String) -> Unit) {
        if (!hasSession) return
        viewModelScope.launch {
            val file = withContext(Threads.commands) {
                runCatching { Media.importUri(getApplication(), path, uri) }
            }.getOrElse {
                fail(it)
                return@launch
            }
            val family = runCatching { editorCoordinator.addFontFromPath(file.absolutePath) }
                .onFailure { fail(it) }
                .getOrNull() ?: return@launch
            timeline = editorCoordinator.legacyTimeline
            scheduleSave()
            then(family)
        }
    }

    /** A shape of the engine's own ([kind] as it names them) at the playhead for three seconds, selected. */
    fun addShape(kind: String, name: String) {
        val style = JSONObject().put("kind", kind).put("size", 0.25).put("fill", "#ffffff")
        if (kind == "line" || kind == "arrow") style.put("fill", "").put("stroke", "#ffffff").put("strokeWidth", 0.01)
        dispatchMutation(EditorMutation.AddShape(playhead, style.toString(), name)) {
            selected = it.createdId.ifEmpty { null }
        }
    }

    /** Copies picked files into the project and adds the prepared assets to the main track. */
    fun addToMain(uris: List<Uri>, atEnd: Boolean = false, after: () -> Unit = {}) {
        if (!hasSession || uris.isEmpty()) return
        viewModelScope.launch {
            busy = "Importing"
            val sourcePaths = withContext(Threads.commands) {
                runCatching { uris.map { Media.importUri(getApplication(), path, it).absolutePath } }
            }.getOrElse {
                busy = null
                fail(it)
                return@launch
            }
            val position = if (atEnd) (timeline?.durationUs ?: 0L) else playhead
            val updated = applyMutationNow(EditorMutation.AddMediaToMain(sourcePaths, position))
            busy = null
            if (updated != null) after()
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

    /** Copies a picked file into the project and adds it as an overlay or audio clip. */
    fun addFile(uri: Uri, asAudio: Boolean) {
        if (!hasSession) return
        viewModelScope.launch {
            busy = "Importing"
            val file = withContext(Threads.commands) {
                runCatching { Media.importUri(getApplication(), path, uri) }
            }.getOrElse {
                busy = null
                fail(it)
                return@launch
            }
            val mutation = if (asAudio) EditorMutation.AddAudioFromPath(file.absolutePath, playhead)
            else EditorMutation.AddOverlayFromPath(file.absolutePath, playhead)
            val updated = applyMutationNow(mutation)
            busy = null
            selected = updated?.createdId?.ifEmpty { null }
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

    fun mainClipPresentationAtPlayhead(): TimelineClipPresentation? {
        val main = timelinePresentation?.rows?.firstOrNull { it.kind == TimelineLaneKind.MAIN } ?: return null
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
        viewModelScope.launch { runCatching { editorCoordinator.dispatch(EditorIntent.SelectClip(id)) } }
    }

    fun togglePlay() {
        if (playing) stop() else start()
    }

    fun start() {
        if ((timeline?.durationUs ?: 0L) <= 0L) return
        viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.Play) }
                .onFailure { fail(it) }
            playhead = editorCoordinator.state.value.playheadUs
            playing = editorCoordinator.state.value.isPlaying
        }
    }

    fun stop() {
        playing = false
        seekJob?.cancel()
        seekJob = null
        viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.Pause) }
                .onFailure { fail(it) }
        }
    }

    /** Follows the coordinator's playback clock; stops at the end. Called once a frame. */
    fun tick() {
        if (!playing || playbackTickJob?.isActive == true) return
        playbackTickJob = viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.PlaybackTick) }
                .onFailure { fail(it) }
            val state = editorCoordinator.state.value
            playhead = state.playheadUs
            playing = state.isPlaying
        }
    }

    /** When the playhead was last scrubbed ([android.os.SystemClock.uptimeMillis]): the monitor reads the light scrub copies until it rests. */
    var scrubbedAt by mutableLongStateOf(0L)
        private set

    /** Moves the playhead (scrubbing): playback stops, the player follows. */
    fun scrub(to: Long) {
        scrubbedAt = android.os.SystemClock.uptimeMillis()
        if (playing) stop()
        val end = timeline?.durationUs ?: 0L
        val target = to.coerceIn(0L, end.coerceAtLeast(0L))
        playhead = target
        seekJob?.cancel()
        seekJob = viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.Seek(target)) }
                .onFailure { fail(it) }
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

    /** Ends a slider drag through the application coordinator. */
    fun endGesture() {
        viewModelScope.launch {
            runCatching { editorCoordinator.dispatch(EditorIntent.EndGesture) }
                .onFailure { fail(it) }
        }
    }

    /** Routes clip-property changes through the typed application mutation boundary. */
    fun patch(clipId: String, patch: JSONObject, gesture: String? = null) {
        dispatchMutation(
            EditorMutation.UpdateClipProperties(
                clipId = clipId,
                properties = patch.toEditorObjectValue(),
                gestureId = gesture,
            ),
        )
    }

    /** Applies one immutable property patch to each targeted clip as a single mutation batch. */
    fun patchManyUpdates(updates: List<Pair<String, JSONObject>>) {
        if (updates.isEmpty()) return
        dispatchMutation(EditorMutation.UpdateClipPropertiesBatch(
            updates.map { (clipId, patch) -> ClipPropertiesUpdate(clipId, patch.toEditorObjectValue()) },
        ))
    }

    fun setClipSpeed(clipId: String, speed: Double, gestureId: String? = null) {
        dispatchMutation(EditorMutation.SetClipSpeed(clipId, speed, gestureId))
    }

    fun setClipSpeedCurve(clipId: String, curve: Any) {
        dispatchMutation(EditorMutation.SetClipSpeedCurve(clipId, curve.toEditorValue()))
    }

    fun patchMany(clipIds: List<String>, patch: JSONObject) {
        if (clipIds.isEmpty()) return
        val properties = patch.toEditorObjectValue()
        dispatchMutation(EditorMutation.UpdateClipPropertiesBatch(
            clipIds.map { ClipPropertiesUpdate(it, properties) },
        ))
    }

    /** Applies a group of frame-accurate keyframe updates through the application command boundary. */
    fun setClipKeyframes(updates: List<ClipKeyframeUpdate>, gestureId: String? = null) {
        if (updates.isNotEmpty()) dispatchMutation(EditorMutation.SetClipKeyframes(updates, gestureId))
    }

    fun splitClips(clipIds: List<String>, atMicroseconds: Long) {
        if (clipIds.isNotEmpty()) dispatchMutation(EditorMutation.SplitClips(clipIds, atMicroseconds))
    }

    fun duplicateClip(clipId: String) {
        dispatchMutation(EditorMutation.DuplicateClip(clipId)) { updated -> selected = updated.createdId.ifEmpty { null } }
    }

    fun trimClip(clipId: String, leadingEdge: Boolean, deltaMicroseconds: Long) {
        dispatchMutation(EditorMutation.TrimClip(clipId, leadingEdge, deltaMicroseconds))
    }

    fun reorderMainClip(clipId: String, targetIndex: Int) {
        dispatchMutation(EditorMutation.ReorderMainClip(clipId, targetIndex))
    }

    fun moveClip(clipId: String, trackId: String, startMicroseconds: Long) {
        dispatchMutation(EditorMutation.MoveClip(clipId, trackId, startMicroseconds)) { selected = clipId }
    }

    fun toggleClipKeyframe(clipId: String, atMicroseconds: Long) {
        dispatchMutation(EditorMutation.ToggleClipKeyframe(clipId, atMicroseconds))
    }

    fun arrangeClip(clipId: String, targetClipId: String, above: Boolean) {
        dispatchMutation(EditorMutation.ArrangeClip(clipId, targetClipId, above)) { selected = clipId }
    }

    fun setLayerReach(clipId: String, everyVideo: Boolean) {
        dispatchMutation(EditorMutation.SetLayerReach(clipId, everyVideo)) { selected = clipId }
    }

    fun setLastingText(clipId: String) {
        dispatchMutation(EditorMutation.SetLastingText(clipId)) { selected = clipId }
    }

    fun autoSplitText(clipId: String) {
        dispatchMutation(EditorMutation.AutoSplitText(clipId)) { selected = clipId }
    }

    /** Keeps the animation preset's key cleanup, generated keys, effect state and metadata atomic. */
    fun applyClipAnimation(
        clipId: String,
        keyframes: List<ClipKeyframeUpdate>,
        clipProperties: JSONObject?,
        timelineExtraKey: String,
        timelineExtraValue: JSONObject?,
    ) {
        dispatchMutation(EditorMutation.ApplyClipAnimation(
            clipId = clipId,
            clearKeyProperties = listOf("opacity", "scale", "offsetX", "offsetY", "rotation"),
            keyframes = keyframes,
            clipProperties = clipProperties?.toEditorObjectValue(),
            timelineExtraKey = timelineExtraKey,
            timelineExtraValue = timelineExtraValue?.toEditorValue() ?: EditorValue.NullValue,
        ))
    }

    fun enterCaptions(text: String, atMicroseconds: Long) {
        if (text.isNotBlank()) dispatchMutation(EditorMutation.EnterCaptions(text, atMicroseconds))
    }

    fun cutRange(startMicroseconds: Long, endMicroseconds: Long) {
        dispatchMutation(EditorMutation.CutTimelineRange(startMicroseconds, endMicroseconds))
    }

    /** Common panel actions now dispatch typed application mutations rather than legacy edit lambdas. */
    fun deleteClips(clipIds: List<String>) {
        if (clipIds.isEmpty()) return
        dispatchMutation(EditorMutation.DeleteClips(clipIds)) {
            if (selected != null && clip(selected!!) == null) selected = null
        }
    }

    fun restackClip(clipId: String, amount: Int) {
        dispatchMutation(EditorMutation.RestackClip(clipId, amount))
    }

    fun setClipBackground(clipId: String, backgroundJson: String) {
        dispatchMutation(EditorMutation.SetClipBackground(clipId, backgroundJson))
    }

    fun setProjectBackground(backgroundJson: String) {
        dispatchMutation(EditorMutation.SetProjectBackground(backgroundJson))
    }

    fun setClipLoudnessMatch(clipId: String, enabled: Boolean) {
        dispatchMutation(EditorMutation.SetClipLoudnessMatch(clipId, enabled))
    }

    private suspend fun applyMutationNow(mutation: EditorMutation): TimelineView? {
        if (!hasSession) return null
        val result = runCatching {
            editorCoordinator.dispatch(EditorIntent.ApplyMutation(mutation))
            editorCoordinator.legacyTimeline
        }
        result.onSuccess { updated ->
            if (updated != null) timeline = updated
            scheduleSave()
        }.onFailure { fail(it) }
        return result.getOrNull()
    }

    private fun dispatchMutation(
        mutation: EditorMutation,
        onApplied: ((TimelineView) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            applyMutationNow(mutation)?.let { onApplied?.invoke(it) }
        }
    }

    private fun JSONObject.toEditorObjectValue(): EditorValue.ObjectValue =
        EditorValue.ObjectValue(keys().asSequence().associateWith { key -> get(key).toEditorValue() })

    private fun JSONArray.toEditorArrayValue(): EditorValue.ArrayValue =
        EditorValue.ArrayValue((0 until length()).map { get(it).toEditorValue() })

    private fun Any?.toEditorValue(): EditorValue = when (this) {
        null, JSONObject.NULL -> EditorValue.NullValue
        is JSONObject -> toEditorObjectValue()
        is JSONArray -> toEditorArrayValue()
        is String -> EditorValue.StringValue(this)
        is Number -> EditorValue.NumberValue(toDouble())
        is Boolean -> EditorValue.BooleanValue(this)
        else -> EditorValue.StringValue(toString())
    }

    private var beatsRead: Pair<ULong?, Map<String, List<Double>>> = null to emptyMap()

    /** Beat marks by media id, as times in the file in seconds; kept on the timeline, so undo covers them. */
    val beats: Map<String, List<Double>>
        get() {
            val revision = timeline?.revision
            if (beatsRead.first == revision && revision != null) return beatsRead.second
            val read = runCatching {
                val json = editorCoordinator.readTimelineExtra(BEATS)?.takeIf { it.isNotBlank() }?.let(::JSONObject) ?: JSONObject()
                json.keys().asSequence().associateWith { id ->
                    json.optJSONArray(id)?.let { a -> (0 until a.length()).map { a.optDouble(it) } }.orEmpty()
                }
            }.getOrDefault(emptyMap())
            beatsRead = revision to read
            return read
        }

    private var captionsRead: Pair<ULong?, Set<String>> = null to emptySet()

    /** The titles that are the timeline's captions, by id: made by Auto captions, Enter captions or a caption file. */
    val captions: Set<String>
        get() {
            val revision = timeline?.revision
            if (captionsRead.first == revision && revision != null) return captionsRead.second
            val read = runCatching {
                val ids = editorCoordinator.readTimelineExtra("capcraftCaptions")?.takeIf { it.isNotBlank() }?.let { JSONArray(it) } ?: JSONArray()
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
        val all = JSONObject()
        beats.forEach { (id, list) -> if (id != mediaId) all.put(id, org.json.JSONArray(list)) }
        if (!marks.isNullOrEmpty()) all.put(mediaId, org.json.JSONArray(marks.sorted()))
        dispatchMutation(EditorMutation.SetTimelineExtra(BEATS, if (all.length() == 0) null else all.toEditorObjectValue()))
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

    fun toggleMainSound() {
        val main = timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN } ?: return
        dispatchMutation(EditorMutation.SetTrackMuted(main.trackId, !main.muted))
        message = if (main.muted) "Clip audio on" else "Clip audio muted"
    }

    fun switchToOverlay(clip: ClipView) {
        dispatchMutation(EditorMutation.MoveClipToOverlay(clip.id)) { selected = clip.id }
    }

    fun switchToMain(clip: ClipView) {
        dispatchMutation(EditorMutation.MoveClipToMain(clip.id)) { selected = clip.id }
    }

    fun extractAudio(clip: ClipView) {
        dispatchMutation(EditorMutation.ExtractAudio(clip.id)) { selected = it.createdId.ifEmpty { null } }
    }

    /** Whether [clip]'s sound was pulled out onto a track of its own and is still there. */
    fun extracted(clip: ClipView): Boolean {
        val mark = "\"detachedFrom\":\"${clip.id}\""
        return timeline?.rows?.any { row -> row.clips.any { it.json.contains(mark) } } == true
    }

    /** Takes [clip]'s extracted sound back into it, the sound's track clip gone. */
    fun recoverAudio(clip: ClipView) {
        dispatchMutation(EditorMutation.ReattachAudio(clip.id))
    }

    /** The project's linkage note: the main clips whose followers stay put. */
    private fun linkageNote(): JSONObject =
        runCatching { editorCoordinator.readTimelineExtra(LINKAGE_EXTRA)?.takeIf { it.isNotBlank() }?.let(::JSONObject) }.getOrNull() ?: JSONObject()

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
        dispatchMutation(EditorMutation.SetTimelineExtra(LINKAGE_EXTRA, if (note.length() == 0) null else note.toEditorObjectValue()))
        message = if (had) "Linked to this clip" else "Unlinked from this clip"
    }

    fun freeze(clip: ClipView) {
        dispatchMutation(EditorMutation.FreezeClip(clip.id, playhead)) {
            selected = it.createdId.ifEmpty { clip.id }
        }
    }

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
        if (!hasSession) return
        viewModelScope.launch {
            busy = "Importing"
            val file = withContext(Threads.commands) {
                runCatching { Media.importUri(getApplication(), path, uri) }
            }.getOrElse {
                busy = null
                fail(it)
                return@launch
            }
            applyMutationNow(EditorMutation.ReplaceClipMedia(clip.id, file.absolutePath))
            busy = null
        }
    }

    fun reverse(clip: ClipView) {
        if (!hasSession) return
        viewModelScope.launch {
            busy = "Reversing"
            applyMutationNow(EditorMutation.ReverseClip(clip.id))
            busy = null
        }
    }

    // UI-facing id overloads keep Dock and other presentation consumers independent of ClipView.
    fun toggleCleaner(clipId: String, id: String, name: String) = clip(clipId)?.let { toggleCleaner(it, id, name) }
    fun switchToOverlay(clipId: String) = clip(clipId)?.let(::switchToOverlay)
    fun switchToMain(clipId: String) = clip(clipId)?.let(::switchToMain)
    fun extractAudio(clipId: String) = clip(clipId)?.let(::extractAudio)
    fun extracted(clipId: String): Boolean = clip(clipId)?.let(::extracted) ?: false
    fun recoverAudio(clipId: String) = clip(clipId)?.let(::recoverAudio)
    fun unlinked(clipId: String): Boolean = clip(clipId)?.let(::unlinked) ?: false
    fun toggleUnlinked(clipId: String) = clip(clipId)?.let(::toggleUnlinked)
    fun freeze(clipId: String) = clip(clipId)?.let(::freeze)
    fun mirror(clipId: String) = clip(clipId)?.let(::mirror)
    fun rotate(clipId: String) = clip(clipId)?.let(::rotate)
    fun replace(clipId: String, uri: Uri) = clip(clipId)?.let { replace(it, uri) }

    /** Adds a title at the playhead, selects it and hands its id to [onCreated]. */
    fun addText(style: JSONObject, durationUs: Long = 3_000_000, onCreated: (String) -> Unit = {}) {
        dispatchMutation(EditorMutation.AddText(playhead, durationUs, style.toString())) { updated ->
            updated.createdId.ifEmpty { null }?.also(onCreated)?.let { selected = it }
        }
    }

    /** Adds a filter or effect layer at the playhead and selects it. */
    fun addLayer(effectId: String, name: String, durationUs: Long = 3_000_000) {
        dispatchMutation(EditorMutation.AddLayer(effectId, name, playhead, durationUs)) {
            selected = it.createdId.ifEmpty { null }
        }
    }

    /** Copies a picked picture and sets it as the canvas or selected clip background. */
    fun setBackgroundImage(uri: Uri, clipId: String?) {
        if (!hasSession) return
        viewModelScope.launch {
            val file = withContext(Threads.commands) {
                runCatching { Media.importUri(getApplication(), path, uri) }
            }.getOrElse {
                fail(it)
                return@launch
            }
            applyMutationNow(EditorMutation.SetBackgroundImage(clipId, file.absolutePath))
        }
    }

    /** Adds a sticker picture at the playhead and selects the new clip. */
    fun addSticker(file: java.io.File) {
        dispatchMutation(EditorMutation.AddStickerFromPath(file.absolutePath, playhead, 3_000_000L)) {
            selected = it.createdId.ifEmpty { null }
        }
    }

    /** Adds a frame-sized drawing as an overlay at the playhead. */
    fun addDrawing(file: java.io.File) {
        dispatchMutation(EditorMutation.AddOverlayFromPath(file.absolutePath, playhead)) {
            selected = it.createdId.ifEmpty { null }
        }
    }

    /** A picture of the user's own, copied into the project and placed as a sticker. */
    fun addStickerFrom(uri: Uri) {
        viewModelScope.launch {
            val file = withContext(Threads.commands) { runCatching { Media.importUri(getApplication(), path, uri) }.getOrNull() }
            if (file == null) message = "Could not add that picture" else addSticker(file)
        }
    }

    /**
     * A finished voice-over recording (or any sound file, its sound alone) placed on an audio row at
     * [atUs]; [then] gets the new clip's id once it is on the timeline.
     */
    fun addRecording(file: java.io.File, atUs: Long, then: ((String) -> Unit)? = null) {
        dispatchMutation(EditorMutation.AddAudioFromPath(file.absolutePath, atUs)) { updated ->
            updated.createdId.takeIf { it.isNotEmpty() }?.let { then?.invoke(it) }
        }
    }

    /** The teleprompter's script, shown over the preview while a voice-over records. */
    var prompter by mutableStateOf("")

    /** The tool finder is open over the editor. */
    var toolSearch by mutableStateOf(false)

    /** A voice-over is being recorded. */
    var recording by mutableStateOf(false)

    /** The transcript heard for this project, kept while it is open; null until one is made. */
    var transcript: List<TranscriptLineData>? by mutableStateOf(null)

    /** Silences the timeline's sound (while recording a voice-over). */
    fun setMuted(muted: Boolean) {
        viewModelScope.launch {
            runCatching { editorCoordinator.setMuted(muted) }
                .onFailure { fail(it) }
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
        if (timeline?.rows?.none { it.kind == RowKind.MAIN } != false) return
        dispatchMutation(EditorMutation.SetMainClipsFill(fill))
    }

    // the captions as SubRip, between being written and the user saying where they go
    private var captionsOut: String? = null

    /**
     * The timeline's captions written as SubRip; [save] then asks where, from a name made as an
     * export's is. A timeline with no captions says so instead.
     */
    fun exportCaptions(save: (String) -> Unit) {
        if (!hasSession) return
        viewModelScope.launch {
            val result = runCatching { editorCoordinator.exportCaptionsSrt() }
            result.onSuccess { text ->
                captionsOut = text
                save("CapCraft_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".srt")
            }.onFailure { fail(it) }
        }
    }

    /** Writes the captions [exportCaptions] made to the file the user chose. */
    fun saveCaptions(uri: Uri) {
        val text = captionsOut ?: return
        captionsOut = null
        viewModelScope.launch {
            val result = withContext(Threads.commands) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                        ?: error("Could not write the file.")
                }
            }
            result.onSuccess { message = "Captions saved" }.onFailure { fail(it) }
        }
    }

    /** Reads a SubRip or WebVTT file and delegates caption insertion to the editor coordinator. */
    fun importCaptions(uri: Uri) {
        if (!hasSession) return
        viewModelScope.launch {
            val contents = withContext(Threads.commands) {
                runCatching {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Could not read the file.")
                    if (bytes.size > 4 shl 20) error("That file is too big to be captions.")
                    String(bytes, Charsets.UTF_8)
                }
            }.getOrElse {
                fail(it)
                return@launch
            }
            if (applyMutationNow(EditorMutation.ImportCaptions(contents)) != null) {
                message = "Captions added"
            }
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
        message = error.userMessage
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(800)
            runCatching { editorCoordinator.dispatch(EditorIntent.Save) }
        }
    }

    /** Writes the project now through the application coordinator. */
    suspend fun saveNow() {
        saveJob?.cancel()
        editorCoordinator.dispatch(EditorIntent.Save)
    }

    /** Saves the project, stops playback, and removes an empty draft through the coordinator. */
    suspend fun close() {
        saveJob?.cancel()
        seekJob?.cancel()
        seekJob = null
        playbackTickJob?.cancel()
        editorCoordinator.close()
    }

    override fun onCleared() {
        seekJob?.cancel()
        playbackTickJob?.cancel()
        editorCoordinator.release()
        super.onCleared()
    }

    class Factory(private val app: Application, private val path: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = EditorViewModel(app, path) as T
    }
}
