package io.github.artcraftandroid.capcraft.domain.timeline

import io.github.artcraftandroid.capcraft.domain.model.ClipId
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommand
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommandMetadata
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommandOutcome
import io.github.artcraftandroid.capcraft.domain.model.ProjectIds
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectWorkspace
import io.github.artcraftandroid.capcraft.domain.model.TimelineClipSnapshot
import io.github.artcraftandroid.capcraft.domain.model.TrackId
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import java.util.ArrayDeque
import kotlin.math.abs

enum class TimelineOverlapPolicy {
    /** Preserve all overlaps; useful for composited video/overlay layers. */
    ALLOW,
    /** Reject an edit if it introduces an overlap involving an edited clip. */
    REJECT,
    /** Keep edited clips fixed and push colliding clips forward in stable order. */
    RIPPLE_FORWARD,
}

enum class TimelineTrimEdge { START, END }

enum class TimelineSnapTargetKind { CLIP_START, CLIP_END, EXTERNAL }

data class TimelineSnapSettings(
    val enabled: Boolean = false,
    val toleranceFrames: Long = 0L,
    val snapToClipStarts: Boolean = true,
    val snapToClipEnds: Boolean = true,
    /** Additional targets can represent the playhead, markers, or a UI-provided guide. */
    val externalTargets: List<FramePosition> = emptyList(),
) {
    init { require(toleranceFrames >= 0L) { "Snap tolerance cannot be negative." } }
}

data class TimelineSnapResolution(
    val proposed: FramePosition,
    val resolved: FramePosition,
    val targetKind: TimelineSnapTargetKind?,
    val distanceFrames: Long,
) {
    val didSnap: Boolean get() = targetKind != null
}

object TimelineSnapping {
    fun resolve(
        project: ProjectSnapshot,
        proposed: FramePosition,
        movingClipId: ClipId? = null,
        settings: TimelineSnapSettings = TimelineSnapSettings(),
    ): TimelineSnapResolution {
        if (!settings.enabled) {
            return TimelineSnapResolution(proposed, proposed, null, 0L)
        }
        val candidates = mutableListOf<Pair<FramePosition, TimelineSnapTargetKind>>()
        for (track in project.tracks) {
            for (clip in track.clips) {
                if (clip.id == movingClipId) continue
                val range = runCatching { TimelineFrameRange.from(clip) }.getOrNull() ?: continue
                if (settings.snapToClipStarts) {
                    candidates += range.startInclusive to TimelineSnapTargetKind.CLIP_START
                }
                if (settings.snapToClipEnds) {
                    candidates += range.endExclusive to TimelineSnapTargetKind.CLIP_END
                }
            }
        }
        candidates += settings.externalTargets.map { it to TimelineSnapTargetKind.EXTERNAL }
        val nearest = candidates.asSequence()
            .map { (position, kind) ->
                val distance = abs(position.value - proposed.value)
                Triple(position, kind, distance)
            }
            .filter { it.third <= settings.toleranceFrames }
            .sortedWith(compareBy<Triple<FramePosition, TimelineSnapTargetKind, Long>>(
                { it.third }, { it.second.ordinal }, { it.first.value },
            ))
            .firstOrNull()
        return if (nearest == null) {
            TimelineSnapResolution(proposed, proposed, null, 0L)
        } else {
            TimelineSnapResolution(proposed, nearest.first, nearest.second, nearest.third)
        }
    }
}

sealed interface TimelineEditOutcome {
    data class Applied(
        val snapshot: ProjectSnapshot,
        val changedClipIds: List<ClipId>,
        val snap: TimelineSnapResolution? = null,
    ) : TimelineEditOutcome

    data class Rejected(val code: String, val message: String) : TimelineEditOutcome
}

/**
 * Deterministic frame-based timeline command facade over ProjectWorkspace.
 *
 * Every successful edit dispatches one immutable ReplaceTrackClips project command. Consequently
 * split, ripple, and other multi-clip changes are atomic and produce one undo/redo history entry.
 * The workspace remains the only owner of canonical project state.
 */
class TimelineEditor(private val workspace: ProjectWorkspace) {
    val snapshot: ProjectSnapshot get() = workspace.snapshot

    fun insertClip(
        trackId: TrackId,
        clip: TimelineClipSnapshot,
        overlapPolicy: TimelineOverlapPolicy = TimelineOverlapPolicy.ALLOW,
        snapSettings: TimelineSnapSettings = TimelineSnapSettings(),
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        if (snapshot.tracks.any { candidate -> candidate.clips.any { it.id == clip.id } }) {
            return rejected("timeline.clip.id_exists", "The clip ID already exists in this project.")
        }
        val snapped = TimelineSnapping.resolve(snapshot, clip.timelineStart, null, snapSettings)
        val candidate = clip.copy(timelineStart = snapped.resolved)
        return commit(trackId, track.clips + candidate, setOf(candidate.id), overlapPolicy, metadata, snapped)
    }

    fun moveClip(
        trackId: TrackId,
        clipId: ClipId,
        newStart: FramePosition,
        overlapPolicy: TimelineOverlapPolicy = TimelineOverlapPolicy.ALLOW,
        snapSettings: TimelineSnapSettings = TimelineSnapSettings(),
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        val original = track.clips.firstOrNull { it.id == clipId }
            ?: return rejected("timeline.clip.not_found", "The clip does not exist on the target track.")
        val snapped = TimelineSnapping.resolve(snapshot, newStart, clipId, snapSettings)
        val moved = original.copy(timelineStart = snapped.resolved)
        return commit(trackId, track.clips.map { if (it.id == clipId) moved else it },
            setOf(clipId), overlapPolicy, metadata, snapped)
    }

    /** Moves a clip between tracks with one atomic project command and one history entry. */
    fun moveClipToTrack(
        sourceTrackId: TrackId,
        destinationTrackId: TrackId,
        clipId: ClipId,
        newStart: FramePosition,
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        if (sourceTrackId == destinationTrackId) {
            return moveClip(sourceTrackId, clipId, newStart, metadata = metadata)
        }
        val source = editableTrack(sourceTrackId) ?: return trackFailure(sourceTrackId)
        val destination = editableTrack(destinationTrackId) ?: return trackFailure(destinationTrackId)
        val original = source.clips.firstOrNull { it.id == clipId }
            ?: return rejected("timeline.clip.not_found", "The clip does not exist on the source track.")
        val moved = original.copy(timelineStart = newStart)
        return when (val outcome = workspace.dispatch(
            ProjectCommand.TransferClip(sourceTrackId, destinationTrackId, moved, metadata),
        )) {
            is ProjectCommandOutcome.Applied -> TimelineEditOutcome.Applied(
                outcome.snapshot, listOf(clipId),
            )
            is ProjectCommandOutcome.Rejected -> TimelineEditOutcome.Rejected(outcome.code, outcome.message)
        }
    }

    fun trimClip(
        trackId: TrackId,
        clipId: ClipId,
        edge: TimelineTrimEdge,
        newBoundary: FramePosition,
        overlapPolicy: TimelineOverlapPolicy = TimelineOverlapPolicy.ALLOW,
        snapSettings: TimelineSnapSettings = TimelineSnapSettings(),
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        val original = track.clips.firstOrNull { it.id == clipId }
            ?: return rejected("timeline.clip.not_found", "The clip does not exist on the target track.")
        val originalRange = runCatching { TimelineFrameRange.from(original) }.getOrElse {
            return rejected("timeline.clip.range_invalid", "The clip has an invalid frame range.")
        }
        val snapped = TimelineSnapping.resolve(snapshot, newBoundary, clipId, snapSettings)
        val trimmed = when (edge) {
            TimelineTrimEdge.START -> {
                if (snapped.resolved.value >= originalRange.endExclusive.value) {
                    return rejected("timeline.trim.empty", "A start trim must leave at least one frame.")
                }
                val sourceDelta = snapped.resolved.value - original.timelineStart.value
                val sourceStart = runCatching { Math.addExact(original.sourceStart.value, sourceDelta) }.getOrNull()
                    ?: return rejected("timeline.trim.source_overflow", "The source frame range exceeds the supported range.")
                if (sourceStart < 0L) {
                    return rejected("timeline.trim.source_before_start", "The source trim cannot move before frame zero.")
                }
                original.copy(
                    timelineStart = snapped.resolved,
                    sourceStart = FramePosition(sourceStart),
                    duration = io.github.artcraftandroid.capcraft.domain.time.FrameDuration(
                        originalRange.endExclusive.value - snapped.resolved.value,
                    ),
                )
            }
            TimelineTrimEdge.END -> {
                if (snapped.resolved.value <= original.timelineStart.value) {
                    return rejected("timeline.trim.empty", "An end trim must leave at least one frame.")
                }
                original.copy(
                    duration = io.github.artcraftandroid.capcraft.domain.time.FrameDuration(
                        snapped.resolved.value - original.timelineStart.value,
                    ),
                )
            }
        }
        return commit(trackId, track.clips.map { if (it.id == clipId) trimmed else it },
            setOf(clipId), overlapPolicy, metadata, snapped)
    }

    fun splitClip(
        trackId: TrackId,
        clipId: ClipId,
        splitFrame: FramePosition,
        newRightClipId: ClipId = ProjectIds.clip(),
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        val original = track.clips.firstOrNull { it.id == clipId }
            ?: return rejected("timeline.clip.not_found", "The clip does not exist on the target track.")
        val range = runCatching { TimelineFrameRange.from(original) }.getOrElse {
            return rejected("timeline.clip.range_invalid", "The clip has an invalid frame range.")
        }
        if (splitFrame.value <= range.startInclusive.value || splitFrame.value >= range.endExclusive.value) {
            return rejected("timeline.split.outside_clip", "Split position must be strictly inside the clip.")
        }
        if (snapshot.tracks.any { candidate -> candidate.clips.any { it.id == newRightClipId } }) {
            return rejected("timeline.clip.id_exists", "The new clip ID already exists in this project.")
        }
        val leftDuration = splitFrame.value - original.timelineStart.value
        val rightSourceStart = runCatching { Math.addExact(original.sourceStart.value, leftDuration) }.getOrNull()
            ?: return rejected("timeline.split.source_overflow", "The source frame range exceeds the supported range.")
        val left = original.copy(
            duration = io.github.artcraftandroid.capcraft.domain.time.FrameDuration(leftDuration),
        )
        val right = original.copy(
            id = newRightClipId,
            timelineStart = splitFrame,
            sourceStart = FramePosition(rightSourceStart),
            duration = io.github.artcraftandroid.capcraft.domain.time.FrameDuration(
                range.endExclusive.value - splitFrame.value,
            ),
        )
        val clips = track.clips.flatMap { clip ->
            if (clip.id == clipId) listOf(left, right) else listOf(clip)
        }
        return commit(trackId, clips, setOf(clipId, newRightClipId), TimelineOverlapPolicy.ALLOW, metadata)
    }

    fun deleteClip(
        trackId: TrackId,
        clipId: ClipId,
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        if (track.clips.none { it.id == clipId }) {
            return rejected("timeline.clip.not_found", "The clip does not exist on the target track.")
        }
        return commit(trackId, track.clips.filterNot { it.id == clipId }, emptySet(),
            TimelineOverlapPolicy.ALLOW, metadata)
    }

    fun duplicateClip(
        trackId: TrackId,
        clipId: ClipId,
        offsetFrames: Long,
        newClipId: ClipId = ProjectIds.clip(),
        overlapPolicy: TimelineOverlapPolicy = TimelineOverlapPolicy.ALLOW,
        snapSettings: TimelineSnapSettings = TimelineSnapSettings(),
        metadata: ProjectCommandMetadata = currentMetadata(),
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        val original = track.clips.firstOrNull { it.id == clipId }
            ?: return rejected("timeline.clip.not_found", "The clip does not exist on the target track.")
        if (snapshot.tracks.any { candidate -> candidate.clips.any { it.id == newClipId } }) {
            return rejected("timeline.clip.id_exists", "The new clip ID already exists in this project.")
        }
        val proposed = runCatching {
            FramePosition(Math.addExact(original.timelineStart.value, offsetFrames))
        }.getOrNull() ?: return rejected("timeline.duplicate.position_invalid", "Duplicate position is outside the supported range.")
        val snapped = TimelineSnapping.resolve(snapshot, proposed, null, snapSettings)
        val duplicate = original.copy(id = newClipId, timelineStart = snapped.resolved)
        return commit(trackId, track.clips + duplicate, setOf(newClipId), overlapPolicy, metadata, snapped)
    }

    private fun commit(
        trackId: TrackId,
        clips: List<TimelineClipSnapshot>,
        anchorIds: Set<ClipId>,
        overlapPolicy: TimelineOverlapPolicy,
        metadata: ProjectCommandMetadata,
        snap: TimelineSnapResolution? = null,
    ): TimelineEditOutcome {
        val track = editableTrack(trackId) ?: return trackFailure(trackId)
        val normalized = resolveOverlaps(clips, anchorIds, overlapPolicy)
        if (normalized.failure != null) {
            return rejected("timeline.overlap.rejected", normalized.failure)
        }
        val oldById = track.clips.associateBy { it.id }
        val newById = normalized.clips.associateBy { it.id }
        val changedIds = (oldById.keys + newById.keys).filter { oldById[it] != newById[it] }
            .sortedBy { it.value }
        if (changedIds.isEmpty()) {
            return TimelineEditOutcome.Applied(snapshot, emptyList(), snap)
        }
        return when (val outcome = workspace.dispatch(
            ProjectCommand.ReplaceTrackClips(trackId, normalized.clips, metadata),
        )) {
            is ProjectCommandOutcome.Applied ->
                TimelineEditOutcome.Applied(outcome.snapshot, changedIds, snap)
            is ProjectCommandOutcome.Rejected ->
                TimelineEditOutcome.Rejected(outcome.code, outcome.message)
        }
    }

    private data class OverlapResolution(
        val clips: List<TimelineClipSnapshot>,
        val failure: String? = null,
    )

    private fun resolveOverlaps(
        source: List<TimelineClipSnapshot>,
        anchorIds: Set<ClipId>,
        policy: TimelineOverlapPolicy,
    ): OverlapResolution {
        val ordered = source.sortedWith(CLIP_ORDER)
        if (policy == TimelineOverlapPolicy.ALLOW || anchorIds.isEmpty()) {
            return OverlapResolution(ordered)
        }
        if (policy == TimelineOverlapPolicy.REJECT) {
            return if (hasRelevantOverlap(ordered, anchorIds)) {
                OverlapResolution(ordered, "The edit would overlap another clip on this track.")
            } else OverlapResolution(ordered)
        }

        val clipsById = ordered.associateBy { it.id }.toMutableMap()
        val pushedIds = linkedSetOf<ClipId>()
        val queue = ArrayDeque<ClipId>()
        anchorIds.sortedBy { it.value }.forEach { if (clipsById.containsKey(it)) queue.addLast(it) }

        while (queue.isNotEmpty()) {
            val parent = clipsById[queue.removeFirst()] ?: continue
            val parentRange = runCatching { TimelineFrameRange.from(parent) }.getOrElse {
                return OverlapResolution(ordered, "A clip has an invalid frame range.")
            }
            val colliding = clipsById.values
                .filter { it.id !in anchorIds && it.id !in pushedIds && it.id != parent.id }
                .filter { candidate ->
                    runCatching { TimelineFrameRange.from(candidate).intersects(parentRange) }.getOrDefault(false)
                }
                .sortedWith(CLIP_ORDER)
            var cursor = parentRange.endExclusive.value
            for (candidate in colliding) {
                val shifted = runCatching { candidate.copy(timelineStart = FramePosition(cursor)) }.getOrNull()
                    ?: return OverlapResolution(ordered, "Ripple position is outside the supported range.")
                val nextCursor = runCatching { Math.addExact(cursor, candidate.duration.value) }.getOrNull()
                    ?: return OverlapResolution(ordered, "Ripple duration exceeds the supported range.")
                clipsById[candidate.id] = shifted
                pushedIds += candidate.id
                queue.addLast(candidate.id)
                cursor = nextCursor
            }
        }

        val resolved = clipsById.values.sortedWith(CLIP_ORDER)
        if (hasRelevantOverlap(resolved, anchorIds + pushedIds)) {
            return OverlapResolution(resolved, "Ripple could not resolve every overlap without moving a protected clip.")
        }
        return OverlapResolution(resolved)
    }

    private fun hasRelevantOverlap(clips: List<TimelineClipSnapshot>, relevantIds: Set<ClipId>): Boolean {
        for (leftIndex in clips.indices) {
            val left = clips[leftIndex]
            val leftRange = runCatching { TimelineFrameRange.from(left) }.getOrNull() ?: return true
            for (rightIndex in leftIndex + 1 until clips.size) {
                val right = clips[rightIndex]
                if (left.id !in relevantIds && right.id !in relevantIds) continue
                val rightRange = runCatching { TimelineFrameRange.from(right) }.getOrNull() ?: return true
                if (leftRange.intersects(rightRange)) return true
            }
        }
        return false
    }

    private fun editableTrack(trackId: TrackId) =
        snapshot.tracks.firstOrNull { it.id == trackId }?.takeUnless { it.isLocked }

    private fun trackFailure(trackId: TrackId): TimelineEditOutcome.Rejected {
        val track = snapshot.tracks.firstOrNull { it.id == trackId }
        return if (track == null) rejected("timeline.track.not_found", "The target track does not exist.")
        else rejected("timeline.track.locked", "The target track is locked.")
    }

    private fun currentMetadata() =
        ProjectCommandMetadata(expectedRevision = snapshot.revision)

    private fun rejected(code: String, message: String) = TimelineEditOutcome.Rejected(code, message)

    private companion object {
        val CLIP_ORDER = compareBy<TimelineClipSnapshot>({ it.timelineStart.value }, { it.id.value })
    }
}
