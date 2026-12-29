package app.maya.text

import org.junit.Assert.assertEquals
import org.junit.Test

/** X1 goldens from base design §11.2: "Jaya-க்கு", "அம்மாவுக்கு", "विक्रम", "ara mani", "six thirty". */
class GoldensTest {
    @Test
    fun goldenJayaKku() {
        assertEquals("Jaya-க்கு", OffsetTokenizer.normalise("  Jaya-க்கு  "))
        assertEquals("jaya-kku", Transliteration.toLatin("Jaya-க்கு"))
        assertEquals("jay ku", PhoneticFold.fold("Jaya-க்கு"))
    }

    @Test
    fun goldenAmmaavukku() {
        assertEquals("அம்மாவுக்கு", OffsetTokenizer.normalise(" அம்மாவுக்கு "))
        assertEquals("ammaavukku", Transliteration.toLatin("அம்மாவுக்கு"))
        assertEquals("amavuku", PhoneticFold.fold("அம்மாவுக்கு"))
    }

    @Test
    fun goldenVikram() {
        assertEquals("विक्रम", OffsetTokenizer.normalise(" विक्रम "))
        assertEquals("vikram", Transliteration.toLatin("विक्रम"))
        assertEquals("vikram", PhoneticFold.fold("विक्रम"))
    }

    @Test
    fun goldenAraMani() {
        assertEquals(30, NumberWords.parseDuration("ara mani")?.value)
        assertEquals(DurationUnit.MINUTE, NumberWords.parseDuration("ara mani")?.unit)
        assertEquals(1_800_000L, NumberWords.parseDuration("ara mani")?.ms)
        assertEquals("ara mani", OffsetTokenizer.normalise("  ara mani "))
    }

    @Test
    fun goldenSixThirty() {
        assertEquals(6, NumberWords.parseTime("six thirty")?.hour)
        assertEquals(30, NumberWords.parseTime("six thirty")?.minute)
        assertEquals("Six thirty", OffsetTokenizer.normalise(" Six   thirty "))
    }

    @Test
    fun outputsAreDeterministicAcrossRepeatedCalls() {
        val inputs = listOf("Jaya-க்கு", "அம்மாவுக்கு", "विक्रम", "ara mani", "six thirty")
        repeat(3) {
            assertEquals("jay ku", PhoneticFold.fold(inputs[0]))
            assertEquals("amavuku", PhoneticFold.fold(inputs[1]))
            assertEquals("vikram", PhoneticFold.fold(inputs[2]))
            assertEquals(1_800_000L, NumberWords.parseDuration(inputs[3])?.ms)
            assertEquals(30, NumberWords.parseTime(inputs[4])?.minute)
        }
    }
}
