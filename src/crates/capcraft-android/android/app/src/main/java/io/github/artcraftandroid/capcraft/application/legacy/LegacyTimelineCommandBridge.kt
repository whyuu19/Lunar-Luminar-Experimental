package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.domain.model.ClipId
import io.github.artcraftandroid.capcraft.domain.model.ProjectFormat
import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectWorkspace
import io.github.artcraftandroid.capcraft.domain.model.TimelineClipSnapshot
import io.github.artcraftandroid.capcraft.domain.model.TimelineTrackSnapshot
import io.github.artcraftandroid.capcraft.domain.model.TrackId
import io.github.artcraftandroid.capcraft.domain.model.TrackKind
import io.github.artcraftandroid.capcraft.domain.time.FrameDuration
import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate
import io.github.artcraftandroid.capcraft.domain.time.TimelineTimebase
import io.github.artcraftandroid.capcraft.domain.timeline.TimelineEditOutcome
import io.github.artcraftandroid.capcraft.domain.timeline.TimelineEditor
import io.github.artcraftandroid.capcraft.domain.timeline.TimelineOverlapPolicy
import io.github.artcraftandroid.capcraft.domain.timeline.TimelineQueries
import io.github.artcraftandroid.capcraft.domain.timeline.TimelineTrimEdge

/**
 * Compatibility bridge from the existing editor presentation into the canonical frame model.
 *
 * It normalizes UI microsecond intents through TimelineEditor before the transitional legacy
 * adapter persists them. The legacy session still performs media/native work and remains the
 * compatibility persistence/history owner until its backend is replaced by the canonical store.
 */
internal class LegacyTimelineCommandBridge(presentation: TimelinePresentation) {
    private var timebase = TimelineTimebase(
        RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
    )
    private var sourcePresentation = presentation
    private val workspace = ProjectWorkspace(presentation.toProjectSnapshot(timebase))

    /**
     * Reconciles the long-lived canonical workspace with a refreshed legacy read model.
     * Revisions are kept monotonic even when the legacy session has an independent counter.
     */
    fun synchronize(presentation: TimelinePresentation) {
        val nextTimebase = TimelineTimebase(
            RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
        )
        val nextRevision = maxOf(
            presentation.revision.coerceAtLeast(0L),
            Math.addExact(workspace.snapshot.revision, 1L),
        )
        val nextSnapshot = presentation.toProjectSnapshot(nextTimebase).copy(
            id = workspace.snapshot.id,
            revision = nextRevision,
            createdAtEpochMillis = workspace.snapshot.createdAtEpochMillis,
            updatedAtEpochMillis = maxOf(workspace.snapshot.updatedAtEpochMillis, 0L),
        )
        workspace.replaceSnapshot(nextSnapshot)
        timebase = nextTimebase
        sourcePresentation = presentation
    }

    /**
     * Builds a disposable command workspace for intent preflight. The retained workspace is a
     * session mirror until native mutation ownership migrates; preflight must not advance that
     * mirror before the legacy backend has accepted the corresponding operation.
     */
    private fun previewEditor(): TimelineEditor = TimelineEditor(ProjectWorkspace(workspace.snapshot))

    fun normalize(mutation: EditorMutation): EditorMutation = when (mutation) {
        is EditorMutation.MoveClip -> normalizeMove(mutation)
        is EditorMutation.TrimClip -> normalizeTrim(mutation)
        is EditorMutation.SplitClips -> normalizeSplit(mutation)
        is EditorMutation.DuplicateClip -> normalizeDuplicate(mutation)
        is EditorMutation.DeleteClips -> normalizeDelete(mutation)
        else -> mutation
    }

    private fun normalizeMove(mutation: EditorMutation.MoveClip): EditorMutation {
        val located = TimelineQueries.findClip(workspace.snapshot, ClipId(mutation.clipId))
            ?: return mutation
        val destinationTrackId = TrackId(mutation.trackId)
        val start = timebase.microsecondsToFrame(mutation.startMicroseconds.coerceAtLeast(0L))
        val result = if (located.track.id == destinationTrackId) {
            previewEditor().moveClip(
                trackId = located.track.id,
                clipId = located.clip.id,
                newStart = start,
                overlapPolicy = TimelineOverlapPolicy.ALLOW,
            ).requireApplied()
        } else {
            previewEditor().moveClipToTrack(
                sourceTrackId = located.track.id,
                destinationTrackId = destinationTrackId,
                clipId = located.clip.id,
                newStart = start,
            ).requireApplied()
        }
        val normalized = result.snapshot.tracks.first { it.id == destinationTrackId }
            .clips.first { it.id == located.clip.id }
        return mutation.copy(startMicroseconds = timebase.frameToMicroseconds(normalized.timelineStart))
    }

    private fun normalizeTrim(mutation: EditorMutation.TrimClip): EditorMutation {
        val located = TimelineQueries.findClip(workspace.snapshot, ClipId(mutation.clipId))
            ?: return mutation
        val original = presentationClip(mutation.clipId) ?: return mutation
        val proposedBoundaryUs = if (mutation.leadingEdge) {
            Math.addExact(original.startUs, mutation.deltaMicroseconds)
        } else {
            Math.addExact(Math.addExact(original.startUs, original.durationUs), mutation.deltaMicroseconds)
        }
        if (proposedBoundaryUs < 0L) return mutation
        val boundary = timebase.microsecondsToFrame(proposedBoundaryUs)
        val result = previewEditor().trimClip(
            trackId = located.track.id,
            clipId = located.clip.id,
            edge = if (mutation.leadingEdge) TimelineTrimEdge.START else TimelineTrimEdge.END,
            newBoundary = boundary,
            overlapPolicy = TimelineOverlapPolicy.ALLOW,
        ).requireApplied()
        val normalized = result.snapshot.tracks.first { it.id == located.track.id }
            .clips.first { it.id == located.clip.id }
        val normalizedStart = timebase.frameToMicroseconds(normalized.timelineStart)
        val normalizedEnd = timebase.frameToMicroseconds(
            FramePosition(Math.addExact(normalized.timelineStart.value, normalized.duration.value)),
        )
        val normalizedDelta = if (mutation.leadingEdge) {
            normalizedStart - original.startUs
        } else {
            normalizedEnd - (original.startUs + original.durationUs)
        }
        return mutation.copy(deltaMicroseconds = normalizedDelta)
    }

    private fun normalizeSplit(mutation: EditorMutation.SplitClips): EditorMutation {
        if (mutation.clipIds.isEmpty()) return mutation
        val splitFrame = timebase.microsecondsToFrame(mutation.atMicroseconds.coerceAtLeast(0L))
        mutation.clipIds.forEach { rawId ->
            val located = TimelineQueries.findClip(workspace.snapshot, ClipId(rawId)) ?: return@forEach
            val range = io.github.artcraftandroid.capcraft.domain.timeline.TimelineFrameRange.from(located.clip)
            if (splitFrame.value > range.startInclusive.value && splitFrame.value < range.endExclusive.value) {
                previewEditor().splitClip(located.track.id, located.clip.id, splitFrame).requireApplied()
            }
        }
        return mutation.copy(atMicroseconds = timebase.frameToMicroseconds(splitFrame))
    }

    private fun normalizeDuplicate(mutation: EditorMutation.DuplicateClip): EditorMutation {
        val located = TimelineQueries.findClip(workspace.snapshot, ClipId(mutation.clipId)) ?: return mutation
        previewEditor().duplicateClip(
            trackId = located.track.id,
            clipId = located.clip.id,
            offsetFrames = located.clip.duration.value,
            overlapPolicy = TimelineOverlapPolicy.ALLOW,
        ).requireApplied()
        return mutation
    }

    private fun normalizeDelete(mutation: EditorMutation.DeleteClips): EditorMutation {
        mutation.clipIds.forEach { rawId ->
            val located = TimelineQueries.findClip(workspace.snapshot, ClipId(rawId)) ?: return@forEach
            previewEditor().deleteClip(located.track.id, located.clip.id).requireApplied()
        }
        return mutation
    }

    private fun TimelineEditOutcome.requireApplied(): TimelineEditOutcome.Applied = when (this) {
        is TimelineEditOutcome.Applied -> this
        is TimelineEditOutcome.Rejected -> error(message)
    }

    private fun presentationClip(id: String) =
        sourcePresentation.rows.asSequence().flatMap { it.clips.asSequence() }.firstOrNull { it.id == id }

    private fun TimelinePresentation.toProjectSnapshot(timebase: TimelineTimebase): ProjectSnapshot {
        val orderedRows = rows.withIndex().sortedWith(
            compareBy<IndexedValue<io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation>>(
                { if (it.value.kind == TimelineLaneKind.MAIN) 0 else 1 },
                { it.index },
            ),
        )
        val tracks = orderedRows.mapIndexed { order, indexed ->
            val row = indexed.value
            val trackId = TrackId(row.trackId.ifBlank { "legacy-track-$order" })
            val clips = row.clips.map { clip ->
                val start = timebase.microsecondsToFrame(clip.startUs.coerceAtLeast(0L))
                val endUs = Math.addExact(clip.startUs, clip.durationUs).coerceAtLeast(clip.startUs + 1L)
                val end = timebase.microsecondsToFrame(endUs)
                val duration = (end.value - start.value).coerceAtLeast(1L)
                TimelineClipSnapshot(
                    id = ClipId(clip.id),
                    assetId = null,
                    timelineStart = start,
                    duration = FrameDuration(duration),
                    sourceStart = timebase.microsecondsToFrame(clip.sourceStartUs.coerceAtLeast(0L)),
                )
            }
            TimelineTrackSnapshot(
                id = trackId,
                name = row.kind.name.lowercase().replaceFirstChar(Char::uppercase),
                kind = when (row.kind) {
                    TimelineLaneKind.MAIN -> TrackKind.MAIN_VIDEO
                    TimelineLaneKind.OVERLAY -> TrackKind.OVERLAY
                    TimelineLaneKind.AUDIO -> TrackKind.AUDIO
                    TimelineLaneKind.TEXT -> TrackKind.TEXT
                    TimelineLaneKind.EFFECT, TimelineLaneKind.FILTER -> TrackKind.EFFECT
                },
                order = order,
                isMuted = row.muted,
                isHidden = !row.visible,
                clips = clips,
            )
        }
        return ProjectSnapshot(
            id = ProjectId("legacy-editor-workspace"),
            name = "Legacy editor workspace",
            format = ProjectFormat(width, height, RationalFrameRate.of(fpsNumerator, fpsDenominator)),
            revision = revision.coerceAtLeast(0L),
            tracks = tracks,
            assets = emptyList(),
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
        )
    }
}
