package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation

/**
 * Narrow read-only timeline query port used by editor panels that need evaluated transform data.
 *
 * Implementations own legacy/native lookup and thread dispatch. The UI receives only immutable
 * presentation values and never handles ClipBox or a MobileSession.
 */
interface EditorTimelineReadCoordinator {
    suspend fun clipTransformsAt(atMicroseconds: Long): List<PreviewOverlayBoxPresentation>

    /** Returns the raw project or clip background document, if one is set. */
    suspend fun readBackgroundJson(clipId: String?): String?

    suspend fun clipTransformAt(
        clipId: String,
        atMicroseconds: Long,
    ): PreviewOverlayBoxPresentation? =
        clipTransformsAt(atMicroseconds).firstOrNull { it.clipId == clipId }
}
