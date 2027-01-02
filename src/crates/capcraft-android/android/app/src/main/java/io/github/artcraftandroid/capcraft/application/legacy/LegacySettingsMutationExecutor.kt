package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.engine.Threads
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Executes timeline-level settings and compound video-quality updates.
 *
 * The coordinator retains session ownership, transaction evidence, and state publication;
 * this executor owns only the legacy command payloads and their atomic native dispatch.
 */
internal class LegacySettingsMutationExecutor {
    private suspend fun executeWithFailureEvidence(
        operation: String,
        affectedClipIds: Set<String>,
        timelineExtraKey: String?,
        block: suspend () -> TimelineView,
    ): TimelineView = withContext(Threads.commands) {
        try {
            block()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw LegacySettingsMutationCancellation(operation, affectedClipIds, timelineExtraKey, cancelled)
        } catch (failure: Exception) {
            throw LegacySettingsMutationFailure(operation, affectedClipIds, timelineExtraKey, failure)
        }
    }

    suspend fun execute(
        active: MobileSession,
        key: String,
        value: Any,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView = executeWithFailureEvidence(
        operation = "SetTimelineExtra",
        affectedClipIds = emptySet(),
        timelineExtraKey = key,
    ) {
        active.apply(
            JSONObject().put("op", "setTimelineExtra")
                .put("key", key)
                .put("value", value)
                .toString(),
            null,
        ).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        details = mapOf(
                            "timelineExtraKey" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(key),
                            "timelineExtraValue" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(value.toString()),
                        ),
                    ),
                ),
            )
        }
    }

    suspend fun executeVideoQualitySettings(
        active: MobileSession,
        clipId: String,
        videoEffects: JSONArray,
        timelineExtraKey: String,
        timelineExtraValue: Any,
        gestureId: String?,
        recordSideEffects: (List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>) -> Unit = {},
    ): TimelineView = executeWithFailureEvidence(
        operation = "ApplyVideoQualitySettings",
        affectedClipIds = setOf(clipId),
        timelineExtraKey = timelineExtraKey,
    ) {
        val batch = JSONArray()
            .put(JSONObject().put("op", "updateClip")
                .put("clipId", clipId)
                .put("patch", JSONObject().put("videoEffects", videoEffects)))
            .put(JSONObject().put("op", "setTimelineExtra")
                .put("key", timelineExtraKey)
                .put("value", timelineExtraValue))
        active.apply(batch.toString(), gestureId).also {
            recordSideEffects(
                listOf(
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        affectedIds = setOf(clipId),
                        details = mapOf(
                            "setting" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue("video quality effects"),
                        ),
                    ),
                    io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
                        kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
                        status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.APPLIED,
                        details = mapOf(
                            "timelineExtraKey" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(timelineExtraKey),
                            "timelineExtraValue" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(timelineExtraValue.toString()),
                        ),
                    ),
                ),
            )
        }
    }
}

private fun settingsFailureEffects(
    affectedClipIds: Set<String>,
    timelineExtraKey: String?,
): List<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect> {
    val effects = mutableListOf<io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect>()
    if (affectedClipIds.isNotEmpty()) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.CLIP_PROPERTY_CHANGED,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            affectedIds = affectedClipIds,
            details = mapOf(
                "settingsFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "Video quality properties may have partially applied before the settings transaction failed.",
                ),
            ),
        )
    }
    if (timelineExtraKey != null) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.PROJECT_RESOURCE_CHANGED,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            details = mapOf(
                "timelineExtraKey" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(timelineExtraKey),
                "settingsFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The timeline-level settings resource may have partially applied.",
                ),
            ),
        )
    }
    if (effects.isEmpty()) {
        effects += io.github.artcraftandroid.capcraft.application.editor.MutationSideEffect(
            kind = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectKind.OTHER,
            status = io.github.artcraftandroid.capcraft.application.editor.MutationSideEffectStatus.UNKNOWN,
            details = mapOf(
                "settingsFailure" to io.github.artcraftandroid.capcraft.domain.model.ProjectValue.StringValue(
                    "The settings operation failed without an identified resource target.",
                ),
            ),
        )
    }
    return effects
}

private class LegacySettingsMutationFailure(
    operation: String,
    affectedClipIds: Set<String>,
    timelineExtraKey: String?,
    cause: Exception,
) : Exception(
    "$operation failed; ${affectedClipIds.size} clip target(s) and timeline resource state are recorded as unknown: ${cause.message ?: cause::class.simpleName}",
    cause,
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = settingsFailureEffects(affectedClipIds, timelineExtraKey)
}

private class LegacySettingsMutationCancellation(
    operation: String,
    affectedClipIds: Set<String>,
    timelineExtraKey: String?,
    cause: kotlinx.coroutines.CancellationException,
) : kotlinx.coroutines.CancellationException(
    "$operation was cancelled; affected settings state is unknown",
), io.github.artcraftandroid.capcraft.application.editor.MutationFailureEvidence {
    override val knownSideEffects = settingsFailureEffects(affectedClipIds, timelineExtraKey)
    init { initCause(cause) }
}
