package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorCoordinator
import io.github.artcraftandroid.capcraft.application.editor.EditorIntent
import io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceState
import io.github.artcraftandroid.capcraft.application.editor.OpenEditorWorkspace
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.RowKind
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.core.clearPlayback
import io.github.artcraftandroid.capcraft.core.deleteProject
import io.github.artcraftandroid.capcraft.core.isPlaying
import io.github.artcraftandroid.capcraft.core.pause
import io.github.artcraftandroid.capcraft.core.play
import io.github.artcraftandroid.capcraft.core.positionUs
import io.github.artcraftandroid.capcraft.core.seek
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.ui.editor.presentation.TimelineClipPresentation
import io.github.artcraftandroid.capcraft.ui.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.ui.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.ui.editor.presentation.TimelineRowPresentation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Transitional application adapter for the previous editor session.
 *
 * This class owns MobileSession lifecycle and the legacy playback clock while the remaining edit
 * commands are migrated feature-by-feature. The ViewModel may temporarily borrow legacySession
 * for edit operations, but open/seek/playback/history/save/close/release stay behind this port.
 */
class LegacyEditorCoordinator(
    private val projectPath: String,
) : EditorCoordinator {
    private val mutableState = MutableStateFlow(EditorWorkspaceState())
    override val state: StateFlow<EditorWorkspaceState> = mutableState.asStateFlow()

    var legacySession: MobileSession? = null
        private set

    var legacyTimeline: TimelineView? = null
        private set

    override suspend fun open(request: OpenEditorWorkspace) {
        check(legacySession == null) { "An editor session is already open." }
        val opened = withContext(Threads.commands) {
            MobileSession.open(request.projectLocation)
        }
        legacySession = opened
        val initialTimeline = withContext(Threads.commands) { opened.view() }
        legacyTimeline = initialTimeline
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
            EditorIntent.Undo -> applyHistoryStep(undo = true)
            EditorIntent.Redo -> applyHistoryStep(undo = false)
            is EditorIntent.SelectClip -> publishSelection(intent.clipId)
            EditorIntent.Save -> save()
        }
    }

    private suspend fun applyHistoryStep(undo: Boolean) {
        val active = legacySession ?: return
        val result = withContext(Threads.commands) {
            val name = if (undo) active.undoName() else active.redoName()
            val updated = if (undo) active.undo() else active.redo()
            name to updated
        }
        legacyTimeline = result.second
        mutableState.value = mutableState.value.copy(
            timeline = result.second.toPresentation(),
            canUndo = result.second.canUndo,
            canRedo = result.second.canRedo,
            userMessage = result.first.takeIf(String::isNotEmpty)?.let {
                (if (undo) "Undo: " else "Redo: ") + it
            },
        )
    }

    /** Reads the legacy clock here so the ViewModel never calls its global playback functions. */
    fun refreshPlaybackClock(): EditorWorkspaceState {
        val current = mutableState.value
        if (!current.isPlaying) return current
        val end = legacyTimeline?.durationUs ?: 0L
        val position = runCatching { positionUs() }.getOrDefault(current.playheadUs)
        val stillPlaying = runCatching { isPlaying() }.getOrDefault(false)
        val reachedEnd = end > 0L && position >= end
        val next = current.copy(
            playheadUs = if (reachedEnd) end else position,
            isPlaying = stillPlaying && !reachedEnd,
        )
        mutableState.value = next
        if (reachedEnd) {
            CoroutineScope(Threads.commands).launch { runCatching { pause() } }
        }
        return next
    }

    fun publishLegacyTimeline(value: TimelineView?) {
        legacyTimeline = value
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

    override suspend fun save() {
        withContext(Threads.commands) { runCatching { legacySession?.save() } }
    }

    override suspend fun close() {
        val empty = legacyTimeline?.rows?.all { it.clips.isEmpty() } ?: false
        withContext(Threads.commands) {
            runCatching { pause() }
            runCatching { clearPlayback() }
            if (empty) runCatching { deleteProject(projectPath) }
            else runCatching { legacySession?.save() }
        }
        mutableState.value = mutableState.value.copy(isOpen = false, isPlaying = false)
    }

    /** Non-suspending ViewModel cleanup; session and native resource destruction stay here. */
    fun release() {
        runCatching { legacySession?.save() }
        runCatching { clearPlayback() }
        runCatching { legacySession?.destroy() }
        legacySession = null
        legacyTimeline = null
        mutableState.value = EditorWorkspaceState()
    }

    private fun TimelineView.toPresentation(): TimelinePresentation =
        TimelinePresentation(
            width = width.toInt(),
            height = height.toInt(),
            fpsNumerator = fpsNum.coerceAtLeast(1L),
            fpsDenominator = fpsDen.coerceAtLeast(1L),
            durationUs = durationUs,
            revision = revision,
            canUndo = canUndo,
            canRedo = canRedo,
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
                            volume = clip.volume,
                            fadeInUs = clip.fadeInUs,
                            fadeOutUs = clip.fadeOutUs,
                            keysUs = clip.keysUs,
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
