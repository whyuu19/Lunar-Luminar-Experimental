package io.github.artcraftandroid.capcraft.application.projects

import io.github.artcraftandroid.capcraft.domain.model.ProjectDecodeResult
import io.github.artcraftandroid.capcraft.domain.model.ProjectDocumentCodec
import io.github.artcraftandroid.capcraft.domain.model.ProjectFactory
import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectSchemaMigration
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectValidationReport
import io.github.artcraftandroid.capcraft.domain.model.ProjectValidator
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate

@JvmInline
value class ProjectDocumentLocation(val value: String) {
    init { require(value.isNotBlank()) }
}

data class StoredProjectDocument(
    val contents: String,
    /** Opaque storage generation token used for atomic compare-and-swap writes. */
    val versionToken: String,
) {
    init { require(versionToken.isNotBlank()) }
}

sealed interface ProjectDocumentWriteOutcome {
    data class Written(val versionToken: String) : ProjectDocumentWriteOutcome {
        init { require(versionToken.isNotBlank()) }
    }
    data object Conflict : ProjectDocumentWriteOutcome
}

/**
 * Storage boundary for canonical project documents.
 *
 * expectedVersionToken == null means create only when no document exists. A non-null token requires
 * the stored generation to match exactly. Implementations must perform this check and replacement
 * atomically; filesystem durability/recovery details are owned by the storage phase.
 */
interface ProjectDocumentStore {
    suspend fun read(location: ProjectDocumentLocation): StoredProjectDocument?
    suspend fun writeAtomically(
        location: ProjectDocumentLocation,
        expectedVersionToken: String?,
        contents: String,
    ): ProjectDocumentWriteOutcome
}

data class CreateCanonicalProjectRequest(
    val location: ProjectDocumentLocation,
    val name: String,
    val width: Int,
    val height: Int,
    val frameRate: RationalFrameRate,
    val createdAtEpochMillis: Long,
    val projectId: ProjectId? = null,
)

enum class ProjectRepositoryAction { CREATED, OPENED, SAVED }

sealed interface ProjectRepositoryOutcome {
    data class Ready(
        val project: ProjectSnapshot,
        val versionToken: String,
        val action: ProjectRepositoryAction,
    ) : ProjectRepositoryOutcome

    data object NotFound : ProjectRepositoryOutcome
    data object Conflict : ProjectRepositoryOutcome
    data class InvalidDocument(val message: String) : ProjectRepositoryOutcome
    data class UnsupportedSchema(val foundVersion: Int, val supportedVersion: Int) : ProjectRepositoryOutcome
    data class InvalidProject(val project: ProjectSnapshot, val validation: ProjectValidationReport) : ProjectRepositoryOutcome
    data class Rejected(val code: String, val message: String) : ProjectRepositoryOutcome
}

/**
 * Application use cases for creating, reopening, validating, and saving canonical project snapshots.
 * The repository never interprets platform URIs/paths and never repairs invalid documents silently.
 */
class ProjectRepository(
    private val store: ProjectDocumentStore,
    private val migrations: List<ProjectSchemaMigration> = emptyList(),
) {
    suspend fun create(request: CreateCanonicalProjectRequest): ProjectRepositoryOutcome {
        val project = runCatching {
            ProjectFactory.createBlank(
                name = request.name,
                width = request.width,
                height = request.height,
                frameRate = request.frameRate,
                createdAtEpochMillis = request.createdAtEpochMillis,
                projectId = request.projectId ?: io.github.artcraftandroid.capcraft.domain.model.ProjectIds.project(),
            )
        }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.create.invalid", it.message ?: "Project cannot be created.")
        }
        val document = runCatching { ProjectDocumentCodec.encode(project) }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.serialize.failed", it.message ?: "Project cannot be serialized.")
        }
        val write = runCatching {
            store.writeAtomically(request.location, expectedVersionToken = null, contents = document)
        }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.storage.write_failed", it.message ?: "Project could not be stored.")
        }
        return when (write) {
            is ProjectDocumentWriteOutcome.Written ->
                ProjectRepositoryOutcome.Ready(project, write.versionToken, ProjectRepositoryAction.CREATED)
            ProjectDocumentWriteOutcome.Conflict -> ProjectRepositoryOutcome.Conflict
        }
    }

    suspend fun open(location: ProjectDocumentLocation): ProjectRepositoryOutcome {
        val stored = runCatching { store.read(location) }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.storage.read_failed", it.message ?: "Project could not be read.")
        } ?: return ProjectRepositoryOutcome.NotFound
        return decodeStored(stored, ProjectRepositoryAction.OPENED)
    }

    suspend fun save(
        location: ProjectDocumentLocation,
        project: ProjectSnapshot,
        expectedVersionToken: String,
    ): ProjectRepositoryOutcome {
        if (expectedVersionToken.isBlank()) {
            return ProjectRepositoryOutcome.Rejected("project.storage.token_missing", "A storage version token is required.")
        }
        val validation = ProjectValidator.validate(project)
        if (!validation.isValid) return ProjectRepositoryOutcome.InvalidProject(project, validation)

        val stored = runCatching { store.read(location) }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.storage.read_failed", it.message ?: "Project could not be read.")
        } ?: return ProjectRepositoryOutcome.NotFound
        if (stored.versionToken != expectedVersionToken) return ProjectRepositoryOutcome.Conflict

        val current = when (val decoded = ProjectDocumentCodec.decode(stored.contents, migrations)) {
            is ProjectDecodeResult.Success -> decoded.project
            is ProjectDecodeResult.InvalidProject -> return ProjectRepositoryOutcome.InvalidProject(decoded.project, decoded.validation)
            is ProjectDecodeResult.UnsupportedSchema ->
                return ProjectRepositoryOutcome.UnsupportedSchema(decoded.foundVersion, decoded.supportedVersion)
            is ProjectDecodeResult.InvalidDocument -> return ProjectRepositoryOutcome.InvalidDocument(decoded.message)
        }
        if (current.id != project.id) {
            return ProjectRepositoryOutcome.Rejected("project.identity.mismatch", "The snapshot belongs to another project.")
        }
        if (project.revision < current.revision) {
            return ProjectRepositoryOutcome.Rejected("project.revision.stale", "A snapshot older than the stored project cannot be saved.")
        }
        if (project.revision == current.revision) {
            if (project != current) {
                return ProjectRepositoryOutcome.Rejected(
                    "project.revision.not_advanced",
                    "Changed project content must advance the project revision before saving.",
                )
            }
            return ProjectRepositoryOutcome.Ready(project, stored.versionToken, ProjectRepositoryAction.SAVED)
        }
        val document = runCatching { ProjectDocumentCodec.encode(project) }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.serialize.failed", it.message ?: "Project cannot be serialized.")
        }
        val write = runCatching {
            store.writeAtomically(location, expectedVersionToken, document)
        }.getOrElse {
            return ProjectRepositoryOutcome.Rejected("project.storage.write_failed", it.message ?: "Project could not be stored.")
        }
        return when (write) {
            is ProjectDocumentWriteOutcome.Written ->
                ProjectRepositoryOutcome.Ready(project, write.versionToken, ProjectRepositoryAction.SAVED)
            ProjectDocumentWriteOutcome.Conflict -> ProjectRepositoryOutcome.Conflict
        }
    }

    private fun decodeStored(
        stored: StoredProjectDocument,
        action: ProjectRepositoryAction,
    ): ProjectRepositoryOutcome = when (val decoded = ProjectDocumentCodec.decode(stored.contents, migrations)) {
        is ProjectDecodeResult.Success ->
            ProjectRepositoryOutcome.Ready(decoded.project, stored.versionToken, action)
        is ProjectDecodeResult.InvalidProject ->
            ProjectRepositoryOutcome.InvalidProject(decoded.project, decoded.validation)
        is ProjectDecodeResult.UnsupportedSchema ->
            ProjectRepositoryOutcome.UnsupportedSchema(decoded.foundVersion, decoded.supportedVersion)
        is ProjectDecodeResult.InvalidDocument ->
            ProjectRepositoryOutcome.InvalidDocument(decoded.message)
    }
}
