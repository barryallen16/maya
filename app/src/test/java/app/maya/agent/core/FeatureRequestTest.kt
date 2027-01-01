package app.maya.agent.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureRequestTest {
    @Test
    fun parsesIntentAndExtractsCleanDescription() {
        assertEquals(
            "dark mode timer",
            FeatureRequest.parse("request a feature dark mode timer")?.text,
        )
        assertEquals(
            "auto reply during meetings",
            FeatureRequest.parse("Hey Maya, feature request: auto reply during meetings.")?.text,
        )
        assertEquals(
            "tamil calendar",
            FeatureRequest.parse("puthu feature venum tamil calendar")?.text,
        )
        assertEquals(
            "read unread emails",
            FeatureRequest.parse("please add a feature to read unread emails")?.text,
        )
        assertEquals(
            "offline voice notes",
            FeatureRequest.parse("புது ஃபீச்சர் வேணும் offline voice notes")?.text,
        )
    }

    @Test
    fun emptyDescriptionMarksDraftSoCallerAsks() {
        listOf(
            "request a feature",
            "feature request",
            "i have a feature request",
            "puthu feature venum",
            "feature request:",
        ).forEach {
            val draft = FeatureRequest.parse(it)
            assertNotNull("expected draft for: $it", draft)
            assertNull(draft!!.text)
            assertTrue(draft.needsDescription)
        }
    }

    @Test
    fun rejectsUnrelatedCommands() {
        listOf(
            "what features do you have",
            "what can you do",
            "request a ride to airport",
            "call amma",
        ).forEach {
            assertFalse("unexpected intent for: $it", FeatureRequest.isIntent(it))
            assertNull(FeatureRequest.parse(it))
        }
    }

    @Test
    fun buildsValidJsonPayloadWithOptionalDeviceLabel() {
        val withDevice = FeatureRequest.buildPayloadJson(
            text = "add \"quiet hours\"\nmode",
            appVersion = "1.4.0",
            timestampMillis = 1700000000000L,
            deviceLabel = "Pixel 8",
        )
        assertNotNull(withDevice)
        val json = JSONObject(withDevice!!)
        assertEquals("add \"quiet hours\"\nmode", json.getString("text"))
        assertEquals("1.4.0", json.getString("appVersion"))
        assertEquals(1700000000000L, json.getLong("timestampMillis"))
        assertEquals("Pixel 8", json.getString("deviceLabel"))
        assertEquals(4, json.length())

        val withoutDevice = FeatureRequest.buildPayloadJson(
            text = "widget shortcut",
            appVersion = "  ",
            timestampMillis = 1700000000001L,
            deviceLabel = "   ",
        )
        val json2 = JSONObject(withoutDevice!!)
        assertEquals("unknown", json2.getString("appVersion"))
        assertFalse(json2.has("deviceLabel"))
        assertEquals(3, json2.length())
    }

    @Test
    fun redactsAccidentalPiiAndApiKeysAndRejectsBlankText() {
        assertNull(FeatureRequest.buildPayloadJson("   ", "1.0.0", 1L))
        val raw = "add sync for test@example.com call +919000001234 api_key=secretvalue123 sk-1234567890abcdef"
        val payload = FeatureRequest.buildPayloadJson(raw, "1.0.0", 1700000000002L, "owner@example.com phone")!!
        assertFalse(payload.contains("test@example.com"))
        assertFalse(payload.contains("9000001234"))
        assertFalse(payload.contains("secretvalue123"))
        assertFalse(payload.contains("sk-1234567890abcdef"))
        assertFalse(payload.contains("owner@example.com"))
        val json = JSONObject(payload)
        assertTrue(json.getString("text").contains("[redacted]"))
    }
}
