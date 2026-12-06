package com.sarim.frameoverlay.parser

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalScriptInferenceLifecycleTest {
    private class FakeSession(
        private val onSend: (LocalScriptInferenceCallback) -> Unit,
    ) : LocalScriptInferenceSession {
        private var callback: LocalScriptInferenceCallback? = null
        val cancelCalls = AtomicInteger(0)

        override fun send(prompt: String, callback: LocalScriptInferenceCallback) {
            this.callback = callback
            onSend(callback)
        }

        override fun cancel() {
            cancelCalls.incrementAndGet()
            callback?.onComplete()
        }
    }

    @Test
    fun collectsCompletedResponse() = runTest {
        val session = FakeSession { callback ->
            callback.onChunk("REA")
            callback.onChunk("DY")
            callback.onComplete()
        }

        assertEquals(
            "READY",
            collectLocalScriptResponse(session, "test", timeoutMs = 1_000, cancelSettleMs = 100),
        )
        assertEquals(0, session.cancelCalls.get())
    }

    @Test
    fun propagatesInferenceFailure() = runTest {
        val session = FakeSession { callback ->
            callback.onFailure(IllegalStateException("native inference failed"))
        }

        val failure = runCatching {
            collectLocalScriptResponse(session, "test", timeoutMs = 1_000, cancelSettleMs = 100)
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("native inference failed", failure?.message)
    }

    @Test
    fun cancelsAndSettlesTimedOutInference() = runTest {
        val session = FakeSession { }

        val failure = runCatching {
            collectLocalScriptResponse(session, "test", timeoutMs = 10, cancelSettleMs = 100)
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(failure?.message?.contains("timed out") == true)
        assertEquals(1, session.cancelCalls.get())
    }

    @Test
    fun cancellationStopsNativeInferenceBeforeReturning() = runTest {
        val session = FakeSession { }
        val job = launch {
            collectLocalScriptResponse(session, "test", timeoutMs = 10_000, cancelSettleMs = 100)
        }

        runCurrent()
        job.cancelAndJoin()

        assertEquals(1, session.cancelCalls.get())
    }

    @Test
    fun oversizedResponseCancelsInference() = runTest {
        val session = FakeSession { callback -> callback.onChunk("123456") }

        val failure = runCatching {
            collectLocalScriptResponse(
                session,
                "test",
                timeoutMs = 1_000,
                cancelSettleMs = 100,
                maxResponseChars = 5,
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(failure?.message?.contains("oversized") == true)
        assertEquals(1, session.cancelCalls.get())
    }
}
