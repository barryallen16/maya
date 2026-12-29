package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VoiceSelectionTest {
    @Test
    fun tamilUsesGokulSpeakerAndTaLang() {
        assertEquals("gokul_ta_narration", VoiceSelection.defaultSpeaker(Lang.TA))
        assertEquals("ta-IN", VoiceSelection.ttsLang(Lang.TA))
        assertEquals("bulbul:gokul_ta_narration", VoiceSelection.voiceIdentity(Lang.TA))
        assertEquals("gokul_ta_narration", VoiceSelection.requireSpeaker(Lang.TA))
    }

    @Test
    fun hiAndEnMapToTheirTtsLocales() {
        assertEquals("hi-IN", VoiceSelection.ttsLang(Lang.HI))
        assertEquals("en-IN", VoiceSelection.ttsLang(Lang.EN))
    }

    @Test
    fun hiAndEnHaveNoInventedDefaultSpeakerAndRequireAnExplicitId() {
        assertNull(VoiceSelection.defaultSpeaker(Lang.HI))
        assertNull(VoiceSelection.defaultSpeaker(Lang.EN))
        for (lang in listOf(Lang.HI, Lang.EN)) {
            try {
                VoiceSelection.requireSpeaker(lang)
                fail("expected rejection for ${lang.name} without a speaker id")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains(lang.name))
            }
            assertEquals("my-hi-speaker", VoiceSelection.requireSpeaker(lang, "my-hi-speaker"))
            assertEquals("bulbul:my-hi-speaker", VoiceSelection.voiceIdentity(VoiceMode.BULBUL, "my-hi-speaker"))
        }
    }

    @Test
    fun clonedIdentityDiffersFromBulbulIdentity() {
        assertEquals("cloned:my-clone", VoiceSelection.voiceIdentity(VoiceMode.CLONED, "my-clone"))
        assertTrue(VoiceSelection.voiceIdentity(VoiceMode.CLONED, "x") != VoiceSelection.voiceIdentity(VoiceMode.BULBUL, "x"))
    }

    @Test
    fun tamilScriptConstraint() {
        assertTrue(VoiceSelection.isTamilScript("வணக்கம். நான் மாயா."))
        assertFalse(VoiceSelection.isTamilScript("Vanakkam. Naan Maya."))
        assertFalse(VoiceSelection.isTamilScript("नमस्ते"))
        assertFalse(VoiceSelection.isTamilScript(""))
        assertFalse(VoiceSelection.isTamilScript("Hello வணக்கம்"))
    }
}
