package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
