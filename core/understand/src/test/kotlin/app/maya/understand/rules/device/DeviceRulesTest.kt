package app.maya.understand.rules.device

import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LabelledIntent
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.understand.rules.RuleTestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** U1–U4 device acceptance of base design §11.2: "awaaz kam karo", PAGE values, reads never send. */
class DeviceRulesTest {
    private fun labels(text: String, lang: Lang = Lang.EN): List<LabelledIntent> =
        RuleTestSupport.labels(text, lang)

    @Test
    fun awaazKamKaroIsVolumeDirection() {
        val text = "awaaz kam karo"
        val label = labels(text, Lang.HI).single()
        assertEquals(IntentId.VOLUME, label.intent)
        assertEquals("kam", label.spans.getValue(Slot.DIRECTION).substringOf(text))
    }

    @Test
    fun volumeTanglishKeepsDirectionSpan() {
        val text = "volume konjam kammi pannu"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.VOLUME, label.intent)
        assertEquals("kammi", label.spans.getValue(Slot.DIRECTION).substringOf(text))
    }

    @Test
    fun torchOnTamilIsTorchWithDirection() {
        val text = "டார்ச் ஏத்து"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.TORCH, label.intent)
        assertEquals("ஏத்து", label.spans.getValue(Slot.DIRECTION).substringOf(text))
    }

    @Test
    fun pauseTheMusicIsMediaTransport() {
        val label = labels("pause the music").single()
        assertEquals(IntentId.MEDIA_TRANSPORT, label.intent)
    }

    @Test
    fun infoReadsAreTimeDateBatteryHelp() {
        assertEquals(IntentId.TIME, labels("what's the time?").single().intent)
        assertEquals(IntentId.BATTERY, labels("battery evlo irukku?", Lang.TA).single().intent)
        assertEquals(IntentId.HELP_QUERY, labels("tum kya kar sakte ho", Lang.HI).single().intent)
    }

    @Test
    fun settingsPageValuesComeFromTheClosedEnum() {
        assertEquals(SettingsPage.BATTERY_SAVER, pageOf("open battery settings"))
        assertEquals(SettingsPage.WIFI, pageOf("open wifi settings"))
        assertEquals(SettingsPage.BLUETOOTH, pageOf("open Bluetooth settings"))
        assertEquals(SettingsPage.LOCATION, pageOf("open location settings"))
        assertEquals(SettingsPage.SOUND, pageOf("open sound settings"))
        assertEquals(SettingsPage.DISPLAY, pageOf("open display settings"))
        assertEquals(SettingsPage.LANGUAGE, pageOf("open language settings"))
        assertEquals(SettingsPage.SECURITY, pageOf("open security settings"))
        assertEquals(SettingsPage.HOTSPOT, pageOf("open hotspot settings"))
        assertEquals(SettingsPage.DATE, pageOf("open date settings"))
        assertEquals(SettingsPage.ACCESSIBILITY, pageOf("open accessibility settings"))
        assertEquals(SettingsPage.APPS, pageOf("open apps settings"))
    }

    @Test
    fun unknownSettingsPageAbstains() {
        assertTrue(labels("open the quantum settings page").isEmpty())
    }

    @Test
    fun openAndCloseAppCarryAppSpan() {
        val open = labels("open Settings").single()
        assertEquals(IntentId.OPEN_APP, open.intent)
        assertEquals("Settings", open.spans.getValue(Slot.APP).substringOf("open Settings"))
        val close = labels("close YouTube").single()
        assertEquals(IntentId.CLOSE_APP, close.intent)
        assertEquals("YouTube", close.spans.getValue(Slot.APP).substringOf("close YouTube"))
    }

    @Test
    fun readQueriesNeverSend() {
        val readQueries = listOf(
            "what's the time?", "battery evlo irukku?", "tum kya kar sakte ho", "open battery settings",
        )
        for (text in readQueries) {
            labels(text).forEach { label ->
                assertNotEquals("$text must not send", IntentId.MESSAGE_SEND, label.intent)
                assertNotEquals("$text must not call", IntentId.CALL, label.intent)
            }
        }
    }

    @Test
    fun pageSpanIsThePageWord() {
        val text = "open battery settings"
        val label = labels(text).single()
        assertEquals(IntentId.SETTINGS_PAGE, label.intent)
        assertEquals("battery", label.spans.getValue(Slot.PAGE).substringOf(text))
    }

    private fun pageOf(text: String): SettingsPage {
        val label = labels(text).single()
        assertEquals(IntentId.SETTINGS_PAGE, label.intent)
        val raw = label.spans.getValue(Slot.PAGE).substringOf(text)
        return PAGE[raw.lowercase()] ?: error("unknown page word: $raw")
    }

    private val PAGE = mapOf(
        "battery" to SettingsPage.BATTERY_SAVER, "saver" to SettingsPage.BATTERY_SAVER,
        "location" to SettingsPage.LOCATION, "gps" to SettingsPage.LOCATION,
        "apps" to SettingsPage.APPS, "wifi" to SettingsPage.WIFI, "vaifai" to SettingsPage.WIFI,
        "bluetooth" to SettingsPage.BLUETOOTH, "display" to SettingsPage.DISPLAY,
        "screen" to SettingsPage.DISPLAY, "language" to SettingsPage.LANGUAGE,
        "security" to SettingsPage.SECURITY, "hotspot" to SettingsPage.HOTSPOT,
        "sound" to SettingsPage.SOUND, "date" to SettingsPage.DATE,
        "accessibility" to SettingsPage.ACCESSIBILITY,
    )
}
