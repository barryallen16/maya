package app.maya.testkit

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeClocksTest {
    @Test
    fun clockReadsAndAdvancesDeterministically() {
        val clock = FakeClock(startMs = 1_000L)
        assertEquals(1_000L, clock.nowMs())
        assertEquals(0L, clock.elapsedMs())
        clock.advance(250L)
        assertEquals(1_250L, clock.nowMs())
        assertEquals(250L, clock.elapsedMs())
        assertThrows(IllegalArgumentException::class.java) { clock.advance(-1L) }
    }

    @Test
    fun cancelTokenThrowsOnlyAfterCancel() {
        val token = FakeCancelToken()
        assertFalse(token.isCancelled)
        token.throwIfCancelled()
        token.cancel()
        assertTrue(token.isCancelled)
        assertThrows(CancellationException::class.java) { token.throwIfCancelled() }
    }

    @Test
    fun cancelTokenCanStartCancelled() {
        val token = FakeCancelToken(cancelled = true)
        assertTrue(token.isCancelled)
        assertThrows(CancellationException::class.java) { token.throwIfCancelled() }
    }
}
