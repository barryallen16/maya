package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class ReminderCommandTest {
    private fun localTime(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, minute, 0)
        }.timeInMillis

    @Test
    fun extractsTaskAndTimeFromDirectPhrase() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        val reminder = ReminderCommand.parse("message Amma at 9 pm", now)
        assertEquals("message Amma", reminder?.goal)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), reminder?.triggerAtMillis)
        assertEquals("21:00", ReminderCommand.clockTime(reminder!!.triggerAtMillis))
    }

    @Test
    fun stripsRemindPrefixAndParsesDotMeridiem() {
        val now = localTime(2026, Calendar.MARCH, 15, 6, 0)
        val reminder = ReminderCommand.parse("remind me to open settings at 7.30 am", now)
        assertEquals("open settings", reminder?.goal)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 7, 30), reminder?.triggerAtMillis)
    }

    @Test
    fun parses24HourTime() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        val reminder = ReminderCommand.parse("send hi to Ravi at 21:00", now)
        assertEquals("send hi to Ravi", reminder?.goal)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), reminder?.triggerAtMillis)
    }

    @Test
    fun parsesPmWithDots() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        val reminder = ReminderCommand.parse("message Amma at 7:30 p.m.", now)
        assertEquals("message Amma", reminder?.goal)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 19, 30), reminder?.triggerAtMillis)
    }

    @Test
    fun pastTimeRollsToNextDay() {
        val now = localTime(2026, Calendar.MARCH, 15, 22, 0)
        val reminder = ReminderCommand.parse("message Amma at 9 pm", now)
        assertEquals(localTime(2026, Calendar.MARCH, 16, 21, 0), reminder?.triggerAtMillis)
    }

    @Test
    fun midnightTwelveHourConvertsCorrectly() {
        val now = localTime(2026, Calendar.MARCH, 15, 22, 0)
        assertEquals(
            localTime(2026, Calendar.MARCH, 16, 0, 0),
            ReminderCommand.parse("message Amma at 12 am", now)?.triggerAtMillis,
        )
        assertEquals(
            localTime(2026, Calendar.MARCH, 16, 12, 0),
            ReminderCommand.parse("message Amma at 12 pm", now)?.triggerAtMillis,
        )
    }

    @Test
    fun stripsTrailingPunctuation() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        val reminder = ReminderCommand.parse("message Amma at 21:00.", now)
        assertEquals("message Amma", reminder?.goal)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), reminder?.triggerAtMillis)
    }

    @Test
    fun rejectsInvalidTimes() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        assertNull(ReminderCommand.parse("message Amma at 25:00", now))
        assertNull(ReminderCommand.parse("message Amma at 13 pm", now))
        assertNull(ReminderCommand.parse("message Amma at 9:60 pm", now))
        assertNull(ReminderCommand.parse("message Amma at 9", now))
        assertNull(ReminderCommand.parse("remind me at 9 pm", now))
    }

    @Test
    fun rejectsNonReminderTasks() {
        val now = localTime(2026, Calendar.MARCH, 15, 10, 0)
        assertNull(ReminderCommand.parse("open settings", now))
        assertNull(ReminderCommand.parse("set timer for 5 minutes", now))
        assertNull(ReminderCommand.parse("remind me to open settings", now))
        assertNull(ReminderCommand.parse("alarm at 6 pm", now))
        assertNull(ReminderCommand.parse("", now))
    }
}
