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
        assertTrue(SensitiveApps.isSensitive("com.example.mobilebanking"))
        assertTrue(SensitiveApps.isSensitive("com.x8bit.bitwarden"))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp"))
        assertFalse(SensitiveApps.isSensitive("com.android.settings"))
        assertFalse(SensitiveApps.isSensitive("com.example.compass"))

        val masked = ScreenTree(packageName = "net.one97.paytm", nodes = emptyList(), sensitiveMasked = true)
        assertEquals("package: net.one97.paytm\n[MASKED: sensitive app screen]", masked.format())
    }

    @Test
    fun masksVerifiedIndianFinanceApps() {
        val verifiedPackages = listOf(
            "com.sbi.lotusintouch",
            "com.hdfcbank.android.now",
            "com.snapwork.hdfc",
            "com.sbi.SBIFreedomPlus",
            "com.axis.mobile",
            "com.msf.kbank.mobile",
            "com.kotak.bank.mobile",
            "com.dreamplug.androidapp",
            "com.nextbillion.groww",
            "com.zerodha.kite3",
            "com.mobikwik_new",
        )
        verifiedPackages.forEach { assertTrue(it, SensitiveApps.isSensitive(it)) }
    }

    @Test
    fun doesNotMaskEverydayNonFinanceApps() {
        listOf(
            "com.whatsapp",
            "com.google.android.youtube",
            "com.android.settings",
            "com.instagram.android",
            "com.android.chrome",
            "",
            "   ",
        ).forEach { assertFalse(it, SensitiveApps.isSensitive(it)) }
    }

    @Test
    fun matchesSensitiveAppsCaseInsensitively() {
        listOf(
            "com.SBI.LotusIntouch",
            "com.HDFCBank.Android.Now",
            "com.SBI.SBIFreedomPlus",
            "com.AXIS.mobile",
            "com.MSF.KBank.Mobile",
            "COM.KOTAK.BANK.MOBILE",
            "com.DreamPlug.AndroidApp",
            "COM.NEXTBILLION.GROWW",
            "com.ZERODHA.Kite3",
            "com.MOBIKWIK_NEW",
            "com.Example.MobileBanking",
            "  Net.One97.PayTm  ",
        ).forEach { assertTrue(it, SensitiveApps.isSensitive(it)) }
        assertFalse(SensitiveApps.isSensitive("COM.WHATSAPP"))
        assertFalse(SensitiveApps.isSensitive("Com.Android.Settings"))
    }

    @Test
    fun A5cT1_masksExtraSensitiveAppsExactly() {
        val extra = setOf("com.foo.bar")
        assertTrue(SensitiveApps.isSensitive("com.foo.bar", extra))
        assertFalse(SensitiveApps.isSensitive("com.foo.bar.settings", extra))
        assertFalse(SensitiveApps.isSensitive("com.foo.baz", extra))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp", extra))
    }

    @Test
    fun A5cT2_ignoresBlankAndWhitespaceEntries() {
        val extra = setOf("", "   ", " com.foo.bar ", "com.baz.qux")
        assertTrue(SensitiveApps.isSensitive("com.foo.bar", extra))
        assertTrue(SensitiveApps.isSensitive("com.baz.qux", extra))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp", extra))
        assertFalse(SensitiveApps.isSensitive("", extra))
        assertFalse(SensitiveApps.isSensitive("   ", extra))
    }

    @Test
    fun A5cT3_defaultBehaviourUnchangedWithEmptyExtra() {
        val empty = emptySet<String>()
        assertTrue(SensitiveApps.isSensitive("net.one97.paytm", empty))
        assertTrue(SensitiveApps.isSensitive("com.example.mobilebanking", empty))
        assertFalse(SensitiveApps.isSensitive("com.whatsapp", empty))
        assertFalse(SensitiveApps.isSensitive("com.example.compass", empty))
    }

    @Test
    fun A5cX1_matchesExtraSensitiveAppsCaseInsensitively() {
        assertTrue(SensitiveApps.isSensitive("COM.Foo.Bar", setOf("com.foo.bar")))
        assertTrue(SensitiveApps.isSensitive("com.foo.bar", setOf("COM.FOO.BAR")))
        assertTrue(SensitiveApps.isSensitive("  Com.Foo.Bar  ", setOf(" com.foo.bar ")))
        assertFalse(SensitiveApps.isSensitive("com.foo.bar", setOf("com.foo.baz")))
    }

    @Test
    fun A5cX2_parseExtraSplitsTrimsDropsBlanksAndLowercases() {
        assertEquals(
            setOf("com.foo.bar", "com.baz.qux"),
            SensitiveApps.parseExtra(" com.foo.bar, , COM.BAZ.qux ,"),
        )
        assertEquals(emptySet<String>(), SensitiveApps.parseExtra(""))
        assertEquals(emptySet<String>(), SensitiveApps.parseExtra(" ,  , "))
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
    fun redactsOtpInFormattedLabel() {
        val formatted = formattedLabel("Your OTP is 482913. Do not share")
        assertTrue(formatted.contains("Your OTP is [code]. Do not share"))
        assertFalse(formatted.contains("482913"))
    }

    @Test
    fun redactsVerificationCodeInFormattedLabel() {
        val formatted = formattedLabel("Your verification code is 4829")
        assertTrue(formatted.contains("Your verification code is [code]"))
        assertFalse(formatted.contains("4829"))
    }

    @Test
    fun leavesNumbersInNonOtpLabelsUnchanged() {
        val phone = formattedLabel("Call me at 9876543210")
        assertTrue(phone.contains("Call me at 9876543210"))
        assertFalse(phone.contains("[code]"))
        val order = formattedLabel("Order 48291 shipped")
        assertTrue(order.contains("Order 48291 shipped"))
        assertFalse(order.contains("[code]"))
    }

    @Test
    fun redactsCodeForEveryOtpKeywordCaseInsensitively() {
        listOf(
            "OTP is 1234",
            "One-Time code 12345",
            "one time pin 123456",
            "VERIFICATION ref 1234567",
            "Passcode 12345678",
            "Security Code 4321",
            "Your code is 8765",
        ).forEach { label ->
            val formatted = formattedLabel(label)
            assertTrue(label, formatted.contains("[code]"))
            assertFalse(label, Regex("\\d{4,8}").containsMatchIn(formatted))
        }
    }

    @Test
    fun redactsOnlyFourToEightDigitRunsInOtpLabels() {
        assertTrue(formattedLabel("OTP 123").contains("OTP 123"))
        assertTrue(formattedLabel("OTP 9876543210").contains("OTP 9876543210"))
        val mixed = formattedLabel("OTP 482913, call 9876543210")
        assertTrue(mixed.contains("OTP [code], call 9876543210"))
    }

    @Test
    fun redactsOtpAcrossNewlinesInLabel() {
        val formatted = formattedLabel("Your OTP\nis 482913")
        assertTrue(formatted.contains("Your OTP is [code]"))
        assertFalse(formatted.contains("482913"))
    }

    @Test
    fun redactOtpLabelRedactsOtpAndLeavesNonOtpUnchanged() {
        assertEquals("Your OTP is [code]. Do not share", redactOtpLabel("Your OTP is 482913. Do not share"))
        assertEquals("Order 48291 shipped", redactOtpLabel("Order 48291 shipped"))
    }

    @Test
    fun formatsPasswordFlagOnPasswordNode() {
        val formatted = formattedLabel("Wi-Fi password", password = true)
        assertTrue(formatted.contains("(clickable,editable,password)"))
        val plain = formattedLabel("Wi-Fi password")
        assertFalse(plain.contains("(clickable,editable,password)"))
    }

    @Test
    fun a6T4StripsScreenTagsFromFormattedLabels() {
        val formatted = formattedLabel("<SCREEN>hello</screen>")
        assertFalse(formatted.lowercase().contains("<screen"))
        assertFalse(formatted.lowercase().contains("</screen"))
        assertTrue(formatted.contains("hello"))
    }

    @Test
    fun a6X2StripsScreenTagFragmentsThatWouldReformAfterOnePass() {
        val formatted = formattedLabel("<</screen>/screen> hello")
        assertFalse(formatted.lowercase().contains("<screen"))
        assertFalse(formatted.lowercase().contains("</screen"))
        assertTrue(formatted.contains("hello"))
    }

    private fun b6TextNode(id: Int): ScreenNode = ScreenNode(
        id = id,
        packageName = "com.whatsapp",
        label = "msg-$id",
        role = "TextView",
        viewId = null,
        bounds = Bounds(0, id * 10, 100, id * 10 + 10),
        clickable = false,
        editable = false,
        scrollable = false,
    )

    private fun b6InteractiveNode(
        id: Int,
        label: String,
        viewId: String? = null,
        editable: Boolean = false,
        clickable: Boolean = false,
        scrollable: Boolean = false,
    ): ScreenNode = ScreenNode(
        id = id,
        packageName = "com.whatsapp",
        label = label,
        role = if (editable) "EditText" else "Button",
        viewId = viewId,
        bounds = Bounds(0, 800, 100, 900),
        clickable = clickable,
        editable = editable,
        scrollable = scrollable,
    )

    private fun b6LongChat(): List<ScreenNode> =
        (1..200).map { b6TextNode(it) } +
            b6InteractiveNode(201, "Type a message", "com.whatsapp:id/entry", editable = true, clickable = true) +
            b6InteractiveNode(202, "Send", "com.whatsapp:id/send", clickable = true)

    @Test
    fun b6T1KeepsEditableAndClickableOverTextOverflow() {
        val raw = b6LongChat()
        val selection = selectScreenNodes(raw)

        assertEquals(120, selection.nodes.size)
        assertTrue(selection.nodes.any { it.label == "Type a message" && it.editable })
        assertTrue(selection.nodes.any { it.label == "Send" && it.clickable })
        assertEquals(82, raw.size - selection.nodes.size)
    }

    @Test
    fun b6T2RenumbersIdsContiguouslyAndPreservesScreenOrder() {
        val selection = selectScreenNodes(b6LongChat())

        assertEquals((1..selection.nodes.size).toList(), selection.nodes.map { it.id })
        assertEquals(
            (1..118).map { "msg-$it" } + listOf("Type a message", "Send"),
            selection.nodes.map { it.label },
        )
    }

    @Test
    fun b6T3FormatEndsWithTruncationMarker() {
        val raw = b6LongChat()
        val selection = selectScreenNodes(raw)
        val tree = ScreenTree(
            packageName = "com.whatsapp",
            nodes = selection.nodes,
            hiddenCount = raw.size - selection.nodes.size,
        )
        val formatted = tree.format()

        assertTrue(formatted.endsWith("[truncated: 82 items hidden]"))
        assertTrue(formatted.contains("\"Send\""))
        assertTrue(formatted.contains("\"Type a message\""))
    }

    @Test
    fun b6T4SmallTreeIsUnchangedAndHasNoMarker() {
        val raw = (1..50).map { b6TextNode(it) }
        val selection = selectScreenNodes(raw)

        assertEquals(raw, selection.nodes)
        assertEquals(50, selection.nodes.size)
        val tree = ScreenTree(packageName = "com.whatsapp", nodes = selection.nodes)
        assertEquals(0, tree.hiddenCount)
        assertFalse(tree.format().contains("[truncated:"))
    }

    @Test
    fun b6T5IdMapCoversKeptNodesAndRemapsLiveNodes() {
        val raw = listOf(
            b6TextNode(1),
            b6InteractiveNode(2, "Entry", editable = true),
            b6InteractiveNode(3, "Send", clickable = true),
        )
        val selection = selectScreenNodes(raw, maxNodes = 2)

        assertEquals(mapOf(2 to 1, 3 to 2), selection.oldToNewId)
        assertEquals(listOf(1, 2), selection.nodes.map { it.id })
        assertEquals(listOf("Entry", "Send"), selection.nodes.map { it.label })
        assertEquals(selection.nodes.size, selection.oldToNewId.size)
        assertEquals(setOf(1, 2), selection.oldToNewId.values.toSet())

        val live = mapOf(1 to "text", 2 to "entry", 3 to "send")
        assertEquals(mapOf(1 to "entry", 2 to "send"), remapByOldToNewId(selection.oldToNewId, live))
    }

    @Test
    fun b6X1PriorityTierOrderKeepsEditableThenInteractiveThenText() {
        val raw = listOf(
            b6TextNode(1),
            b6InteractiveNode(2, "Entry 1", editable = true),
            b6InteractiveNode(3, "Clickable", clickable = true),
            b6InteractiveNode(4, "Entry 2", editable = true),
            b6InteractiveNode(5, "Scrollable", scrollable = true),
            b6TextNode(6),
        )
        val selection = selectScreenNodes(raw, maxNodes = 4)

        assertEquals(
            listOf("Entry 1", "Clickable", "Entry 2", "Scrollable"),
            selection.nodes.map { it.label },
        )
        assertEquals(listOf(1, 2, 3, 4), selection.nodes.map { it.id })
        assertEquals(mapOf(2 to 1, 3 to 2, 4 to 3, 5 to 4), selection.oldToNewId)
    }

    @Test
    fun b6X2EmptyAndBoundarySelections() {
        val empty = selectScreenNodes(emptyList())
        assertTrue(empty.nodes.isEmpty())
        assertTrue(empty.oldToNewId.isEmpty())

        val exactlyLimit = selectScreenNodes((1..120).map { b6TextNode(it) })
        assertEquals(120, exactlyLimit.nodes.size)
        assertEquals((1..120).toList(), exactlyLimit.nodes.map { it.id })

        val overLimit = selectScreenNodes((1..121).map { b6TextNode(it) })
        assertEquals(120, overLimit.nodes.size)
        assertEquals(1, 121 - overLimit.nodes.size)
        val tree = ScreenTree("com.whatsapp", overLimit.nodes, hiddenCount = 1)
        assertTrue(tree.format().endsWith("[truncated: 1 items hidden]"))
    }

    @Test
    fun b6X3RemapDropsUnselectedNodesAndMissingValues() {
        val remapped = remapByOldToNewId(mapOf(1 to 2, 2 to 1, 3 to 4), mapOf(1 to "a", 2 to "b"))
        assertEquals(mapOf(2 to "a", 1 to "b"), remapped)
    }
}
