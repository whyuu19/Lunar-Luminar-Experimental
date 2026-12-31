package io.github.artcraftandroid.capcraft.engine.api

import io.github.artcraftandroid.capcraft.domain.model.AssetId
import io.github.artcraftandroid.capcraft.domain.model.MediaKind
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate

/** A source identifier that is opaque to the domain layer (content URI, file, or provider token). */
@JvmInline
value class MediaSource(val value: String) {
    init {
        require(value.isNotBlank()) { "Media source cannot be blank." }
    }
}

data class MediaMetadata(
    val kind: MediaKind,
    val durationMicroseconds: Long?,
    val width: Int?,
    val height: Int?,
    val frameRate: RationalFrameRate?,
    val audioChannelCount: Int?,
    val audioSampleRate: Int?,
) {
    init {
        require(durationMicroseconds == null || durationMicroseconds >= 0L)
        require(width == null || width > 0)
        require(height == null || height > 0)
        require(audioChannelCount == null || audioChannelCount > 0)
        require(audioSampleRate == null || audioSampleRate > 0)
    }
}

data class MediaImportRequest(
    val source: MediaSource,
    val projectLocation: ProjectLocation,
)

data class ImportedMediaAsset(
    val id: AssetId,
    val sourceLocation: String,
    val displayName: String,
    val metadata: MediaMetadata,
)

data class ThumbnailRequest(
    val assetId: AssetId,
    val timestampMicroseconds: Long,
    val maximumWidth: Int,
    val maximumHeight: Int,
) {
    init {
        require(timestampMicroseconds >= 0L)
        require(maximumWidth > 0 && maximumHeight > 0)
    }
}

/**
 * Platform-neutral media port. Decoder implementations and Android MediaCodec/URI access remain
 * behind adapters; all expensive operations are suspending and coroutine-cancellable.
 */
interface MediaEngine {
    suspend fun inspect(source: MediaSource): MediaMetadata
    suspend fun import(request: MediaImportRequest): ImportedMediaAsset
}
