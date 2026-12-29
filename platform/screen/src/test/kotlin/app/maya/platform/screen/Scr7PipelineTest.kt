package app.maya.platform.screen

import app.maya.contracts.Rect
import app.maya.platform.screen.ScreenFixtures.flags
import app.maya.platform.screen.ScreenFixtures.node
import app.maya.platform.screen.ScreenFixtures.snapshot
import app.maya.screen.state.FingerprintHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Scr7PipelineTest {
    @Test
    fun normalisesTextAndDescriptionBeforeHashing() {
        val nodes = listOf(
            node(
                key = 1,
                viewId = "com.example.app:id/search",
                text = "coffee\u00A0shop",
                desc = "Search\u2011bar",
                bounds = Rect(0, 0, 200, 50),
            ),
        )
        val out = Scr7Pipeline.apply(snapshot(nodes))
        val mapped = out.nodes.single()
        assertEquals("coffee shop", mapped.text)
        assertEquals("Search-bar", mapped.desc)
        assertEquals("coffee\u00A0shop", mapped.rawText)
        assertEquals(listOf("search=Search-bar"), out.fingerprint.markers)
        assertEquals(FingerprintHasher.hash(ScreenFixtures.PKG, null, listOf("search=Search-bar")), out.fingerprint.hash)
        assertEquals(ScreenFixtures.PKG, out.fingerprint.pkg)
    }

    @Test
    fun movesHintAsTextIntoHintAndLeavesTextEmpty() {
        val nodes = listOf(
            node(
                key = 1,
                viewId = "com.example.app:id/entry",
                text = "Message\u00A0Maya",
                hint = "Message Maya",
                bounds = Rect(0, 0, 200, 50),
                flags = flags(editable = true, showingHintText = true),
            ),
        )
        val out = Scr7Pipeline.apply(snapshot(nodes)).nodes.single()
        assertEquals("", out.text)
        assertEquals("Message Maya", out.hint)
        assertEquals("Message\u00A0Maya", out.rawText)
    }

    @Test
    fun aMaskedSnapshotStaysMaskedWithNoNodes() {
        val out = Scr7Pipeline.apply(snapshot(emptyList(), masked = true))
        assertTrue(out.masked)
        assertTrue(out.nodes.isEmpty())
    }
}
