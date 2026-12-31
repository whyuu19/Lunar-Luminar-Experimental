package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.ui.editor.presentation.PreviewOverlayBoxPresentation
import io.github.artcraftandroid.capcraft.ui.editor.presentation.TimelinePresentation
import kotlinx.coroutines.flow.StateFlow

/**
 * Application-facing editor workspace boundary.
 *
 * Compose observes immutable workspace state and sends intents through this port. The coordinator
 * owns session lifecycle, command serialization, persistence scheduling, and translation between
 * canonical project snapshots and UI presentation. It must not expose MobileSession, TimelineView,
 * native handles, Bitmap, or backend-specific objects.
 *
 * This is the target contract for the editor migration. The existing legacy editor remains behind
 * an adapter until its command surface has been moved incrementally; this interface is not wired
 * into the current ViewModel yet.
 */
interface EditorCoordinator {
    val state: StateFlow<EditorWorkspaceState>

    suspend fun open(request: OpenEditorWorkspace)
    suspend fun dispatch(intent: EditorIntent)
    suspend fun save()
    suspend fun close()
}

/** Opaque request data; path interpretation belongs to the application/platform adapter. */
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
}
