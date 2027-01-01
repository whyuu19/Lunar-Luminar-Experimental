package io.github.artcraftandroid.capcraft.application.editor

/**
 * Narrow read-only timeline query port used by editor panels that need evaluated transform data.
 *
 * Implementations own legacy/native lookup and thread dispatch. The UI receives only immutable
 * scalar presentation values and never handles ClipBox or a MobileSession.
 */
interface EditorTimelineReadCoordinator {
    suspend fun clipTransformAt(
        clipId: String,
        atMicroseconds: Long,
    ): ClipTransformPresentation?
}

data class ClipTransformPresentation(
    val clipId: String,
    val offsetX: Double,
    val offsetY: Double,
    val scale: Double,
    val rotation: Double,
)
