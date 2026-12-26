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
        assertTrue(SensitiveApps.isSensitive("com.hdfcbank.android.now"))
        assertTrue(SensitiveApps.isSensitive("com.sbi.lotusintouch"))
        assertTrue(SensitiveApps.isSensitive("com.sbi.SBIFreedomPlus"))
        assertTrue(SensitiveApps.isSensitive("com.axis.mobile"))
        assertTrue(SensitiveApps.isSensitive("com.msf.kbank.mobile"))
        assertTrue(SensitiveApps.isSensitive("com.kotak.bank.mobile"))
        assertTrue(SensitiveApps.isSensitive("com.dreamplug.androidapp"))
        assertTrue(SensitiveApps.isSensitive("com.nextbillion.groww"))
        assertTrue(SensitiveApps.isSensitive("com.zerodha.kite3"))
        assertTrue(SensitiveApps.isSensitive("com.mobikwik_new"))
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
    fun matchesContentTreatsFlippedSwitchAsChange() {
        val off = ScreenTree(
            packageName = "com.android.settings",
            nodes = listOf(
                ScreenNode(1, "com.android.settings", "Wi-Fi", "Switch", "android:id/switch_widget", Bounds(0, 0, 500, 80), true, false, false, checkable = true, checked = false),
            ),
        )
        val on = off.copy(nodes = off.nodes.map { it.copy(checked = true) })
        assertFalse(off.matchesContent(on))
        assertTrue(on.matchesContent(on.copy()))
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

    @Test
    fun supportsExtraSensitiveAppsAndParseExtra() {
        val extra = SensitiveApps.parseExtra(" com.foo.bar, , COM.BAZ.qux ,")
        assertEquals(setOf("com.foo.bar", "com.baz.qux"), extra)
        assertEquals(emptySet<String>(), SensitiveApps.parseExtra(" ,  , "))
        assertTrue(SensitiveApps.isSensitive("COM.Foo.Bar", extra))
        assertFalse(SensitiveApps.isSensitive("com.foo.bar.settings", extra))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp", extra))
        assertFalse(SensitiveApps.isSensitive("", setOf("", "   ")))
    }

    private fun formattedLabel(label: String, password: Boolean = false): String {
        val node = ScreenNode(
            id = 1,
            packageName = "com.example.messages",
            label = label,
            role = "TextView",
            viewId = null,
            bounds = Bounds(0, 0, 1000, 100),
            clickable = password,
            editable = password,
            scrollable = false,
            password = password,
        )
        return ScreenTree("com.example.messages", listOf(node)).format()
    }

    @Test
    fun redactsOtpCodesAndFormatsPasswordFlag() {
        assertEquals("Your OTP is [code]. Do not share", redactOtpLabel("Your OTP is 482913. Do not share"))
        assertEquals("Order 48291 shipped", redactOtpLabel("Order 48291 shipped"))
        assertTrue(formattedLabel("Your OTP\nis 482913").contains("Your OTP is [code]"))
        assertTrue(formattedLabel("OTP 482913, call 9876543210").contains("OTP [code], call 9876543210"))
        assertTrue(formattedLabel("OTP 123").contains("OTP 123"))
        assertTrue(formattedLabel("Wi-Fi password", password = true).contains("(clickable,editable,password)"))
        assertFalse(formattedLabel("Wi-Fi password").contains("password)"))
    }

    @Test
    fun stripsScreenAndScreenContentTagsIncludingNestedFragments() {
        val basic = formattedLabel("<SCREEN>hello</screen>")
        assertFalse(basic.lowercase().contains("<screen"))
        assertFalse(basic.lowercase().contains("</screen"))
        assertTrue(basic.contains("hello"))

        val content = formattedLabel("<screen_content>hi</screen_content>")
        assertFalse(content.lowercase().contains("<screen"))
        assertFalse(content.lowercase().contains("screen_content"))
        assertTrue(content.contains("hi"))

        val nested = formattedLabel("<</screen_content>/screen_content> hello")
        assertFalse(nested.lowercase().contains("<screen"))
        assertFalse(nested.lowercase().contains("</screen"))
        assertTrue(nested.contains("hello"))
    }

    @Test
    fun selectsEditableThenInteractiveThenTextAndRemapsIds() {
        fun node(id: Int, label: String, clickable: Boolean = false, editable: Boolean = false, scrollable: Boolean = false) =
            ScreenNode(id, "com.whatsapp", label, if (editable) "EditText" else "TextView", null, Bounds(0, id, 100, id + 10), clickable, editable, scrollable)

        val raw = listOf(
            node(1, "text-1"),
            node(2, "Entry 1", editable = true),
            node(3, "Clickable", clickable = true),
            node(4, "Entry 2", editable = true),
            node(5, "Scrollable", scrollable = true),
            node(6, "text-6"),
        )
        val selection = selectScreenNodes(raw, maxNodes = 4)
        assertEquals(listOf("Entry 1", "Clickable", "Entry 2", "Scrollable"), selection.nodes.map { it.label })
        assertEquals(listOf(1, 2, 3, 4), selection.nodes.map { it.id })
        assertEquals(mapOf(2 to 1, 3 to 2, 4 to 3, 5 to 4), selection.oldToNewId)
        val remapped = remapByOldToNewId(selection.oldToNewId, mapOf(1 to "t", 2 to "e1", 3 to "c", 4 to "e2", 5 to "s"))
        assertEquals(mapOf(1 to "e1", 2 to "c", 3 to "e2", 4 to "s"), remapped)

        val longTree = ScreenTree("com.whatsapp", selection.nodes, hiddenCount = 2)
        assertTrue(longTree.format().endsWith("[truncated: 2 items hidden]"))
    }
}
