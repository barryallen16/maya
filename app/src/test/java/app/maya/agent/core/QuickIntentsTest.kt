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
    fun matchesRelativeAlarmWithinBounds() {
        assertEquals(QuickCommand.SetAlarmIn(1800), QuickIntents.match("alarm in 30 minutes"))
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
    fun matchesTimeAndDateQuestions() {
        assertEquals(QuickCommand.TellTime(date = false), QuickIntents.match("what time is it"))
        assertEquals(QuickCommand.TellTime(date = false), QuickIntents.match("ippo mani enna"))
        assertEquals(QuickCommand.TellTime(date = false), QuickIntents.match("kya time hai"))
        assertEquals(QuickCommand.TellTime(date = true), QuickIntents.match("what is today's date"))
        assertEquals(QuickCommand.TellTime(date = true), QuickIntents.match("innaikku enna thethi"))
    }

    @Test
    fun matchesMediaControlsAndSkipsNamedSongRequests() {
        assertEquals(QuickCommand.Media("next"), QuickIntents.match("next song"))
        assertEquals(QuickCommand.Media("next"), QuickIntents.match("skip"))
        assertEquals(QuickCommand.Media("previous"), QuickIntents.match("previous song"))
        assertEquals(QuickCommand.Media("pause"), QuickIntents.match("pause"))
        assertEquals(QuickCommand.Media("play"), QuickIntents.match("resume"))
        assertNull(QuickIntents.match("play anirudh songs"))
    }

    @Test
    fun matchesVolumeCommands() {
        assertEquals(QuickCommand.Volume("up"), QuickIntents.match("volume up"))
        assertEquals(QuickCommand.Volume("down"), QuickIntents.match("sound kammi pannu"))
        assertEquals(QuickCommand.Volume("mute"), QuickIntents.match("mute"))
        assertEquals(QuickCommand.Volume("unmute"), QuickIntents.match("unmute"))
        assertEquals(QuickCommand.Volume("max"), QuickIntents.match("full volume"))
    }

    @Test
    fun matchesTorchCommands() {
        assertEquals(QuickCommand.Torch(true), QuickIntents.match("turn on the torch"))
        assertEquals(QuickCommand.Torch(false), QuickIntents.match("flashlight off pannu"))
    }

    @Test
    fun matchesNavigateAndRejectsBlockedVerbInPlace() {
        assertEquals(QuickCommand.Navigate("marina beach"), QuickIntents.match("navigate to Marina Beach"))
        assertEquals(QuickCommand.Navigate("t nagar"), QuickIntents.match("T Nagar-ku vazhi kaattu"))
        assertNull(QuickIntents.match("navigate to search mall"))
        assertNull(QuickIntents.match("navigate to Marina Beach and play music"))
    }

    @Test
    fun matchesArithmeticAndRejectsDivideByZero() {
        assertEquals(QuickCommand.Answer("25 into 4, விடை 100."), QuickIntents.match("25 times 4"))
        assertEquals(QuickCommand.Answer("10 plus 5, விடை 15."), QuickIntents.match("10 plus 5"))
        assertNull(QuickIntents.match("100 divided by 0"))
    }
}
