package io.github.artcraftandroid.capcraft.ui.editor.presentation

/**
 * UI-facing timeline lane categories.
 *
 * This enum is an application presentation type. It is intentionally independent from engine
 * enums so timeline layout and gestures do not depend on native/domain implementation classes.
 */
enum class TimelineLaneKind {
    MAIN,
    OVERLAY,
    AUDIO,
    TEXT,
    EFFECT,
    FILTER,
}

/** The minimal immutable clip read model required to draw and interact with the timeline. */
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
)

/** Immutable lane read model used by timeline geometry and touch handling. */
data class TimelineRowPresentation(
    val trackId: String,
    val kind: TimelineLaneKind,
    val muted: Boolean,
    val visible: Boolean,
    val allVideos: Boolean,
    val clips: List<TimelineClipPresentation>,
)

/** Snapshot consumed by timeline UI; no engine session, decoder, or native object is exposed. */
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

/** Microseconds as the timeline clock shows them: 00:07, or 1:02:03 past an hour. */
fun timelineClock(microseconds: Long): String {
    val totalSeconds = microseconds.coerceAtLeast(0L) / 1_000_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds / 60L) % 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

/** Clip duration label with one decimal place, such as 3.2s. */
fun timelineSeconds1(microseconds: Long): String = "%.1fs".format(microseconds / 1_000_000.0)
