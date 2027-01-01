package io.github.artcraftandroid.capcraft.application.editor

import io.github.artcraftandroid.capcraft.application.export.ExportCoordinator
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator

/**
 * Ports required by one editor workspace.
 *
 * The application composition root assembles these services. UI code does not construct or
 * reference a concrete legacy coordinator.
 */
data class EditorWorkspaceServices(
    val editor: EditorCoordinator,
    val preview: PreviewCoordinator,
    val export: ExportCoordinator,
)
