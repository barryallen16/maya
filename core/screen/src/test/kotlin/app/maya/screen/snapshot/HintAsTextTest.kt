package app.maya.screen.snapshot

import app.maya.contracts.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HintAsTextTest {
    private val editableFlags = SnapshotFixtures.baseFlags.copy(editable = true, clickable = true)

    @Test
    fun showingHintFlagMovesTextIntoHint() {
        val node = SnapshotFixtures.node(
            key = 1,
            text = "Message",
            hint = "Message",
            bounds = Rect(0, 0, 200, 60),
            flags = editableFlags.copy(showingHintText = true),
        )
        assertTrue(HintAsText.isShowingHint(node))
        val out = HintAsText.apply(SnapshotFixtures.snapshot(listOf(node))).nodes.single()
        assertEquals("", out.text)
        assertEquals("Message", out.hint)
        assertEquals("Message", out.rawText)
    }

    @Test
    fun textEqualHintMovesTextIntoHint() {
        val node = SnapshotFixtures.node(
            key = 1,
            text = "Search\u00A0YouTube",
            hint = "Search YouTube",
            bounds = Rect(0, 0, 200, 60),
            flags = editableFlags,
        )
        assertTrue(HintAsText.isShowingHint(node))
        val out = HintAsText.apply(SnapshotFixtures.snapshot(listOf(node))).nodes.single()
        assertEquals("", out.text)
        assertEquals("Search YouTube", out.hint)
    }

    @Test
    fun typedTextIsNotShowingHint() {
        val node = SnapshotFixtures.node(
            key = 1,
            text = "coffee",
            hint = "Search",
            bounds = Rect(0, 0, 200, 60),
            flags = editableFlags,
        )
        assertFalse(HintAsText.isShowingHint(node))
        val out = HintAsText.apply(SnapshotFixtures.snapshot(listOf(node))).nodes.single()
        assertEquals("coffee", out.text)
        assertEquals("Search", out.hint)
    }

    @Test
    fun nonEditableTextEqualHintIsNotShowingHint() {
        val node = SnapshotFixtures.node(key = 1, text = "Message", hint = "Message")
        assertFalse(HintAsText.isShowingHint(node))
    }
}
