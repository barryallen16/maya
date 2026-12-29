package app.maya.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneticFoldTest {
    @Test
    fun foldsLatinAndStripsPunctuation() {
        assertEquals("jay ku", PhoneticFold.fold("Jaya-க்கு"))
        assertEquals("ravi", PhoneticFold.fold("  Ravi!  "))
    }

    @Test
    fun foldsTamilToLatin() {
        assertEquals("amavuku", PhoneticFold.fold("அம்மாவுக்கு"))
        assertEquals("ravi", PhoneticFold.fold("ரவி"))
    }

    @Test
    fun foldsDevanagariToLatin() {
        assertEquals("vikram", PhoneticFold.fold("विक्रम"))
        assertEquals("amma", PhoneticFold.fold("अम्मा"))
    }

    @Test
    fun collapsesVowelLengthAndAspiration() {
        assertEquals(PhoneticFold.fold("vikram"), PhoneticFold.fold("vikraam"))
        assertEquals(PhoneticFold.fold("bharat"), PhoneticFold.fold("barat"))
        assertEquals(PhoneticFold.fold("ravi"), PhoneticFold.fold("ravee"))
        assertEquals(PhoneticFold.fold("vikaas"), PhoneticFold.fold("vikash"))
    }

    @Test
    fun stripsEmoji() {
        assertEquals("amma", PhoneticFold.fold("Amma 😀❤️"))
        assertEquals("ravi", PhoneticFold.fold("📞ravi"))
    }

    @Test
    fun relationAliasesFoldToCanonicalOwners() {
        assertEquals(PhoneticFold.fold("mom"), PhoneticFold.fold("amma"))
        assertEquals(PhoneticFold.fold("mom"), PhoneticFold.fold("அம்மா"))
        assertEquals(PhoneticFold.fold("mom"), PhoneticFold.fold("माँ"))
        assertEquals(PhoneticFold.fold("dad"), PhoneticFold.fold("appa"))
        assertEquals(PhoneticFold.fold("dad"), PhoneticFold.fold("அப்பா"))
        assertEquals(PhoneticFold.fold("dad"), PhoneticFold.fold("पापा"))
        assertEquals("amma", PhoneticFold.fold("mom"))
        assertEquals("appa", PhoneticFold.fold("dad"))
    }

    @Test
    fun dropsHonorifics() {
        assertEquals("ravi", PhoneticFold.fold("Ravi sir"))
        assertEquals("ravi", PhoneticFold.fold("Ravi ji"))
    }

    @Test
    fun foldIsIdempotentForStableForms() {
        val once = PhoneticFold.fold("Jaya-க்கு")
        assertEquals(once, PhoneticFold.fold(once))
        assertTrue(once.all { it.isLetterOrDigit() || it == ' ' })
    }

    @Test
    fun foldIsDeterministic() {
        assertEquals(PhoneticFold.fold("Vikram"), PhoneticFold.fold("Vikram"))
        assertEquals("vikram", PhoneticFold.fold("Vikram"))
    }
}
