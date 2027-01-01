package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberNoteTest {
    @Test
    fun detectsIntentAcrossEnglishTanglishAndTamil() {
        listOf(
            "oru number soldran note panniko",
            "Hey Maya, oru number solren note panniko.",
            "note down this number",
            "please write down a number",
            "save number 90000 01234",
            "indha number note pannu",
            "number save pannunga",
            "ஒரு நம்பர் சொல்றேன் நோட் பண்ணிக்கோ",
            "இந்த நம்பரை நோட் பண்ணிக்கோ",
        ).forEach {
            assertTrue("expected intent for: $it", NumberNote.isIntent(it))
        }
    }

    @Test
    fun rejectsNonNoteCommands() {
        listOf(
            "call this number",
            "dial 9000001234",
            "what is my number",
            "play a song",
            "remember my home is Anna Nagar",
            "9000001234",
        ).forEach {
            assertFalse("unexpected intent for: $it", NumberNote.isIntent(it))
            assertNull(NumberNote.parse(it))
        }
    }

    @Test
    fun intentWithoutDigitsSignalsCallerToAsk() {
        val result = NumberNote.parse("oru number soldran note panniko")
        assertNotNull(result)
        assertNull(result!!.digits)
        assertTrue(result.needsDigits)
    }

    @Test
    fun convertsEnglishAndTamilWordsPlusDoubleTriple() {
        assertEquals(
            "9000001234",
            NumberNote.extractDigits("nine zero zero zero zero zero one two three four"),
        )
        assertEquals(
            "+919000001234",
            NumberNote.extractDigits("plus nine one nine double zero triple zero one two three four"),
        )
        assertEquals(
            "9000001234",
            NumberNote.extractDigits("nine oh oh o oh oh one two three four"),
        )
        assertEquals(
            "1234567890",
            NumberNote.extractDigits("onnu rendu moonu naalu anju aaru ezhu ettu onbadhu zero"),
        )
        assertEquals(
            "1234567890",
            NumberNote.extractDigits("ஒன்னு ரெண்டு மூனு நாலு அஞ்சு ஆறு ஏழு எட்டு ஒன்பது பூஜ்ஜியம்"),
        )
        assertEquals(
            "9000001234",
            NumberNote.extractDigits("oru number soldran note panniko 90000-01234"),
        )
        assertEquals(
            "100",
            NumberNote.extractDigits("one double zero"),
        )
    }

    @Test
    fun neverFabricatesOrAcceptsInvalidNumbers() {
        assertNull(NumberNote.extractDigits("nine eight"))
        assertNull(NumberNote.extractDigits("1234567890123456"))
        assertNull(NumberNote.extractDigits("91 plus 9000001234"))
        assertNull(NumberNote.extractDigits("plus 91 plus 9000001234"))
        assertNull(NumberNote.extractDigits("nine eight double"))
        assertNull(NumberNote.extractDigits("double double nine eight"))
        assertNull(NumberNote.extractDigits("double 987"))
        assertNull(NumberNote.extractDigits("oru number soldran note panniko"))
    }

    @Test
    fun dialIntentUsesActionDialOnly() {
        val spec = NumberNote.dialIntent("+919000001234")
        assertEquals(IntentSpec(DeepLinks.ACTION_DIAL, data = "tel:+919000001234"), spec)
        assertNull(NumberNote.dialIntent("98"))
        assertNull(NumberNote.dialIntent("nine eight seven"))
        assertNull(NumberNote.dialIntent("91+9000001234"))
    }

    @Test
    fun formatsConfirmationInEnglishTamilAndHindi() {
        assertEquals("9 0 0 0 0, 0 1 2 3 4", NumberNote.groupDigitsForSpeech("9000001234"))
        assertEquals("plus 9 1, 9 0 0 0 0, 0 1 2 3 4", NumberNote.groupDigitsForSpeech("+919000001234"))
        val en = NumberNote.confirmMessage("+919000001234", ReplyLanguages.ENGLISH)
        assertTrue(en.contains("plus 9 1, 9 0 0 0 0, 0 1 2 3 4"))
        val ta = NumberNote.confirmMessage("+919000001234", ReplyLanguages.TAMIL)
        assertTrue(ta.contains("பிளஸ் 9 1, 9 0 0 0 0, 0 1 2 3 4"))
        val hi = NumberNote.confirmMessage("+919000001234", ReplyLanguages.HINDI)
        assertTrue(hi.contains("प्लस 9 1, 9 0 0 0 0, 0 1 2 3 4"))
    }

    @Test
    fun parseReturnsDigitsWhenPresentWithIntent() {
        val result = NumberNote.parse("note down this number plus nine one nine triple zero double zero one two three four")
        assertNotNull(result)
        assertFalse(result!!.needsDigits)
        assertEquals("+919000001234", result.digits)
    }
}
