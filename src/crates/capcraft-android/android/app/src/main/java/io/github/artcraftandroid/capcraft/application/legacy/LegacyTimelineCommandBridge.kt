package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.domain.model.ClipId
import io.github.artcraftandroid.capcraft.domain.model.ProjectFormat
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommand
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommandOutcome
import io.github.artcraftandroid.capcraft.domain.model.ProjectCommandMetadata
import io.github.artcraftandroid.capcraft.domain.model.ProjectHistoryOutcome
import io.github.artcraftandroid.capcraft.domain.model.ProjectId
import io.github.artcraftandroid.capcraft.domain.model.ProjectIds
import io.github.artcraftandroid.capcraft.domain.model.ProjectSnapshot
import io.github.artcraftandroid.capcraft.domain.model.ProjectValue
import io.github.artcraftandroid.capcraft.domain.model.AssetId
import io.github.artcraftandroid.capcraft.domain.model.MediaAssetSnapshot
import io.github.artcraftandroid.capcraft.domain.model.MediaKind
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
internal class LegacyTimelineCommandBridge(
    presentation: TimelinePresentation,
    nativeProjectJson: String,
) {
    private var timebase = TimelineTimebase(
        RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
    )
    private var sourcePresentation = presentation
    private val workspace = ProjectWorkspace(
        presentation.toProjectSnapshot(timebase)
            .copy(id = ProjectIds.project())
            .withNativeProjectJson(nativeProjectJson),
    )

    private companion object {
        const val NATIVE_PROJECT_JSON_PROPERTY = "legacy.nativeProjectJson"
    }

    /** Stable project identity and mirror revision for application transaction metadata. */
    internal val projectId: ProjectId
        get() = workspace.snapshot.id

    internal val snapshot: ProjectSnapshot
        get() = workspace.snapshot

    internal val canonicalRevision: Long
        get() = workspace.snapshot.revision

    internal val canUndo: Boolean
        get() = workspace.canUndo

    internal val canRedo: Boolean
        get() = workspace.canRedo

    /** Full native document state is retained inside the canonical snapshot for lossless restore. */
    fun currentNativeProjectJson(): String? =
        (workspace.snapshot.properties[NATIVE_PROJECT_JSON_PROPERTY] as? ProjectValue.StringValue)?.value

    /**
     * Reconciles the long-lived canonical workspace with a refreshed legacy read model.
     * Revisions are kept monotonic even when the legacy session has an independent counter.
     */
    fun synchronize(presentation: TimelinePresentation, nativeProjectJson: String) {
        // A normal typed mutation already reconciled its own receipt. Replacing an identical
        // projection and identical full native state would only advance a synthetic revision.
        val currentNativeJson = currentNativeProjectJson()
        if (presentation == sourcePresentation && nativeProjectJson == currentNativeJson) return
        val nextTimebase = TimelineTimebase(
            RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
        )
        val nextRevision = maxOf(
            presentation.revision.coerceAtLeast(0L),
            Math.addExact(workspace.snapshot.revision, 1L),
        )
        val nextSnapshot = presentation.toProjectSnapshot(nextTimebase)
            .withNativeProjectJson(nativeProjectJson)
            .copy(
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
     * Records one complete native post-mutation state as a canonical project-history command.
     * The typed snapshot is useful to domain queries; the opaque native payload preserves all
     * media, fonts, tracks, clip effects, backgrounds and other fields not projected into the UI.
     */
    fun recordNativeMutation(
        presentation: TimelinePresentation,
        nativeProjectJson: String,
        historyGroupId: String?,
    ): ProjectSnapshot? {
        val nextTimebase = TimelineTimebase(
            RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
        )
        val current = workspace.snapshot
        val candidate = presentation.toProjectSnapshot(nextTimebase)
            .withNativeProjectJson(nativeProjectJson)
            .copy(
                id = current.id,
                revision = current.revision,
                createdAtEpochMillis = current.createdAtEpochMillis,
                updatedAtEpochMillis = maxOf(current.updatedAtEpochMillis, 0L),
            )
        if (candidate == current) {
            sourcePresentation = presentation
            timebase = nextTimebase
            return current
        }
        val outcome = workspace.dispatch(
            ProjectCommand.ReplaceProjectSnapshot(
                snapshot = candidate,
                metadata = ProjectCommandMetadata(
                    expectedRevision = current.revision,
                    historyGroupId = historyGroupId,
                ),
            ),
        )
        val applied = (outcome as? ProjectCommandOutcome.Applied)?.snapshot ?: return null
        sourcePresentation = presentation
        timebase = nextTimebase
        return applied
    }

    /** Restores a canonical snapshot and returns its complete native payload. */
    fun undoNativeProjectJson(): String? {
        val outcome = workspace.undo()
        val restored = (outcome as? ProjectHistoryOutcome.Restored)?.snapshot ?: return null
        return (restored.properties[NATIVE_PROJECT_JSON_PROPERTY] as? ProjectValue.StringValue)?.value
    }

    /** Restores the next canonical history snapshot and returns its complete native payload. */
    fun redoNativeProjectJson(): String? {
        val outcome = workspace.redo()
        val restored = (outcome as? ProjectHistoryOutcome.Restored)?.snapshot ?: return null
        return (restored.properties[NATIVE_PROJECT_JSON_PROPERTY] as? ProjectValue.StringValue)?.value
    }

    /** Aligns the UI read projection after native restoration without touching canonical history. */
    fun acceptRestoredPresentation(presentation: TimelinePresentation) {
        sourcePresentation = presentation
        timebase = TimelineTimebase(
            RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
        )
    }

    /**
     * Accepts a native execution receipt only when its before-snapshot is exactly the current
     * mirror identity set and its reported ID delta matches the actual before/after snapshots.
     * This validates receipt freshness and bookkeeping; it deliberately does not infer lineage.
     */
    fun accepts(result: LegacyTimelineExecutionAdapter.Result): Boolean {
        val currentIds = sourcePresentation.rows.asSequence()
            .flatMap { it.clips.asSequence() }
            .map { it.id }
            .toSet()
        val beforeIds = result.beforeTimeline.rows.asSequence()
            .flatMap { it.clips.asSequence() }
            .map { it.id }
            .toSet()
        val afterIds = result.timeline.rows.asSequence()
            .flatMap { it.clips.asSequence() }
            .map { it.id }
            .toSet()
        // Compare the complete immutable presentation, not only IDs: the same clips may have
        // moved or changed properties since a receipt was captured.
        if (result.beforeTimeline.toPresentation() != sourcePresentation) return false
        if (beforeIds != currentIds) return false
        if (result.createdClipIds != afterIds - beforeIds) return false
        if (result.removedClipIds != beforeIds - afterIds) return false
        if (!validatesExplicitLineage(result, beforeIds, afterIds)) return false
        return when (result.mutation) {
            is EditorMutation.SplitClips ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.SPLIT
            is EditorMutation.DuplicateClip ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.DUPLICATE &&
                    result.createdClipIds.size == 1 && result.removedClipIds.isEmpty()
            is EditorMutation.TrimClip ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.TRIM &&
                    result.createdClipIds.isEmpty() && result.removedClipIds.isEmpty()
            is EditorMutation.MoveClip ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.MOVE &&
                    result.createdClipIds.isEmpty() && result.removedClipIds.isEmpty()
            is EditorMutation.DeleteClips ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.DELETE &&
                    result.createdClipIds.isEmpty() &&
                    result.removedClipIds.all { it in result.mutation.clipIds }
            is EditorMutation.ReorderMainClip ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.REORDER_MAIN &&
                    result.createdClipIds.isEmpty() && result.removedClipIds.isEmpty() &&
                    result.mutation.clipId in beforeIds && result.mutation.clipId in afterIds
            is EditorMutation.MoveClipToMain ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.MOVE_TO_MAIN &&
                    result.createdClipIds.isEmpty() && result.removedClipIds.isEmpty() &&
                    result.mutation.clipId in beforeIds && result.mutation.clipId in afterIds
            is EditorMutation.MoveClipToOverlay ->
                result.operation == LegacyTimelineExecutionAdapter.Operation.MOVE_TO_OVERLAY &&
                    result.createdClipIds.isEmpty() && result.removedClipIds.isEmpty() &&
                    result.mutation.clipId in beforeIds && result.mutation.clipId in afterIds &&
                    validatesOverlayTransfer(result)
            else -> false
        }
    }

    /**
     * Applies a validated native receipt to the canonical timeline mirror as one atomic command.
     *
     * Existing canonical clip/track metadata is retained by stable IDs. A newly created clip may
     * inherit metadata only from an explicit native lineage source. This updates the mirror and
     * records one shadow history entry; native MobileSession remains the actual edit/undo owner.
     */
    fun reconcile(result: LegacyTimelineExecutionAdapter.Result): Boolean {
        if (!accepts(result)) return false

        val presentation = result.timeline.toPresentation()
        val nextTimebase = TimelineTimebase(
            RationalFrameRate.of(presentation.fpsNumerator, presentation.fpsDenominator),
        )
        val current = workspace.snapshot
        val incoming = presentation.toProjectSnapshot(nextTimebase)
        if (incoming.format != current.format) return false

        val incomingTrackIdsInOrder = incoming.tracks.map { it.id }
        val incomingTrackOrders = incoming.tracks.map { it.order }
        if (incomingTrackIdsInOrder.toSet().size != incomingTrackIdsInOrder.size) return false
        if (incomingTrackOrders.toSet().size != incomingTrackOrders.size) return false
        if (incoming.tracks.any { it.order < 0 }) return false

        val currentTracks = current.tracks.associateBy { it.id }
        val incomingTrackIds = incomingTrackIdsInOrder.toSet()
        val addedTrackIds = incomingTrackIds - currentTracks.keys
        val removedTrackIds = currentTracks.keys - incomingTrackIds
        if (removedTrackIds.isNotEmpty()) return false
        if (addedTrackIds.isNotEmpty()) {
            val mutation = result.mutation as? EditorMutation.MoveClipToOverlay ?: return false
            if (addedTrackIds.size != 1) return false
            val addedTrack = incoming.tracks.singleOrNull { it.id in addedTrackIds } ?: return false
            if (addedTrack.kind != TrackKind.OVERLAY) return false
            if (addedTrack.clips.size != 1 || addedTrack.clips.single().id != ClipId(mutation.clipId)) {
                return false
            }
        }
        val currentClips = current.tracks.flatMap { it.clips }.associateBy { it.id }
        val lineageSourcesByCreatedId = buildMap<ClipId, ClipId> {
            result.lineage.forEach { lineage ->
                val sourceId = ClipId(lineage.sourceClipId)
                lineage.resultClipIds.asSequence()
                    .map(::ClipId)
                    .filter { it != sourceId }
                    .forEach { createdId -> put(createdId, sourceId) }
            }
        }

        val reconciledTracks = ArrayList<io.github.artcraftandroid.capcraft.domain.model.TimelineTrackSnapshot>(
            incoming.tracks.size,
        )
        for (incomingTrack in incoming.tracks) {
            val currentTrack = currentTracks[incomingTrack.id]
            if (currentTrack == null && incomingTrack.id !in addedTrackIds) return false
            if (currentTrack != null && incomingTrack.kind != currentTrack.kind) return false
            val reconciledClips = ArrayList<io.github.artcraftandroid.capcraft.domain.model.TimelineClipSnapshot>(
                incomingTrack.clips.size,
            )
            for (incomingClip in incomingTrack.clips) {
                val source = currentClips[incomingClip.id]
                    ?: lineageSourcesByCreatedId[incomingClip.id]?.let(currentClips::get)
                    ?: return false
                if (incomingClip.assetId != null && incomingClip.assetId != source.assetId) return false
                reconciledClips += source.copy(
                    id = incomingClip.id,
                    timelineStart = incomingClip.timelineStart,
                    duration = incomingClip.duration,
                    sourceStart = incomingClip.sourceStart,
                )
            }
            reconciledTracks += (currentTrack ?: incomingTrack).copy(
                order = incomingTrack.order,
                clips = reconciledClips,
            )
        }

        val nextProperties = current.properties + (
            "legacy.durationUs" to ProjectValue.NumberValue(presentation.durationUs.toDouble())
        )
        if (reconciledTracks == current.tracks && nextProperties == current.properties) {
            timebase = nextTimebase
            sourcePresentation = presentation
            return true
        }

        val outcome = workspace.dispatch(
            ProjectCommand.ReplaceTimelineState(
                tracks = reconciledTracks,
                properties = nextProperties,
                allowSingleOverlayTrackCreation = addedTrackIds.isNotEmpty() &&
                    result.mutation is EditorMutation.MoveClipToOverlay,
                metadata = io.github.artcraftandroid.capcraft.domain.model.ProjectCommandMetadata(
                    expectedRevision = current.revision,
                ),
            ),
        )
        if (outcome !is ProjectCommandOutcome.Applied) return false

        timebase = nextTimebase
        sourcePresentation = presentation
        return true
    }

    /**
     * Checks the native to-overlay contract before admitting its receipt to canonical history:
     * the selected clip changes only lane, and later main clips close the vacated duration gap.
     */
    private fun validatesOverlayTransfer(
        result: LegacyTimelineExecutionAdapter.Result,
    ): Boolean {
        val before = result.beforeTimeline.toPresentation()
        val after = result.timeline.toPresentation()
        val beforeEntries = before.rows.flatMap { row ->
            row.clips.map { clip -> row to clip }
        }
        val afterEntries = after.rows.flatMap { row ->
            row.clips.map { clip -> row to clip }
        }
        if (beforeEntries.map { it.second.id }.distinct().size != beforeEntries.size) return false
        if (afterEntries.map { it.second.id }.distinct().size != afterEntries.size) return false
        if (beforeEntries.any { (row, clip) -> row.trackId != clip.trackId }) return false
        if (afterEntries.any { (row, clip) -> row.trackId != clip.trackId }) return false
        val beforeRowsByClip = beforeEntries.associate { (row, clip) -> clip.id to (row to clip) }
        val afterRowsByClip = afterEntries.associate { (row, clip) -> clip.id to (row to clip) }
        val selectedBefore = beforeRowsByClip[result.mutation.clipId] ?: return false
        val selectedAfter = afterRowsByClip[result.mutation.clipId] ?: return false
        if (selectedBefore.first.kind != TimelineLaneKind.MAIN) return false
        if (selectedAfter.first.kind != TimelineLaneKind.OVERLAY) return false
        if (beforeRowsByClip.keys != afterRowsByClip.keys) return false

        val selectedEndUs = runCatching {
            Math.addExact(selectedBefore.second.startUs, selectedBefore.second.durationUs)
        }.getOrNull() ?: return false
        val durationUs = selectedBefore.second.durationUs
        if (durationUs <= 0L) return false

        for ((clipId, beforeEntry) in beforeRowsByClip) {
            val afterEntry = afterRowsByClip[clipId] ?: return false
            val beforeClip = beforeEntry.second
            val afterClip = afterEntry.second
            if (clipId != result.mutation.clipId && beforeClip.trackId != afterClip.trackId) {
                return false
            }
            val expectedStartUs = if (clipId != result.mutation.clipId &&
                beforeEntry.first.kind == TimelineLaneKind.MAIN &&
                beforeClip.startUs.toDouble() >= selectedEndUs.toDouble() - 1.0
            ) {
                (beforeClip.startUs - durationUs).coerceAtLeast(0L)
            } else {
                beforeClip.startUs
            }
            if (kotlin.math.abs(afterClip.startUs.toDouble() - expectedStartUs.toDouble()) > 1.0) {
                return false
            }
            // json is a compatibility serialization and may embed placement; the typed fields
            // above are the canonical comparison surface for this receipt.
            if (beforeClip.copy(
                    trackId = afterClip.trackId,
                    startUs = afterClip.startUs,
                    json = afterClip.json,
                ) != afterClip
            ) return false
        }
        return true
    }

    /**
     * Validates only lineage explicitly supplied by the native backend. An empty list is valid
     * but means no parent/result mapping is available yet; ID deltas are never promoted to lineage.
     */
    private fun validatesExplicitLineage(
        result: LegacyTimelineExecutionAdapter.Result,
        beforeIds: Set<String>,
        afterIds: Set<String>,
    ): Boolean {
        val seenSources = mutableSetOf<String>()
        for (lineage in result.lineage) {
            if (lineage.sourceClipId !in beforeIds || lineage.resultClipIds.isEmpty()) return false
            if (!seenSources.add(lineage.sourceClipId)) return false
            if (!lineage.resultClipIds.all { it in afterIds }) return false
            if (lineage.resultClipIds.any {
                    it !in result.createdClipIds && it != lineage.sourceClipId
                }
            ) return false
        }

        return when (val mutation = result.mutation) {
            is EditorMutation.SplitClips -> {
                if (result.operation != LegacyTimelineExecutionAdapter.Operation.SPLIT) return false
                if (result.removedClipIds.isNotEmpty()) return false
                if (result.lineage.any {
                        it.kind != LegacyTimelineExecutionAdapter.LineageKind.SPLIT
                    }
                ) return false

                val createdTails = mutableSetOf<String>()
                for (lineage in result.lineage) {
                    if (lineage.sourceClipId !in mutation.clipIds) return false
                    if (lineage.resultClipIds.size != 2) return false
                    if (lineage.sourceClipId !in lineage.resultClipIds) return false
                    val tailIds = lineage.resultClipIds - lineage.sourceClipId
                    if (tailIds.size != 1) return false
                    val tailId = tailIds.single()
                    if (tailId !in result.createdClipIds || !createdTails.add(tailId)) return false
                }

                // Every native-created clip must have exactly one source mapping. The timeline's
                // legacy createdId remains the last-created selection hint, not the mapping source.
                if (createdTails != result.createdClipIds) return false
                if (createdTails.isEmpty()) {
                    result.lineage.isEmpty() && result.backendCreatedClipId == null
                } else {
                    result.backendCreatedClipId != null &&
                        result.backendCreatedClipId in createdTails
                }
            }

            is EditorMutation.DuplicateClip -> {
                val lineage = result.lineage.singleOrNull() ?: return false
                result.operation == LegacyTimelineExecutionAdapter.Operation.DUPLICATE &&
                    lineage.kind == LegacyTimelineExecutionAdapter.LineageKind.DUPLICATE &&
                    lineage.sourceClipId == mutation.clipId &&
                    lineage.resultClipIds == result.createdClipIds &&
                    result.createdClipIds.size == 1 &&
                    result.removedClipIds.isEmpty() &&
                    result.backendCreatedClipId != null &&
                    result.createdClipIds == setOf(result.backendCreatedClipId) &&
                    mutation.clipId in afterIds
            }

            else -> result.lineage.isEmpty()
        }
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

    private fun ProjectSnapshot.withNativeProjectJson(value: String): ProjectSnapshot =
        copy(
            properties = properties + (
                NATIVE_PROJECT_JSON_PROPERTY to ProjectValue.StringValue(value)
            ),
        )

    private fun TimelinePresentation.toProjectSnapshot(timebase: TimelineTimebase): ProjectSnapshot {
        val orderedRows = rows.withIndex().sortedWith(
            compareBy<IndexedValue<io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation>>(
                { if (it.value.kind == TimelineLaneKind.MAIN) 0 else 1 },
                { it.index },
            ),
        )
        // Reuse native media IDs as canonical asset IDs only when the source metadata is
        // complete and internally consistent. Ambiguous assets remain unlinked rather than guessed.
        val mediaGroups = rows.flatMap { it.clips }.filter {
            it.mediaId.isNotBlank() && it.path.isNotBlank()
        }.groupBy { it.mediaId }
        val assetsById = mediaGroups.mapNotNull { (mediaId, clips) ->
            val first = clips.first()
            val kind = when (first.kind.lowercase()) {
                "video" -> MediaKind.VIDEO
                "audio" -> MediaKind.AUDIO
                "image" -> MediaKind.IMAGE
                else -> null
            }
            val consistent = clips.all {
                it.path == first.path && it.kind.equals(first.kind, ignoreCase = true)
            }
            if (!consistent || kind == null) return@mapNotNull null
            AssetId(mediaId) to MediaAssetSnapshot(
                id = AssetId(mediaId),
                kind = kind,
                sourceLocation = first.path,
                displayName = first.name.ifBlank { first.path.substringAfterLast('/').ifBlank { mediaId } },
                durationMicroseconds = first.mediaDurationUs.takeIf { it >= 0L },
                width = first.mediaWidth.takeIf { it > 0 },
                height = first.mediaHeight.takeIf { it > 0 },
                properties = mapOf(
                    "legacy.mediaId" to ProjectValue.StringValue(mediaId),
                    "legacy.kind" to ProjectValue.StringValue(first.kind),
                ),
            )
        }.toMap()

        val tracks = orderedRows.mapIndexed { order, indexed ->
            val row = indexed.value
            val trackId = TrackId(row.trackId.ifBlank { "legacy-track-$order" })
            val clips = row.clips.map { clip ->
                val start = timebase.microsecondsToFrame(clip.startUs.coerceAtLeast(0L))
                val endUs = Math.addExact(clip.startUs, clip.durationUs).coerceAtLeast(clip.startUs + 1L)
                val end = timebase.microsecondsToFrame(endUs)
                val duration = (end.value - start.value).coerceAtLeast(1L)
                val properties = buildMap<String, ProjectValue> {
                    put("legacy.mediaId", ProjectValue.StringValue(clip.mediaId))
                    put("legacy.kind", ProjectValue.StringValue(clip.kind))
                    put("legacy.path", ProjectValue.StringValue(clip.path))
                    put("legacy.name", ProjectValue.StringValue(clip.name))
                    put("legacy.text", ProjectValue.StringValue(clip.text))
                    put("legacy.mediaDurationUs", ProjectValue.NumberValue(clip.mediaDurationUs.toDouble()))
                    if (clip.speed.isFinite()) put("legacy.speed", ProjectValue.NumberValue(clip.speed))
                    if (clip.volume.isFinite()) put("legacy.volume", ProjectValue.NumberValue(clip.volume))
                    put("legacy.fadeInUs", ProjectValue.NumberValue(clip.fadeInUs.toDouble()))
                    put("legacy.fadeOutUs", ProjectValue.NumberValue(clip.fadeOutUs.toDouble()))
                    put("legacy.keysUs", ProjectValue.ArrayValue(clip.keysUs.map {
                        ProjectValue.NumberValue(it.toDouble())
                    }))
                    put("legacy.audible", ProjectValue.BooleanValue(clip.audible))
                    put("legacy.muted", ProjectValue.BooleanValue(clip.muted))
                    put("legacy.effectId", ProjectValue.StringValue(clip.effectId))
                    put("legacy.mediaWidth", ProjectValue.NumberValue(clip.mediaWidth.toDouble()))
                    put("legacy.mediaHeight", ProjectValue.NumberValue(clip.mediaHeight.toDouble()))
                }
                TimelineClipSnapshot(
                    id = ClipId(clip.id),
                    assetId = clip.mediaId.takeIf { it.isNotBlank() }?.let { assetsById[AssetId(it)]?.id },
                    timelineStart = start,
                    duration = FrameDuration(duration),
                    sourceStart = timebase.microsecondsToFrame(clip.sourceStartUs.coerceAtLeast(0L)),
                    properties = properties,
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
                properties = mapOf("legacy.allVideos" to ProjectValue.BooleanValue(row.allVideos)),
            )
        }
        return ProjectSnapshot(
            id = ProjectId("legacy-editor-workspace"),
            name = name.ifBlank { "Legacy editor workspace" },
            format = ProjectFormat(width, height, RationalFrameRate.of(fpsNumerator, fpsDenominator)),
            revision = revision.coerceAtLeast(0L),
            tracks = tracks,
            assets = assetsById.values.toList(),
            createdAtEpochMillis = 0L,
            updatedAtEpochMillis = 0L,
            properties = mapOf(
                "legacy.durationUs" to ProjectValue.NumberValue(durationUs.toDouble()),
            ),
        )
    }
}
