package app.maya.screen.parse

import app.maya.screen.snapshot.SnapshotFixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {
    @Test
    fun rapidoFareRowParsesCategoryFareAndSelected() {
        val result = Parsers.parse(Parsers.RAPIDO_FARE, "Auto ride. Estimated fare ₹1,299Selected.")
        assertNotNull(result)
        assertEquals("Auto", result?.text("category"))
        assertEquals(1299.0, result?.money("fare")?.amount ?: -1.0, 0.0)
        assertEquals(true, result?.bool("selected"))
        assertEquals("1,299", result?.rawText("fare"))

        val notSelected = Parsers.parse(Parsers.RAPIDO_FARE, "Cab Economy ride. Estimated fare ₹240Not selected.")
        assertEquals("Cab Economy", notSelected?.text("category"))
        assertEquals(240.0, notSelected?.money("fare")?.amount ?: -1.0, 0.0)
        assertEquals(false, notSelected?.bool("selected"))

        assertEquals("Bike Rated by Women", Parsers.parse(Parsers.RAPIDO_FARE, "Bike Rated by Women ride. Estimated fare ₹95Selected.")?.text("category"))
        assertNull(Parsers.parse(Parsers.RAPIDO_FARE, "Auto ride. Estimated fare ₹240."))
    }

    @Test
    fun rapidoDropFieldParsesTheDestination() {
        val result = Parsers.parse(Parsers.RAPIDO_DROP_FIELD, "Drop Location is CMBT. Double tap to change")
        assertEquals("CMBT", result?.text("v"))
        assertNull(Parsers.parse(Parsers.RAPIDO_DROP_FIELD, "Drop Location is CMBT"))
    }

    @Test
    fun mapsModeTabParsesMinuteAndHourDurations() {
        val min = Parsers.parse(Parsers.MAPS_MODE_TAB, "Drive mode: 34 min")
        assertEquals("Drive", min?.text("mode"))
        assertEquals(34, min?.duration("dur")?.minutes)

        val twoWheeler = Parsers.parse(Parsers.MAPS_MODE_TAB, "Two-wheeler mode: 30 min")
        assertEquals(30, twoWheeler?.duration("dur")?.minutes)

        val hours = Parsers.parse(Parsers.MAPS_MODE_TAB, "Walk mode: 2 hr 53")
        assertEquals("Walk", hours?.text("mode"))
        assertEquals(173, hours?.duration("dur")?.minutes)

        val hourOnly = Parsers.parse(Parsers.MAPS_MODE_TAB, "Public transport mode: 1 hour 5 mins")
        assertEquals(65, hourOnly?.duration("dur")?.minutes)

        val plainHours = Parsers.parse(Parsers.MAPS_MODE_TAB, "Transit mode: 2 hours")
        assertEquals(120, plainHours?.duration("dur")?.minutes)

        assertNull(Parsers.parse(Parsers.MAPS_MODE_TAB, "Drive"))
        assertEquals(34, Parsers.durationMinutes("34 min"))
        assertEquals(0, 0)
        assertNull(Parsers.durationMinutes("soon"))
    }

    @Test
    fun tasksChipParsesListAndActiveCount() {
        val numbered = Parsers.parse(Parsers.TASKS_CHIP, "Groceries, 3 active tasks")
        assertEquals("Groceries", numbered?.text("list"))
        assertEquals(3L, numbered?.int("n"))
        assertEquals(1L, Parsers.parse(Parsers.TASKS_CHIP, "Work, One active task")?.int("n"))
        assertEquals(0L, Parsers.parse(Parsers.TASKS_CHIP, "Reading, No active tasks")?.int("n"))
        val plain = Parsers.parse(Parsers.TASKS_CHIP, "Errands")
        assertEquals("Errands", plain?.text("list"))
        assertNull(plain?.rawText("n"))
    }

    @Test
    fun youtubeRowParsesVerifiedUnverifiedAndOfficialArtistChannel() {
        val verified = Parsers.parse(
            Parsers.YOUTUBE_ROW,
            "Coconut Harvest – 12:30 – – Farm Life, verified - 1.2M views - 2 weeks ago – play video",
        )
        assertEquals("Coconut Harvest", verified?.text("title"))
        assertEquals(12 * 60 + 30, verified?.duration("duration")?.minutes)
        assertEquals("Farm Life", verified?.text("channel"))
        assertEquals("verified", verified?.rawText("suffix"))

        val unverified = Parsers.parse(
            Parsers.YOUTUBE_ROW,
            "Morning Market – 4:05 – – Village Diaries - 90K views - 3 days ago – play video",
        )
        assertEquals("Village Diaries", unverified?.text("channel"))
        assertNull(unverified?.rawText("suffix"))

        val artist = Parsers.parse(
            Parsers.YOUTUBE_ROW,
            "Live Concert – 1:02:40 – – Stage Band, Official Artist Channel - 12,345,678 views - 1 year ago – play video",
        )
        assertEquals(62, artist?.duration("duration")?.minutes)
        assertEquals("Stage Band", artist?.text("channel"))
        assertEquals("Official Artist Channel", artist?.rawText("suffix"))
        assertEquals("12,345,678 views", artist?.rawText("views"))
    }

    @Test
    fun youtubeShortRowAndSkipHelpers() {
        val short = Parsers.parse(Parsers.YOUTUBE_ROW, "Kitchen Trick – 0:45 – – Cook Fast - 12K views - 1 day ago – play Short")
        assertEquals("Kitchen Trick", short?.text("title"))
        assertEquals(45, short?.duration("duration")?.minutes)
        assertEquals("play Short", short?.text("kind"))
        assertTrue(ScreenParsers.isShortRow("Kitchen Trick – 0:45 – – Cook Fast - 12K views - 1 day ago – play Short"))
        assertTrue(ScreenParsers.isShortRow("History clip – play Short"))
        assertTrue(ScreenParsers.isYoutubeAd("Ad · Buy now – 0:30 – – Brand - 1K views - today – play video"))
        assertTrue(ScreenParsers.isYoutubeAd("Sponsored"))
        assertTrue(ScreenParsers.isChannelCard("Farm Life 120K subscribers"))
        assertTrue(ScreenParsers.isChannelCard("Go to channel Farm Life"))
        assertFalse(ScreenParsers.isYoutubeAd("Coconut Harvest – 12:30 – – Farm Life, verified - 1.2M views - 2 weeks ago – play video"))
    }

    @Test
    fun historyRailAndFeedRowsAreReadFromNodes() {
        val feed = ScreenParsers.parseYoutubeRow(
            node(desc = "Coconut Harvest – 12:30 – – Farm Life, verified - 1.2M views - 2 weeks ago – play video"),
        )
        assertEquals("Coconut Harvest", feed?.title)
        assertTrue(feed?.verified == true)
        assertFalse(feed?.isShort == true)

        val history = ScreenParsers.parseYoutubeRow(node(desc = "History clip – play Short"))
        assertEquals("History clip", history?.title)
        assertTrue(history?.isShort == true)
        assertEquals("play Short", history?.kind)

        assertNull(ScreenParsers.parseYoutubeRow(node(desc = "Farm Life 120K subscribers")))
        assertNull(ScreenParsers.parseYoutubeRow(node(desc = "Sponsored")))
    }

    @Test
    fun whatsappStatusSetsAndPendingIsAwaitedNotFailed() {
        assertEquals(WhatsAppStatusValue.SENT, ScreenParsers.whatsappStatus("Sent"))
        assertEquals(WhatsAppStatusValue.DELIVERED, ScreenParsers.whatsappStatus("Delivered"))
        assertEquals(WhatsAppStatusValue.READ, ScreenParsers.whatsappStatus("Read"))
        assertEquals(WhatsAppStatusValue.UNKNOWN, ScreenParsers.whatsappStatus("Played"))
        assertEquals(WhatsAppDeliveryOutcome.AWAIT_MORE, ScreenParsers.whatsappDelivery(WhatsAppStatusValue.SENT))
        assertEquals(WhatsAppDeliveryOutcome.DELIVERED_OR_READ, ScreenParsers.whatsappDelivery(WhatsAppStatusValue.DELIVERED))
        assertEquals(WhatsAppDeliveryOutcome.DELIVERED_OR_READ, ScreenParsers.whatsappDelivery(WhatsAppStatusValue.READ))
        assertEquals(WhatsAppDeliveryOutcome.FAILED, ScreenParsers.whatsappDelivery(WhatsAppStatusValue.UNKNOWN))
        assertEquals("Read", Parsers.parse(Parsers.WHATSAPP_STATUS, "Read")?.text("status"))
    }

    @Test
    fun clockAlarmReadsDigitalClockAndOnoffChecked() {
        val snap = SnapshotFixtures.snapshot(
            listOf(
                SnapshotFixtures.node(key = 1, viewId = "com.android.deskclock:id/alarm_card"),
                SnapshotFixtures.node(key = 2, parent = 1, viewId = "com.android.deskclock:id/digital_clock", text = "07:30"),
                SnapshotFixtures.node(key = 3, parent = 1, viewId = "com.android.deskclock:id/onoff", flags = SnapshotFixtures.baseFlags.copy(checkable = true, checked = true)),
                SnapshotFixtures.node(key = 4, viewId = "com.android.deskclock:id/alarm_card"),
                SnapshotFixtures.node(key = 5, parent = 4, viewId = "com.android.deskclock:id/digital_clock", text = "21:00"),
                SnapshotFixtures.node(key = 6, parent = 4, viewId = "com.android.deskclock:id/onoff", flags = SnapshotFixtures.baseFlags.copy(checkable = true, checked = false)),
            ),
        )
        val alarms = ScreenParsers.clockAlarms(snap)
        assertEquals(listOf(ClockAlarm("07:30", true), ClockAlarm("21:00", false)), alarms)
    }

    @Test
    fun unknownParserIdReturnsNull() {
        assertNull(Parsers.parse("no_such_parser", "anything"))
        assertTrue(Parsers.ids().contains(Parsers.RAPIDO_FARE))
        assertNull(Parsers.specOf(Parsers.MAPS_MODE_TAB)?.types?.get("nope"))
    }

    private fun node(desc: String) = SnapshotFixtures.node(key = 1, desc = desc, text = "")
}
