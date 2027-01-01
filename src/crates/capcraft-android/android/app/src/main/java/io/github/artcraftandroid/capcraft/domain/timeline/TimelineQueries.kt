package io.github.artcraftandroid.capcraft.domain.timeline

import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.TimelineClipSnapshot
import io.github.artcraftandroid.capcraft.domain.model.TimelineTrackSnapshot
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.TimelineTimebase

/**
 * Half-open frame interval [startInclusive, endExclusive).
 *
 * Half-open ranges make adjacent clips unambiguous: a frame at the end of one clip belongs
 * only to the next clip, if one begins there.
 */
data class TimelineFrameRange(
    val startInclusive: FramePosition,
    val endExclusive: FramePosition,
) {
    init {
        require(endExclusive.value > startInclusive.value) {
            "Timeline frame ranges must have a positive duration."
        }
    }

    val durationFrames: Long
        get() = endExclusive.value - startInclusive.value

    fun contains(frame: FramePosition): Boolean =
        frame.value >= startInclusive.value && frame.value < endExclusive.value

    fun intersects(other: TimelineFrameRange): Boolean =
        startInclusive.value < other.endExclusive.value &&
            other.startInclusive.value < endExclusive.value

    companion object {
        fun from(start: FramePosition, durationFrames: Long): TimelineFrameRange {
            require(durationFrames > 0L) { "Frame duration must be positive." }
            return TimelineFrameRange(
                startInclusive = start,
                endExclusive = FramePosition(Math.addExact(start.value, durationFrames)),
            )
        }

        fun from(clip: TimelineClipSnapshot): TimelineFrameRange =
            from(clip.timelineStart, clip.duration.value)
    }
}

data class LocatedTimelineClip(
    val track: TimelineTrackSnapshot,
    val clip: TimelineClipSnapshot,
)

data class TimelineSourceTime(
    val sourceFrame: FramePosition,
    val sourceMicroseconds: Long,
)

/**
 * Backend-neutral timeline read model. Track order is ascending for compositing: the main-video
 * track (normally order 0) is the bottom layer, followed by overlays at higher order values.
 */
object TimelineQueries {
    fun orderedTracks(project: ProjectSnapshot): List<TimelineTrackSnapshot> =
        project.tracks.sortedWith(compareBy<TimelineTrackSnapshot>({ it.order }, { it.id.value }))

    fun track(project: ProjectSnapshot, trackId: io.github.artcraftandroid.capcraft.domain.model.TrackId):
        TimelineTrackSnapshot? = project.tracks.firstOrNull { it.id == trackId }

    fun clipsOnTrack(
        project: ProjectSnapshot,
        trackId: io.github.artcraftandroid.capcraft.domain.model.TrackId,
    ): List<TimelineClipSnapshot> =
        track(project, trackId)?.clips.orEmpty().sortedWith(CLIP_ORDER)

    fun findClip(project: ProjectSnapshot, clipId: io.github.artcraftandroid.capcraft.domain.model.ClipId):
        LocatedTimelineClip? {
        val track = project.tracks.firstOrNull { candidate -> candidate.clips.any { it.id == clipId } }
            ?: return null
        val clip = track.clips.firstOrNull { it.id == clipId } ?: return null
        return LocatedTimelineClip(track, clip)
    }

    fun clipsIntersecting(
        project: ProjectSnapshot,
        range: TimelineFrameRange,
        trackId: io.github.artcraftandroid.capcraft.domain.model.TrackId? = null,
        includeDisabled: Boolean = false,
    ): List<LocatedTimelineClip> = project.tracks
        .asSequence()
        .filter { trackId == null || it.id == trackId }
        .sortedWith(compareBy<TimelineTrackSnapshot>({ it.order }, { it.id.value }))
        .flatMap { track ->
            track.clips.asSequence()
                .filter { includeDisabled || it.enabled }
                .filter { clip -> runCatching { TimelineFrameRange.from(clip).intersects(range) }.getOrDefault(false) }
                .sortedWith(CLIP_ORDER)
                .map { clip -> LocatedTimelineClip(track, clip) }
        }
        .toList()

    /** Returns null when the requested timeline frame is outside this clip's half-open range. */
    fun sourceFrameAt(clip: TimelineClipSnapshot, timelineFrame: FramePosition): FramePosition? {
        val range = runCatching { TimelineFrameRange.from(clip) }.getOrNull() ?: return null
        if (!range.contains(timelineFrame)) return null
        val offset = timelineFrame.value - clip.timelineStart.value
        return runCatching {
            FramePosition(Math.addExact(clip.sourceStart.value, offset))
        }.getOrNull()
    }

    fun sourceTimeAt(
        project: ProjectSnapshot,
        clip: TimelineClipSnapshot,
        timelineFrame: FramePosition,
    ): TimelineSourceTime? {
        val sourceFrame = sourceFrameAt(clip, timelineFrame) ?: return null
        val sourceUs = runCatching {
            TimelineTimebase(project.format.frameRate).frameToMicroseconds(sourceFrame)
        }.getOrNull() ?: return null
        return TimelineSourceTime(sourceFrame, sourceUs)
    }

    /**
     * Evaluates clips active at one timeline frame. Hidden tracks and disabled clips are omitted;
     * muted tracks remain represented so audio routing can decide how to consume them.
     */
    fun activeLayersAt(project: ProjectSnapshot, timelineFrame: FramePosition): List<ActiveTimelineLayer> {
        val timebase = TimelineTimebase(project.format.frameRate)
        return orderedTracks(project)
            .asSequence()
            .filterNot { it.isHidden }
            .flatMap { track ->
                track.clips.asSequence()
                    .filter { it.enabled }
                    .filter { clip -> runCatching { TimelineFrameRange.from(clip).contains(timelineFrame) }.getOrDefault(false) }
                    .mapNotNull { clip ->
                        val sourceFrame = sourceFrameAt(clip, timelineFrame) ?: return@mapNotNull null
                        val sourceUs = runCatching { timebase.frameToMicroseconds(sourceFrame) }.getOrNull()
                            ?: return@mapNotNull null
                        ActiveTimelineLayer(
                            trackId = track.id,
                            trackKind = track.kind,
                            trackOrder = track.order,
                            clip = clip,
                            sourceFrame = sourceFrame,
                            sourceMicroseconds = sourceUs,
                            isMuted = track.isMuted,
                        )
                    }
            }
            .sortedWith(compareBy<ActiveTimelineLayer>({ it.trackOrder }, { it.clip.timelineStart.value }, { it.clip.id.value }))
            .toList()
    }

    /** End-exclusive project extent; an empty project timeline has a zero-frame extent. */
    fun duration(project: ProjectSnapshot): FramePosition {
        val end = project.tracks.asSequence()
            .flatMap { it.clips.asSequence() }
            .mapNotNull { clip -> runCatching { TimelineFrameRange.from(clip).endExclusive.value }.getOrNull() }
            .maxOrNull() ?: 0L
        return FramePosition(end)
    }

    private val CLIP_ORDER =
        compareBy<TimelineClipSnapshot>({ it.timelineStart.value }, { it.id.value })
}

data class ActiveTimelineLayer(
    val trackId: io.github.artcraftandroid.capcraft.domain.model.TrackId,
    val trackKind: io.github.artcraftandroid.capcraft.domain.model.TrackKind,
    val trackOrder: Int,
    val clip: TimelineClipSnapshot,
    val sourceFrame: FramePosition,
    val sourceMicroseconds: Long,
    val isMuted: Boolean,
)
