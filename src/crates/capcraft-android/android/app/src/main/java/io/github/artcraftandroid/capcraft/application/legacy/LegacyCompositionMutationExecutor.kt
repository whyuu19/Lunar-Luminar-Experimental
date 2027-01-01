package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorMutation
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.RowKind
import io.github.artcraftandroid.capcraft.core.Threads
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
        readTimeline: () -> TimelineView?,
    ): TimelineView? = when (mutation) {
            is EditorMutation.AddMediaToMain -> withContext(Threads.commands) {
                val assetIds = normalizedMutation.sourcePaths.map { active.import(it).id }
                active.addToMain(assetIds, normalizedMutation.positionUs)
            }
            is EditorMutation.AddOverlayFromPath -> withContext(Threads.commands) {
                active.addOverlay(active.import(normalizedMutation.sourcePath).id, normalizedMutation.positionUs)
            }
            is EditorMutation.AddAudioFromPath -> withContext(Threads.commands) {
                active.addAudio(active.importSound(normalizedMutation.sourcePath).id, normalizedMutation.positionUs)
            }
            is EditorMutation.AddStickerFromPath -> withContext(Threads.commands) {
                active.addSticker(active.import(normalizedMutation.sourcePath).id, normalizedMutation.positionUs, normalizedMutation.durationUs)
            }
            is EditorMutation.ReplaceClipMedia -> withContext(Threads.commands) {
                active.replaceMedia(normalizedMutation.clipId, normalizedMutation.sourcePath)
            }
            is EditorMutation.ReverseClip -> withContext(Threads.commands) {
                active.reverse(normalizedMutation.clipId)
            }
            is EditorMutation.SetBackgroundImage -> withContext(Threads.commands) {
                val background = JSONObject().put("kind", "image").put("path", normalizedMutation.sourcePath).toString()
                if (normalizedMutation.clipId != null) active.setClipBackground(normalizedMutation.clipId, background)
                else active.setBackground(background)
            }
            is EditorMutation.SetCanvasSize -> withContext(Threads.commands) {
                require(normalizedMutation.width >= 2 && normalizedMutation.height >= 2) {
                    "Canvas dimensions must be at least 2 × 2."
                }
                val resized = active.setCanvas(normalizedMutation.width.toUInt(), normalizedMutation.height.toUInt())
                if (normalizedMutation.reapplyCollageLayout) {
                    active.collage()?.let { active.layCollage(resized, it.ids, it.layout) } ?: resized
                } else {
                    resized
                }
            }
            is EditorMutation.SetCollageLayout -> withContext(Threads.commands) {
                val collage = active.collage() ?: error("This project has no collage layout.")
                active.layCollage(active.view(), collage.ids, normalizedMutation.layout)
            }
            is EditorMutation.ImportCaptions -> withContext(Threads.commands) {
                active.importCaptions(normalizedMutation.contents)
            }
            is EditorMutation.CreateCollageFromPaths -> withContext(Threads.commands) {
                require(normalizedMutation.sourcePaths.isNotEmpty()) { "Choose at least one photo for the collage." }
                val media = normalizedMutation.sourcePaths.take(9).map { active.import(it) }
                var view = active.addToMain(listOf(media.first().id), 0L)
                val clipIds = mutableListOf(
                    view.rows.first { it.kind == RowKind.MAIN }.clips.first().id,
                )
                // Match the existing collage workflow: make the canvas square before placing overlays.
                view = active.setCanvas(1080u, 1080u)
                media.drop(1).forEach { item ->
                    view = active.addOverlay(item.id, 0L)
                    clipIds += view.createdId
                }
                active.layCollage(view, clipIds, 0)
            }
            is EditorMutation.CreateAutoCutFromPaths -> withContext(Threads.commands) {
                require(normalizedMutation.sourcePaths.isNotEmpty()) { "Choose media to make an AutoCut video." }
                val mediaIds = normalizedMutation.sourcePaths.take(20).map { active.import(it).id }
                var view = active.addToMain(mediaIds, 0L)
                val mainOrder = view.rows.first { it.kind == RowKind.MAIN }.clips.map { it.id }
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
                        }
                        val current = view.rows.asSequence().flatMap { it.clips.asSequence() }
                            .firstOrNull { it.id == clipId } ?: return@forEachIndexed
                        view = active.trim(clipId, false, -(current.durationUs - wantedDurationUs))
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
                view.rows.first { it.kind == RowKind.MAIN }.clips.drop(1).forEachIndexed { index, clip ->
                    batch.put(
                        JSONObject().put("op", "updateClip")
                            .put("clipId", clip.id)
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
                if (batch.length() > 0) view = active.applyBatch(batch.toString())
                view
            }
            is EditorMutation.AddShape -> withContext(Threads.commands) {
                active.addShape(normalizedMutation.positionUs, normalizedMutation.styleJson, normalizedMutation.name)
            }
            is EditorMutation.AddText -> withContext(Threads.commands) {
                active.addText(normalizedMutation.positionUs, normalizedMutation.durationUs, normalizedMutation.styleJson)
            }
            is EditorMutation.AddLayer -> withContext(Threads.commands) {
                active.addLayer(normalizedMutation.effectId, normalizedMutation.name, normalizedMutation.positionUs, normalizedMutation.durationUs)
            }
            is EditorMutation.MoveClipToOverlay -> withContext(Threads.commands) {
                active.toOverlay(normalizedMutation.clipId)
            }
            is EditorMutation.MoveClipToMain -> withContext(Threads.commands) {
                active.toMain(normalizedMutation.clipId)
            }
            is EditorMutation.ExtractAudio -> withContext(Threads.commands) {
                active.extractAudio(normalizedMutation.clipId)
            }
            is EditorMutation.FreezeClip -> withContext(Threads.commands) {
                active.freeze(normalizedMutation.clipId, normalizedMutation.positionUs)
            }
            is EditorMutation.SetMainClipsFill -> withContext(Threads.commands) {
                val main = readTimeline()?.rows?.firstOrNull { it.kind == RowKind.MAIN }
                    ?: error("The main track is unavailable.")
                val batch = JSONArray()
                main.clips.forEach { clip ->
                    batch.put(JSONObject().put("op", "setClipTransform")
                        .put("clipId", clip.id)
                        .put("scale", if (normalizedMutation.fill) 1.0 else 1.0))
                }
                if (batch.length() == 0) active.view() else active.applyBatch(batch.toString())
            }
            else -> null
        }
}
