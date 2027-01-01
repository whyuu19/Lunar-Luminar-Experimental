package io.github.artcraftandroid.capcraft.domain.model

import java.util.UUID

data class ProjectCommandMetadata(
    val commandId: String = UUID.randomUUID().toString(),
    val expectedRevision: Long? = null,
    val occurredAtEpochMillis: Long = System.currentTimeMillis(),
    /** Consecutive commands with this ID are one application gesture history entry. */
    val historyGroupId: String? = null,
) {
    init {
        require(commandId.isNotBlank())
        require(expectedRevision == null || expectedRevision >= 0L)
        require(occurredAtEpochMillis >= 0L)
        require(historyGroupId == null || historyGroupId.isNotBlank())
    }
}

/** Immutable domain commands; a command describes intent and never mutates a snapshot in place. */
sealed interface ProjectCommand {
    val metadata: ProjectCommandMetadata

    data class RenameProject(val name: String, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class AddTrack(val track: TimelineTrackSnapshot, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class RemoveTrack(val trackId: TrackId, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class PutAsset(val asset: MediaAssetSnapshot, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class RemoveAsset(val assetId: AssetId, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class PutClip(val trackId: TrackId, val clip: TimelineClipSnapshot, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class RemoveClip(val trackId: TrackId, val clipId: ClipId, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class SetClipTransform(val clipId: ClipId, val transform: Transform2D, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    data class SetProjectProperties(val properties: Map<String, ProjectValue>, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    /** Full-state replacement used when the application history adapter captures native-only fields. */
    data class ReplaceProjectSnapshot(
        val snapshot: ProjectSnapshot,
        override val metadata: ProjectCommandMetadata = ProjectCommandMetadata(),
    ) : ProjectCommand
    /** Atomic timeline batch used by TimelineEditor so multi-clip edits have one history entry. */
    data class ReplaceTrackClips(val trackId: TrackId, val clips: List<TimelineClipSnapshot>, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
    /** Atomic full-timeline reconciliation from a validated native execution receipt. */
    data class ReplaceTimelineState(
        val tracks: List<TimelineTrackSnapshot>,
        val properties: Map<String, ProjectValue>,
        /** Explicitly permits one newly-created overlay lane for a validated overlay transfer. */
        val allowSingleOverlayTrackCreation: Boolean = false,
        override val metadata: ProjectCommandMetadata = ProjectCommandMetadata(),
    ) : ProjectCommand
    /** Atomic clip transfer; source removal and destination insertion share one revision/history entry. */
    data class TransferClip(val sourceTrackId: TrackId, val destinationTrackId: TrackId, val clip: TimelineClipSnapshot, override val metadata: ProjectCommandMetadata = ProjectCommandMetadata()) : ProjectCommand
}

data class ProjectHistoryEntry(
    val commandId: String,
    val before: ProjectSnapshot,
    val after: ProjectSnapshot,
    val historyGroupId: String? = null,
)

sealed interface ProjectCommandOutcome {
    data class Applied(val snapshot: ProjectSnapshot, val historyEntry: ProjectHistoryEntry) : ProjectCommandOutcome
    data class Rejected(
        val code: String,
        val message: String,
        val validation: ProjectValidationReport? = null,
    ) : ProjectCommandOutcome
}

/** Applies one revision-aware command and validates the resulting canonical project. */
object ProjectCommandProcessor {
    fun apply(project: ProjectSnapshot, command: ProjectCommand): ProjectCommandOutcome {
        val currentValidation = ProjectValidator.validate(project)
        if (!currentValidation.isValid) {
            return ProjectCommandOutcome.Rejected("project.invalid",
                "Cannot mutate an invalid project snapshot.", currentValidation)
        }
        val metadata = command.metadata
        if (metadata.expectedRevision != null && metadata.expectedRevision != project.revision) {
            return ProjectCommandOutcome.Rejected("project.revision.conflict",
                "Expected revision ${metadata.expectedRevision}, but current revision is ${project.revision}.")
        }
        val nextRevision = runCatching { Math.addExact(project.revision, 1L) }.getOrNull()
            ?: return ProjectCommandOutcome.Rejected("project.revision.overflow", "Project revision cannot advance.")

        val changed = runCatching {
            when (command) {
                is ProjectCommand.RenameProject -> {
                    require(command.name.isNotBlank()) { "Project name cannot be blank." }
                    project.copy(name = command.name.trim())
                }
                is ProjectCommand.AddTrack -> {
                    require(project.tracks.none { it.id == command.track.id }) { "Track ID already exists." }
                    project.copy(tracks = project.tracks + command.track)
                }
                is ProjectCommand.RemoveTrack -> {
                    val track = project.tracks.firstOrNull { it.id == command.trackId } ?: error("Track does not exist.")
                    require(track.clips.isEmpty()) { "A non-empty track cannot be removed." }
                    project.copy(tracks = project.tracks.filterNot { it.id == command.trackId })
                }
                is ProjectCommand.PutAsset -> {
                    val exists = project.assets.any { it.id == command.asset.id }
                    val assets = if (exists) project.assets.map { if (it.id == command.asset.id) command.asset else it }
                    else project.assets + command.asset
                    project.copy(assets = assets)
                }
                is ProjectCommand.RemoveAsset -> {
                    require(project.assets.any { it.id == command.assetId }) { "Asset does not exist." }
                    require(project.tracks.none { track -> track.clips.any { it.assetId == command.assetId } }) {
                        "Asset is still referenced by a clip."
                    }
                    project.copy(assets = project.assets.filterNot { it.id == command.assetId })
                }
                is ProjectCommand.PutClip -> {
                    val track = project.tracks.firstOrNull { it.id == command.trackId } ?: error("Target track does not exist.")
                    val exists = track.clips.any { it.id == command.clip.id }
                    val clips = if (exists) track.clips.map { if (it.id == command.clip.id) command.clip else it }
                    else track.clips + command.clip
                    project.copy(tracks = project.tracks.map { if (it.id == track.id) it.copy(clips = clips) else it })
                }
                is ProjectCommand.RemoveClip -> {
                    val track = project.tracks.firstOrNull { it.id == command.trackId } ?: error("Target track does not exist.")
                    require(track.clips.any { it.id == command.clipId }) { "Clip does not exist on the target track." }
                    project.copy(tracks = project.tracks.map {
                        if (it.id == track.id) it.copy(clips = it.clips.filterNot { clip -> clip.id == command.clipId })
                        else it
                    })
                }
                is ProjectCommand.SetClipTransform -> {
                    var found = false
                    val tracks = project.tracks.map { track ->
                        track.copy(clips = track.clips.map { clip ->
                            if (clip.id == command.clipId) {
                                found = true
                                clip.copy(transform = command.transform)
                            } else clip
                        })
                    }
                    require(found) { "Clip does not exist." }
                    project.copy(tracks = tracks)
                }
                is ProjectCommand.SetProjectProperties -> project.copy(properties = command.properties)
                is ProjectCommand.ReplaceProjectSnapshot -> {
                    require(command.snapshot.id == project.id) {
                        "A project snapshot replacement cannot change project identity."
                    }
                    require(command.snapshot.schemaVersion == ProjectSnapshot.CURRENT_SCHEMA_VERSION) {
                        "A project snapshot replacement must use the current schema."
                    }
                    command.snapshot.copy(
                        revision = project.revision,
                        createdAtEpochMillis = project.createdAtEpochMillis,
                        updatedAtEpochMillis = project.updatedAtEpochMillis,
                    )
                }
                is ProjectCommand.ReplaceTimelineState -> {
                    require(command.tracks.map { it.id }.distinct().size == command.tracks.size) {
                        "Timeline cannot contain duplicate track IDs."
                    }
                    require(command.tracks.map { it.order }.distinct().size == command.tracks.size) {
                        "Timeline track order values must be unique."
                    }
                    val existingTrackIds = project.tracks.map { it.id }.toSet()
                    val proposedTrackIds = command.tracks.map { it.id }.toSet()
                    val addedTrackIds = proposedTrackIds - existingTrackIds
                    val removedTrackIds = existingTrackIds - proposedTrackIds
                    require(removedTrackIds.isEmpty()) {
                        "Timeline reconciliation cannot remove tracks."
                    }
                    if (addedTrackIds.isNotEmpty()) {
                        require(command.allowSingleOverlayTrackCreation && addedTrackIds.size == 1) {
                            "Timeline reconciliation cannot add tracks for this command."
                        }
                        val added = command.tracks.single { it.id in addedTrackIds }
                        require(added.kind == TrackKind.OVERLAY && added.clips.size == 1) {
                            "Only one populated overlay track may be created by this reconciliation."
                        }
                        val transferredClip = added.clips.single()
                        val sourceTracks = project.tracks.filter { track ->
                            track.clips.any { it.id == transferredClip.id }
                        }
                        require(sourceTracks.size == 1) {
                            "A newly-created overlay lane must receive one existing clip."
                        }
                        val sourceClip = sourceTracks.single().clips.single { it.id == transferredClip.id }
                        require(
                            transferredClip == sourceClip.copy(
                                timelineStart = transferredClip.timelineStart,
                                duration = transferredClip.duration,
                                sourceStart = transferredClip.sourceStart,
                            )
                        ) {
                            "Overlay lane creation cannot alter the transferred clip's media or edit metadata."
                        }
                        require(command.tracks.filterNot { it.id == added.id }.none { track ->
                            track.clips.any { it.id == transferredClip.id }
                        }) {
                            "The transferred clip must be removed from its previous track."
                        }
                    }
                    val proposedById = command.tracks.associateBy { it.id }
                    project.tracks.forEach { existing ->
                        val proposed = proposedById.getValue(existing.id)
                        require(
                            proposed.name == existing.name &&
                                proposed.kind == existing.kind &&
                                proposed.isMuted == existing.isMuted &&
                                proposed.isHidden == existing.isHidden &&
                                proposed.isLocked == existing.isLocked &&
                                proposed.properties == existing.properties
                        ) { "Timeline reconciliation cannot change track configuration." }
                        if (existing.isLocked) {
                            require(proposed.clips == existing.clips) {
                                "Timeline reconciliation cannot edit a locked track."
                            }
                        }
                    }
                    project.copy(tracks = command.tracks, properties = command.properties)
                }
                is ProjectCommand.ReplaceTrackClips -> {
                    val track = project.tracks.firstOrNull { it.id == command.trackId }
                        ?: error("Target track does not exist.")
                    require(!track.isLocked) { "Target track is locked." }
                    require(command.clips.map { it.id }.distinct().size == command.clips.size) {
                        "A track cannot contain duplicate clip IDs."
                    }
                    project.copy(tracks = project.tracks.map {
                        if (it.id == command.trackId) it.copy(clips = command.clips) else it
                    })
                }
                is ProjectCommand.TransferClip -> {
                    require(command.sourceTrackId != command.destinationTrackId) { "Source and destination tracks must differ." }
                    val source = project.tracks.firstOrNull { it.id == command.sourceTrackId }
                        ?: error("Source track does not exist.")
                    val destination = project.tracks.firstOrNull { it.id == command.destinationTrackId }
                        ?: error("Destination track does not exist.")
                    require(!source.isLocked && !destination.isLocked) { "Source or destination track is locked." }
                    require(source.clips.any { it.id == command.clip.id }) { "Clip does not exist on the source track." }
                    require(destination.clips.none { it.id == command.clip.id }) { "Clip already exists on the destination track." }
                    project.copy(tracks = project.tracks.map { track ->
                        when (track.id) {
                            command.sourceTrackId -> track.copy(clips = track.clips.filterNot { it.id == command.clip.id })
                            command.destinationTrackId -> track.copy(clips = track.clips + command.clip)
                            else -> track
                        }
                    })
                }
            }
        }.getOrElse {
            return ProjectCommandOutcome.Rejected("project.command.rejected", it.message ?: "Command was rejected.")
        }

        val candidate = changed.copy(
            revision = nextRevision,
            updatedAtEpochMillis = maxOf(project.updatedAtEpochMillis, metadata.occurredAtEpochMillis),
            schemaVersion = ProjectSnapshot.CURRENT_SCHEMA_VERSION,
        )
        val validation = ProjectValidator.validate(candidate)
        if (!validation.isValid) {
            return ProjectCommandOutcome.Rejected("project.command.invalid_result",
                "Command would violate project integrity.", validation)
        }
        return ProjectCommandOutcome.Applied(
            candidate,
            ProjectHistoryEntry(metadata.commandId, project, candidate, metadata.historyGroupId),
        )
    }
}

sealed interface ProjectHistoryOutcome {
    data class Restored(val snapshot: ProjectSnapshot) : ProjectHistoryOutcome
    data class Rejected(val code: String, val message: String) : ProjectHistoryOutcome
}

/** Snapshot-backed undo/redo. Restored content always receives a new, increasing revision. */
class ProjectHistory {
    private companion object {
        const val MAX_HISTORY_ENTRIES = 200
    }

    private data class Frame(var entry: ProjectHistoryEntry, var expectedRevision: Long)
    private val undoFrames = mutableListOf<Frame>()
    private val redoFrames = mutableListOf<Frame>()

    val canUndo get() = undoFrames.isNotEmpty()
    val canRedo get() = redoFrames.isNotEmpty()

    fun record(entry: ProjectHistoryEntry) {
        require(entry.before.id == entry.after.id)
        require(entry.after.revision > entry.before.revision)
        val existingProjectId = undoFrames.lastOrNull()?.entry?.after?.id
            ?: redoFrames.lastOrNull()?.entry?.after?.id
        require(existingProjectId == null || existingProjectId == entry.before.id) {
            "A project history instance cannot contain entries from multiple projects."
        }
        val previous = undoFrames.lastOrNull()
        if (
            entry.historyGroupId != null &&
            previous?.entry?.historyGroupId == entry.historyGroupId &&
            previous.expectedRevision == entry.before.revision
        ) {
            // A continuous UI gesture replaces one history frame with its final state. The first
            // pre-gesture snapshot is retained, so one Undo returns to the pointer-down state.
            previous.entry = ProjectHistoryEntry(
                commandId = entry.commandId,
                before = previous.entry.before,
                after = entry.after,
                historyGroupId = entry.historyGroupId,
            )
            previous.expectedRevision = entry.after.revision
        } else {
            undoFrames += Frame(entry, entry.after.revision)
            if (undoFrames.size > MAX_HISTORY_ENTRIES) {
                undoFrames.removeAt(0)
            }
        }
        redoFrames.clear()
    }

    fun undo(current: ProjectSnapshot, occurredAtEpochMillis: Long = System.currentTimeMillis()): ProjectHistoryOutcome {
        require(occurredAtEpochMillis >= 0L)
        val frame = undoFrames.lastOrNull()
            ?: return ProjectHistoryOutcome.Rejected("history.empty", "There is no command to undo.")
        if (current.id != frame.entry.after.id || current.revision != frame.expectedRevision) {
            return ProjectHistoryOutcome.Rejected("history.revision.conflict", "Project changed outside this history.")
        }
        val revision = runCatching { Math.addExact(current.revision, 1L) }.getOrNull()
            ?: return ProjectHistoryOutcome.Rejected("project.revision.overflow", "Project revision cannot advance.")
        val restored = frame.entry.before.copy(
            revision = revision,
            updatedAtEpochMillis = maxOf(current.updatedAtEpochMillis, occurredAtEpochMillis),
        )
        if (!ProjectValidator.validate(restored).isValid) {
            return ProjectHistoryOutcome.Rejected("history.invalid_snapshot", "Undo would restore an invalid project.")
        }
        undoFrames.removeAt(undoFrames.lastIndex)
        undoFrames.lastOrNull()?.expectedRevision = restored.revision
        redoFrames.lastOrNull()?.expectedRevision = restored.revision
        redoFrames += Frame(frame.entry, restored.revision)
        return ProjectHistoryOutcome.Restored(restored)
    }

    fun redo(current: ProjectSnapshot, occurredAtEpochMillis: Long = System.currentTimeMillis()): ProjectHistoryOutcome {
        require(occurredAtEpochMillis >= 0L)
        val frame = redoFrames.lastOrNull()
            ?: return ProjectHistoryOutcome.Rejected("history.empty", "There is no command to redo.")
        if (current.id != frame.entry.after.id || current.revision != frame.expectedRevision) {
            return ProjectHistoryOutcome.Rejected("history.revision.conflict", "Project changed outside this history.")
        }
        val revision = runCatching { Math.addExact(current.revision, 1L) }.getOrNull()
            ?: return ProjectHistoryOutcome.Rejected("project.revision.overflow", "Project revision cannot advance.")
        val restored = frame.entry.after.copy(
            revision = revision,
            updatedAtEpochMillis = maxOf(current.updatedAtEpochMillis, occurredAtEpochMillis),
        )
        if (!ProjectValidator.validate(restored).isValid) {
            return ProjectHistoryOutcome.Rejected("history.invalid_snapshot", "Redo would restore an invalid project.")
        }
        redoFrames.removeAt(redoFrames.lastIndex)
        redoFrames.lastOrNull()?.expectedRevision = restored.revision
        undoFrames += Frame(frame.entry, restored.revision)
        return ProjectHistoryOutcome.Restored(restored)
    }

    fun clear() {
        undoFrames.clear()
        redoFrames.clear()
    }
}
