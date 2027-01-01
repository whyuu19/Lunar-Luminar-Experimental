package io.github.artcraftandroid.capcraft.application.legacy

import io.github.artcraftandroid.capcraft.application.editor.EditorProcessingCallbacks
import io.github.artcraftandroid.capcraft.core.SpeechListener
import io.github.artcraftandroid.capcraft.core.TrackListener
import io.github.artcraftandroid.capcraft.core.TimelineView

/**
 * Stateless adapter from native processing callbacks to application-owned mutation lifecycle.
 *
 * Transaction ownership and timeline publication remain with LegacyEditorCoordinator; this
 * class only translates callback shapes and forwards terminal events.
 */
internal class LegacyAsyncMutationListeners(
    private val complete: (
        io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest,
        TimelineView?,
        () -> Unit,
    ) -> Unit,
    private val fail: (
        io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest,
        String,
        () -> Unit,
    ) -> Unit,
    private val publish: (TimelineView?) -> Unit,
) {
    fun speech(
        request: io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest?,
        callbacks: EditorProcessingCallbacks,
    ): SpeechListener = object : SpeechListener {
        override fun onProgress(fraction: Float, stage: String) = callbacks.onProgress(fraction, stage)

        override fun onDone(result: TimelineView?) {
            if (request != null) {
                complete(request, result, callbacks::onCompleted)
            } else {
                result?.let(publish)
                callbacks.onCompleted()
            }
        }

        override fun onFailed(message: String) {
            if (request != null) {
                fail(request, message) { callbacks.onFailed(message) }
            } else {
                callbacks.onFailed(message)
            }
        }
    }

    fun tracking(
        request: io.github.artcraftandroid.capcraft.application.editor.EditorMutationExecutionRequest,
        callbacks: EditorProcessingCallbacks,
        stage: String,
    ): TrackListener = object : TrackListener {
        override fun onProgress(fraction: Float) = callbacks.onProgress(fraction, stage)

        override fun onDone(result: TimelineView) {
            complete(request, result, callbacks::onCompleted)
        }

        override fun onFailed(message: String) {
            fail(request, message) { callbacks.onFailed(message) }
        }
    }
}
