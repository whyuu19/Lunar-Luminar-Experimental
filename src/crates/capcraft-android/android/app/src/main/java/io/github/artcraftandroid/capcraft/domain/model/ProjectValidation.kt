package io.github.artcraftandroid.capcraft.domain.model

import io.github.artcraftandroid.capcraft.domain.time.FramePosition
import io.github.artcraftandroid.capcraft.domain.time.TimelineTimebase

enum class ProjectIssueSeverity { ERROR, WARNING }

data class ProjectValidationIssue(
    val code: String,
    val severity: ProjectIssueSeverity,
    val path: String,
    val message: String,
)

data class ProjectValidationReport(val issues: List<ProjectValidationIssue>) {
    val errors get() = issues.filter { it.severity == ProjectIssueSeverity.ERROR }
    val warnings get() = issues.filter { it.severity == ProjectIssueSeverity.WARNING }
    val isValid get() = errors.isEmpty()
}

/** Checks cross-record constraints without mutating or silently repairing the supplied snapshot. */
object ProjectValidator {
    fun validate(project: ProjectSnapshot): ProjectValidationReport {
        val issues = mutableListOf<ProjectValidationIssue>()
        fun error(code: String, path: String, message: String) {
            issues += ProjectValidationIssue(code, ProjectIssueSeverity.ERROR, path, message)
        }
        fun warning(code: String, path: String, message: String) {
            issues += ProjectValidationIssue(code, ProjectIssueSeverity.WARNING, path, message)
        }

        if (project.schemaVersion != ProjectSnapshot.CURRENT_SCHEMA_VERSION) {
            error("project.schema.unsupported", "$.schemaVersion",
                "Schema ${project.schemaVersion} is not the current supported schema.")
        }
        if (project.updatedAtEpochMillis < project.createdAtEpochMillis) {
            error("project.timestamp.order", "$.updatedAtEpochMillis", "Updated time precedes creation time.")
        }

        project.tracks.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys.forEach { id ->
            error("track.id.duplicate", "$.tracks", "Track ID '${id.value}' occurs more than once.")
        }
        project.tracks.groupingBy { it.order }.eachCount().filterValues { it > 1 }.keys.forEach { order ->
            error("track.order.duplicate", "$.tracks", "Track order $order is assigned more than once.")
        }
        project.assets.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys.forEach { id ->
            error("asset.id.duplicate", "$.assets", "Asset ID '${id.value}' occurs more than once.")
        }
        val duplicateClips = project.tracks.flatMap { it.clips }.groupingBy { it.id }
            .eachCount().filterValues { it > 1 }.keys
        duplicateClips.forEach { id ->
            error("clip.id.duplicate", "$.tracks", "Clip ID '${id.value}' occurs more than once.")
        }

        val mainTrackCount = project.tracks.count { it.kind == TrackKind.MAIN_VIDEO }
        if (mainTrackCount == 0) {
            warning("track.main.missing", "$.tracks", "The project has no main-video track.")
        } else if (mainTrackCount > 1) {
            error("track.main.duplicate", "$.tracks", "A project can contain only one main-video track.")
        }

        val timebase = TimelineTimebase(project.format.frameRate)
        val assetsById = project.assets.groupBy { it.id }
        for ((trackIndex, track) in project.tracks.withIndex()) {
            val trackPath = "$.tracks[$trackIndex]"
            for ((clipIndex, clip) in track.clips.withIndex()) {
                val clipPath = "$trackPath.clips[$clipIndex]"
                val timelineEnd = runCatching {
                    Math.addExact(clip.timelineStart.value, clip.duration.value)
                }.getOrNull()
                if (timelineEnd == null) {
                    error("clip.timeline.range.overflow", clipPath, "Clip timeline frame range overflows.")
                }
                val assetId = clip.assetId
                if (assetId == null) {
                    if (track.kind == TrackKind.AUDIO || track.kind == TrackKind.MAIN_VIDEO ||
                        track.kind == TrackKind.VIDEO || track.kind == TrackKind.OVERLAY
                    ) warning("clip.asset.missing", "$clipPath.assetId", "Clip has no source asset assigned.")
                    continue
                }
                val matches = assetsById[assetId].orEmpty()
                if (matches.isEmpty()) {
                    error("clip.asset.dangling", "$clipPath.assetId",
                        "Clip references missing asset '${assetId.value}'.")
                    continue
                }
                if (matches.size > 1) continue
                val asset = matches.single()
                val compatible = when (track.kind) {
                    TrackKind.MAIN_VIDEO, TrackKind.VIDEO, TrackKind.OVERLAY ->
                        asset.kind == MediaKind.VIDEO || asset.kind == MediaKind.IMAGE
                    TrackKind.AUDIO -> asset.kind == MediaKind.AUDIO
                    TrackKind.TEXT -> true
                    TrackKind.EFFECT -> asset.kind == MediaKind.VIDEO || asset.kind == MediaKind.IMAGE
                }
                if (!compatible) {
                    error("clip.asset.kind", "$clipPath.assetId",
                        "Asset kind ${asset.kind} is incompatible with track kind ${track.kind}.")
                }
                asset.durationMicroseconds?.let { assetDuration ->
                    val sourceEndFrame = runCatching {
                        Math.addExact(clip.sourceStart.value, clip.duration.value)
                    }.getOrNull()
                    if (sourceEndFrame == null) {
                        error("clip.source.range.overflow", clipPath, "Clip source frame range overflows.")
                    } else {
                        val endUs = runCatching {
                            timebase.frameToMicroseconds(FramePosition(sourceEndFrame))
                        }.getOrNull()
                        if (endUs == null) {
                            error("clip.source.range.overflow", clipPath, "Clip source time exceeds the supported range.")
                        } else if (endUs > assetDuration) {
                            error("clip.source.range.exceeds_asset", clipPath,
                                "Clip source range ends after the asset duration.")
                        }
                    }
                }
            }
        }

        val referencedAssets = project.tracks.flatMap { it.clips }.mapNotNull { it.assetId }.toSet()
        project.assets.filterNot { it.id in referencedAssets }.forEach { asset ->
            warning("asset.unused", "$.assets", "Asset '${asset.id.value}' is not referenced by any clip.")
        }
        return ProjectValidationReport(issues)
    }
}
