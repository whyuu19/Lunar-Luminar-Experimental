package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.ClipTransformPresentation
import io.github.artcraftandroid.capcraft.application.editor.EditorTimelineReadCoordinator
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext

/**
 * Transitional read adapter for evaluated clip transforms.
 *
 * The supplied session provider borrows the active editor session; this adapter never opens or
 * destroys a project session of its own.
 */
class LegacyEditorTimelineReadCoordinator(
    private val sessionProvider: () -> MobileSession?,
) : EditorTimelineReadCoordinator {
    override suspend fun clipTransformAt(
        clipId: String,
        atMicroseconds: Long,
    ): ClipTransformPresentation? {
        require(clipId.isNotBlank())
        require(atMicroseconds >= 0L)
        val activeSession = sessionProvider() ?: return null
        return withContext(Threads.commands) {
            runCatching {
                activeSession.clipBoxes(atMicroseconds)
                    .firstOrNull { it.clipId == clipId }
                    ?.let { box ->
                        ClipTransformPresentation(
                            clipId = box.clipId,
                            offsetX = box.offsetX,
                            offsetY = box.offsetY,
                            scale = box.scale,
                            rotation = box.rotation,
                        )
                    }
            }.getOrNull()
        }
    }
}
