package app.maya.resolve.misc

import app.maya.contracts.PlaceRef
import app.maya.contracts.TimeSpec
import app.maya.resolve.TestPrefs
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimePlaceResolverTest {
    private val resolver = TimePlaceResolver { TestPrefs().data }

    private fun epochOf(hour: Int, minute: Int = 0): Long =
        LocalDateTime.of(2024, 1, 1, hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun englishClockTimeResolves() {
        val m = resolver.resolveTime("six thirty", epochOf(1))
        assertEquals(TimeSpec.AtClock(6, 30, 0, emptySet()), (m as TimeMatch.AtClock).spec)
        // No AM/PM word: the hour is ambiguous and marked spoken.
        assertTrue(m.spoken)
    }

    @Test
    fun tamilAndHindiNumberWordsResolve() {
        assertEquals(TimeSpec.AtClock(6, 0, 0, emptySet()), (resolver.resolveTime("aaru", epochOf(1)) as TimeMatch.AtClock).spec)
        assertEquals(TimeSpec.AtClock(12, 0, 0, emptySet()), (resolver.resolveTime("barah", epochOf(1)) as TimeMatch.AtClock).spec)
    }

    @Test
    fun amPmWordsSetTheHour() {
        assertEquals(TimeSpec.AtClock(19, 0, 0, emptySet()), (resolver.resolveTime("7 pm", epochOf(1)) as TimeMatch.AtClock).spec)
        assertEquals(TimeSpec.AtClock(7, 0, 0, emptySet()), (resolver.resolveTime("7 am", epochOf(1)) as TimeMatch.AtClock).spec)
        assertEquals(TimeSpec.AtClock(18, 0, 0, emptySet()), (resolver.resolveTime("shaam 6", epochOf(1)) as TimeMatch.AtClock).spec)
    }

    @Test
    fun dayPartsSetTheHour() {
        assertEquals(TimeSpec.AtClock(15, 0, 0, emptySet()), (resolver.resolveTime("3 saayangaalam", epochOf(1)) as TimeMatch.AtClock).spec)
        assertEquals(TimeSpec.AtClock(5, 0, 0, emptySet()), (resolver.resolveTime("kaalai 5", epochOf(1)) as TimeMatch.AtClock).spec)
        assertEquals(TimeSpec.AtClock(22, 0, 0, emptySet()), (resolver.resolveTime("10 raathiri", epochOf(1)) as TimeMatch.AtClock).spec)
    }

    @Test
    fun ambiguousHourResolvesToNextOccurrenceAndIsMarkedSpoken() {
        // Now is 10:00: "6" is 18:00 today, the next occurrence.
        val afternoon = resolver.resolveTime("6", epochOf(10)) as TimeMatch.AtClock
        assertEquals(TimeSpec.AtClock(18, 0, 0, emptySet()), afternoon.spec)
        assertTrue(afternoon.spoken)
        // Now is 20:00: 18:00 today has passed, so "6" is 06:00 tomorrow.
        val evening = resolver.resolveTime("6", epochOf(20)) as TimeMatch.AtClock
        assertEquals(TimeSpec.AtClock(6, 0, 1, emptySet()), evening.spec)
        assertTrue(evening.spoken)
    }

    @Test
    fun explicitTimeAlreadyPassedMovesToTheNextDay() {
        val m = resolver.resolveTime("7 am", epochOf(10)) as TimeMatch.AtClock
        assertEquals(TimeSpec.AtClock(7, 0, 1, emptySet()), m.spec)
        assertFalse(m.spoken)
    }

    @Test
    fun unparseableTimeIsNotFound() {
        assertEquals(TimeMatch.NotFound, resolver.resolveTime("banana", epochOf(1)))
    }

    @Test
    fun durationWordsResolve() {
        assertEquals(TimeSpec.InDuration(1_800_000L), resolver.resolveDuration("ara mani"))
        assertNull(resolver.resolveDuration("banana"))
    }

    @Test
    fun veetlaResolvesToSavedHome() {
        val m = resolver.resolvePlace("veetla", slotIsFrom = false)
        assertEquals(PlaceRef.SavedHome, m.place)
        assertFalse(m.needsGps)
        assertEquals(PlaceRef.SavedHome, resolver.resolvePlace("home", false).place)
        assertEquals(PlaceRef.SavedHome, resolver.resolvePlace("ghar", false).place)
        assertEquals(PlaceRef.SavedHome, resolver.resolvePlace("veedu", false).place)
    }

    @Test
    fun officeResolvesToSavedWork() {
        assertEquals(PlaceRef.SavedWork, resolver.resolvePlace("office", false).place)
        assertEquals(PlaceRef.SavedWork, resolver.resolvePlace("work", true).place)
    }

    @Test
    fun hereSetsCurrentLocationAndNeedsGps() {
        val here = resolver.resolvePlace("here", slotIsFrom = false)
        assertEquals(PlaceRef.CurrentLocation, here.place)
        assertTrue(here.needsGps)
        val inga = resolver.resolvePlace("inga", slotIsFrom = true)
        assertEquals(PlaceRef.CurrentLocation, inga.place)
        assertTrue(inga.needsGps)
        val mine = resolver.resolvePlace("my location", slotIsFrom = false)
        assertEquals(PlaceRef.CurrentLocation, mine.place)
        assertTrue(mine.needsGps)
    }

    @Test
    fun otherPlaceIsNamedWithoutGps() {
        val m = resolver.resolvePlace("CMBT Metro", slotIsFrom = false)
        assertEquals(PlaceRef.Named("CMBT Metro"), m.place)
        assertFalse(m.needsGps)
    }
}
