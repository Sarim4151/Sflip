package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
    fun previousRunCannotClaimOrResumeAReplacementRun() {
        val gate = DrawingCompletionGate()
        var previousCalls = 0
        var currentCalls = 0
        val previous: () -> Unit = { previousCalls++ }
        val current: () -> Unit = { currentCalls++ }

        val previousRun = gate.begin(previous)
        assertEquals(true, gate.isCurrent(previousRun))
        gate.take()
        val currentRun = gate.begin(current)

        assertEquals(false, gate.isCurrent(previousRun))
        assertEquals(true, gate.isCurrent(currentRun))
        assertEquals(0, previousCalls)
        assertEquals(0, currentCalls)

        // Taking after the old run has finished must return the replacement callback.
        val claimed = gate.take()
        assertSame(currentRun, claimed)
        claimed?.invoke()
        assertEquals(1, currentCalls)
        assertNull(gate.take())
    }

    @Test
    fun reusingTheSameClientCallbackStillCreatesDistinctRunOwnership() {
        val gate = DrawingCompletionGate()
        var calls = 0
        val sharedCallback: () -> Unit = { calls++ }

        val firstRun = gate.begin(sharedCallback)
        gate.take()?.invoke()
        val secondRun = gate.begin(sharedCallback)

        assertFalse(gate.isCurrent(firstRun))
        assertTrue(gate.isCurrent(secondRun))
        assertEquals(1, calls)
        gate.take()?.invoke()
        assertEquals(2, calls)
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
