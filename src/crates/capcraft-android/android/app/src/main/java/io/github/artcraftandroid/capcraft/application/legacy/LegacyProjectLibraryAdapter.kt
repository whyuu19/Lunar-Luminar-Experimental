package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.projects.ProjectLibraryPort
import io.github.artcraftandroid.capcraft.application.projects.ProjectSummaryPresentation
import io.github.artcraftandroid.capcraft.core.ProjectSummary
import io.github.artcraftandroid.capcraft.core.createProject as legacyCreateProject
import io.github.artcraftandroid.capcraft.core.deleteProject as legacyDeleteProject
import io.github.artcraftandroid.capcraft.core.duplicateProject as legacyDuplicateProject
import io.github.artcraftandroid.capcraft.core.listProjects as legacyListProjects
import io.github.artcraftandroid.capcraft.core.listTrash as legacyListTrash
import io.github.artcraftandroid.capcraft.core.renameProject as legacyRenameProject
import io.github.artcraftandroid.capcraft.core.restoreProject as legacyRestoreProject
import io.github.artcraftandroid.capcraft.core.trashProject as legacyTrashProject
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.engine.Media
import kotlinx.coroutines.withContext

/**
 * Transitional anti-corruption adapter for the removed project-library API.
 *
 * This is the only Home-facing layer allowed to know the old ProjectSummary record and top-level
 * storage functions. Replace its implementation with the new Project Core/Storage services.
 * HomeScreen remains bound only to ProjectLibraryPort and presentation models.
 */
class LegacyProjectLibraryAdapter : ProjectLibraryPort {
    override suspend fun listProjects(): List<ProjectSummaryPresentation> =
        withContext(Threads.commands) { legacyListProjects().map { it.toPresentation() } }

    override suspend fun listTrash(): List<ProjectSummaryPresentation> =
        withContext(Threads.commands) { legacyListTrash().map { it.toPresentation() } }

    override suspend fun createProject(
        name: String,
        width: Int,
        height: Int,
        framesPerSecond: Int,
    ): ProjectSummaryPresentation = withContext(Threads.commands) {
        require(width > 0 && height > 0 && framesPerSecond > 0)
        legacyCreateProject(name, width.toUInt(), height.toUInt(), framesPerSecond.toUInt()).toPresentation()
    }

    override suspend fun rename(path: String, newName: String) {
        withContext(Threads.commands) { legacyRenameProject(path, newName); Unit }
    }

    override suspend fun duplicate(path: String, name: String) {
        withContext(Threads.commands) { legacyDuplicateProject(path, name); Unit }
    }

    override suspend fun moveToTrash(path: String) {
        withContext(Threads.commands) { legacyTrashProject(path); Unit }
    }

    override suspend fun moveManyToTrash(paths: Set<String>) {
        withContext(Threads.commands) {
            paths.forEach { legacyTrashProject(it) }
            Unit
        }
    }

    override suspend fun restore(path: String) {
        withContext(Threads.commands) { legacyRestoreProject(path); Unit }
    }

    override suspend fun delete(path: String) {
        withContext(Threads.commands) { legacyDeleteProject(path); Unit }
    }

    override suspend fun importedMediaUris(projectPath: String): List<String> =
        withContext(Threads.commands) { Media.imported(projectPath).toList() }

    private fun ProjectSummary.toPresentation() = ProjectSummaryPresentation(
        path = path,
        name = name,
        cover = cover,
        modifiedMs = modifiedMs,
        durationUs = durationUs,
        sizeBytes = sizeBytes,
    )
}
