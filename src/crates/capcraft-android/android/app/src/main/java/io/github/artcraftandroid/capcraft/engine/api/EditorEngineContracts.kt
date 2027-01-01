package io.github.artcraftandroid.capcraft.engine.api

import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommand
import io.github.artcraftandroid.capcraft.domain.model.ProjectFormat
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import kotlinx.coroutines.flow.Flow

@JvmInline
value class EngineSessionId(val value: String) {
    init {
        require(value.isNotBlank()) { "Engine session ID cannot be blank." }
    }
}

@JvmInline
value class CommandId(val value: String) {
    init {
        require(value.isNotBlank()) { "Command ID cannot be blank." }
    }
}

/** Opaque project location. Android URI/path interpretation belongs to a platform adapter. */
@JvmInline
value class ProjectLocation(val value: String) {
    init {
        require(value.isNotBlank()) { "Project location cannot be blank." }
    }
}

data class OpenProjectRequest(
    val projectId: ProjectId,
    val location: ProjectLocation,
)

data class CreateProjectRequest(
    val projectId: ProjectId,
    val name: String,
    val location: ProjectLocation,
    val format: ProjectFormat,
    val createdAtEpochMillis: Long,
) {
    init {
        require(name.isNotBlank())
        require(createdAtEpochMillis >= 0L)
    }
}

/**
 * Marker for typed commands defined by feature modules.
 *
 * A command is immutable and revision-aware. Concrete timeline, animation, media, and effect
 * commands will be introduced alongside their owning domain phases.
 */
interface EditorCommand {
    val id: CommandId
    val expectedRevision: Long?
}

/** Engine API adapter for immutable Project Core commands; the domain stays engine-agnostic. */
data class ProjectEditorCommand(val projectCommand: ProjectCommand) : EditorCommand {
    override val id: CommandId = CommandId(projectCommand.metadata.commandId)
    override val expectedRevision: Long? = projectCommand.metadata.expectedRevision
}

sealed interface CommandOutcome {
    data class Applied(
        val commandId: CommandId,
        val newRevision: Long,
    ) : CommandOutcome

    data class Rejected(
        val commandId: CommandId,
        val failure: EngineFailure,
    ) : CommandOutcome
}

sealed interface EngineEvent {
    data class ProjectRevisionChanged(
        val projectId: ProjectId,
        val revision: Long,
    ) : EngineEvent

    data class OperationProgress(
        val operationId: String,
        val stage: String,
        val completedUnits: Long,
        val totalUnits: Long?,
    ) : EngineEvent

    data class OperationFailed(
        val operationId: String,
        val failure: EngineFailure,
    ) : EngineEvent
}

/** Stable, user-safe failure information crossing the engine/application boundary. */
data class EngineFailure(
    val code: String,
    val message: String,
    val recoverable: Boolean,
) {
    init {
        require(code.isNotBlank()) { "Engine failure code cannot be blank." }
        require(message.isNotBlank()) { "Engine failure message cannot be blank." }
    }
}

/**
 * Canonical project/session port consumed by application coordination.
 *
 * Implementations own their internal threads/resources. Calls are suspending so UI callers do not
 * need to know which executor, native worker, codec, or graphics backend performs the operation.
 */
interface EditorSession {
    val id: EngineSessionId
    val projectId: ProjectId
    val events: Flow<EngineEvent>

    suspend fun snapshot(): ProjectSnapshot
    suspend fun execute(command: EditorCommand): CommandOutcome
    suspend fun save()
    suspend fun close()
}

/** Entry point for opening and creating editor sessions. */
interface EditorEngine {
    suspend fun openProject(request: OpenProjectRequest): EditorSession
    suspend fun createProject(request: CreateProjectRequest): EditorSession
}
