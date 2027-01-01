package io.github.artcraftandroid.capcraft.application.editor.presentation

/** Immutable geometry and 2D transform state for an overlay at the current playhead. */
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
