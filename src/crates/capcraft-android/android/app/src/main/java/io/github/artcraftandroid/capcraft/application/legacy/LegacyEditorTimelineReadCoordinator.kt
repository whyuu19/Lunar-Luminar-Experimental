package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorTimelineReadCoordinator
import io.github.artcraftandroid.capcraft.application.editor.presentation.PreviewOverlayBoxPresentation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext

/**
 * Transitional read adapter for evaluated timeline overlay geometry.
 *
 * The supplied session provider borrows the active editor session; this adapter never opens or
 * destroys a project session of its own.
 */
class LegacyEditorTimelineReadCoordinator(
    private val sessionProvider: () -> MobileSession?,
) : EditorTimelineReadCoordinator {
    override suspend fun readBackgroundJson(clipId: String?): String? {
        val activeSession = sessionProvider() ?: return null
        return withContext(Threads.commands) {
            runCatching {
                val value = if (clipId.isNullOrBlank()) activeSession.background()
                    else activeSession.clipBackground(clipId)
                value.takeIf { it.isNotBlank() }
            }.getOrNull()
        }
    }

    override suspend fun clipTransformsAt(
        atMicroseconds: Long,
    ): List<PreviewOverlayBoxPresentation> {
        require(atMicroseconds >= 0L)
        val activeSession = sessionProvider() ?: return emptyList()
        return withContext(Threads.commands) {
            runCatching {
                activeSession.clipBoxes(atMicroseconds).map { box ->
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
}
