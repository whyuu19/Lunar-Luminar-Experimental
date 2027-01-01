package io.github.artcraftandroid.capcraft.domain.model

import io.github.artcraftandroid.capcraft.domain.time.FrameDuration
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate
import java.util.UUID

@JvmInline
value class ProjectId(val value: String) { init { require(value.isNotBlank()) } }
@JvmInline
value class TrackId(val value: String) { init { require(value.isNotBlank()) } }
@JvmInline
value class ClipId(val value: String) { init { require(value.isNotBlank()) } }
@JvmInline
value class AssetId(val value: String) { init { require(value.isNotBlank()) } }

/** Persisted identifiers are generated once; identity never depends on list position. */
object ProjectIds {
    fun project() = ProjectId(UUID.randomUUID().toString())
    fun track() = TrackId(UUID.randomUUID().toString())
    fun clip() = ClipId(UUID.randomUUID().toString())
    fun asset() = AssetId(UUID.randomUUID().toString())
}

data class ProjectFormat(val width: Int, val height: Int, val frameRate: RationalFrameRate) {
    init { require(width >= 2 && height >= 2) { "Project dimensions must be at least 2 × 2." } }
}

/** JSON-compatible, platform-neutral values for extensible project properties. */
sealed interface ProjectValue {
    data class ObjectValue(val fields: Map<String, ProjectValue>) : ProjectValue {
        init { require(fields.keys.all(String::isNotBlank)) }
    }
    data class ArrayValue(val items: List<ProjectValue>) : ProjectValue
    data class StringValue(val value: String) : ProjectValue
    data class NumberValue(val value: Double) : ProjectValue {
        init { require(value.isFinite()) { "Project numbers must be finite." } }
    }
    data class BooleanValue(val value: Boolean) : ProjectValue
    data object NullValue : ProjectValue
}

enum class TrackKind { MAIN_VIDEO, VIDEO, AUDIO, TEXT, OVERLAY, EFFECT }
enum class MediaKind { VIDEO, AUDIO, IMAGE }

/**
 * Canonical immutable editing state. Runtime objects such as views, bitmaps, decoders, native
 * pointers, GPU resources, threads, and file descriptors are prohibited from this model.
 *
 * Cross-record integrity is checked by ProjectValidator so imported documents can return a
 * complete issue report rather than failing on the first duplicate or dangling reference.
 */
data class ProjectSnapshot(
    val id: ProjectId,
    val name: String,
    val format: ProjectFormat,
    val revision: Long,
    val tracks: List<TimelineTrackSnapshot>,
    val assets: List<MediaAssetSnapshot>,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val properties: Map<String, ProjectValue> = emptyMap(),
) {
    init {
        require(name.isNotBlank())
        require(revision >= 0L)
        require(createdAtEpochMillis >= 0L && updatedAtEpochMillis >= 0L)
        require(schemaVersion > 0)
        require(properties.keys.all(String::isNotBlank))
    }
    companion object { const val CURRENT_SCHEMA_VERSION: Int = 1 }
}

data class TimelineTrackSnapshot(
    val id: TrackId,
    val name: String,
    val kind: TrackKind,
    val order: Int,
    val isMuted: Boolean = false,
    val isHidden: Boolean = false,
    val isLocked: Boolean = false,
    val clips: List<TimelineClipSnapshot> = emptyList(),
    val properties: Map<String, ProjectValue> = emptyMap(),
) {
    init {
        require(name.isNotBlank())
        require(order >= 0)
        require(properties.keys.all(String::isNotBlank))
    }
}

data class TimelineClipSnapshot(
    val id: ClipId,
    val assetId: AssetId?,
    val timelineStart: FramePosition,
    val duration: FrameDuration,
    val sourceStart: FramePosition = FramePosition(0L),
    val enabled: Boolean = true,
    val transform: Transform2D = Transform2D(),
    val properties: Map<String, ProjectValue> = emptyMap(),
) {
    init { require(properties.keys.all(String::isNotBlank)) }
}

data class MediaAssetSnapshot(
    val id: AssetId,
    val kind: MediaKind,
    /** Opaque persisted locator; URI/path interpretation belongs to a platform adapter. */
    val sourceLocation: String,
    val displayName: String,
    val durationMicroseconds: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val properties: Map<String, ProjectValue> = emptyMap(),
) {
    init {
        require(sourceLocation.isNotBlank())
        require(displayName.isNotBlank())
        require(durationMicroseconds == null || durationMicroseconds >= 0L)
        require(width == null || width > 0)
        require(height == null || height > 0)
        require(properties.keys.all(String::isNotBlank))
    }
}

/** 2D-only transform; no perspective, depth, camera, or mesh state. */
data class Transform2D(
    val positionX: Float = 0f,
    val positionY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
    val anchorX: Float = 0.5f,
    val anchorY: Float = 0.5f,
    val opacity: Float = 1f,
) {
    init {
        require(listOf(positionX, positionY, scaleX, scaleY, rotationDegrees, anchorX, anchorY, opacity)
            .all(Float::isFinite))
        require(opacity in 0f..1f)
    }
}
