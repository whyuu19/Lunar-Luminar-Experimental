package io.github.artcraftandroid.capcraft.application.projects

/**
 * UI-safe, immutable project summary. Paths and cover paths are opaque strings; Compose does
 * not know the legacy storage record or engine binding type.
 */
data class ProjectSummaryPresentation(
    val path: String,
    val name: String,
    val cover: String?,
    val modifiedMs: Long,
    val durationUs: Long,
    val sizeBytes: Long,
)

/** Project-library use cases consumed by the Home application surface. */
interface ProjectLibraryPort {
    suspend fun listProjects(): List<ProjectSummaryPresentation>
    suspend fun listTrash(): List<ProjectSummaryPresentation>
    suspend fun createProject(name: String, width: Int, height: Int, framesPerSecond: Int): ProjectSummaryPresentation
    suspend fun rename(path: String, newName: String)
    suspend fun duplicate(path: String, name: String)
    suspend fun moveToTrash(path: String)
    suspend fun moveManyToTrash(paths: Set<String>)
    suspend fun restore(path: String)
    suspend fun delete(path: String)
    suspend fun importedMediaUris(projectPath: String): List<String>
}
