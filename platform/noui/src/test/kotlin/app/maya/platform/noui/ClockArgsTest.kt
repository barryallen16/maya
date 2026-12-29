package app.maya.platform.noui

import app.maya.contracts.Arg
import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Provenance
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TimeSpec
import app.maya.contracts.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClockArgsTest {
    private fun resolved(intent: IntentId, args: Map<Slot, Value>): ResolvedIntent {
        val label = LabelledIntent(
            intent = intent,
            negated = false,
            spans = emptyMap(),
            contentMode = ContentMode.NONE,
            rephrase = null,
            namedEntities = emptyMap(),
            source = LabelSource.RULE,
            confidence = 1f,
            order = 0,
        )
        return ResolvedIntent(
            intent = intent,
            args = args.mapValues { Arg(it.value, Provenance.FromSpan(Span(0, 1))) },
            label = label,
            needsGps = false,
        )
    }

    @Test
    fun readsClockTimeFromTimeSlot() {
        val ri = resolved(IntentId.ALARM_SET, mapOf(Slot.TIME to Value.Time(TimeSpec.AtClock(7, 15, 0, emptySet()))))
        assertEquals(TimeSpec.AtClock(7, 15, 0, emptySet()), ClockArgs.clockOf(ri))
    }

    @Test
    fun clockOfIsNullForDurationOrMissingSlot() {
        val duration = resolved(IntentId.ALARM_SET, mapOf(Slot.TIME to Value.Time(TimeSpec.InDuration(60_000))))
        assertNull(ClockArgs.clockOf(duration))
        assertNull(ClockArgs.clockOf(resolved(IntentId.ALARM_SET, emptyMap())))
    }

    @Test
    fun readsDurationFromDurationSlotThenFallsBackToTimeSlot() {
        val fromDuration = resolved(IntentId.TIMER_SET, mapOf(Slot.DURATION to Value.Time(TimeSpec.InDuration(90_000))))
        assertEquals(90_000L, ClockArgs.durationMsOf(fromDuration))
        val fromTime = resolved(IntentId.TIMER_SET, mapOf(Slot.TIME to Value.Time(TimeSpec.InDuration(45_000))))
        assertEquals(45_000L, ClockArgs.durationMsOf(fromTime))
        val clock = resolved(IntentId.TIMER_SET, mapOf(Slot.TIME to Value.Time(TimeSpec.AtClock(9, 0, 0, emptySet()))))
        assertNull(ClockArgs.durationMsOf(clock))
    }

    @Test
    fun formatsClockAsTwelveHourWithMeridiem() {
        assertEquals("12:00 AM", ClockArgs.formatClock(0, 0))
        assertEquals("12:30 AM", ClockArgs.formatClock(0, 30))
        assertEquals("7:05 AM", ClockArgs.formatClock(7, 5))
        assertEquals("12:00 PM", ClockArgs.formatClock(12, 0))
        assertEquals("1:00 PM", ClockArgs.formatClock(13, 0))
        assertEquals("11:59 PM", ClockArgs.formatClock(23, 59))
        assertEquals("11:00 PM", ClockArgs.formatClock(47, 0))
    }

    @Test
    fun formatsDurationsIntoWholeUnits() {
        assertEquals("5 minutes", ClockArgs.formatDuration(300_000))
        assertEquals("1 minute", ClockArgs.formatDuration(60_000))
        assertEquals("1 hour 30 minutes", ClockArgs.formatDuration(5_400_000))
        assertEquals("2 hours", ClockArgs.formatDuration(7_200_000))
        assertEquals("1 second", ClockArgs.formatDuration(1_000))
        assertEquals("45 seconds", ClockArgs.formatDuration(45_000))
        assertEquals("1 minute 2 seconds", ClockArgs.formatDuration(62_000))
        assertEquals("0 seconds", ClockArgs.formatDuration(0))
        assertEquals("0 seconds", ClockArgs.formatDuration(-5_000))
    }

    @Test
    fun timerSecondsRoundsUpAndNeverDropsBelowOne() {
        assertEquals(90, ClockArgs.timerSeconds(90_000))
        assertEquals(91, ClockArgs.timerSeconds(90_001))
        assertEquals(1, ClockArgs.timerSeconds(1))
        assertEquals(1, ClockArgs.timerSeconds(0))
        assertEquals(1, ClockArgs.timerSeconds(-10))
    }
}
