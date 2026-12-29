package app.maya.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TransliterationTest {
    @Test
    fun tamilConsonantVowelSignsCompose() {
        assertEquals("ammaa", Transliteration.toLatin("அம்மா"))
        assertEquals("kku", Transliteration.toLatin("க்கு"))
        assertEquals("ravi", Transliteration.toLatin("ரவி"))
    }

    @Test
    fun devanagariIndependentConsonantAndSignsCompose() {
        assertEquals("vikram", Transliteration.toLatin("विक्रम"))
        assertEquals("virama", Transliteration.toLatin("विरम"))
        assertEquals("ammaa", Transliteration.toLatin("अम्मा"))
    }

    @Test
    fun latinIsReturnedLowerCased() {
        assertEquals("jaya", Transliteration.toLatin("Jaya"))
        assertEquals("ara mani", Transliteration.toLatin("ara mani"))
    }

    @Test
    fun mixedUtteranceKeepsBothScripts() {
        assertEquals("jaya-kku", Transliteration.toLatin("Jaya-க்கு"))
    }

    @Test
    fun pulliLeavesTheConsonantBare() {
        assertEquals("k", Transliteration.toLatin("க்"))
    }

    @Test
    fun goldenTransliterations() {
        assertEquals("ammaavukku", Transliteration.toLatin("அம்மாவுக்கு"))
        assertEquals("vikram", Transliteration.toLatin("विक्रम"))
    }
}
