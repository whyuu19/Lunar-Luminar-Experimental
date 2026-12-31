package io.github.artcraftandroid.capcraft.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PreviewRequestGateTest {
    @Test
    fun newestRequestOwnsThePublicationTicket() {
        val requests = AtomicInteger()
        val stale = AtomicInteger()
        val gate = PreviewRequestGate(
            onRequest = { requests.incrementAndGet() },
            onStale = { stale.incrementAndGet() },
        )

        val first = gate.issue()
        val newest = gate.issue()

        assertFalse(gate.isCurrent(first))
        assertTrue(gate.isCurrent(newest))
        assertTrue(gate.discardIfStale(first))
        assertFalse(gate.discardIfStale(newest))
        assertEquals(2, requests.get())
        assertEquals(1, stale.get())
    }

    @Test
    fun invalidatingAnEffectRejectsItsOutstandingResult() {
        val stale = AtomicInteger()
        val gate = PreviewRequestGate(onStale = { stale.incrementAndGet() })
        val pending = gate.issue()

        gate.invalidate()

        assertTrue(gate.discardIfStale(pending))
        assertTrue(gate.discardIfStale(pending))
        assertEquals(1, stale.get())
    }

    @Test
    fun aPassedPlaybackFrameCanBeDiscardedExactlyOnce() {
        val stale = AtomicInteger()
        val gate = PreviewRequestGate(onStale = { stale.incrementAndGet() })
        val decodedAhead = gate.issue()

        gate.discard(decodedAhead)
        gate.discard(decodedAhead)

        assertEquals(1, stale.get())
    }
}
