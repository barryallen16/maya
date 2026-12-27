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

    private val morning = localTime(2026, Calendar.MARCH, 15, 6, 0)
    private val evening = localTime(2026, Calendar.MARCH, 15, 18, 0)

    @Test
    fun remindsAtTheNextEightWhenNoAmOrPmIsSaid() {
        val atSix = ReminderCommand.parse("remind me to take tablets at 8", morning)
        assertEquals("take tablets", atSix?.text)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 8, 0), atSix?.triggerAtMillis)
        val atSixPm = ReminderCommand.parse("Remind me to take tablets at 8.", evening)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 20, 0), atSixPm?.triggerAtMillis)
        assertEquals("20:00", ReminderCommand.clockTime(atSixPm!!.triggerAtMillis))
    }

    @Test
    fun readsMeridiemDotsAndTwentyFourHourTimes() {
        assertEquals(localTime(2026, Calendar.MARCH, 15, 7, 30), ReminderCommand.parse("remind me to open settings at 7.30 am", morning)?.triggerAtMillis)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 19, 30), ReminderCommand.parse("remind me to call Amma at 7:30 p.m.", morning)?.triggerAtMillis)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), ReminderCommand.parse("remind me to send hi to Ravi at 21:00", morning)?.triggerAtMillis)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), ReminderCommand.parse("set a reminder to water the plants at 9pm", morning)?.triggerAtMillis)
    }

    @Test
    fun timeCanComeBeforeTheTask() {
        val r = ReminderCommand.parse("remind me at 9 pm to call Amma", morning)
        assertEquals("call Amma", r?.text)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 21, 0), r?.triggerAtMillis)
        assertEquals("call Amma", ReminderCommand.parse("set a reminder for 9 pm to call Amma", morning)?.text)
    }

    @Test
    fun relativeReminders() {
        assertEquals(morning + 20 * 60_000L, ReminderCommand.parse("remind me to check the stove in 20 minutes", morning)?.triggerAtMillis)
        assertEquals(morning + 60 * 60_000L, ReminderCommand.parse("remind me in an hour to call Amma", morning)?.triggerAtMillis)
        assertEquals("call Amma", ReminderCommand.parse("remind me in 2 hours to call Amma", morning)?.text)
    }

    @Test
    fun tanglishTamilScriptAndHinglish() {
        val t = ReminderCommand.parse("8 manikku tablet saapda remind pannu", morning)
        assertEquals("tablet saapda", t?.text)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 8, 0), t?.triggerAtMillis)
        assertEquals("மாத்திரை சாப்பிட", ReminderCommand.parse("8 மணிக்கு மாத்திரை சாப்பிட remind பண்ணு", morning)?.text)
        val h = ReminderCommand.parse("8 baje dawai lena yaad dilana", evening)
        assertEquals("dawai lena", h?.text)
        assertEquals(localTime(2026, Calendar.MARCH, 15, 20, 0), h?.triggerAtMillis)
    }

    @Test
    fun pastTimesRollToTomorrowAndMidnightIsZero() {
        val late = localTime(2026, Calendar.MARCH, 15, 22, 0)
        assertEquals(localTime(2026, Calendar.MARCH, 16, 21, 0), ReminderCommand.parse("remind me to call Amma at 9 pm", late)?.triggerAtMillis)
        assertEquals(localTime(2026, Calendar.MARCH, 16, 0, 0), ReminderCommand.parse("remind me to sleep at 12 am", late)?.triggerAtMillis)
        assertEquals(localTime(2026, Calendar.MARCH, 16, 12, 0), ReminderCommand.parse("remind me to eat at 12 pm", late)?.triggerAtMillis)
    }

    @Test
    fun rejectsInvalidTimesAndMissingParts() {
        assertNull(ReminderCommand.parse("remind me to call Amma at 25:00", morning))
        assertNull(ReminderCommand.parse("remind me to call Amma at 13 pm", morning))
        assertNull(ReminderCommand.parse("remind me to call Amma at 9:60 pm", morning))
        assertNull(ReminderCommand.parse("remind me at 9 pm", morning))
        assertNull(ReminderCommand.parse("remind me to open settings", morning))
        assertNull(ReminderCommand.parse("remind me to call Amma in 3000 minutes", morning))
        assertNull(ReminderCommand.parse("", morning))
    }

    @Test
    fun onlyAnExplicitReminderWordMakesAReminder() {
        // A message or call that mentions a time stays a message or call.
        assertNull(ReminderCommand.parse("message Amma that I will reach at 9 pm", morning))
        assertNull(ReminderCommand.parse("message Amma at 9 pm", morning))
        assertNull(ReminderCommand.parse("set an alarm for 6 pm", morning))
        assertNull(ReminderCommand.parse("set timer for 5 minutes", morning))
        assertNull(ReminderCommand.parse("Jaya-kku 8 manikku call pannu", morning))
    }

    @Test
    fun theStoreKeepsOnlyRemindersStillToComeAcrossARestart() {
        val store = ReminderStore()
        store.add(Reminder("take tablets", morning + 60_000L))
        store.add(Reminder("call Amma", morning - 60_000L))
        store.add(Reminder("take tablets", morning + 60_000L))
        val reloaded = ReminderStore.fromJson(store.toJson())
        assertEquals(listOf(Reminder("take tablets", morning + 60_000L)), reloaded.upcoming(morning))
        assertEquals(true, reloaded.remove("take tablets", morning + 60_000L))
        assertEquals(emptyList<Reminder>(), reloaded.all)
        assertEquals(emptyList<Reminder>(), ReminderStore.fromJson("not json").all)
        val many = ReminderStore()
        repeat(ReminderStore.MAX_ENTRIES + 5) { many.add(Reminder("r$it", morning + it * 60_000L)) }
        assertEquals(ReminderStore.MAX_ENTRIES, many.all.size)
    }
}
