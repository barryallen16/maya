package app.maya.screen.snapshot

import app.maya.contracts.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class SnapshotNormaliserTest {
    @Test
    fun nbspAndNarrowNbspBecomeSpace() {
        assertEquals("hello world", SnapshotNormaliser.normalise("hello\u00A0world"))
        assertEquals("hello world", SnapshotNormaliser.normalise("hello\u202Fworld"))
    }

    @Test
    fun hyphensAndColonAreMapped() {
        assertEquals("a-b", SnapshotNormaliser.normalise("a\u2010b"))
        assertEquals("a-b", SnapshotNormaliser.normalise("a\u2011b"))
        assertEquals("a:b", SnapshotNormaliser.normalise("a\uA789b"))
    }

    @Test
    fun zeroWidthAndTagCharactersAreStripped() {
        assertEquals("ab", SnapshotNormaliser.normalise("a\u200Bb"))
        assertEquals("ab", SnapshotNormaliser.normalise("a\u200C\u200E\u200F\uFEFF\u2064b"))
        assertEquals("ab", SnapshotNormaliser.normalise("a" + String(Character.toChars(0xE0001)) + String(Character.toChars(0xE007F)) + "b"))
    }

    @Test
    fun variationSelectorIsStrippedOnlyWhenRequested() {
        assertEquals("\uD83D\uDD14", SnapshotNormaliser.normalise("\uD83D\uDD14\uFE0F", stripVariationSelectors = true))
        assertEquals("\uD83D\uDD14\uFE0F", SnapshotNormaliser.normalise("\uD83D\uDD14\uFE0F"))
        assertEquals("a\uFE0Fb", SnapshotNormaliser.normalise("a\uFE0Fb"))
    }

    @Test
    fun whitespaceIsTrimmedAndCollapsed() {
        assertEquals("a b c", SnapshotNormaliser.normalise("  a \n\t b   c  "))
    }

    @Test
    fun snapshotNormalisationKeepsRawText() {
        val node = SnapshotFixtures.node(
            key = 1,
            text = "send\u00A0\u00A0message",
            desc = "type\u2011here",
            hint = "e\u200Bmail",
            rawText = "send\u00A0\u00A0message",
            bounds = Rect(0, 0, 10, 10),
        )
        val normalised = SnapshotNormaliser.normaliseSnapshot(SnapshotFixtures.snapshot(listOf(node)))
        val out = normalised.nodes.single()
        assertEquals("send message", out.text)
        assertEquals("type-here", out.desc)
        assertEquals("email", out.hint)
        assertEquals("send\u00A0\u00A0message", out.rawText)
    }
}
