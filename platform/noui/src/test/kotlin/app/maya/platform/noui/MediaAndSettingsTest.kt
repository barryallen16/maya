package app.maya.platform.noui

import app.maya.contracts.Arg
import app.maya.contracts.ContentMode
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Provenance
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.SettingsPage
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Value
import app.maya.orchestrator.router.NoUiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAndSettingsTest {
    private fun resolved(intent: IntentId, args: Map<Slot, Value>): ResolvedIntent = ResolvedIntent(
        intent = intent,
        args = args.mapValues { Arg(it.value, Provenance.FromSpan(Span(0, 1))) },
        label = LabelledIntent(
            intent = intent,
            negated = false,
            spans = emptyMap(),
            contentMode = ContentMode.NONE,
            rephrase = null,
            namedEntities = emptyMap(),
            source = LabelSource.RULE,
            confidence = 1f,
            order = 0,
        ),
        needsGps = false,
    )

    @Test
    fun torchDirectionReadsTextWordsFromTheClosedRules() {
        assertEquals(true, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Text("on")))))
        assertEquals(true, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Text("EETTU")))))
        assertEquals(false, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Text("off")))))
        assertEquals(false, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Text("stop")))))
        assertNull(torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Text("dim")))))
        assertNull(torchOn(resolved(IntentId.TORCH, emptyMap())))
    }

    @Test
    fun torchDirectionHonoursAFlagAndIgnoresOtherValues() {
        assertEquals(true, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Flag(true)))))
        assertEquals(false, torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Flag(false)))))
        assertNull(torchOn(resolved(IntentId.TORCH, mapOf(Slot.DIRECTION to Value.Level(50)))))
    }

    @Test
    fun settingsPageReadsATypedPageOrASpokenAlias() {
        assertEquals(SettingsPage.WIFI, settingsPageOf(resolved(IntentId.SETTINGS_PAGE, mapOf(Slot.PAGE to Value.Page(SettingsPage.WIFI)))))
        assertEquals(SettingsPage.BATTERY_SAVER, settingsPageOf(resolved(IntentId.SETTINGS_PAGE, mapOf(Slot.PAGE to Value.Text("battery")))))
        assertEquals(SettingsPage.LOCATION, settingsPageOf(resolved(IntentId.SETTINGS_PAGE, mapOf(Slot.PAGE to Value.Text(" GPS ")))))
        assertNull(settingsPageOf(resolved(IntentId.SETTINGS_PAGE, mapOf(Slot.PAGE to Value.Text("quantum")))))
        assertNull(settingsPageOf(resolved(IntentId.SETTINGS_PAGE, emptyMap())))
    }

    @Test
    fun everySettingsPageHasAnAndroidSettingsAction() {
        for (page in SettingsPage.entries) {
            assertTrue(SettingsPages.action(page).startsWith("android.settings."))
            assertTrue(SettingsPages.label(page).isNotBlank())
        }
        assertEquals("android.settings.WIFI_SETTINGS", SettingsPages.action(SettingsPage.WIFI))
    }

    @Test
    fun unsupportedIntentNamesOnlyItsClosedIntentId() {
        val result = unsupported(IntentId.VOLUME)
        assertTrue(result is NoUiResult.Failed)
        val failed = result as NoUiResult.Failed
        assertEquals(FailReason.PRECONDITION, failed.reason)
        assertTrue(failed.screenRestored)
        assertEquals(NoUiLines.FAILED, failed.line.id)
        assertEquals("volume", (failed.line.args["Name"] as app.maya.contracts.LineArg.Name).s)
    }
}
