package com.sarim.frameoverlay.service

/**
 * Holds a drawing queue at a safe step boundary and resumes its saved continuation.
 * All methods are called from the accessibility service's main thread.
 */
internal class DrawingPauseGate {
    var isPaused: Boolean = false
        private set

    private var pendingContinuation: (() -> Unit)? = null

    fun pause(): Boolean {
        if (isPaused) return false
        isPaused = true
        return true
    }

    fun resume(): Boolean {
        if (!isPaused) return false
        isPaused = false
        val continuation = pendingContinuation
        pendingContinuation = null
        continuation?.invoke()
        return true
    }

    fun holdIfPaused(continuation: () -> Unit): Boolean {
        if (!isPaused) return false
        pendingContinuation = continuation
        return true
    }

    fun clear() {
        isPaused = false
        pendingContinuation = null
    }
}
