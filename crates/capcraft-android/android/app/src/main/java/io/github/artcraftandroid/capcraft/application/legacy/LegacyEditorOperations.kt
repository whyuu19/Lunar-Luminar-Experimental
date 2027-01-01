package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.SpeechListener
import io.github.artcraftandroid.capcraft.core.TimelineView
import io.github.artcraftandroid.capcraft.core.TranscriptLine
import io.github.artcraftandroid.capcraft.core.Voice
import io.github.artcraftandroid.capcraft.ui.editor.panels.layCollage

/**
 * Transitional compatibility surface for editor panels that have not yet moved to typed commands.
 *
 * It deliberately exposes operation methods rather than the underlying MobileSession object. All
 * calls resolve the current session at the point of use; ownership and destruction remain with
 * LegacyEditorCoordinator. Replace each operation with an application/domain contract as its
 * owning feature is migrated.
 */
class LegacyEditorOperations internal constructor(
    private val sessionProvider: () -> MobileSession?,
) {
    private fun active(): MobileSession =
        sessionProvider() ?: error("No editor session is open.")

    // Read-only queries still consumed by legacy panels.
    fun extra(key: String) = active().extra(key)
    fun captionCount() = active().captionCount()
    fun projectFonts() = active().projectFonts()
    fun collage() = active().collage()
    fun clipBackground(clipId: String) = active().clipBackground(clipId)
    fun background() = active().background()
    fun clipBoxes(atMicroseconds: Long) = active().clipBoxes(atMicroseconds)
    fun frameWith(atMicroseconds: Long, mediaId: String, width: UInt, height: UInt) =
        active().frameWith(atMicroseconds, mediaId, width, height)
    fun view() = active().view()

    // Asynchronous media, caption and video-processing operations.
    fun autoLyrics(modelId: String, replaceExisting: Boolean, listener: SpeechListener) =
        active().autoLyrics(modelId, replaceExisting, listener)
    fun autoCaptions(modelId: String, replaceExisting: Boolean, listener: SpeechListener) =
        active().autoCaptions(modelId, replaceExisting, listener)
    fun autoReframe(clipId: String, listener: SpeechListener) =
        active().autoReframe(clipId, listener)
    fun bodyEffect(clipId: String, kind: String, listener: SpeechListener) =
        active().bodyEffect(clipId, kind, listener)
    fun readSmartStrokes(clipId: String, listener: SpeechListener) =
        active().readSmartStrokes(clipId, listener)
    fun removeBackground(clipId: String, enabled: Boolean, listener: SpeechListener) =
        active().removeBackground(clipId, enabled, listener)
    fun enhance(clipId: String, enabled: Boolean, listener: SpeechListener) =
        active().enhance(clipId, enabled, listener)
    fun enterCaptionsSpoken(text: String, atMicroseconds: Long, modelId: String, voice: Voice, listener: SpeechListener) =
        active().enterCaptionsSpoken(text, atMicroseconds, modelId, voice, listener)
    fun isolateVoice(clipId: String, enabled: Boolean, listener: SpeechListener) =
        active().isolateVoice(clipId, enabled, listener)
    fun motionBlur(clipId: String, blur: UInt, blend: UInt, direction: UInt, times: UInt, listener: SpeechListener) =
        active().motionBlur(clipId, blur, blend, direction, times, listener)
    fun stabilize(clipId: String, level: UInt, listener: SpeechListener) =
        active().stabilize(clipId, level, listener)
    fun track(clipId: String, x: Double, y: Double, listener: SpeechListener) =
        active().track(clipId, x, y, listener)
    fun cameraTrack(clipId: String, x: Double, y: Double, zoom: Double, listener: SpeechListener) =
        active().cameraTrack(clipId, x, y, zoom, listener)
    fun transcript(modelId: String, listener: SpeechListener) =
        active().transcript(modelId, listener)
    fun speakText(text: String, atMicroseconds: Long, modelId: String, voice: Voice, listener: SpeechListener) =
        active().speakText(text, atMicroseconds, modelId, voice, listener)
    fun textToSpeech(clipId: String, modelId: String, voice: Voice, listener: SpeechListener) =
        active().textToSpeech(clipId, modelId, voice, listener)
    fun cancelBackground() = active().cancelBackground()

    // Existing edit-lambda operations. New UI code should use EditorMutation instead.
    fun applyBatch(payload: String) = active().applyBatch(payload)
    fun setCanvas(width: UInt, height: UInt) = active().setCanvas(width, height)
    fun layCollage(view: TimelineView, clipIds: List<String>, layout: Int) =
        active().layCollage(view, clipIds, layout)
    fun delete(clipIds: List<String>) = active().delete(clipIds)
    fun split(clipIds: List<String>, atMicroseconds: Long) = active().split(clipIds, atMicroseconds)
    fun duplicate(clipId: String) = active().duplicate(clipId)
    fun lastingText(clipId: String) = active().lastingText(clipId)
    fun autoSplitText(clipId: String) = active().autoSplitText(clipId)
    fun toggleKeyframe(clipId: String, atMicroseconds: Long) = active().toggleKeyframe(clipId, atMicroseconds)
    fun trim(clipId: String, leadingEdge: Boolean, deltaMicroseconds: Long) =
        active().trim(clipId, leadingEdge, deltaMicroseconds)
    fun reorderMain(clipId: String, index: UInt) = active().reorderMain(clipId, index)
    fun moveClip(clipId: String, trackId: String, startMicroseconds: Long) =
        active().moveClip(clipId, trackId, startMicroseconds)
    fun arrange(clipId: String, targetClipId: String, above: Boolean) =
        active().arrange(clipId, targetClipId, above)
    fun setReach(clipId: String, everyVideo: Boolean) = active().setReach(clipId, everyVideo)
    fun restack(clipId: String, amount: Int) = active().restack(clipId, amount)
    fun enterCaptions(text: String, atMicroseconds: Long) = active().enterCaptions(text, atMicroseconds)
    fun setClipBackground(clipId: String, backgroundJson: String) =
        active().setClipBackground(clipId, backgroundJson)
    fun setBackground(backgroundJson: String) = active().setBackground(backgroundJson)
    fun matchLoudness(clipId: String, enabled: Boolean) = active().matchLoudness(clipId, enabled)
    fun cutRange(startMicroseconds: Long, endMicroseconds: Long) =
        active().cutRange(startMicroseconds, endMicroseconds)
    fun removePauses(minimumSilenceMicroseconds: Long, lines: List<TranscriptLine>) =
        active().removePauses(minimumSilenceMicroseconds, lines)
}
