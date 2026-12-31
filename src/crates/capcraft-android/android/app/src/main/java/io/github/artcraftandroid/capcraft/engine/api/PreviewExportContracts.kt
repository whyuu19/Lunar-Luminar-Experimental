package io.github.artcraftandroid.capcraft.engine.api

import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate
import kotlinx.coroutines.flow.Flow

enum class PreviewQuality {
    DRAFT,
    BALANCED,
    HIGH,
}

data class PreviewRequest(
    val sessionId: EngineSessionId,
    val frame: FramePosition,
    val width: Int,
    val height: Int,
    val quality: PreviewQuality,
    /** Monotonically increasing within one editor session; stale requests may be discarded. */
    val sequence: Long,
) {
    init {
        require(width > 0 && height > 0)
        require(sequence >= 0L)
    }
}

data class PreviewFrameInfo(
    val frame: FramePosition,
    val width: Int,
    val height: Int,
    val renderedAtEpochMillis: Long,
)

/**
 * Lease over a rendered preview frame.
 *
 * The caller must close the lease when the UI/backend no longer needs the frame. The concrete
 * buffer/Bitmap/native texture is intentionally hidden behind this contract.
 */
interface PreviewFrameLease : AutoCloseable {
    val info: PreviewFrameInfo
}

interface PreviewEngine {
    suspend fun render(request: PreviewRequest): PreviewFrameLease

    /** Allows the coordinator to discard pending work older than the latest seek/playback request. */
    fun cancelPendingBefore(sessionId: EngineSessionId, sequence: Long)
}

@JvmInline
value class ExportJobId(val value: String) {
    init {
        require(value.isNotBlank()) { "Export job ID cannot be blank." }
    }
}

data class ExportProfile(
    val width: Int,
    val height: Int,
    val frameRate: RationalFrameRate,
    val videoBitrateBitsPerSecond: Int,
    val audioBitrateBitsPerSecond: Int?,
    val containerMimeType: String,
) {
    init {
        require(width >= 2 && height >= 2)
        require(videoBitrateBitsPerSecond > 0)
        require(audioBitrateBitsPerSecond == null || audioBitrateBitsPerSecond > 0)
        require(containerMimeType.isNotBlank())
    }
}

data class ExportRequest(
    val projectId: ProjectId,
    val capturedRevision: Long,
    val output: ProjectLocation,
    val profile: ExportProfile,
) {
    init {
        require(capturedRevision >= 0L)
    }
}

sealed interface ExportEvent {
    data class Progress(
        val stage: String,
        val completedUnits: Long,
        val totalUnits: Long?,
    ) : ExportEvent

    data class Completed(val output: ProjectLocation) : ExportEvent
    data class Failed(val failure: EngineFailure) : ExportEvent
    data object Cancelled : ExportEvent
}

/** A job is tied to a captured project revision; live edits must not mutate its input snapshot. */
interface ExportJob {
    val id: ExportJobId
    val events: Flow<ExportEvent>
    suspend fun cancel()
}

interface ExportEngine {
    suspend fun start(request: ExportRequest): ExportJob
}
