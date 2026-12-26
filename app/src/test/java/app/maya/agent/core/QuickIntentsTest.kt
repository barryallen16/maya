package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickIntentsTest {
    @Test
    fun matchesTimerInSecondsAndMinutes() {
        assertEquals(QuickCommand.SetTimer(300), QuickIntents.match("set timer for 5 minutes"))
        assertEquals(QuickCommand.SetTimer(30), QuickIntents.match("30 sec timer"))
        assertEquals(QuickCommand.SetTimer(3600), QuickIntents.match("set a timer for 1 hour"))
    }

    @Test
    fun matchesAlarmWithMeridiem() {
        assertEquals(QuickCommand.SetAlarm(7, 30), QuickIntents.match("set alarm for 7:30 am"))
        assertEquals(QuickCommand.SetAlarm(18, 0), QuickIntents.match("alarm at 6 pm"))
    }

    @Test
    fun matchesAlarmWithDottedAndSpacedTimes() {
        // B1-T1, B1-T2, B1-T3, B1-T4
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("set an alarm for 7:30 p.m"))
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("set alarm at 7.30 pm"))
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("alarm 7 30 pm"))
        assertEquals(QuickCommand.SetAlarm(6, 0), QuickIntents.match("set an alarm for 6 a.m."))
    }

    @Test
    fun handlesNoonAndMidnightMeridiem() {
        // B1-T5
        assertEquals(QuickCommand.SetAlarm(0, 0), QuickIntents.match("alarm at 12 am"))
        assertEquals(QuickCommand.SetAlarm(12, 0), QuickIntents.match("alarm at 12 pm"))
    }

    @Test
    fun asksClarificationForRelativeAlarm() {
        // B1-T6 (Q3)
        val cmd = QuickIntents.match("set an alarm in 10 minutes")
        assertFalse(cmd is QuickCommand.SetAlarm)
        assertFalse(cmd is QuickCommand.SetTimer)
        assertTrue("expected Ask but was $cmd", cmd is QuickCommand.Ask)
        assertTrue((cmd as QuickCommand.Ask).question.isNotBlank())
    }

    @Test
    fun sumsCompoundTimerDurations() {
        // B1-T7, B1-T8, B1-T9
        assertEquals(QuickCommand.SetTimer(5400), QuickIntents.match("set a timer for 1 hour 30 minutes"))
        assertEquals(QuickCommand.SetTimer(5400), QuickIntents.match("timer 1.5 hours"))
        assertEquals(QuickCommand.SetTimer(90), QuickIntents.match("set a timer for 90 seconds"))
    }

    @Test
    fun rejectsOutOfRangeAlarmTime() {
        // B1-T10
        assertNull(QuickIntents.match("alarm at 25:00"))
    }

    @Test
    fun skipsTimerAndAlarmFastPathOnConjunction() {
        // B2-T1, B2-T2
        assertNull(QuickIntents.match("set timer 5 minutes and message amma"))
        assertNull(QuickIntents.match("set an alarm for 7 am then open whatsapp"))
        assertNull(QuickIntents.match("set a timer for 5 minutes also open spotify"))
        assertNull(QuickIntents.match("set an alarm for 8 am after that open whatsapp"))
        assertNull(QuickIntents.match("set a 2 min timer then open whatsapp"))
    }

    @Test
    fun keepsTimerAndAlarmWithoutConjunction() {
        // B2-T3, B2-T4
        assertEquals(QuickCommand.SetAlarm(7, 0), QuickIntents.match("turn on an alarm for 7 am"))
        assertEquals(QuickCommand.SetTimer(300), QuickIntents.match("set a timer for 5 minutes"))
        assertEquals(QuickCommand.SetAlarm(18, 0), QuickIntents.match("alarm at 6 pm"))
    }

    @Test
    fun matchesSingleSettingsIntentAndSkipsMultiStep() {
        assertEquals(
            QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings"),
            QuickIntents.match("open wifi"),
        )
        assertEquals(
            QuickCommand.OpenSettings("android.settings.SETTINGS", "Opened Settings"),
            QuickIntents.match("open Settings"),
        )
        assertNull(QuickIntents.match("open Settings and tap Display"))
        assertNull(QuickIntents.match("connect to Rk-5G wifi"))
    }

    @Test
    fun ignoresSettingsKeywordsInsideLongerSentences() {
        // B3-T1, B3-T3
        assertNull(QuickIntents.match("play music on my bluetooth speaker"))
        assertNull(QuickIntents.match("is my wifi slow"))
        assertNull(QuickIntents.match("change the display brightness"))
        assertNull(QuickIntents.match("open wifi and check speed"))
    }

    @Test
    fun matchesOnlyShortSettingsPhrases() {
        // B3-T2
        val wifi = QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings")
        val bluetooth = QuickCommand.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Opened Bluetooth settings")
        val display = QuickCommand.OpenSettings("android.settings.DISPLAY_SETTINGS", "Opened Display settings")
        assertEquals(wifi, QuickIntents.match("wifi"))
        assertEquals(wifi, QuickIntents.match("open wifi"))
        assertEquals(wifi, QuickIntents.match("wifi settings"))
        assertEquals(bluetooth, QuickIntents.match("open the bluetooth settings"))
        assertEquals(wifi, QuickIntents.match("go to the wi-fi settings"))
        assertEquals(display, QuickIntents.match("show brightness"))
        assertEquals(display, QuickIntents.match("display settings"))
    }

    @Test
    fun excludesEmailIntentsFromTrustedContactWhatsAppRouting() {
        // B3-T4
        val apps = listOf(
            AppEntry("WhatsApp", "com.whatsapp", "Main"),
            AppEntry("Gmail", "com.google.android.gm", "MainActivity"),
        )
        val emailAmma = AppMatcher.findTargetApp("email amma", apps, setOf("Amma"))
        assertTrue(emailAmma == null || emailAmma.label == "Gmail")
        assertNull(AppMatcher.findTargetApp("mail amma", apps, setOf("Amma")))
        assertEquals(
            "com.google.android.gm",
            AppMatcher.findTargetApp("send an email to amma using gmail", apps, setOf("Amma"))?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("message amma", apps, setOf("Amma"))?.packageName,
        )
    }

    @Test
    fun prefersAppAfterOpenOnInUsingOverEarlierMention() {
        // B3-T5, B3-T6
        val apps = listOf(
            AppEntry("Spotify", "com.spotify.music", "MainActivity"),
            AppEntry("YouTube", "com.google.android.youtube", "MainActivity"),
        )
        assertEquals(
            "com.google.android.youtube",
            AppMatcher.findTargetApp("search spotify on youtube", apps)?.packageName,
        )
        assertEquals(
            "com.spotify.music",
            AppMatcher.findTargetApp("play despacito on spotify", apps)?.packageName,
        )
        assertEquals(
            "com.spotify.music",
            AppMatcher.findTargetApp("watch youtube using spotify", apps)?.packageName,
        )
        assertEquals(
            "com.spotify.music",
            AppMatcher.findTargetApp("spotify and youtube", apps)?.packageName,
        )
    }

    @Test
    fun prefersLongerLabelWhenPrepositionAndMentionTie() {
        // B3-T7
        val apps = listOf(
            AppEntry("YouTube", "com.google.android.youtube", "MainActivity"),
            AppEntry("YouTube Music", "com.google.android.apps.youtube.music", "MainActivity"),
        )
        assertEquals(
            "com.google.android.apps.youtube.music",
            AppMatcher.findTargetApp("open youtube music", apps)?.packageName,
        )
        assertEquals(
            "com.google.android.apps.youtube.music",
            AppMatcher.findTargetApp("youtube music", apps)?.packageName,
        )
        assertEquals(
            "com.google.android.youtube",
            AppMatcher.findTargetApp("open youtube", apps)?.packageName,
        )
    }

    @Test
    fun matchesSpecificAppOverGenericMessagesLabel() {
        val apps = listOf(
            AppEntry("Messages", "com.android.mms", "MmsActivity"),
            AppEntry("WhatsApp", "com.whatsapp", "Main"),
            AppEntry("Instagram", "com.instagram.android", "MainTab"),
            AppEntry("Maya", "app.maya.agent", "MainActivity"),
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("Send a message to Vikram on WhatsApp, and it will say Hi.", apps)?.packageName,
        )
        assertEquals(
            "com.instagram.android",
            AppMatcher.findTargetApp("Open Instagram and see my unread messages.", apps)?.packageName,
        )
        assertEquals(
            "com.android.mms",
            AppMatcher.findTargetApp("Open Messages and check SMS", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("Message Vikram hi", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("Read my unread messages", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("Vikram, what work is there now?", apps, setOf("Vikram"))?.packageName,
        )
        assertNull(AppMatcher.findTargetApp("Call Vikram", apps, setOf("Vikram")))
        assertNull(AppMatcher.findTargetApp("Open Maya", apps))
    }

    @Test
    fun filtersNoiseAndAcceptsRealCommands() {
        assertFalse(AppMatcher.isUsableCommand(""))
        assertFalse(AppMatcher.isUsableCommand("   "))
        assertFalse(AppMatcher.isUsableCommand("2."))
        assertFalse(AppMatcher.isUsableCommand("hm"))
        assertFalse(AppMatcher.isUsableCommand("abcd"))
        assertTrue(AppMatcher.isUsableCommand("30 sec timer"))
        assertTrue(AppMatcher.isUsableCommand("Settings"))
        assertTrue(AppMatcher.isUsableCommand("Play VJ Siddhu Vlogs"))
    }
}
