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
    suspend fun execute(
        active: MobileSession,
        key: String,
        value: Any,
    ): TimelineView = withContext(Threads.commands) {
        active.apply(
            JSONObject().put("op", "setTimelineExtra")
                .put("key", key)
                .put("value", value)
                .toString(),
        )
    }

    suspend fun executeVideoQualitySettings(
        active: MobileSession,
        clipId: String,
        videoEffects: JSONArray,
        timelineExtraKey: String,
        timelineExtraValue: Any,
        gestureId: String?,
    ): TimelineView = withContext(Threads.commands) {
        val batch = JSONArray()
            .put(JSONObject().put("op", "updateClip")
                .put("clipId", clipId)
                .put("patch", JSONObject().put("videoEffects", videoEffects)))
            .put(JSONObject().put("op", "setTimelineExtra")
                .put("key", timelineExtraKey)
                .put("value", timelineExtraValue))
        active.apply(batch.toString(), gestureId)
    }
}
