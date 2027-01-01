package io.github.artcraftandroid.capcraft.domain.model

import io.github.artcraftandroid.capcraft.domain.time.RationalFrameRate

/** Creates an empty project with one canonical main-video track. */
object ProjectFactory {
    fun createBlank(
        name: String,
        width: Int,
        height: Int,
        frameRate: RationalFrameRate,
        createdAtEpochMillis: Long,
        projectId: ProjectId = ProjectIds.project(),
        mainTrackId: TrackId = ProjectIds.track(),
    ): ProjectSnapshot {
        require(name.isNotBlank())
        require(createdAtEpochMillis >= 0L)
        val project = ProjectSnapshot(
            id = projectId,
            name = name.trim(),
            format = ProjectFormat(width, height, frameRate),
            revision = 0L,
            tracks = listOf(
                TimelineTrackSnapshot(
                    id = mainTrackId,
                    name = "Main",
                    kind = TrackKind.MAIN_VIDEO,
                    order = 0,
                ),
            ),
            assets = emptyList(),
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = createdAtEpochMillis,
        )
        require(ProjectValidator.validate(project).isValid)
        return project
    }
}
