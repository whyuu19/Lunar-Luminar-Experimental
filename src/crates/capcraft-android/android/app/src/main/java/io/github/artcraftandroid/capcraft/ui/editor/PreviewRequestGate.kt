package io.github.artcraftandroid.capcraft.ui.editor

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks the newest preview request within one preview-effect lifetime.
 *
 * A request may be doing synchronous native work which cannot be interrupted
 * halfway through. Invalidating its ticket still prevents that old result from
 * being converted/published once the native call returns.
 */
internal class PreviewRequestGate(
    private val onRequest: () -> Unit = {},
    private val onStale: () -> Unit = {},
) {
    internal class Ticket internal constructor(internal val generation: Long) {
        private val staleRecorded = AtomicBoolean(false)

        internal fun recordStale(onStale: () -> Unit) {
            if (staleRecorded.compareAndSet(false, true)) onStale()
        }
    }

    private val generation = AtomicLong(0L)

    fun issue(): Ticket {
        onRequest()
        return Ticket(generation.incrementAndGet())
    }

    /** Invalidates all work tied to the prior project/revision/size/effect. */
    fun invalidate() {
        generation.incrementAndGet()
    }

    fun isCurrent(ticket: Ticket): Boolean = generation.get() == ticket.generation

    /** Records a request that was superseded or whose target frame was passed. */
    fun discard(ticket: Ticket) {
        ticket.recordStale(onStale)
    }

    /** Returns true and records once when the request no longer owns the result. */
    fun discardIfStale(ticket: Ticket): Boolean {
        if (isCurrent(ticket)) return false
        discard(ticket)
        return true
    }
}
