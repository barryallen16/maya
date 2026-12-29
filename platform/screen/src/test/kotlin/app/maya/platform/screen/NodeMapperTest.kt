package app.maya.platform.screen

import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.WindowType
import app.maya.platform.screen.ScreenFixtures.flags
import app.maya.platform.screen.ScreenFixtures.rawNode
import app.maya.platform.screen.ScreenFixtures.rawWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NodeMapperTest {
    @Test
    fun keepsNodesWithTextOrActionableFlagsAndTheirAncestors() {
        val nodes = listOf(
            rawNode(ordinal = 0, cls = "android.widget.FrameLayout", bounds = Rect(0, 0, 200, 200)),
            rawNode(ordinal = 1, parentOrdinal = 0, bounds = Rect(0, 0, 200, 50)),
            rawNode(ordinal = 2, parentOrdinal = 0, text = "Search", bounds = Rect(0, 50, 200, 100)),
            rawNode(ordinal = 3, parentOrdinal = 1, flags = flags(clickable = true), bounds = Rect(0, 100, 200, 150)),
        )
        val mapped = NodeMapper.map(listOf(rawWindow()), nodes)
        assertEquals(listOf(NodeKey(1), NodeKey(2), NodeKey(3), NodeKey(4)), mapped.nodes.map { it.key })
        assertEquals(mapped.nodes.map { it.key }.toSet(), mapped.ordinalByKey.keys)
        assertEquals(0, mapped.ordinalByKey[NodeKey(1)])
        assertEquals(2, mapped.ordinalByKey[NodeKey(3)])
        assertEquals(NodeKey(1), mapped.nodes.first { it.key == NodeKey(3) }.parent)
        assertEquals(NodeKey(2), mapped.nodes.first { it.key == NodeKey(4) }.parent)
    }

    @Test
    fun dropsEmptyLeavesButKeepsAncestorsOfQualifyingNodes() {
        val nodes = listOf(
            rawNode(ordinal = 0, bounds = Rect(0, 0, 200, 200)),
            rawNode(ordinal = 1, parentOrdinal = 0, bounds = Rect(0, 0, 200, 50)),
            rawNode(ordinal = 2, parentOrdinal = 0, text = "Row", bounds = Rect(0, 50, 200, 100)),
        )
        val mapped = NodeMapper.map(listOf(rawWindow()), nodes)
        assertEquals(listOf(NodeKey(1), NodeKey(2)), mapped.nodes.map { it.key })
        assertEquals("Row", mapped.nodes.last().text)
        assertEquals(NodeKey(1), mapped.nodes.last().parent)
    }

    @Test
    fun viewIdAndHintAloneQualifyANode() {
        val nodes = listOf(
            rawNode(ordinal = 0, bounds = Rect(0, 0, 200, 200)),
            rawNode(ordinal = 1, parentOrdinal = 0, viewId = "com.example.app:id/search", bounds = Rect(0, 0, 200, 50)),
            rawNode(ordinal = 2, parentOrdinal = 0, hint = "Search", bounds = Rect(0, 50, 200, 100)),
            rawNode(ordinal = 3, parentOrdinal = 0, bounds = Rect(0, 100, 200, 150)),
        )
        val mapped = NodeMapper.map(listOf(rawWindow()), nodes)
        assertEquals(listOf(NodeKey(1), NodeKey(2), NodeKey(3)), mapped.nodes.map { it.key })
    }

    @Test
    fun rawTextKeepsTheOriginalTextAndDrawOrderFollowsDocumentOrder() {
        val nodes = listOf(
            rawNode(ordinal = 0, text = "Hello\u00A0world", bounds = Rect(0, 0, 200, 50)),
            rawNode(ordinal = 1, text = "Second", bounds = Rect(0, 50, 200, 100)),
        )
        val mapped = NodeMapper.map(listOf(rawWindow()), nodes)
        assertEquals("Hello\u00A0world", mapped.nodes.first().rawText)
        assertEquals(0, mapped.nodes.first().drawOrder)
        assertEquals(1, mapped.nodes.last().drawOrder)
    }

    @Test
    fun masksTheSnapshotWhenAWindowPackageIsSensitive() {
        val nodes = listOf(rawNode(ordinal = 0, pkg = "com.phonepe.app", text = "Balance"))
        val mapped = NodeMapper.map(listOf(rawWindow(pkg = "com.phonepe.app")), nodes)
        assertTrue(mapped.masked)
        assertTrue(mapped.nodes.isEmpty())
        assertTrue(mapped.ordinalByKey.isEmpty())
        assertEquals("com.phonepe.app", mapped.fingerprintPkg)
    }

    @Test
    fun masksTheSnapshotWhenANodePackageIsSensitive() {
        val nodes = listOf(rawNode(ordinal = 0, pkg = "com.bitwarden.mobile", text = "Vault"))
        val mapped = NodeMapper.map(listOf(rawWindow(pkg = "com.example.app")), nodes)
        assertTrue(mapped.masked)
        assertTrue(mapped.nodes.isEmpty())
    }

    @Test
    fun nonSensitivePackagesAreNotMasked() {
        val nodes = listOf(rawNode(ordinal = 0, text = "Hello"))
        val mapped = NodeMapper.map(listOf(rawWindow(pkg = "com.example.app")), nodes)
        assertFalse(mapped.masked)
        assertEquals(1, mapped.nodes.size)
    }

    @Test
    fun windowsAreSortedByLayerAndFingerprintPackageIsTheTopApplicationWindow() {
        val windows = listOf(
            rawWindow(id = 1, type = WindowType.INPUT_METHOD, pkg = "com.example.ime", layer = 3),
            rawWindow(id = 2, type = WindowType.APPLICATION, pkg = "com.example.app", layer = 1),
            rawWindow(id = 3, type = WindowType.APPLICATION, pkg = "com.example.top", layer = 2),
        )
        val mapped = NodeMapper.map(windows, listOf(rawNode(ordinal = 0, text = "Hello")))
        assertEquals(listOf(2, 3, 1), mapped.windows.map { it.id })
        assertEquals("com.example.top", mapped.fingerprintPkg)
    }

    @Test
    fun emptyTreeMapsToEmptyWindowsAndNodes() {
        val mapped = NodeMapper.map(emptyList(), emptyList())
        assertTrue(mapped.windows.isEmpty())
        assertTrue(mapped.nodes.isEmpty())
        assertEquals("", mapped.fingerprintPkg)
        assertNull(mapped.ordinalByKey[NodeKey(1)])
    }
}
