package app.maya.policy.registry

import app.maya.contracts.IntentId
import app.maya.contracts.Risk
import app.maya.contracts.RiskRule
import app.maya.contracts.Slot
import app.maya.policy.PolicyTestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CapabilityRegistryTest {
    private val registry = CapabilityRegistry.loadFromClasspath()

    @Test
    fun loadsAllFiftyThreeRowsFromClasspath() {
        assertEquals(53, IntentId.entries.size)
        assertEquals(53, registry.capabilities.size)
        for (intent in IntentId.entries) {
            assertEquals(intent, registry.capability(intent).intent)
        }
    }

    @Test
    fun unknownIntentRowFailsTheLoad() {
        val json = """{"capabilities":[${row("CALL")},${row("NO_SUCH_INTENT")}]}"""
        val error = runCatching { CapabilityRegistry.parse(json, pagesJson()) }.exceptionOrNull()
        assertTrue("unknown intent must fail", error != null)
        assertTrue(error!!.message.orEmpty().contains("NO_SUCH_INTENT"))
    }

    @Test
    fun duplicateRowFailsTheLoad() {
        val json = """{"capabilities":[${row("CALL")},${row("CALL")}]}"""
        val error = runCatching { CapabilityRegistry.parse(json, pagesJson()) }.exceptionOrNull()
        assertTrue("duplicate row must fail", error != null)
    }

    @Test
    fun missingRowFailsTheLoad() {
        val json = """{"capabilities":[${row("CALL")}]}"""
        val error = runCatching { CapabilityRegistry.parse(json, pagesJson()) }.exceptionOrNull()
        assertTrue("missing rows must fail", error != null)
    }

    @Test
    fun slotGroupsParseAnyOfAndAllOf() {
        val msg = registry.capability(IntentId.MESSAGE_SEND)
        assertEquals(setOf(Slot.RECIPIENT, Slot.NUMBER), msg.requiredSlots[0])
        assertEquals(setOf(Slot.CONTENT), msg.requiredSlots[1])
        val call = registry.capability(IntentId.CALL)
        assertEquals(listOf(setOf(Slot.RECIPIENT, Slot.NUMBER)), call.requiredSlots)
        val reminder = registry.capability(IntentId.REMINDER_SET)
        assertEquals(listOf(setOf(Slot.TIME, Slot.DURATION), setOf(Slot.REMINDER_TEXT)), reminder.requiredSlots)
    }

    @Test
    fun singleSlotGroupsAreAllOf() {
        val vol = registry.capability(IntentId.VOLUME)
        assertEquals(listOf(setOf(Slot.DIRECTION, Slot.LEVEL)), vol.requiredSlots)
        val rid = registry.capability(IntentId.RIDE_BOOK)
        assertEquals(setOf(Slot.RIDE_CATEGORY), rid.requiredSlots.single())
    }

    @Test
    fun riskRulesParseAlwaysAndWhenSpeakerOn() {
        assertEquals(RiskRule.Always(Risk.CONFIRM_EACH), registry.capability(IntentId.CALL).riskRule)
        assertEquals(RiskRule.Always(Risk.NONE), registry.capability(IntentId.TORCH).riskRule)
        assertEquals(RiskRule.Always(Risk.REFUSE), registry.capability(IntentId.PAYMENT).riskRule)
        assertEquals(
            RiskRule.WhenSpeakerOn(base = Risk.NONE, onSpeaker = Risk.CONFIRM_EACH),
            registry.capability(IntentId.CALL_END).riskRule,
        )
    }

    @Test
    fun executorsAndDefaultValuesParse() {
        val msg = registry.capability(IntentId.MESSAGE_SEND)
        assertEquals(2, msg.executors.size)
        assertEquals(Slot.CHANNEL, msg.executors[0].whenSlot)
        assertEquals("noui.sms", msg.executors[0].id.v)
        assertEquals("noui.whatsapp_text", msg.executors[1].id.v)
        assertEquals(app.maya.contracts.Value.Text("Cash"), registry.capability(IntentId.RIDE_BOOK).policyDefaults[Slot.PAYMENT])
        val play = registry.capability(IntentId.MEDIA_PLAY_QUERY)
        assertEquals("flow.ytmusic.play", play.executors[0].id.v)
        assertEquals("ytmusic", (play.executors[0].equals as app.maya.contracts.Value.App).ref.modelId)
    }

    @Test
    fun isShippedComesFromReleaseRegistry() {
        val release = File(PolicyTestSupport.repoRoot(), "release/capabilities.json").readText()
        val shipped = CapabilityRegistry.parse(release, pagesJson())
        for (intent in IntentId.entries) {
            assertEquals(intent, shipped.capability(intent).intent)
            assertEquals(shipped.capability(intent).shipped, shipped.isShipped(intent))
        }
        // release/capabilities.json has no shipped rows yet, so every row is unshipped.
        assertTrue(IntentId.entries.none { shipped.isShipped(it) })
        assertFalse(registry.isShipped(IntentId.CALL))
        assertTrue(IntentId.entries.none { registry.isShipped(it) })
    }

    @Test
    fun settingsPagesLoad() {
        assertEquals(12, registry.settingsPages.size)
        assertTrue(app.maya.contracts.SettingsPage.ACCESSIBILITY in registry.settingsPages)
    }

    private fun row(intent: String): String =
        """{"intent":"$intent","riskRule":{"always":"NONE"},"tier":"A","shipped":true,"requiredSlots":[],"optionalSlots":[],"policyDefaults":{},"grants":[],"gpsGrants":[],"needsNetwork":false,"needsUnlock":false,"executors":[]}"""

    private fun pagesJson(): String = """{"pages":[]}"""
}
