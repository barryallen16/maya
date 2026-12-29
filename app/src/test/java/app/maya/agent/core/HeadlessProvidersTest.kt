package app.maya.agent.core

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HeadlessProvidersTest {
    @Test
    fun acceptsValidCalendarEvent() {
        val spec = CalendarEventSpec(
            title = "Standup",
            startMs = 1_700_000_000_000L,
            endMs = 1_700_001_800_000L,
            description = "Daily sync",
            location = "Meet",
        )
        assertNull(HeadlessProviders.validateCalendarEvent(spec))
    }

    @Test
    fun rejectsInvalidCalendarEvents() {
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("", 1000L, 2000L)))
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("   ", 1000L, 2000L)))
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("Sync", 0L, 2000L)))
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("Sync", -10L, 2000L)))
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("Sync", 2000L, 2000L)))
        assertNotNull(HeadlessProviders.validateCalendarEvent(CalendarEventSpec("Sync", 3000L, 2000L)))
    }

    @Test
    fun acceptsValidContactInsert() {
        assertNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Ravi", "9876543210")))
        assertNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Amma", "+91 98765-43210")))
        assertNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Home", "123-4567")))
    }

    @Test
    fun rejectsInvalidContactInserts() {
        assertNotNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("", "9876543210")))
        assertNotNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("   ", "9876543210")))
        assertNotNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Ravi", "")))
        assertNotNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Ravi", "123456")))
        assertNotNull(HeadlessProviders.validateContactInsert(ContactInsertSpec("Ravi", "+1 (23) 45")))
    }
}
