package app.maya.screen.snapshot

import app.maya.contracts.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class ZeroBoundsRuleTest {
    private val insets = ScreenInsets(left = 0, top = 0, right = 0, bottom = 0, density = 2f)
    private val clickableFlags = SnapshotFixtures.baseFlags.copy(clickable = true)
    private val scrollableFlags = SnapshotFixtures.baseFlags.copy(scrollable = true)

    private fun zeroNode(parent: Int?): app.maya.contracts.Node =
        SnapshotFixtures.node(key = 9, parent = parent, drawOrder = 9, bounds = Rect(0, 0, 0, 0))

    private fun chain(vararg flags: app.maya.contracts.NodeFlags): List<app.maya.contracts.Node> =
        flags.mapIndexed { index, flagFlags ->
            SnapshotFixtures.node(
                key = index,
                parent = if (index == 0) null else index - 1,
                drawOrder = index,
                bounds = Rect(0, 0, 1080, 2400),
                flags = flagFlags,
            )
        }

    @Test
    fun clickableAncestorWithinThreeHopsWins() {
        val nodes = chain(
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
            clickableFlags,
            SnapshotFixtures.baseFlags,
        ) + zeroNode(parent = 4)
        val snapshot = SnapshotFixtures.snapshot(nodes)
        val outcome = ZeroBoundsRule.resolve(snapshot, snapshot.nodes.last(), insets)
        assertEquals(ZeroBoundsOutcome.TapAncestor(nodes[3].key), outcome)
    }

    @Test
    fun clickableAncestorFourHopsAwayFails() {
        val nodes = chain(
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
        ) + zeroNode(parent = 4)
        val snapshot = SnapshotFixtures.snapshot(nodes)
        val outcome = ZeroBoundsRule.resolve(snapshot, snapshot.nodes.last(), insets)
        assertEquals(ZeroBoundsOutcome.NotActionable, outcome)
    }

    @Test
    fun scrollableAncestorScrollsIntoView() {
        val nodes = chain(
            SnapshotFixtures.baseFlags,
            scrollableFlags,
            SnapshotFixtures.baseFlags,
            SnapshotFixtures.baseFlags,
        ) + zeroNode(parent = 3)
        val snapshot = SnapshotFixtures.snapshot(nodes)
        val outcome = ZeroBoundsRule.resolve(snapshot, snapshot.nodes.last(), insets)
        assertEquals(ZeroBoundsOutcome.ScrollIntoView(nodes[1].key), outcome)
    }

    @Test
    fun noClickableAndNoScrollableIsNotActionable() {
        val nodes = chain(SnapshotFixtures.baseFlags, SnapshotFixtures.baseFlags) + zeroNode(parent = 1)
        val snapshot = SnapshotFixtures.snapshot(nodes)
        assertEquals(ZeroBoundsOutcome.NotActionable, ZeroBoundsRule.resolve(snapshot, snapshot.nodes.last(), insets))
    }

    @Test
    fun invisibleClickableAncestorIsSkipped() {
        val screen = SnapshotFixtures.screenNode()
        val hiddenClickable = SnapshotFixtures.node(
            key = 1,
            parent = 0,
            drawOrder = 1,
            bounds = Rect(0, 0, 0, 0),
            flags = clickableFlags,
        )
        val zero = zeroNode(parent = 1)
        val snapshot = SnapshotFixtures.snapshot(listOf(screen, hiddenClickable, zero))
        assertEquals(ZeroBoundsOutcome.NotActionable, ZeroBoundsRule.resolve(snapshot, zero, insets))
    }
}
