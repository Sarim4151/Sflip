package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DrawingCompletionGateTest {
    @Test
    fun takesCompletionCallbackExactlyOnce() {
        val gate = DrawingCompletionGate()
        var calls = 0
        gate.begin { calls++ }

        val completion = gate.take()
        assertNotNull(completion)
        completion?.invoke()
        assertNull(gate.take())
        assertEquals(1, calls)
    }

    @Test
    fun cancellationCanClaimCallbackBeforeLateGestureCompletion() {
        val gate = DrawingCompletionGate()
        var calls = 0
        gate.begin { calls++ }

        gate.take()?.invoke() // Cancellation claims and notifies.
        gate.take()?.invoke() // A late gesture callback cannot notify again.

        assertEquals(1, calls)
    }

    @Test
    fun newRunReceivesItsOwnCompletionAfterPreviousRunFinished() {
        val gate = DrawingCompletionGate()
        var first = 0
        var second = 0

        gate.begin { first++ }
        gate.take()?.invoke()
        gate.begin { second++ }
        gate.take()?.invoke()

        assertEquals(1, first)
        assertEquals(1, second)
    }

    @Test
    fun clearDropsCallbackWhenServiceIsUnbound() {
        val gate = DrawingCompletionGate()
        var calls = 0
        gate.begin { calls++ }
        gate.clear()

        assertNull(gate.take())
        assertEquals(0, calls)
    }
}
