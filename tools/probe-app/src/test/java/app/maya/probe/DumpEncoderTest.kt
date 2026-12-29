package app.maya.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DumpEncoderTest {

    private fun flags(
        clickable: Boolean = true,
        editable: Boolean = false,
        showingHintText: Boolean = false,
    ): ProbeFlags = ProbeFlags(
        clickable = clickable,
        longClickable = false,
        editable = editable,
        scrollable = false,
        checkable = false,
        checked = false,
        enabled = true,
        selected = false,
        focused = false,
        focusable = true,
        password = false,
        visibleToUser = true,
        showingHintText = showingHintText,
    )

    private fun sample(): ProbeSnapshot {
        val windows = listOf(
            ProbeWindowInfo(1, ProbeWindowType.APPLICATION, "app.a", "Main", 0, true, true),
            ProbeWindowInfo(2, ProbeWindowType.INPUT_METHOD, "com.example.ime", null, 1, false, false),
        )
        val root = ProbeNode(
            key = 1,
            parent = null,
            depth = 0,
            windowId = 1,
            pkg = "app.a",
            cls = "android.widget.FrameLayout",
            viewId = null,
            text = "a\"b\nc\td\\e",
            desc = "desc \u00e9",
            hint = "",
            stateDesc = "",
            rawText = "a\"b\nc\td\\e",
            bounds = ProbeRect(0, 0, 1080, 1920),
            flags = flags(clickable = false),
            actions = emptySet(),
            drawOrder = 0,
        )
        val child = ProbeNode(
            key = 2,
            parent = 1,
            depth = 1,
            windowId = 1,
            pkg = "app.a",
            cls = "android.widget.EditText",
            viewId = "app.a:id/input",
            text = "",
            desc = "",
            hint = "Type here",
            stateDesc = "",
            rawText = "Type here",
            bounds = ProbeRect(10, 20, 500, 80),
            flags = flags(clickable = true, editable = true, showingHintText = true),
            actions = setOf(ProbeAction.CLICK, ProbeAction.SET_TEXT),
            drawOrder = 1,
        )
        val fingerprint = ProbeFingerprint(
            pkg = "app.a",
            activityHint = "Main",
            markers = listOf("app.a:id/input"),
            hash = DumpJson.encodeFingerprintHash("app.a", "Main", listOf("app.a:id/input")),
        )
        return ProbeSnapshot(
            seq = 7,
            eventSeq = 3,
            capturedAtMs = 1700L,
            windows = windows,
            nodes = listOf(root, child),
            fingerprint = fingerprint,
            masked = false,
        )
    }

    @Test
    fun encodesTopLevelKeysInOrder() {
        val json = DumpJson.encode(sample())
        assertTrue(json.startsWith("{"))
        assertTrue(json.contains("\"seq\":7,\"eventSeq\":3,\"capturedAtMs\":1700"))
        assertTrue(json.contains("\"windows\":["))
        assertTrue(json.contains("\"nodes\":["))
        assertTrue(json.contains("\"fingerprint\":{\"pkg\":\"app.a\""))
        assertTrue(json.contains("\"masked\":false"))
    }

    @Test
    fun encodesWindowAndNodeKeys() {
        val json = DumpJson.encode(sample())
        assertTrue(json.contains("\"id\":1,\"type\":\"APPLICATION\",\"pkg\":\"app.a\",\"title\":\"Main\""))
        assertTrue(json.contains("\"type\":\"INPUT_METHOD\",\"pkg\":\"com.example.ime\",\"title\":null"))
        assertTrue(json.contains("\"key\":1,\"parent\":null,\"depth\":0,\"windowId\":1"))
        assertTrue(json.contains("\"viewId\":null"))
        assertTrue(json.contains("\"viewId\":\"app.a:id/input\""))
        assertTrue(json.contains("\"bounds\":{\"l\":0,\"t\":0,\"r\":1080,\"b\":1920}"))
        assertTrue(json.contains("\"actions\":[\"CLICK\",\"SET_TEXT\"]"))
        assertTrue(json.contains("\"drawOrder\":1"))
    }

    @Test
    fun escapesTextAndKeepsAllFlags() {
        val json = DumpJson.encode(sample())
        val escaped = "\"" + "a\\\"b\\nc\\td\\\\e" + "\""
        assertTrue(json.contains(escaped))
        assertTrue(json.contains("\"clickable\":true"))
        assertTrue(json.contains("\"showingHintText\":true"))
        assertTrue(json.contains("\"rawText\":\"Type here\""))
        assertTrue(json.contains("\"hint\":\"Type here\",\"stateDesc\":\"\""))
    }

    @Test
    fun fingerprintHashIsDeterministicAndSensitive() {
        val base = DumpJson.encodeFingerprintHash("app.a", "Main", listOf("x"))
        assertEquals(base, DumpJson.encodeFingerprintHash("app.a", "Main", listOf("x")))
        assertNotEquals(base, DumpJson.encodeFingerprintHash("app.b", "Main", listOf("x")))
        assertNotEquals(base, DumpJson.encodeFingerprintHash("app.a", "Other", listOf("x")))
        assertNotEquals(base, DumpJson.encodeFingerprintHash("app.a", "Main", listOf("y")))
        assertNotEquals(base, DumpJson.encodeFingerprintHash("app.a", null, listOf("x")))
    }

    @Test
    fun maskedSnapshotHasNoNodes() {
        val masked = sample().copy(masked = true, nodes = emptyList())
        val json = DumpJson.encode(masked)
        assertTrue(json.contains("\"masked\":true"))
        assertTrue(json.contains("\"nodes\":[]"))
        assertFalse(json.contains("\"key\":1"))
    }
}
