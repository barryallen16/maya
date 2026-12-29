package app.maya.speech

import app.maya.contracts.Lang
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PhraseTextTest {

    @Test
    fun tamilScriptAcceptsTamilAndRejectsLatin() {
        assertTrue(PhraseText.isTamilScript("நான் பத்து வினாடிகள் வரை கேட்க முடியும்."))
        assertFalse(PhraseText.isTamilScript("naan patthu vinaadigal varai kekka mudiyum."))
        assertFalse(PhraseText.isTamilScript("I can listen for ten seconds."))
    }

    @Test
    fun devanagariAcceptsDevanagariAndRejectsLatin() {
        assertTrue(PhraseText.isDevanagari("मैं दस सेकंड तक सुन सकती हूँ।"))
        assertFalse(PhraseText.isDevanagari("main das second tak sun sakti hoon."))
    }

    @Test
    fun placeholdersDoNotBreakScriptChecks() {
        assertTrue(PhraseText.isTamilScript("நான் {name} திறக்கிறேன்."))
        assertTrue(PhraseText.isDevanagari("मैं {name} खोलती हूँ."))
    }

    @Test
    fun validateRejectsLatinTamilRow() {
        try {
            PhraseText.validate("X", Lang.TA, "naan kekka mudiyum", "ta-IN")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.startsWith("X: tts: Tamil script required"))
        }
    }

    @Test
    fun validateRejectsNonDevanagariHindiRow() {
        try {
            PhraseText.validate("X", Lang.HI, "main sun sakti", "hi-IN")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.startsWith("X: tts: Devanagari script required"))
        }
    }

    @Test
    fun validateRejectsWrongTtsLang() {
        try {
            PhraseText.validate("X", Lang.TA, "நான் கேட்கிறேன்", "en-IN")
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.startsWith("X: ttsLang: ta-IN required"))
        }
    }

    @Test
    fun latinOnlyDetectsEnglishRows() {
        assertTrue(PhraseText.isLatinOnly("I cannot turn myself off."))
        assertFalse(PhraseText.isLatinOnly("நான் கேட்கிறேன்"))
        assertFalse(PhraseText.isLatinOnly("मैं सुनती हूँ"))
    }

    @Test
    fun indianScriptTagsIncludeTaInAndMlIn() {
        assertTrue(PhraseText.acceptsIndianScript("ta-IN"))
        assertTrue(PhraseText.acceptsIndianScript("ml-IN"))
        assertFalse(PhraseText.acceptsIndianScript("en-IN"))
    }
}
