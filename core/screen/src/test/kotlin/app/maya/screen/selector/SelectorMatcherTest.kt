package app.maya.screen.selector

import app.maya.contracts.Fingerprint
import app.maya.contracts.Node
import app.maya.contracts.NodeFlags
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorMatcherTest {
    private val baseFlags = NodeFlags(
        clickable = false,
        longClickable = false,
        editable = false,
        scrollable = false,
        checkable = false,
        checked = false,
        enabled = true,
        selected = false,
        focused = false,
        focusable = false,
        password = false,
        visibleToUser = true,
        showingHintText = false,
    )

    private fun node(
        key: Int,
        parent: Int? = null,
        windowId: Int = 0,
        pkg: String = "com.example",
        cls: String = "android.view.View",
        viewId: String? = null,
        text: String = "",
        desc: String = "",
        hint: String = "",
        bounds: Rect = Rect(0, 0, 100, 100),
        flags: NodeFlags = baseFlags,
        drawOrder: Int = key,
    ): Node = Node(
        key = NodeKey(key),
        parent = parent?.let { NodeKey(it) },
        depth = 0,
        windowId = windowId,
        pkg = pkg,
        cls = cls,
        viewId = viewId,
        text = text,
        desc = desc,
        hint = hint,
        stateDesc = "",
        rawText = text,
        bounds = bounds,
        flags = flags,
        actions = emptySet(),
        drawOrder = drawOrder,
    )

    private fun snapshot(
        nodes: List<Node>,
        windows: List<WindowInfo> = listOf(WindowInfo(0, WindowType.APPLICATION, "com.example", null, 0, true, true)),
    ): ScreenSnapshot = ScreenSnapshot(
        seq = 1,
        eventSeq = 0,
        capturedAtMs = 0,
        windows = windows,
        nodes = nodes,
        fingerprint = Fingerprint("com.example", null, emptyList(), 0),
        masked = false,
    )

    private fun clickable(value: Boolean = true): NodeFlags = baseFlags.copy(clickable = value)

    private fun sel(raw: String): Selector = SelectorParser.parse(raw)

    private fun keys(raw: String, snapshot: ScreenSnapshot): List<Int> =
        SelectorMatcher.findAll(snapshot, sel(raw)).map { it.key.v }

    @Test
    fun matchesIdAtomsIncludingQuotedAndRegex() {
        val snap = snapshot(
            listOf(
                node(1, viewId = "com.example:id/entry"),
                node(2, viewId = "com.example:id/conversation row"),
                node(3, viewId = "com.other:id/entry"),
            ),
        )
        assertEquals(listOf(1, 3), keys("id:entry", snap))
        assertEquals(listOf(1), keys("id:com.example:id/entry", snap))
        assertEquals(listOf(2), keys("id:\"conversation row\"", snap))
        assertEquals(listOf(1, 3), keys("id~:/entry/", snap))
        assertEquals(listOf(2), keys("id~:/conversation.*/", snap))
    }

    @Test
    fun matchesTextDescLabelClassPkgWindow() {
        val snap = snapshot(
            listOf(
                node(1, cls = "android.widget.EditText", text = "Hello World"),
                node(2, desc = "Estimated fare", text = "Other"),
                node(3, hint = "Type a message"),
                node(4, pkg = "com.other", windowId = 1),
            ),
            listOf(
                WindowInfo(0, WindowType.APPLICATION, "com.example", null, 0, true, true),
                WindowInfo(1, WindowType.INPUT_METHOD, "com.other", null, 5, false, false),
            ),
        )
        assertEquals(listOf(1), keys("text:\"hello world\"", snap))
        assertEquals(listOf(1), keys("text~:WORLD", snap))
        assertEquals(listOf(1), keys("text~:/hello w/", snap))
        assertEquals(listOf(2), keys("desc:\"estimated fare\"", snap))
        assertEquals(listOf(2), keys("desc~:fare", snap))
        assertEquals(listOf(3), keys("label:\"type a message\"", snap))
        assertEquals(listOf(3), keys("label~:message", snap))
        assertEquals(listOf(1), keys("class:edittext", snap))
        assertEquals(listOf(4), keys("pkg:com.other", snap))
        assertEquals(listOf(4), keys("window:input_method", snap))
        assertEquals(listOf(1, 2, 3), keys("window:APPLICATION", snap))
    }

    @Test
    fun matchesAllBooleanFlags() {
        val flags = NodeFlags(
            clickable = true,
            longClickable = true,
            editable = true,
            scrollable = true,
            checkable = true,
            checked = true,
            enabled = true,
            selected = true,
            focused = true,
            focusable = true,
            password = true,
            visibleToUser = true,
            showingHintText = false,
        )
        val snap = snapshot(listOf(node(1, flags = flags), node(2, flags = baseFlags.copy(enabled = false))))
        listOf(
            "clickable",
            "longClickable",
            "editable",
            "scrollable",
            "checkable",
            "checked",
            "enabled",
            "selected",
            "focused",
            "focusable",
            "password",
        ).forEach { atom ->
            assertEquals("atom $atom", listOf(1), keys(atom, snap))
            assertEquals("negated $atom", listOf(2), keys("$atom:false", snap))
        }
    }

    @Test
    fun visibleRejectsZeroBoundsOcclusionAndZeroBoundsAncestor() {
        assertEquals(emptyList<Int>(), keys("visible", snapshot(listOf(node(1, bounds = Rect(0, 0, 0, 100))))))
        assertEquals(emptyList<Int>(), keys("visible", snapshot(listOf(node(1, bounds = Rect(0, 0, 100, 0))))))
        val occluded = snapshot(
            listOf(
                node(1, bounds = Rect(0, 0, 100, 100), drawOrder = 1),
                node(2, bounds = Rect(0, 0, 100, 100), drawOrder = 2),
            ),
        )
        assertEquals(listOf(2), keys("visible", occluded))
        val parentCoveredByChild = snapshot(
            listOf(
                node(1, bounds = Rect(0, 0, 100, 100), drawOrder = 1),
                node(2, parent = 1, bounds = Rect(10, 10, 90, 90), drawOrder = 2),
            ),
        )
        assertEquals(listOf(1, 2), keys("visible", parentCoveredByChild))
        val higherLayer = snapshot(
            listOf(
                node(1, windowId = 0, bounds = Rect(0, 0, 100, 100)),
                node(2, windowId = 1, bounds = Rect(0, 0, 100, 100)),
            ),
            listOf(
                WindowInfo(0, WindowType.APPLICATION, "com.example", null, 0, true, true),
                WindowInfo(1, WindowType.ACCESSIBILITY_OVERLAY, "com.overlay", null, 5, false, false),
            ),
        )
        assertEquals(listOf(2), keys("visible", higherLayer))
        val zeroAncestor = snapshot(
            listOf(
                node(1, bounds = Rect(0, 0, 0, 0)),
                node(2, parent = 1, bounds = Rect(10, 10, 90, 90)),
            ),
        )
        assertEquals(emptyList<Int>(), keys("visible", zeroAncestor))
    }

    @Test
    fun matchesChildDescendantAndHas() {
        val snap = snapshot(
            listOf(
                node(1, viewId = "com.example:id/list"),
                node(2, parent = 1, viewId = "com.example:id/conversation row"),
                node(3, parent = 2, viewId = "com.example:id/close", desc = "Delete", flags = clickable()),
                node(4, parent = 1, viewId = "com.example:id/other"),
            ),
        )
        assertEquals(listOf(3), keys("id:\"conversation row\" > id:close", snap))
        assertEquals(listOf(3), keys("id:\"conversation row\" >> id:close", snap))
        assertEquals(listOf(3), keys("id:list >> id:close", snap))
        assertEquals(listOf(4), keys("id:list > id:other", snap))
        assertEquals(emptyList<Int>(), keys("id:list > id:close", snap))
        assertEquals(listOf(3), keys("id:close clickable", snap))
        assertEquals(emptyList<Int>(), keys("id:conversation > id:close", snap))
        assertEquals(emptyList<Int>(), keys("id:close editable", snap))
        assertEquals(listOf(1, 2), keys("has:id:close", snap))
        assertEquals(listOf(1, 2), keys("has:(id:close desc:delete)", snap))
        assertEquals(emptyList<Int>(), keys("id:close has:id:close", snap))
    }

    @Test
    fun guardsMalformedParentCyclesAndCapsWalksAt64Hops() {
        val cyclic = snapshot(
            listOf(
                node(1, parent = 2, viewId = "com.example:id/a"),
                node(2, parent = 1, viewId = "com.example:id/b"),
                node(3, parent = 99, viewId = "com.example:id/orphan"),
            ),
        )
        assertEquals(listOf(1), keys("id:b >> id:a", cyclic))
        assertEquals(emptyList<Int>(), keys("id:missing >> id:a", cyclic))
        val chain = (0..69).map { i ->
            node(i, parent = if (i == 0) null else i - 1, viewId = "com.example:id/n$i")
        }
        val deep = snapshot(chain)
        assertEquals(listOf(69), keys("id:n5 >> id:n69", deep))
        assertEquals(emptyList<Int>(), keys("id:n0 >> id:n69", deep))
        assertEquals(emptyList<Int>(), keys("id:n4 >> id:n69", deep))
    }

    @Test
    fun resolvesReferencesAndWithin() {
        val snap = snapshot(
            listOf(
                node(1, viewId = "com.example:id/timer_background", bounds = Rect(0, 0, 100, 100)),
                node(2, parent = 1, viewId = "com.example:id/digit_1", bounds = Rect(10, 10, 30, 30)),
                node(3, parent = 1, viewId = "com.example:id/digit_2", bounds = Rect(40, 10, 60, 30)),
                node(4, viewId = "com.example:id/overlay", bounds = Rect(20, 20, 40, 40)),
                node(5, viewId = "com.example:id/close", bounds = Rect(200, 200, 300, 300)),
            ),
        )
        val resolve: (String) -> Selector? = { name ->
            when (name) {
                "timer_row" -> sel("id:timer_background")
                "close_btn" -> sel("id:close")
                "self_ref" -> sel("@self_ref")
                else -> null
            }
        }
        val within = SelectorMatcher.findAll(snap, sel("within:@timer_row"), resolve).map { it.key.v }
        assertEquals(listOf(2, 3, 4), within)
        assertEquals(emptyList<Int>(), SelectorMatcher.findAll(snap, sel("within:@missing"), resolve).map { it.key.v })
        assertEquals(listOf(5), SelectorMatcher.findAll(snap, sel("@close_btn"), resolve).map { it.key.v })
        assertEquals(emptyList<Int>(), SelectorMatcher.findAll(snap, sel("@self_ref"), resolve).map { it.key.v })
    }

    @Test
    fun nthAndLastUseDocumentOrder() {
        val snap = snapshot(
            listOf(
                node(1, text = "row", drawOrder = 3),
                node(2, text = "row", drawOrder = 1),
                node(3, text = "row", drawOrder = 2),
            ),
        )
        assertEquals(listOf(2), keys("text:row nth:0", snap))
        assertEquals(listOf(3), keys("text:row nth:1", snap))
        assertEquals(listOf(1), keys("text:row last", snap))
        assertEquals(emptyList<Int>(), keys("text:row nth:9", snap))
        assertEquals(emptyList<Int>(), keys("text:missing last", snap))
    }

    @Test
    fun geometryPredicatesOperateOnBounds() {
        val snap = snapshot(
            listOf(
                node(1, bounds = Rect(0, 10, 100, 110)),
                node(2, bounds = Rect(0, 400, 100, 500)),
                node(3, bounds = Rect(0, 0, 1000, 1000)),
            ),
        )
        assertEquals(listOf(1, 3), keys("top<50", snap))
        assertEquals(listOf(2, 3), keys("bottom>450", snap))
        assertEquals(listOf(3), keys("coversScreen>=0.5", snap))
        assertEquals(emptyList<Int>(), keys("coversScreen>=0.99 pkg:missing", snap))
    }

    @Test
    fun collapsesParentChildRowsAndFindUniqueCountsAfterCollapse() {
        val sameText = snapshot(
            listOf(
                node(1, text = "Conversation", flags = clickable()),
                node(2, parent = 1, text = "Conversation"),
            ),
        )
        assertEquals(listOf(1), keys("text:Conversation", sameText))
        assertEquals(NodeKey(1), SelectorMatcher.findUnique(sameText, sel("text:Conversation"))?.key)
        val sameId = snapshot(
            listOf(
                node(1, viewId = "com.example:id/row", flags = clickable()),
                node(2, parent = 1, viewId = "com.example:id/row"),
            ),
        )
        assertEquals(listOf(1), keys("id:row", sameId))
        val childClickable = snapshot(
            listOf(
                node(1, text = "Row"),
                node(2, parent = 1, text = "Row", flags = clickable()),
            ),
        )
        assertEquals(listOf(2), keys("text:row", childClickable))
        val neitherClickable = snapshot(
            listOf(
                node(1, text = "Row"),
                node(2, parent = 1, text = "Row"),
            ),
        )
        assertEquals(listOf(2), keys("text:row", neitherClickable))
        assertEquals(null, SelectorMatcher.findUnique(snapshot(listOf(node(1))), sel("text:missing")))
        val twoDistinct = snapshot(
            listOf(
                node(1, text = "One", flags = clickable()),
                node(2, text = "Two", flags = clickable()),
            ),
        )
        assertNull(SelectorMatcher.findUnique(twoDistinct, sel("clickable")))
        assertNotNull(SelectorMatcher.findFirst(twoDistinct, sel("clickable")))
        assertEquals(NodeKey(1), SelectorMatcher.findFirst(twoDistinct, sel("clickable"))?.key)
        assertTrue(SelectorMatcher.exists(twoDistinct, sel("text:two")))
    }
}
