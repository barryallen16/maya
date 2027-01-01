package app.maya.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordDetectorTest {
    @Test
    fun shouldPauseWhenPausedOrCallActive() {
        assertFalse(WakeWordDetector.shouldPause(paused = false, callActive = false))
        assertTrue(WakeWordDetector.shouldPause(paused = true, callActive = false))
        assertTrue(WakeWordDetector.shouldPause(paused = false, callActive = true))
        assertTrue(WakeWordDetector.shouldPause(paused = true, callActive = true))
    }

    @Test
    fun awaitBtReadyReturnsFalseImmediatelyWhenIdle() {
        val audio = AudioIO()
        val startMs = System.currentTimeMillis()
        val ready = audio.awaitBtReady(timeoutMs = 200L)
        val elapsedMs = System.currentTimeMillis() - startMs
        assertFalse(ready)
        assertTrue("elapsedMs=$elapsedMs", elapsedMs < 150L)
    }

    @Test
    fun awaitBtReadyReturnsFalseWhenCancelled() {
        val audio = AudioIO()
        val ready = audio.awaitBtReady(timeoutMs = 200L, isCancelled = { true })
        assertEquals(false, ready)
    }
}
