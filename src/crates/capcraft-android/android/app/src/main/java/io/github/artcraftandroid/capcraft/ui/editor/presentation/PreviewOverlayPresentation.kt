package io.github.artcraftandroid.capcraft.ui.editor.presentation

/**
 * Immutable, UI-facing geometry and 2D transform state for an overlay at the current playhead.
 * The original engine box and its resource ownership remain inside the ViewModel adapter.
 */
data class PreviewOverlayBoxPresentation(
    val clipId: String,
    val cx: Double,
    val cy: Double,
    val width: Double,
    val height: Double,
    val scale: Double,
    val rotation: Double,
    val offsetX: Double,
    val offsetY: Double,
)
