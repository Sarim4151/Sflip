package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingPauseGateTest {
    @Test
    fun pauseHoldsQueueAndResumeRunsSavedContinuationExactlyOnce() {
        val gate = DrawingPauseGate()
        var continuationCount = 0

        assertTrue(gate.pause())
        assertFalse(gate.holdIfPaused { continuationCount++ }.not())
        assertEquals(0, continuationCount)
        assertTrue(gate.resume())
        assertEquals(1, continuationCount)
        assertFalse(gate.isPaused)
        assertFalse(gate.resume())
    }

    @Test
    fun resumeBeforeNextStepAllowsCurrentStepToFinishNormally() {
        val gate = DrawingPauseGate()

        assertTrue(gate.pause())
        assertTrue(gate.resume())
        assertFalse(gate.holdIfPaused { })
    }

    @Test
    fun clearDiscardsPendingContinuationWhenDrawingIsStopped() {
        val gate = DrawingPauseGate()
        var continuationCount = 0

        gate.pause()
        gate.holdIfPaused { continuationCount++ }
        gate.clear()

        assertFalse(gate.isPaused)
        assertFalse(gate.resume())
        assertEquals(0, continuationCount)
    }
}
