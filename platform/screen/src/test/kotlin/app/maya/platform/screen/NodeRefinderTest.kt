package app.maya.platform.screen

import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.platform.screen.ScreenFixtures.node
import app.maya.platform.screen.ScreenFixtures.snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NodeRefinderTest {
    @Test
    fun findsTheNodeByViewIdAndTextAfterBoundsChange() {
        val basis = snapshot(listOf(node(key = 1, viewId = "com.example.app:id/send", text = "Send")))
        val fresh = snapshot(
            listOf(node(key = 1, viewId = "com.example.app:id/send", text = "Send", bounds = Rect(0, 10, 100, 60))),
        )
        val found = NodeRefinder.find(basis, basis.nodes.single(), fresh)
        assertEquals(NodeKey(1), found?.key)
    }

    @Test
    fun returnsNullWhenTheNodeIsGone() {
        val basis = snapshot(listOf(node(key = 1, viewId = "com.example.app:id/send", text = "Send")))
        val fresh = snapshot(listOf(node(key = 1, viewId = "com.example.app:id/cancel", text = "Cancel")))
        assertNull(NodeRefinder.find(basis, basis.nodes.single(), fresh))
    }

    @Test
    fun ambiguousIdentitiesAreNarrowedByTheAncestorChain() {
        val basis = snapshot(
            listOf(
                node(key = 1, cls = "android.widget.ListView", desc = "Chats"),
                node(key = 2, parent = 1, cls = "android.view.View", desc = "Alice"),
                node(key = 3, cls = "android.widget.ListView", desc = "Calls"),
                node(key = 4, parent = 3, cls = "android.view.View", desc = "Alice"),
            ),
        )
        val fresh = snapshot(
            listOf(
                node(key = 1, cls = "android.widget.ListView", desc = "Calls"),
                node(key = 2, parent = 1, cls = "android.view.View", desc = "Alice"),
                node(key = 3, cls = "android.widget.ListView", desc = "Chats"),
                node(key = 4, parent = 3, cls = "android.view.View", desc = "Alice"),
            ),
        )
        val oldRow = basis.nodes.first { it.key == NodeKey(2) }
        val found = NodeRefinder.find(basis, oldRow, fresh)
        assertEquals(NodeKey(4), found?.key)
    }

    @Test
    fun ambiguousIdentitiesOnTheSameChainAreStale() {
        val basis = snapshot(
            listOf(
                node(key = 1, cls = "android.widget.ListView", desc = "Chats"),
                node(key = 2, parent = 1, cls = "android.view.View", desc = "Alice"),
                node(key = 3, parent = 1, cls = "android.view.View", desc = "Alice"),
            ),
        )
        val oldRow = basis.nodes.first { it.key == NodeKey(2) }
        assertNull(NodeRefinder.find(basis, oldRow, basis))
    }
}
