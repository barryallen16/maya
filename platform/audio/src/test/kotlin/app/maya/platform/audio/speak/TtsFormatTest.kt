package app.maya.platform.audio.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TtsFormatTest {
    @Test
    fun onlyTheTwoDesignRatesAreValid() {
        assertTrue(TtsFormat.isValid(22050))
        assertTrue(TtsFormat.isValid(24000))
        assertFalse(TtsFormat.isValid(16000))
        assertFalse(TtsFormat.isValid(48000))
        assertFalse(TtsFormat.isValid(0))
    }

    @Test
    fun requireValidReturnsTheRateOrThrows() {
        assertEquals(24000, TtsFormat.requireValid(24000))
        try {
            TtsFormat.requireValid(16000)
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assert(e.message!!.contains("sample rate"))
        }
    }

    @Test
    fun defaultsPerSource() {
        assertEquals(TtsFormat.BULBUL_RATE_HZ, TtsFormat.defaultRateFor(TtsSource.BULBUL))
        assertEquals(TtsFormat.CLONED_RATE_HZ, TtsFormat.defaultRateFor(TtsSource.CLONED))
        assertEquals(22050, TtsFormat.defaultRateFor(TtsSource.BULBUL))
        assertEquals(24000, TtsFormat.defaultRateFor(TtsSource.CLONED))
    }
}
