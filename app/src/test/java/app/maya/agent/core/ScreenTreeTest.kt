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
                ),
            ),
        )
        assertEquals(
            "package: com.whatsapp\n[1] EditText \"Type a message\" #entry (clickable,editable)\n[2] ImageButton \"Send\" #send (clickable)",
            tree.format(),
        )
    }

    @Test
    fun masksSensitiveApps() {
        assertTrue(SensitiveApps.isSensitive("net.one97.paytm"))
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
}
