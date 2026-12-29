package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.fail
import org.junit.Test

class SpeakerCacheKeyTest {
    private val base = SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 100, Lang.TA, "bulbul:gokul_ta_narration")

    @Test
    fun sameInputsGiveSameKeyAndSixtyFourHexChars() {
        val again = SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 100, Lang.TA, "bulbul:gokul_ta_narration")
        assertEquals(base, again)
        assertEquals(64, base.length)
        assert(base.all { it in "0123456789abcdef" })
    }

    @Test
    fun anyFieldChangeGivesDifferentKey() {
        assertNotEquals(base, SpeakerCacheKey.of("Message received.", "gokul_ta_narration", 100, Lang.TA, "bulbul:gokul_ta_narration"))
        assertNotEquals(base, SpeakerCacheKey.of("Message sent.", "gokul_en_narration", 100, Lang.TA, "bulbul:gokul_ta_narration"))
        assertNotEquals(base, SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 120, Lang.TA, "bulbul:gokul_ta_narration"))
        assertNotEquals(base, SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 100, Lang.EN, "bulbul:gokul_ta_narration"))
        assertNotEquals(base, SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 100, Lang.TA, "cloned:abc"))
    }

    @Test
    fun paceOutsideRangeIsRejected() {
        try {
            SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 49, Lang.TA, "bulbul:gokul_ta_narration")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assert(e.message!!.contains("pacePercent"))
        }
        try {
            SpeakerCacheKey.of("Message sent.", "gokul_ta_narration", 201, Lang.TA, "bulbul:gokul_ta_narration")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun emptyTextOrSpeakerIsRejected() {
        try {
            SpeakerCacheKey.of("", "gokul_ta_narration", 100, Lang.TA, "bulbul:gokul_ta_narration")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            // expected
        }
        try {
            SpeakerCacheKey.of("x", "", 100, Lang.TA, "bulbul:gokul_ta_narration")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun paceBoundsAreAllowed() {
        SpeakerCacheKey.of("x", "s", SpeakerCacheKey.MIN_PACE_PERCENT, Lang.TA, "v")
        SpeakerCacheKey.of("x", "s", SpeakerCacheKey.MAX_PACE_PERCENT, Lang.TA, "v")
    }
}
