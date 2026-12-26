package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTreeTest {
    @Test
    fun formatsCompactAccessibleLines() {
        val tree = ScreenTree(
            packageName = "com.whatsapp",
            nodes = listOf(
                ScreenNode(
                    id = 1,
                    packageName = "com.whatsapp",
                    label = "Type a message",
                    role = "EditText",
                    viewId = "com.whatsapp:id/entry",
                    bounds = Bounds(0, 800, 800, 900),
                    clickable = true,
                    editable = true,
                    scrollable = false,
                ),
                ScreenNode(
                    id = 2,
                    packageName = "com.whatsapp",
                    label = "Send",
                    role = "ImageButton",
                    viewId = "com.whatsapp:id/send",
                    bounds = Bounds(820, 800, 980, 900),
                    clickable = true,
                    editable = false,
                    scrollable = false,
                    enabled = false,
                ),
            ),
        )
        assertEquals(
            "package: com.whatsapp\n[1] EditText \"Type a message\" #entry (clickable,editable)\n[2] ImageButton \"Send\" #send (clickable,disabled)",
            tree.format(),
        )
    }

    @Test
    fun masksSensitiveApps() {
        assertTrue(SensitiveApps.isSensitive("net.one97.paytm"))
        assertTrue(SensitiveApps.isSensitive("com.snapwork.IDBI"))
        assertTrue(SensitiveApps.isSensitive("com.snapwork.hdfc"))
        assertTrue(SensitiveApps.isSensitive("com.sbi.lotusintouch"))
        assertTrue(SensitiveApps.isSensitive("com.axis.mobile"))
        assertTrue(SensitiveApps.isSensitive("com.msf.kbank.mobile"))
        assertTrue(SensitiveApps.isSensitive("com.dreamplug.androidapp"))
        assertTrue(SensitiveApps.isSensitive("io.metamask"))
        assertTrue(SensitiveApps.isSensitive("com.digilocker.android"))
        assertTrue(SensitiveApps.isSensitive("com.example.mobilebanking"))
        assertTrue(SensitiveApps.isSensitive("com.x8bit.bitwarden"))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp"))
        assertFalse(SensitiveApps.isSensitive("com.android.settings"))
        assertFalse(SensitiveApps.isSensitive("com.example.compass"))

        val masked = ScreenTree(packageName = "net.one97.paytm", nodes = emptyList(), sensitiveMasked = true)
        assertEquals("package: net.one97.paytm\n[MASKED: sensitive app screen]", masked.format())
    }

    @Test
    fun findsSmallestClickableNodeAtPoint() {
        val outer = ScreenNode(
            id = 1,
            packageName = "com.example.app",
            label = "Container",
            role = "FrameLayout",
            viewId = null,
            bounds = Bounds(0, 0, 1000, 1000),
            clickable = false,
            editable = false,
            scrollable = false,
        )
        val inner = ScreenNode(
            id = 2,
            packageName = "com.example.app",
            label = "Confirm",
            role = "Button",
            viewId = "com.example.app:id/confirm",
            bounds = Bounds(200, 400, 600, 520),
            clickable = true,
            editable = false,
            scrollable = false,
        )
        val tree = ScreenTree(packageName = "com.example.app", nodes = listOf(outer, inner))
        assertEquals(inner, tree.findAtPoint(300, 450))
        assertEquals(outer, tree.findAtPoint(50, 50))
        assertNull(tree.findAtPoint(1200, 1200))
    }

    @Test
    fun matchesSnapshotDetectsMovedOrChangedNode() {
        val base = ScreenNode(
            id = 1,
            packageName = "com.example.app",
            label = "Send",
            role = "Button",
            viewId = "id/send",
            bounds = Bounds(10, 20, 110, 60),
            clickable = true,
            editable = false,
            scrollable = false,
        )
        assertTrue(base.matchesSnapshot(base.copy(id = 5)))
        assertFalse(base.matchesSnapshot(base.copy(label = "Pay")))
        assertFalse(base.matchesSnapshot(base.copy(bounds = Bounds(10, 120, 110, 160))))
    }

    @Test
    fun matchesContentDetectsSameSizeScreenChanges() {
        val first = ScreenTree(
            packageName = "com.android.settings",
            nodes = listOf(
                ScreenNode(1, "com.android.settings", "Wi-Fi", "TextView", "id/t1", Bounds(0, 0, 500, 80), true, false, false),
                ScreenNode(2, "com.android.settings", "Bluetooth", "TextView", "id/t2", Bounds(0, 80, 500, 160), true, false, false),
            ),
        )
        val reindexed = first.copy(nodes = first.nodes.map { it.copy(id = it.id + 10) })
        val scrolled = first.copy(
            nodes = listOf(
                ScreenNode(1, "com.android.settings", "Display", "TextView", "id/t3", Bounds(0, 0, 500, 80), true, false, false),
                ScreenNode(2, "com.android.settings", "Sound", "TextView", "id/t4", Bounds(0, 80, 500, 160), true, false, false),
            ),
        )
        assertTrue(first.matchesContent(reindexed))
        assertFalse(first.matchesContent(scrolled))
    }

    @Test
    fun extractsTypedDraftIgnoringHintText() {
        val withHint = ScreenTree(
            packageName = "com.whatsapp",
            nodes = listOf(
                ScreenNode(1, "com.whatsapp", "Message", "EditText", "com.whatsapp:id/entry", Bounds(0, 800, 800, 900), true, true, false),
            ),
        )
        assertNull(withHint.findDraftMessage())

        val withDraft = ScreenTree(
            packageName = "com.whatsapp",
            nodes = listOf(
                ScreenNode(1, "com.whatsapp", "On my way", "EditText", "com.whatsapp:id/entry", Bounds(0, 800, 800, 900), true, true, false),
            ),
        )
        assertEquals("On my way", withDraft.findDraftMessage())
    }

    @Test
    fun keepsChannelNamePastFiftyCharsInFormattedLabels() {
        val longTitle = "London-la Hidden Spot-aa? | London Series | Ep 3 | Vj Siddhu Vlogs - 21 minutes, 35 seconds - play video"
        val video = ScreenNode(
            id = 17,
            packageName = "app.morphe.android.youtube",
            label = longTitle,
            role = "Button",
            viewId = null,
            bounds = Bounds(0, 400, 1000, 700),
            clickable = true,
            editable = false,
            scrollable = false,
        )
        val formatted = ScreenTree("app.morphe.android.youtube", listOf(video)).format()
        assertTrue(formatted.contains("Vj Siddhu Vlogs"))
    }
}
