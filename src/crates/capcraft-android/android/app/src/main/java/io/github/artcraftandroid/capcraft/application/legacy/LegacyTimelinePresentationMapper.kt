package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.core.RowKind
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineClipPresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineLaneKind
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelinePresentation
import io.github.artcraftandroid.capcraft.application.editor.presentation.TimelineRowPresentation

internal fun ULong.toRevisionLong(): Long =
    coerceAtMost(Long.MAX_VALUE.toULong()).toLong()

internal fun TimelineView.toPresentation(): TimelinePresentation =
    TimelinePresentation(
        name = name,
        width = width.toInt(),
        height = height.toInt(),
        fpsNumerator = fpsNum.coerceAtLeast(1L),
        fpsDenominator = fpsDen.coerceAtLeast(1L),
        durationUs = durationUs,
        revision = revision.toRevisionLong(),
        canUndo = canUndo,
        canRedo = canRedo,
        createdId = createdId,
        rows = rows.map { row ->
            TimelineRowPresentation(
                trackId = row.trackId,
                kind = row.kind.toPresentationKind(),
                muted = row.muted,
                visible = row.visible,
                allVideos = row.allVideos,
                clips = row.clips.map { clip ->
                    TimelineClipPresentation(
                        id = clip.id,
                        trackId = clip.trackId,
                        mediaId = clip.mediaId,
                        kind = clip.kind,
                        path = clip.path,
                        name = clip.name,
                        text = clip.text,
                        startUs = clip.startUs,
                        durationUs = clip.durationUs,
                        sourceStartUs = clip.sourceStartUs,
                        mediaDurationUs = clip.mediaDurationUs,
                        speed = clip.speed,
                        curved = clip.curved,
                        volume = clip.volume,
                        fadeInUs = clip.fadeInUs,
                        fadeOutUs = clip.fadeOutUs,
                        keysUs = clip.keysUs,
                        audible = clip.audible,
                        muted = clip.muted,
                        effectId = clip.effectId,
                        transitionId = clip.transitionId,
                        transitionUs = clip.transitionUs,
                        mediaWidth = clip.mediaWidth.toInt(),
                        mediaHeight = clip.mediaHeight.toInt(),
                        json = clip.json,
                    )
                },
            )
        },
    )

internal fun RowKind.toPresentationKind(): TimelineLaneKind = when (this) {
    RowKind.MAIN -> TimelineLaneKind.MAIN
    RowKind.OVERLAY -> TimelineLaneKind.OVERLAY
    RowKind.AUDIO -> TimelineLaneKind.AUDIO
    RowKind.TEXT -> TimelineLaneKind.TEXT
    RowKind.EFFECT -> TimelineLaneKind.EFFECT
    RowKind.FILTER -> TimelineLaneKind.FILTER
}
