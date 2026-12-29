package app.maya.text

import app.maya.contracts.TimeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NumberWordsTest {
    @Test
    fun paraManiIsThirtyMinutes() {
        val duration = NumberWords.parseDuration("ara mani")
        assertEquals(30, duration?.value)
        assertEquals(DurationUnit.MINUTE, duration?.unit)
        assertEquals(1_800_000L, duration?.ms)
    }

    @Test
    fun durationWordsAcrossLanguages() {
        assertEquals(30, NumberWords.parseDuration("aadha ghanta")?.value)
        assertEquals(DurationUnit.HOUR, NumberWords.parseDuration("aadha ghanta")?.unit)
        assertEquals(30, NumberWords.parseDuration("half hour")?.value)
        assertEquals(DurationUnit.HOUR, NumberWords.parseDuration("half hour")?.unit)
        assertEquals(15, NumberWords.parseDuration("quarter ghanta")?.value)
        assertEquals(DurationUnit.HOUR, NumberWords.parseDuration("quarter ghanta")?.unit)
        assertEquals(30, NumberWords.parseDuration("paathi nimisham")?.value)
        assertEquals(DurationUnit.MINUTE, NumberWords.parseDuration("paathi nimisham")?.unit)
    }

    @Test
    fun sixThirtyIsAClockTime() {
        assertEquals(TimeSpec.AtClock(6, 30, 0, emptySet()), NumberWords.parseTime("six thirty"))
        assertEquals(TimeSpec.AtClock(7, 30, 0, emptySet()), NumberWords.parseTime("7 30"))
        assertEquals(TimeSpec.AtClock(7, 30, 0, emptySet()), NumberWords.parseTime("7.30"))
        assertEquals(TimeSpec.AtClock(7, 0, 0, emptySet()), NumberWords.parseTime("seven"))
        assertEquals(TimeSpec.AtClock(0, 0, 0, emptySet()), NumberWords.parseTime("athu mani"))
    }

    @Test
    fun timeWordsCarryTheDayPart() {
        assertEquals(NumberWords.TimeWord.MORNING, NumberWords.timeWord("kaalai"))
        assertEquals(NumberWords.TimeWord.EVENING, NumberWords.timeWord("saayangaalam"))
        assertEquals(NumberWords.TimeWord.NIGHT, NumberWords.timeWord("raathiri"))
        assertNull(NumberWords.timeWord("seven"))
        assertEquals(NumberWords.DayPart.AM, NumberWords.dayPartOf("kaalai"))
    }

    @Test
    fun plainDigitsAndNumberWordsParse() {
        assertEquals(30, NumberWords.parseNumber("30"))
        assertEquals(30, NumberWords.parseNumber("thirty"))
        assertEquals(30, NumberWords.parseNumber("six thirty"))
        assertEquals(6, NumberWords.parseNumber("six"))
        assertEquals(6, NumberWords.parseNumber("aaru"))
        assertEquals(6, NumberWords.parseNumber("chhe"))
        assertEquals(2, NumberWords.parseNumber("rendu"))
    }

    @Test
    fun unknownInputIsNullNeverADefault() {
        assertNull(NumberWords.parseNumber("banana"))
        assertNull(NumberWords.parseTime("banana"))
        assertNull(NumberWords.parseDuration("banana"))
        assertNull(NumberWords.timeWord("banana"))
        assertNull(NumberWords.parseNumber(""))
        assertNull(NumberWords.parseDuration(""))
    }

    @Test
    fun invalidClockTimesAreRejected() {
        assertNull(NumberWords.parseTime("25 00"))
        assertNull(NumberWords.parseTime("seven ninety"))
        assertNull(NumberWords.parseTime(""))
    }

    @Test
    fun normalisedInputIsCaseInsensitive() {
        assertEquals(30, NumberWords.parseNumber("  THIRTY  "))
        assertEquals(TimeSpec.AtClock(6, 30, 0, emptySet()), NumberWords.parseTime("Six Thirty"))
    }
}
