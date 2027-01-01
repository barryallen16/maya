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
        assertEquals(QuickCommand.SetTimer(5400), QuickIntents.match("set a timer for 1 hour 30 minutes"))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("Set timer for 25 minutes."))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("Set timer for 25 minutes"))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("25 minute timer"))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("25-minute timer"))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("set a 25 min timer"))
        assertEquals(QuickCommand.SetTimer(1500), QuickIntents.match("timer for 25 minutes"))
        assertEquals(QuickCommand.SetTimer(300), QuickIntents.match("5-min timer"))
        assertNull(QuickIntents.match("cancel the 10 minute timer"))
    }

    @Test
    fun matchesAlarmWithMeridiem() {
        assertEquals(QuickCommand.SetAlarm(7, 30), QuickIntents.match("set alarm for 7:30 am"))
        assertEquals(QuickCommand.SetAlarm(18, 0), QuickIntents.match("alarm at 6 pm"))
        assertNull(QuickIntents.match("cancel the alarm at 7 am"))
        assertEquals(QuickCommand.SetAlarmIn(300), QuickIntents.match("set an alarm in 5 minutes"))
        assertEquals(QuickCommand.SetAlarmIn(300), QuickIntents.match("set an alarm in 5-minutes"))
        assertNull(QuickIntents.match("message Ravi that the alarm went off at 3"))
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
        assertNull(QuickIntents.match("message Priya the bluetooth speaker is ready"))
        assertNull(QuickIntents.match("search YouTube for wifi router reviews"))
    }

    @Test
    fun matchesSpecificAppOverGenericMessagesLabel() {
        val apps = listOf(
            AppEntry("Messages", "com.android.mms", "MmsActivity"),
            AppEntry("Phone", "com.oneplus.dialer", "Dialer"),
            AppEntry("Files", "com.google.android.apps.nbu.files", "Home"),
            AppEntry("Camera", "com.oneplus.camera", "Camera"),
            AppEntry("WhatsApp", "com.whatsapp", "Main"),
            AppEntry("Instagram", "com.instagram.android", "MainTab"),
            AppEntry("Maya", "app.maya.agent", "MainActivity"),
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("Send a message to Vikram on WhatsApp, and it will say Hi.", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("message amma to bring the phone", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("message amma the photos are in files", apps)?.packageName,
        )
        assertEquals(
            "com.whatsapp",
            AppMatcher.findTargetApp("message amma about the camera", apps)?.packageName,
        )
        assertEquals(
            "com.oneplus.camera",
            AppMatcher.findTargetApp("open camera", apps)?.packageName,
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

    @Test
    fun detectsOnlyIndicScriptForTranslation() {
        assertFalse(QuickIntents.needsIndicTranslation("Open \u2018PhonePe\u2019\u2026"))
        assertFalse(QuickIntents.needsIndicTranslation("set timer for 2 min"))
        assertTrue(QuickIntents.needsIndicTranslation("டைமர் வை"))
        assertTrue(QuickIntents.needsIndicTranslation("अलार्म लगाओ"))
        assertTrue(QuickIntents.needsIndicTranslation("టైమర్ పెట్టు"))
    }

    @Test
    fun excludesEmailIntentsAndPrefersPrepositionOrLongerAppLabel() {
        val apps = listOf(
            AppEntry("WhatsApp", "com.whatsapp", "Main"),
            AppEntry("Gmail", "com.google.android.gm", "MainActivity"),
            AppEntry("Spotify", "com.spotify.music", "MainActivity"),
            AppEntry("YouTube", "com.google.android.youtube", "MainActivity"),
            AppEntry("YouTube Music", "com.google.android.apps.youtube.music", "MainActivity"),
        )
        assertNull(AppMatcher.findTargetApp("mail amma", apps, setOf("Amma")))
        assertEquals(
            "com.google.android.gm",
            AppMatcher.findTargetApp("send an email to amma using gmail", apps, setOf("Amma"))?.packageName,
        )
        assertEquals(
            "com.google.android.youtube",
            AppMatcher.findTargetApp("search spotify on youtube", apps)?.packageName,
        )
        assertEquals(
            "com.spotify.music",
            AppMatcher.findTargetApp("watch youtube using spotify", apps)?.packageName,
        )
        assertEquals(
            "com.spotify.music",
            AppMatcher.findTargetApp("spotify and youtube", apps)?.packageName,
        )
        assertEquals(
            "com.google.android.apps.youtube.music",
            AppMatcher.findTargetApp("open youtube music", apps)?.packageName,
        )
        assertEquals(
            "com.google.android.youtube",
            AppMatcher.findTargetApp("open youtube", apps)?.packageName,
        )
    }
    @Test
    fun matchesSpokenTimeFormats() {
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("set an alarm for 7:30 p.m"))
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("alarm at 7.30 pm"))
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("Set alarm for 7 30 PM."))
        assertEquals(QuickCommand.SetAlarm(6, 0), QuickIntents.match("set an alarm for 6 a.m."))
        assertEquals(QuickCommand.SetAlarm(7, 30), QuickIntents.match("alarm for 7.30"))
        assertEquals(QuickCommand.SetAlarm(6, 15), QuickIntents.match("wake me up at 6:15 am"))
        assertEquals(QuickCommand.SetAlarm(7, 0), QuickIntents.match("Hey Maya, set an alarm for 7 am please"))
    }

    @Test
    fun relativeAlarmsAreWorkedOutFromNow() {
        assertEquals(QuickCommand.SetAlarmIn(600), QuickIntents.match("alarm in 10 minutes"))
        assertEquals(QuickCommand.SetAlarmIn(600), QuickIntents.match("set an alarm for 10 minutes"))
        assertEquals(QuickCommand.SetAlarmIn(5400), QuickIntents.match("wake me up in 1 hour 30 minutes"))
        assertEquals(QuickCommand.SetAlarmIn(1800), QuickIntents.match("set alarm after half an hour"))
        assertEquals(QuickCommand.SetAlarmIn(3600), QuickIntents.match("alarm in an hour"))
        assertNull(QuickIntents.match("alarm in 10 seconds"))
        assertNull(QuickIntents.match("alarm in the kitchen"))
    }

    @Test
    fun timerAcceptsDecimalsAndSpokenAmounts() {
        assertEquals(QuickCommand.SetTimer(5400), QuickIntents.match("timer 1.5 hours"))
        assertEquals(QuickCommand.SetTimer(1800), QuickIntents.match("set a timer for half an hour"))
        assertEquals(QuickCommand.SetTimer(60), QuickIntents.match("set a timer for a minute"))
        assertEquals(QuickCommand.SetTimer(300), QuickIntents.match("start a timer of 5 minutes."))
    }

    @Test
    fun neverSetsAnAlarmOrTimerForOtherRequests() {
        listOf(
            "delete the alarm at 7 am",
            "cancel alarm at 7 am",
            "remove the alarm at 6 am",
            "turn off the alarm at 7 am",
            "message amma that my alarm is at 7 am",
            "tell amma the alarm is at 6 am",
            "change my alarm to 7 am",
            "play 10 minute timer video on youtube",
            "search for 5 minute timer",
            "set a timer for 5 minutes in the kitchen",
            "what time is my alarm",
            "i am late",
        ).forEach { assertNull(it, QuickIntents.match(it)) }
    }
    @Test
    fun answersTimeAndDateQuestionsLocally() {
        listOf("what time is it", "What's the time?", "time enna", "ippo mani enna", "mani evlo", "tell me the time", "kya time hai", "Hey Maya, what time is it")
            .forEach { assertEquals(it, QuickCommand.TellTime(date = false), QuickIntents.match(it)) }
        listOf("what's the date today", "what day is it", "innaikku enna date", "date enna", "aaj kya date hai")
            .forEach { assertEquals(it, QuickCommand.TellTime(date = true), QuickIntents.match(it)) }
        assertNull(QuickIntents.match("tell amma the time"))
        assertNull(QuickIntents.match("what time is the match"))
        assertNull(QuickIntents.match("message jaya what time is it"))
    }
    @Test
    fun deviceControlsNeedNoModel() {
        mapOf(
            "next song" to QuickCommand.Media("next"), "adutha paatu podu" to QuickCommand.Media("next"),
            "previous song podu" to QuickCommand.Media("previous"), "pause" to QuickCommand.Media("pause"),
            "song-a pause pannu" to QuickCommand.Media("pause"), "resume" to QuickCommand.Media("play"),
            "volume up" to QuickCommand.Volume("up"), "volume kammi pannu" to QuickCommand.Volume("down"),
            "sound kammi pannu" to QuickCommand.Volume("down"), "mute pannu" to QuickCommand.Volume("mute"),
            "full volume vai" to QuickCommand.Volume("max"),
            "my volume down to 50%" to QuickCommand.Volume("set", 50),
            "set volume to 30 percent" to QuickCommand.Volume("set", 30),
            "volume 70%" to QuickCommand.Volume("set", 70),
            "volume half" to QuickCommand.Volume("set", 50),
            "torch on pannu" to QuickCommand.Torch(true),
            "flash light off pannu" to QuickCommand.Torch(false), "turn off the torch" to QuickCommand.Torch(false),
            "navigate to chennai central" to QuickCommand.Navigate("chennai central"),
            "Chennai Central-ku vazhi kaattu" to QuickCommand.Navigate("chennai central"),
        ).forEach { (spoken, expected) -> assertEquals(spoken, expected, QuickIntents.match(spoken)) }
    }

    @Test
    fun simpleArithmeticIsAnsweredLocally() {
        assertEquals(QuickCommand.Answer("2 plus 2, விடை 4."), QuickIntents.match("2 plus 2 evlo"))
        assertEquals(QuickCommand.Answer("12 into 3, விடை 36."), QuickIntents.match("what is 12 into 3"))
        assertEquals(QuickCommand.Answer("10 divided by 4, விடை 2.5."), QuickIntents.match("10 divided by 4"))
        assertNull(QuickIntents.match("10 divided by 0"))
    }

    @Test
    fun deviceRulesDoNotSwallowRealRequests() {
        listOf("play anirudh songs", "play the next episode on netflix", "message amma that the light is off",
            "navigate to the settings and turn on wifi", "next week meeting podu").forEach {
            val m = QuickIntents.match(it)
            assertTrue("$it -> $m", m == null || m is QuickCommand.Navigate && it.startsWith("navigate to the settings").not())
        }
    }

    @Test
    fun tanglishSettingsScreensAreInstant() {
        assertEquals("android.settings.BLUETOOTH_SETTINGS", (QuickIntents.match("bluetooth settings open pannu") as QuickCommand.OpenSettings).action)
        assertEquals("android.settings.WIFI_SETTINGS", (QuickIntents.match("wifi settings kaattu") as QuickCommand.OpenSettings).action)
        assertNull(QuickIntents.match("bluetooth settings open panni headset connect pannu"))
    }

    @Test
    fun matchesRelativeAlarmWithinBounds() {
        assertEquals(QuickCommand.SetAlarmIn(1800), QuickIntents.match("alarm in 30 minutes"))
        assertEquals(QuickCommand.SetAlarmIn(300), QuickIntents.match("wake me up in 5 more minutes"))
        assertEquals(QuickCommand.SetAlarmIn(600), QuickIntents.match("alarm in 10 more mins"))
        assertEquals(QuickCommand.SetAlarmIn(300), QuickIntents.match("5 nimishathula alarm vai"))
        assertEquals(QuickCommand.SetAlarmIn(1800), QuickIntents.match("wake me up in half an hour"))
        assertEquals(QuickCommand.SetAlarmIn(3600), QuickIntents.match("alarm in an hour"))
        assertEquals(QuickCommand.SetAlarmIn(60), QuickIntents.match("alarm in 1 minute"))
        assertEquals(QuickCommand.SetAlarmIn(86400), QuickIntents.match("alarm in 24 hours"))
        assertNull(QuickIntents.match("alarm in 30 seconds"))
        assertNull(QuickIntents.match("alarm in 59 seconds"))
        assertNull(QuickIntents.match("alarm in 25 hours"))
        assertNull(QuickIntents.match("alarm in 86401 seconds"))
    }

    @Test
    fun matchesNavigateAndRejectsBlockedVerbInPlace() {
        assertEquals(QuickCommand.Navigate("marina beach"), QuickIntents.match("navigate to Marina Beach"))
        assertEquals(QuickCommand.Navigate("t nagar"), QuickIntents.match("T Nagar-ku vazhi kaattu"))
        assertNull(QuickIntents.match("navigate to search mall"))
        assertNull(QuickIntents.match("navigate to Marina Beach and play music"))
    }

    @Test
    fun skipsTimerAndAlarmFastPathWhenCommandContinues() {
        assertNull(QuickIntents.match("set timer 5 minutes and message amma"))
        assertNull(QuickIntents.match("set an alarm for 7 am then open whatsapp"))
        assertNull(QuickIntents.match("set a timer for 5 minutes also open spotify"))
        assertNull(QuickIntents.match("set an alarm for 8 am after that open whatsapp"))
        assertNull(QuickIntents.match("set a 2 min timer then open whatsapp"))
    }

    @Test
    fun ignoresSettingsKeywordsInsideLongerSentences() {
        assertNull(QuickIntents.match("play music on my bluetooth speaker"))
        assertNull(QuickIntents.match("is my wifi slow"))
        assertNull(QuickIntents.match("change the display brightness"))
        assertNull(QuickIntents.match("open wifi and check speed"))
    }

    @Test
    fun matchesOnlyShortSettingsPhrases() {
        val wifi = QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings")
        val bluetooth = QuickCommand.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Opened Bluetooth settings")
        val display = QuickCommand.OpenSettings("android.settings.DISPLAY_SETTINGS", "Opened Display settings")
        assertEquals(wifi, QuickIntents.match("wifi"))
        assertEquals(wifi, QuickIntents.match("wifi settings"))
        assertEquals(bluetooth, QuickIntents.match("open the bluetooth settings"))
        assertEquals(wifi, QuickIntents.match("go to the wi-fi settings"))
        assertEquals(display, QuickIntents.match("show brightness"))
        assertEquals(display, QuickIntents.match("display settings"))
    }

    @Test
    fun emailToTrustedContactIsNotRoutedToWhatsApp() {
        val apps = listOf(
            AppEntry("WhatsApp", "com.whatsapp", "Main"),
            AppEntry("Gmail", "com.google.android.gm", "MainActivity"),
        )
        val emailAmma = AppMatcher.findTargetApp("email amma", apps, setOf("Amma"))
        assertTrue("$emailAmma", emailAmma == null || emailAmma.label == "Gmail")
        assertEquals("com.whatsapp", AppMatcher.findTargetApp("message amma", apps, setOf("Amma"))?.packageName)
    }

    @Test
    fun prefersAppAfterPrepositionAndLongerLabelOnTie() {
        val apps = listOf(
            AppEntry("Spotify", "com.spotify.music", "MainActivity"),
            AppEntry("YouTube", "com.google.android.youtube", "MainActivity"),
            AppEntry("YouTube Music", "com.google.android.apps.youtube.music", "MainActivity"),
        )
        assertEquals("com.spotify.music", AppMatcher.findTargetApp("play despacito on spotify", apps)?.packageName)
        assertEquals("com.google.android.apps.youtube.music", AppMatcher.findTargetApp("youtube music", apps)?.packageName)
    }

    @Test
    fun matchesDottedAndSpacedAlarmTimes() {
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("set alarm at 7.30 pm"))
        assertEquals(QuickCommand.SetAlarm(19, 30), QuickIntents.match("alarm 7 30 pm"))
        assertEquals(QuickCommand.SetAlarm(19, 0), QuickIntents.match("set an alarm for 7p.m."))
        assertEquals(QuickCommand.SetAlarm(7, 0), QuickIntents.match("set an alarm for 7a.m."))
        assertEquals(QuickCommand.SetAlarm(19, 0), QuickIntents.match("set an alarm for 7pm"))
        assertEquals(QuickCommand.SetAlarm(19, 0), QuickIntents.match("set an alarm for 7 pm"))
        assertNull(QuickIntents.match("delete the alarm at 7p.m."))
    }

    @Test
    fun handlesNoonAndMidnightMeridiem() {
        assertEquals(QuickCommand.SetAlarm(0, 0), QuickIntents.match("alarm at 12 am"))
        assertEquals(QuickCommand.SetAlarm(12, 0), QuickIntents.match("alarm at 12 pm"))
    }

    @Test
    fun setsTimerGivenInSeconds() {
        assertEquals(QuickCommand.SetTimer(90), QuickIntents.match("set a timer for 90 seconds"))
    }

    @Test
    fun rejectsOutOfRangeAlarmTime() {
        assertNull(QuickIntents.match("alarm at 25:00"))
    }

    @Test
    fun navigateDoesNotSwallowAlsoOrAfterThatFollowUps() {
        assertNull(QuickIntents.match("navigate to chennai also call amma"))
        assertNull(QuickIntents.match("take me to the airport after that call amma"))
    }

    @Test
    fun matchesSnoozeDismissAndShowClockActions() {
        assertEquals(QuickCommand.SnoozeAlarm(null), QuickIntents.match("snooze"))
        assertEquals(QuickCommand.SnoozeAlarm(null), QuickIntents.match("snooze alarm"))
        assertEquals(QuickCommand.SnoozeAlarm(10), QuickIntents.match("snooze alarm for 10 minutes"))
        assertEquals(QuickCommand.SetTimer(300, label = "Wake up"), QuickIntents.match("5 more minutes"))
        assertEquals(QuickCommand.SetTimer(600, label = "Wake up"), QuickIntents.match("let me sleep 10 more minutes"))
        assertEquals(QuickCommand.SnoozeAlarm(5), QuickIntents.match("alarm snooze pannu 5 min"))
        assertEquals(QuickCommand.DismissAlarm, QuickIntents.match("stop the alarm"))
        assertEquals(QuickCommand.DismissAlarm, QuickIntents.match("dismiss the alarm"))
        assertNull(QuickIntents.match("dismiss the alarm for 7 am"))
        assertEquals(QuickCommand.DismissAlarm, QuickIntents.match("alarm off pannu"))
        assertEquals(QuickCommand.DismissTimer, QuickIntents.match("cancel timer"))
        assertNull(QuickIntents.match("cancel timer 5 minutes"))
        assertEquals(QuickCommand.DismissTimer, QuickIntents.match("stop timer"))
        assertEquals(QuickCommand.ShowAlarms, QuickIntents.match("show alarms"))
        assertEquals(QuickCommand.ShowTimers, QuickIntents.match("open timers"))
        assertNull(QuickIntents.match("snooze alarm and open whatsapp"))
        assertNull(QuickIntents.match("stop the alarm then call amma"))
    }
}
