package com.sarim.frameoverlay.service

/**
 * Owns one drawing-run completion callback.
 *
 * A user cancellation, accessibility interruption, or a late gesture callback can all
 * race to finish the same run. take() transfers the callback exactly once.
 */
internal class DrawingCompletionGate {
    private var callback: (() -> Unit)? = null

    fun begin(onFinished: () -> Unit): () -> Unit {
        // Wrap the caller callback so even a reused function reference gets unique run ownership.
        val runCallback: () -> Unit = { onFinished() }
        callback = runCallback
        return runCallback
    }

    fun take(): (() -> Unit)? {
        val current = callback ?: return null
        callback = null
        return current
    }

    /** True only while [candidate] still owns the active run. */
    fun isCurrent(candidate: () -> Unit): Boolean = callback === candidate

    fun clear() {
        callback = null
    }
}
