package io.github.artcraftandroid.capcraft.domain.model

import io.github.artcraftandroid.capcraft.domain.time.FrameDuration
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate

@JvmInline
value class ProjectId(val value: String) {
    init {
        require(value.isNotBlank()) { "Project ID cannot be blank." }
    }
}

@JvmInline
value class TrackId(val value: String) {
    init {
        require(value.isNotBlank()) { "Track ID cannot be blank." }
    }
}

@JvmInline
value class ClipId(val value: String) {
    init {
        require(value.isNotBlank()) { "Clip ID cannot be blank." }
    }
}

@JvmInline
value class AssetId(val value: String) {
    init {
        require(value.isNotBlank()) { "Asset ID cannot be blank." }
    }
}

data class ProjectFormat(
    val width: Int,
    val height: Int,
    val frameRate: RationalFrameRate,
) {
    init {
        require(width >= 2 && height >= 2) { "Project dimensions must be at least 2 × 2." }
    }
}

enum class TrackKind {
    MAIN_VIDEO,
    VIDEO,
    AUDIO,
    TEXT,
    OVERLAY,
    EFFECT,
}

enum class MediaKind {
    VIDEO,
    AUDIO,
    IMAGE,
}

/**
 * Backend-neutral immutable project read model.
 *
 * This model contains serializable editing state only. It must never contain Android Views,
 * Bitmaps, decoder instances, native pointers, GPU resources, threads, or cache entries.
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
) {
    init {
        require(name.isNotBlank()) { "Project name cannot be blank." }
        require(revision >= 0L) { "Project revision cannot be negative." }
        require(createdAtEpochMillis >= 0L && updatedAtEpochMillis >= 0L) {
            "Project timestamps cannot be negative."
        }
        require(schemaVersion > 0) { "Project schema version must be positive." }
        require(tracks.map { it.id }.distinct().size == tracks.size) { "Track IDs must be unique." }
        require(assets.map { it.id }.distinct().size == assets.size) { "Asset IDs must be unique." }
        require(tracks.flatMap { it.clips }.map { it.id }.distinct().size ==
            tracks.sumOf { it.clips.size }) { "Clip IDs must be unique across the project." }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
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
) {
    init {
        require(name.isNotBlank()) { "Track name cannot be blank." }
        require(order >= 0) { "Track order cannot be negative." }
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
)

data class MediaAssetSnapshot(
    val id: AssetId,
    val kind: MediaKind,
    /** Opaque persisted locator; platform-specific resolution belongs to a storage adapter. */
    val sourceLocation: String,
    val displayName: String,
    val durationMicroseconds: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
) {
    init {
        require(sourceLocation.isNotBlank()) { "Asset source location cannot be blank." }
        require(displayName.isNotBlank()) { "Asset display name cannot be blank." }
        require(durationMicroseconds == null || durationMicroseconds >= 0L) {
            "Asset duration cannot be negative."
        }
        require(width == null || width > 0) { "Asset width must be positive when present." }
        require(height == null || height > 0) { "Asset height must be positive when present." }
    }
}

/** 2D visual transform. This deliberately has no perspective, depth, camera, or mesh state. */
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
        require(
            listOf(positionX, positionY, scaleX, scaleY, rotationDegrees, anchorX, anchorY, opacity)
                .all(Float::isFinite),
        ) { "2D transform values must be finite." }
        require(opacity in 0f..1f) { "Opacity must be between 0 and 1." }
    }
}
