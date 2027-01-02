package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.RowKind
import io.github.artcraftandroid.capcraft.engine.Threads
import io.github.artcraftandroid.capcraft.core.TimelineView
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes the media-import and composition-oriented mutation family.
 *
 * This executor is stateless: the owning editor adapter supplies the active session and timeline
 * snapshot. It never retains project or native-session state.
 */
internal class LegacyCompositionMutationExecutor {
    suspend fun execute(
        active: MobileSession,
        mutation: EditorMutation,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView? = when (mutation) {
            is EditorMutation.AddMediaToMain -> withContext(Threads.commands) {
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                val beforeClipIds = beforeTimeline.rows.flatMap { it.clips }.map { it.id }.toSet()
                try {
                    val assetIds = mutation.sourcePaths.map { path ->
                        active.import(path).id.also { assetId ->
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                setOf(assetId),
                                "media asset imported",
                                details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(path)),
                            )
                        }
                    }
                    val view = active.addToMain(assetIds, mutation.positionUs)
                    val clipIds = view.rows.flatMap { it.clips }.map { it.id }.toSet() - beforeClipIds
                    if (clipIds.isNotEmpty()) {
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            clipIds,
                            "main-track clips created",
                        )
                    }
                    recordSideEffects(knownEffects.toList())
                    view
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation("AddMediaToMain", failureEffects, cancelled)
                } catch (failure: Exception) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure("AddMediaToMain", failureEffects, failure)
                }
            }
            is EditorMutation.AddOverlayFromPath -> withContext(Threads.commands) {
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                try {
                    val assetId = active.import(mutation.sourcePath).id
                    knownEffects += compoundEffect(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                        setOf(assetId),
                        "overlay source asset imported",
                        details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                    )
                    active.addOverlay(assetId, mutation.positionUs).also { view ->
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            setOf(view.createdId),
                            "overlay clip created",
                        )
                        val createdTrackIds = view.rows.map { it.trackId }.toSet() - beforeTimeline.rows.map { it.trackId }.toSet()
                        if (createdTrackIds.isNotEmpty()) {
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                createdTrackIds,
                                "new timeline lane identities created for the media placement",
                            )
                        }
                        recordSideEffects(knownEffects.toList())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation("AddOverlayFromPath", failureEffects, cancelled)
                } catch (failure: Exception) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure("AddOverlayFromPath", failureEffects, failure)
                }
            }
            is EditorMutation.AddAudioFromPath -> withContext(Threads.commands) {
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                try {
                    val assetId = active.importSound(mutation.sourcePath).id
                    knownEffects += compoundEffect(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                        setOf(assetId),
                        "audio source asset imported",
                        details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                    )
                    active.addAudio(assetId, mutation.positionUs).also { view ->
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            setOf(view.createdId),
                            "audio clip created",
                        )
                        val createdTrackIds = view.rows.map { it.trackId }.toSet() - beforeTimeline.rows.map { it.trackId }.toSet()
                        if (createdTrackIds.isNotEmpty()) {
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                createdTrackIds,
                                "new timeline lane identities created for the media placement",
                            )
                        }
                        recordSideEffects(knownEffects.toList())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation("AddAudioFromPath", failureEffects, cancelled)
                } catch (failure: Exception) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure("AddAudioFromPath", failureEffects, failure)
                }
            }
            is EditorMutation.AddStickerFromPath -> withContext(Threads.commands) {
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                try {
                    val assetId = active.import(mutation.sourcePath).id
                    knownEffects += compoundEffect(
                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                        setOf(assetId),
                        "sticker source asset imported",
                        details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                    )
                    active.addSticker(assetId, mutation.positionUs, mutation.durationUs).also { view ->
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            setOf(view.createdId),
                            "sticker clip created",
                        )
                        val createdTrackIds = view.rows.map { it.trackId }.toSet() - beforeTimeline.rows.map { it.trackId }.toSet()
                        if (createdTrackIds.isNotEmpty()) {
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                createdTrackIds,
                                "new timeline lane identities created for the media placement",
                            )
                        }
                        recordSideEffects(knownEffects.toList())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation("AddStickerFromPath", failureEffects, cancelled)
                } catch (failure: Exception) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure("AddStickerFromPath", failureEffects, failure)
                }
            }
            is EditorMutation.ReplaceClipMedia -> withContext(Threads.commands) {
                val beforeMediaId = active.view().rows.asSequence()
                    .flatMap { it.clips.asSequence() }
                    .firstOrNull { it.id == mutation.clipId }
                    ?.mediaId
                try {
                    active.replaceMedia(mutation.clipId, mutation.sourcePath).also { view ->
                        val afterMediaId = view.rows.asSequence()
                            .flatMap { it.clips.asSequence() }
                            .firstOrNull { it.id == mutation.clipId }
                            ?.mediaId
                        val effects = buildList {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                    setOf(mutation.clipId),
                                    "replacement media applied to the target clip",
                                ),
                            )
                            if (!afterMediaId.isNullOrBlank() && afterMediaId != beforeMediaId) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                        setOf(afterMediaId),
                                        "new replacement media asset identity observed on the clip",
                                        details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                                    ),
                                )
                            } else {
                                add(
                                    uncertainCompoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                        setOf(mutation.clipId),
                                        "replacement completed but the imported media identity could not be distinguished",
                                        details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                                    ),
                                )
                            }
                        }
                        recordSideEffects(effects)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw LegacyCompoundMutationCancellation(
                        "ReplaceClipMedia",
                        listOf(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                setOf(mutation.clipId),
                                "replacement media state is unknown after cancellation",
                            ),
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                setOf(mutation.clipId),
                                "replacement source may have been imported before cancellation",
                                details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                            ),
                        ),
                        cancelled,
                    )
                } catch (failure: Exception) {
                    throw LegacyCompoundMutationFailure(
                        "ReplaceClipMedia",
                        listOf(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                setOf(mutation.clipId),
                                "replacement media state is unknown after failure",
                            ),
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                setOf(mutation.clipId),
                                "replacement source may have been imported before failure",
                                details = mapOf("sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath)),
                            ),
                        ),
                        failure,
                    )
                }
            }
            is EditorMutation.ReverseClip -> withContext(Threads.commands) {
                val beforeMediaId = active.view().rows.asSequence()
                    .flatMap { it.clips.asSequence() }
                    .firstOrNull { it.id == mutation.clipId }
                    ?.mediaId
                try {
                    active.reverse(mutation.clipId).also { view ->
                        val afterMediaId = view.rows.asSequence()
                            .flatMap { it.clips.asSequence() }
                            .firstOrNull { it.id == mutation.clipId }
                            ?.mediaId
                        val effects = buildList {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                    setOf(mutation.clipId),
                                    "reverse replacement applied to the target clip",
                                ),
                            )
                            if (!afterMediaId.isNullOrBlank() && afterMediaId != beforeMediaId) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        setOf(afterMediaId),
                                        "new reversed media asset identity observed on the clip",
                                    ),
                                )
                            } else {
                                add(
                                    uncertainCompoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        setOf(mutation.clipId),
                                        "reverse completed but the generated media identity could not be distinguished",
                                    ),
                                )
                            }
                        }
                        recordSideEffects(effects)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw LegacyCompoundMutationCancellation(
                        "ReverseClip",
                        listOf(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                setOf(mutation.clipId),
                                "reverse media generation or clip replacement may have partially completed",
                            ),
                        ),
                        cancelled,
                    )
                } catch (failure: Exception) {
                    throw LegacyCompoundMutationFailure(
                        "ReverseClip",
                        listOf(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                setOf(mutation.clipId),
                                "reverse media generation or clip replacement may have partially completed",
                            ),
                        ),
                        failure,
                    )
                }
            }
            is EditorMutation.SetBackgroundImage -> withContext(Threads.commands) {
                val background = JSONObject().put("kind", "image").put("path", mutation.sourcePath).toString()
                (if (mutation.clipId != null) active.setClipBackground(mutation.clipId, background)
                else active.setBackground(background)).also {
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                                mutation.clipId?.let { setOf(it) } ?: emptySet(),
                                if (mutation.clipId != null) "clip background image applied" else "project background image applied",
                                details = mapOf(
                                    "sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(mutation.sourcePath),
                                ),
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.SetCanvasSize -> withContext(Threads.commands) {
                require(mutation.width >= 2 && mutation.height >= 2) {
                    "Canvas dimensions must be at least 2 × 2."
                }
                val resized = active.setCanvas(mutation.width.toUInt(), mutation.height.toUInt())
                (if (mutation.reapplyCollageLayout) {
                    active.collage()?.let { active.layCollage(resized, it.ids, it.layout) } ?: resized
                } else {
                    resized
                }).also {
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                                emptySet(),
                                "canvas resized to ${mutation.width}x${mutation.height}",
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.SetCollageLayout -> withContext(Threads.commands) {
                val collage = active.collage() ?: error("This project has no collage layout.")
                active.layCollage(active.view(), collage.ids, mutation.layout).also {
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                                collage.ids.toSet(),
                                "collage layout ${mutation.layout} applied to the listed clips",
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.ImportCaptions -> withContext(Threads.commands) {
                val before = active.view()
                active.importCaptions(mutation.contents).also { after ->
                    val beforeClipIds = before.rows.flatMap { it.clips }.map { it.id }.toSet()
                    val afterClipIds = after.rows.flatMap { it.clips }.map { it.id }.toSet()
                    val createdClipIds = afterClipIds - beforeClipIds
                    val beforeTrackIds = before.rows.map { it.trackId }.toSet()
                    val afterTrackIds = after.rows.map { it.trackId }.toSet()
                    val createdTrackIds = afterTrackIds - beforeTrackIds
                    val effects = buildList {
                        if (createdClipIds.isNotEmpty()) {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                    createdClipIds,
                                    "caption clips created from imported caption data",
                                ),
                            )
                        }
                        if (createdTrackIds.isNotEmpty()) {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                    createdTrackIds,
                                    "caption text lane created",
                                ),
                            )
                        }
                        if (isEmpty()) {
                            add(
                                uncertainCompoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                    emptySet(),
                                    "caption import returned successfully but its created identities were not exposed by the timeline projection",
                                ),
                            )
                        }
                    }
                    recordSideEffects(effects)
                }
            }
            is EditorMutation.CreateCollageFromPaths -> withContext(Threads.commands) {
                require(mutation.sourcePaths.isNotEmpty()) { "Choose at least one photo for the collage." }
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                try {
                    val media = mutation.sourcePaths.take(9).map { path ->
                        active.import(path).also { item ->
                            knownEffects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                                kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                                affectedIds = setOf(item.id),
                                details = mapOf(
                                    "sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(path),
                                ),
                            )
                        }
                    }
                    var view = active.addToMain(listOf(media.first().id), 0L)
                    val mainClipId = view.rows.first { it.kind == RowKind.MAIN }.clips.first().id
                    val clipIds = mutableListOf(mainClipId)
                    knownEffects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(mainClipId),
                        details = mapOf("step" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("main collage clip created")),
                    )
                    // Match the existing collage workflow: make the canvas square before placing overlays.
                    view = active.setCanvas(1080u, 1080u)
                    knownEffects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        details = mapOf("canvas" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("1080x1080")),
                    )
                    media.drop(1).forEach { item ->
                        view = active.addOverlay(item.id, 0L)
                        clipIds += view.createdId
                        knownEffects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                            affectedIds = setOf(view.createdId),
                            details = mapOf("step" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("collage overlay clip created")),
                        )
                    }
                    active.layCollage(view, clipIds, 0).also { resultView ->
                        val createdTrackIds = resultView.rows.map { it.trackId }.toSet() - beforeTimeline.rows.map { it.trackId }.toSet()
                        if (createdTrackIds.isNotEmpty()) {
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                createdTrackIds,
                                "new collage track identities created",
                            )
                        }
                        knownEffects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                            affectedIds = clipIds.toSet(),
                            details = mapOf("step" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("collage layout applied")),
                        )
                        recordSideEffects(knownEffects.toList())
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val snapshotEffects = observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation(
                        "CreateCollageFromPaths",
                        knownEffects + snapshotEffects,
                        cancelled,
                    )
                } catch (failure: Exception) {
                    val snapshotEffects = observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure(
                        "CreateCollageFromPaths",
                        knownEffects + snapshotEffects,
                        failure,
                    )
                }
            }
            is EditorMutation.CreateAutoCutFromPaths -> withContext(Threads.commands) {
                require(mutation.sourcePaths.isNotEmpty()) { "Choose media to make an AutoCut video." }
                val knownEffects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
                val beforeTimeline = active.view()
                val beforeClipIds = beforeTimeline.rows.flatMap { it.clips }.map { it.id }.toSet()
                try {
                    val mediaIds = mutation.sourcePaths.take(20).map { path ->
                        active.import(path).id.also { assetId ->
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
                                setOf(assetId),
                                "AutoCut source asset imported",
                                details = mapOf(
                                    "sourcePath" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(path),
                                ),
                            )
                        }
                    }
                    var view = active.addToMain(mediaIds, 0L)
                    val mainOrder = view.rows.first { it.kind == RowKind.MAIN }.clips.map { it.id }
                    val createdClipIds = mainOrder.toSet() - beforeClipIds
                    if (createdClipIds.isNotEmpty()) {
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                            createdClipIds,
                            "AutoCut main-track clips created",
                        )
                    }
                    mainOrder.forEachIndexed { index, clipId ->
                        val clip = view.rows.asSequence().flatMap { it.clips.asSequence() }
                            .firstOrNull { it.id == clipId } ?: return@forEachIndexed
                        // Photos keep a 1.5 s moment; videos alternate between 2.0 s and 1.6 s.
                        val wantedDurationUs = if (clip.kind == "image") {
                            1_500_000L
                        } else if (index % 2 == 0) {
                            2_000_000L
                        } else {
                            1_600_000L
                        }
                        val spareUs = clip.durationUs - wantedDurationUs
                        if (spareUs > 100_000L) {
                            if (clip.kind != "image") {
                                view = active.trim(clipId, true, spareUs / 2)
                                knownEffects += compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                    setOf(clipId),
                                    "AutoCut head trim applied",
                                )
                            }
                            val current = view.rows.asSequence().flatMap { it.clips.asSequence() }
                                .firstOrNull { it.id == clipId } ?: return@forEachIndexed
                            view = active.trim(clipId, false, -(current.durationUs - wantedDurationUs))
                            knownEffects += compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                setOf(clipId),
                                "AutoCut tail trim applied",
                            )
                        }
                    }
                    val transitionIds = listOf(
                        "concat.dissolve",
                        "concat.zoom-transition",
                        "capcraft.fade-white",
                        "concat.slide",
                        "concat.blur-dissolve",
                        "concat.push",
                    )
                    val batch = JSONArray()
                    val transitionClipIds = view.rows.first { it.kind == RowKind.MAIN }.clips.drop(1).map { it.id }
                    transitionClipIds.forEachIndexed { index, clipId ->
                        batch.put(
                            JSONObject().put("op", "updateClip")
                                .put("clipId", clipId)
                                .put(
                                    "patch",
                                    JSONObject().put(
                                        "transitionIn",
                                        JSONObject()
                                            .put("id", transitionIds[index % transitionIds.size])
                                            .put("duration", 0.4),
                                    ),
                                ),
                        )
                    }
                    if (batch.length() > 0) {
                        view = active.applyBatch(batch.toString())
                        knownEffects += compoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                            transitionClipIds.toSet(),
                            "AutoCut transitions applied",
                        )
                    }
                    recordSideEffects(knownEffects.toList())
                    view
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationCancellation("CreateAutoCutFromPaths", failureEffects, cancelled)
                } catch (failure: Exception) {
                    val failureEffects = knownEffects + observeCompoundTimelineDelta(beforeTimeline, active, knownEffects)
                    throw LegacyCompoundMutationFailure("CreateAutoCutFromPaths", failureEffects, failure)
                }
            }
            is EditorMutation.AddShape -> withContext(Threads.commands) {
                active.addShape(mutation.positionUs, mutation.durationUs, mutation.styleJson, mutation.name).also { view ->
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                view.createdId.takeIf(String::isNotBlank)?.let { setOf(it) } ?: emptySet(),
                                "shape clip created",
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.AddText -> withContext(Threads.commands) {
                active.addText(mutation.positionUs, mutation.durationUs, mutation.styleJson).also { view ->
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                view.createdId.takeIf(String::isNotBlank)?.let { setOf(it) } ?: emptySet(),
                                "text clip created",
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.AddLayer -> withContext(Threads.commands) {
                active.addLayer(mutation.effectId, mutation.name, mutation.positionUs, mutation.durationUs).also { view ->
                    recordSideEffects(
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                view.createdId.takeIf(String::isNotBlank)?.let { setOf(it) } ?: emptySet(),
                                "effect/filter layer created",
                            ),
                        ),
                    )
                }
            }
            is EditorMutation.ExtractAudio -> withContext(Threads.commands) {
                val beforeTimeline = active.view()
                val beforeMediaIds = beforeTimeline.rows.flatMap { it.clips }
                    .map { it.mediaId }.filter(String::isNotBlank).toSet()
                val beforeClipIds = beforeTimeline.rows.flatMap { it.clips }.map { it.id }.toSet()
                try {
                    active.extractAudio(mutation.clipId).also { view ->
                        val createdTrackIds = view.rows.map { it.trackId }.toSet() - beforeTimeline.rows.map { it.trackId }.toSet()
                        val createdMediaIds = view.rows.flatMap { it.clips }
                            .map { it.mediaId }
                            .filter { it.isNotBlank() && it !in beforeMediaIds }
                            .toSet()
                        val detachedClipId = view.createdId.takeIf(String::isNotBlank)
                        val effects = buildList {
                            if (createdTrackIds.isNotEmpty()) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
                                        createdTrackIds,
                                        "new audio lane identities created for the extracted sound",
                                    ),
                                )
                            }
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                    setOf(mutation.clipId),
                                    "source video audio detached",
                                ),
                            )
                            if (detachedClipId != null) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                        setOf(detachedClipId),
                                        "detached audio clip created and native lane/name follow-up completed",
                                    ),
                                )
                            } else {
                                add(
                                    uncertainCompoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                        emptySet(),
                                        "audio extraction completed but the detached clip identity was not returned",
                                    ),
                                )
                            }
                            if (createdMediaIds.isNotEmpty()) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        createdMediaIds,
                                        "new detached audio media asset identities observed",
                                    ),
                                )
                            } else {
                                add(
                                    uncertainCompoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        detachedClipId?.let { setOf(it) } ?: emptySet(),
                                        "audio extraction completed but its derived media identity could not be distinguished",
                                    ),
                                )
                            }
                        }
                        recordSideEffects(effects)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val partialClipIds = runCatching {
                        active.view().rows.flatMap { it.clips }.map { it.id }.toSet() - beforeClipIds
                    }.getOrDefault(emptySet())
                    val knownEffects = buildList {
                        add(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                setOf(mutation.clipId),
                                "audio detachment or lane relocation may have applied before cancellation",
                            ),
                        )
                        if (partialClipIds.isNotEmpty()) {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                    partialClipIds,
                                    "new detached audio clip identities were observed after cancellation",
                                ),
                            )
                        }
                    }
                    val snapshotEffects = observeCompoundTimelineDelta(
                        beforeTimeline,
                        active,
                        knownEffects,
                        mediaKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                    )
                    throw LegacyCompoundMutationCancellation(
                        "ExtractAudio",
                        knownEffects + snapshotEffects,
                        cancelled,
                    )
                } catch (failure: Exception) {
                    val partialClipIds = runCatching {
                        active.view().rows.flatMap { it.clips }.map { it.id }.toSet() - beforeClipIds
                    }.getOrDefault(emptySet())
                    val knownEffects = buildList {
                        add(
                            uncertainCompoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                setOf(mutation.clipId),
                                "audio detachment or lane relocation may have applied before failure",
                            ),
                        )
                        if (partialClipIds.isNotEmpty()) {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                    partialClipIds,
                                    "new detached audio clip identities were observed after failure",
                                ),
                            )
                        }
                    }
                    val snapshotEffects = observeCompoundTimelineDelta(
                        beforeTimeline,
                        active,
                        knownEffects,
                        mediaKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                    )
                    throw LegacyCompoundMutationFailure(
                        "ExtractAudio",
                        knownEffects + snapshotEffects,
                        failure,
                    )
                }
            }
            is EditorMutation.FreezeClip -> withContext(Threads.commands) {
                val beforeTimeline = active.view()
                val beforeClips = beforeTimeline.rows.flatMap { it.clips }
                val beforeClipIds = beforeClips.map { it.id }.toSet()
                val beforeMediaIds = beforeClips.map { it.mediaId }.filter(String::isNotBlank).toSet()
                try {
                    active.freeze(mutation.clipId, mutation.positionUs).also { view ->
                        val createdClips = view.rows.flatMap { it.clips }.filter { it.id !in beforeClipIds }
                        val createdClipIds = createdClips.map { it.id }.toSet()
                        val derivedMediaIds = createdClips.map { it.mediaId }
                            .filter { it.isNotBlank() && it !in beforeMediaIds }
                            .toSet()
                        val effects = buildList {
                            add(
                                compoundEffect(
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                    setOf(mutation.clipId),
                                    "freeze-frame split applied to the source clip",
                                ),
                            )
                            if (createdClipIds.isNotEmpty()) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                        createdClipIds,
                                        "new freeze-frame timeline clip identities observed",
                                    ),
                                )
                            }
                            if (derivedMediaIds.isNotEmpty()) {
                                add(
                                    compoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        derivedMediaIds,
                                        "new freeze-frame media asset identities observed on created clips",
                                    ),
                                )
                            } else {
                                add(
                                    uncertainCompoundEffect(
                                        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                                        setOf(mutation.clipId),
                                        "freeze completed but the generated still-media asset identity could not be distinguished",
                                    ),
                                )
                            }
                        }
                        recordSideEffects(effects)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    val partialClipIds = runCatching {
                        active.view().rows.flatMap { it.clips }.map { it.id }.toSet() - beforeClipIds
                    }.getOrDefault(emptySet())
                    val knownEffects = listOf(
                        uncertainCompoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                            setOf(mutation.clipId),
                            "freeze-frame asset or timeline split may have partially completed",
                        ),
                    ) + partialClipIds.takeIf { it.isNotEmpty() }?.let {
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                it,
                                "new freeze/split clip identities were observed after cancellation",
                            ),
                        )
                    }.orEmpty()
                    val snapshotEffects = observeCompoundTimelineDelta(
                        beforeTimeline,
                        active,
                        knownEffects,
                        mediaKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                    )
                    throw LegacyCompoundMutationCancellation(
                        "FreezeClip",
                        knownEffects + snapshotEffects,
                        cancelled,
                    )
                } catch (failure: Exception) {
                    val partialClipIds = runCatching {
                        active.view().rows.flatMap { it.clips }.map { it.id }.toSet() - beforeClipIds
                    }.getOrDefault(emptySet())
                    val knownEffects = listOf(
                        uncertainCompoundEffect(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                            setOf(mutation.clipId),
                            "freeze-frame asset or timeline split may have partially completed",
                        ),
                    ) + partialClipIds.takeIf { it.isNotEmpty() }?.let {
                        listOf(
                            compoundEffect(
                                io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
                                it,
                                "new freeze/split clip identities were observed after failure",
                            ),
                        )
                    }.orEmpty()
                    val snapshotEffects = observeCompoundTimelineDelta(
                        beforeTimeline,
                        active,
                        knownEffects,
                        mediaKind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED,
                    )
                    throw LegacyCompoundMutationFailure(
                        "FreezeClip",
                        knownEffects + snapshotEffects,
                        failure,
                    )
                }
            }
            is EditorMutation.SetMainClipsFill -> withContext(Threads.commands) {
                val current = active.view()
                val main = current.rows.firstOrNull { it.kind == RowKind.MAIN }
                    ?: error("The main track is unavailable.")
                val frameWidth = current.width.toDouble()
                val frameHeight = current.height.toDouble()
                val batch = JSONArray()
                val affectedClipIds = linkedSetOf<String>()
                main.clips.forEach { clip ->
                    val mediaWidth = clip.mediaWidth.toDouble()
                    val mediaHeight = clip.mediaHeight.toDouble()
                    if (mediaWidth <= 0.0 || mediaHeight <= 0.0) return@forEach

                    // Native preview fits the source inside the canvas before applying its scale multiplier.
                    // Fill therefore uses the cover/contain ratio between the two canvas-fit factors.
                    val widthFit = frameWidth / mediaWidth
                    val heightFit = frameHeight / mediaHeight
                    val fitScale = minOf(widthFit, heightFit)
                    val fillScale = maxOf(widthFit, heightFit) / fitScale
                    val scale = if (mutation.fill) fillScale else 1.0
                    require(scale.isFinite() && scale > 0.0) {
                        "A main-track clip has invalid dimensions for fill/fit."
                    }
                    batch.put(
                        JSONObject().put("op", "setClipTransform")
                            .put("clipId", clip.id)
                            .put("scale", scale),
                    )
                    affectedClipIds += clip.id
                }
                val updated = if (batch.length() == 0) current else active.applyBatch(batch.toString())
                updated.also {
                    recordSideEffects(
                        listOf(
                            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                                kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                                status = if (affectedClipIds.isEmpty()) {
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.SKIPPED
                                } else {
                                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED
                                },
                                affectedIds = affectedClipIds,
                                details = mapOf(
                                    "fillMode" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                        if (mutation.fill) "fill" else "fit",
                                    ),
                                    "operation" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                                        if (affectedClipIds.isEmpty()) {
                                            "No main-track media clip had dimensions available."
                                        } else {
                                            "Main-track clips updated using canvas cover/contain ratios."
                                        },
                                    ),
                                ),
                            ),
                        ),
                    )
                }
            }
            else -> null
        }
}


/**
 * Preserves completed sub-step evidence when a compound import/layout operation fails.
 * This is not a rollback receipt: callers must retain PARTIALLY_APPLIED semantics.
 */
private class LegacyCompoundMutationFailure(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: Exception,
) : Exception("$operation failed after ${knownSideEffects.size} evidenced sub-step(s): ${cause.message ?: cause::class.simpleName}", cause),
    io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence


private class LegacyCompoundMutationCancellation(
    operation: String,
    override val knownSideEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled after ${knownSideEffects.size} evidenced sub-step(s): ${cause.message ?: "cancelled"}",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    init {
        initCause(cause)
    }
}



private fun uncertainCompoundEffect(
    kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
    affectedIds: Set<String>,
    description: String,
    details: Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = emptyMap(),
): io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect =
    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
        kind = kind,
        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
        affectedIds = affectedIds,
        details = mapOf(
            "uncertainty" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(description),
        ) + details,
    )

private fun observeCompoundTimelineDelta(
    before: TimelineView,
    active: MobileSession,
    recordedEffects: List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>,
    mediaKind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind =
        io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    val after = runCatching { active.view() }.getOrNull() ?: return listOf(
        uncertainCompoundEffect(
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
            emptySet(),
            "the native timeline could not be read after the compound collage operation failed",
        ),
    )
    val alreadyRecorded = recordedEffects.flatMap { it.affectedIds }.toSet()
    val beforeClipIds = before.rows.flatMap { it.clips }.map { it.id }.toSet()
    val afterClipIds = after.rows.flatMap { it.clips }.map { it.id }.toSet()
    val beforeTrackIds = before.rows.map { it.trackId }.toSet()
    val afterTrackIds = after.rows.map { it.trackId }.toSet()
    val beforeMediaIds = before.rows.flatMap { it.clips }.map { it.mediaId }.filter(String::isNotBlank).toSet()
    val afterMediaIds = after.rows.flatMap { it.clips }.map { it.mediaId }.filter(String::isNotBlank).toSet()
    val recordedMediaIds = recordedEffects
        .filter {
            it.kind == io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_IMPORTED ||
                it.kind == io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.ASSET_DERIVED
        }
        .flatMap { it.affectedIds }
        .toSet()
    val createdMediaIds = (afterMediaIds - beforeMediaIds) - recordedMediaIds
    val effects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
    if (createdMediaIds.isNotEmpty()) {
        effects += compoundEffect(
            mediaKind,
            createdMediaIds,
            "new media asset identities were observed on timeline clips after the compound operation failed",
        )
    }
    val createdClips = (afterClipIds - beforeClipIds) - alreadyRecorded
    val removedClips = (beforeClipIds - afterClipIds) - alreadyRecorded
    val createdTracks = (afterTrackIds - beforeTrackIds) - alreadyRecorded
    val removedTracks = (beforeTrackIds - afterTrackIds) - alreadyRecorded
    if (createdClips.isNotEmpty()) {
        effects += compoundEffect(
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
            createdClips,
            "new collage clip identities were observed after failure",
        )
    }
    if (removedClips.isNotEmpty()) {
        effects += compoundEffect(
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
            removedClips,
            "removed collage clip identities were observed after failure",
        )
    }
    if (createdTracks.isNotEmpty()) {
        effects += compoundEffect(
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_CREATED,
            createdTracks,
            "new collage track identities were observed after failure",
        )
    }
    if (removedTracks.isNotEmpty()) {
        effects += compoundEffect(
            io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.TRACK_REMOVED,
            removedTracks,
            "removed collage track identities were observed after failure",
        )
    }
    return effects
}

private fun compoundEffect(
    kind: io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind,
    affectedIds: Set<String>,
    step: String,
    details: Map<String, io.github.artcraftandroid.capcraft.domain.model.ProjectValue> = emptyMap(),
): io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect =
    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
        kind = kind,
        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
        affectedIds = affectedIds,
        details = mapOf(
            "step" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(step),
        ) + details,
    )
