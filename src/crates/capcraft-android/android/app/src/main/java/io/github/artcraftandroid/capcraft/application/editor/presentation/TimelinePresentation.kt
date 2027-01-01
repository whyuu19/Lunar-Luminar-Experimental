package io.github.artcraftandroid.capcraft.application.editor.presentation

/** Stable lane categories exposed by the editor application boundary. */
enum class TimelineLaneKind {
    MAIN,
    OVERLAY,
    AUDIO,
    TEXT,
    EFFECT,
    FILTER,
}

/** Minimal immutable clip read model for timeline and editor presentation. */
data class TimelineClipPresentation(
    val id: String,
    val mediaId: String,
    val kind: String,
    val path: String,
    val name: String,
    val text: String,
    val startUs: Long,
    val durationUs: Long,
    val sourceStartUs: Long,
    val mediaDurationUs: Long,
    val speed: Double,
    val volume: Double,
    val fadeInUs: Long,
    val fadeOutUs: Long,
    val keysUs: List<Long>,
    val audible: Boolean,
    val muted: Boolean,
    val effectId: String,
    val mediaWidth: Int,
    val mediaHeight: Int,
)

/** Immutable lane read model consumed by editor presentation. */
data class TimelineRowPresentation(
    val trackId: String,
    val kind: TimelineLaneKind,
    val muted: Boolean,
    val visible: Boolean,
    val allVideos: Boolean,
    val clips: List<TimelineClipPresentation>,
)

/** Timeline snapshot exposed across the application/UI boundary. */
data class TimelinePresentation(
    val width: Int,
    val height: Int,
    val fpsNumerator: Long,
    val fpsDenominator: Long,
    val durationUs: Long,
    val revision: Long,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val rows: List<TimelineRowPresentation>,
)
