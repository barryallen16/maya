package app.maya.screen.snapshot

import app.maya.contracts.Rect
import app.maya.contracts.WindowType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcclusionTest {
    private val insets = ScreenInsets(left = 0, top = 100, right = 0, bottom = 100, density = 2f)

    @Test
    fun zeroBoundsNodeIsNotVisible() {
        val screen = SnapshotFixtures.screenNode()
        val node = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(0, 0, 0, 0))
        assertFalse(Occlusion.visible(SnapshotFixtures.snapshot(listOf(screen, node)), node, insets))
    }

    @Test
    fun nodeInsideSystemBarInsetsIsNotVisible() {
        val screen = SnapshotFixtures.screenNode()
        val node = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(100, 0, 400, 100))
        assertFalse(Occlusion.visible(SnapshotFixtures.snapshot(listOf(screen, node)), node, insets))
    }

    @Test
    fun nodeCoveredByLaterDrawnSiblingIsNotVisible() {
        val screen = SnapshotFixtures.screenNode()
        val target = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(200, 400, 400, 600))
        val cover = SnapshotFixtures.node(key = 2, drawOrder = 2, bounds = Rect(0, 300, 1080, 700))
        val snapshot = SnapshotFixtures.snapshot(listOf(screen, target, cover))
        assertFalse(Occlusion.visible(snapshot, target, insets))
        assertTrue(Occlusion.visible(snapshot, cover, insets))
    }

    @Test
    fun nodeCoveredByHigherLayerWindowIsNotVisible() {
        val app = SnapshotFixtures.window(id = 0, layer = 0)
        val overlay = SnapshotFixtures.window(id = 1, type = WindowType.ACCESSIBILITY_OVERLAY, layer = 10)
        val screen = SnapshotFixtures.screenNode()
        val target = SnapshotFixtures.node(key = 1, windowId = 0, drawOrder = 1, bounds = Rect(200, 400, 400, 600))
        val panel = SnapshotFixtures.node(key = 2, windowId = 1, drawOrder = 2, bounds = Rect(0, 300, 1080, 700))
        val snapshot = SnapshotFixtures.snapshot(listOf(screen, target, panel), windows = listOf(app, overlay))
        assertFalse(Occlusion.visible(snapshot, target, insets))
        assertTrue(Occlusion.visible(snapshot, panel, insets))
    }

    @Test
    fun nodeWithAtLeast24DpOnScreenIsVisible() {
        val screen = SnapshotFixtures.screenNode()
        // density 2: 24 dp = 48 px, so 48x48 px on-screen. A node 60 px tall overlaps the safe
        // area by 40 px over 300 px of width -> visible.
        val node = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(100, 60, 400, 140))
        assertTrue(Occlusion.visible(SnapshotFixtures.snapshot(listOf(screen, node)), node, insets))
    }

    @Test
    fun nodeWithLessThan24DpOnScreenIsNotVisible() {
        val screen = SnapshotFixtures.screenNode()
        val node = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(100, 80, 140, 120))
        assertFalse(Occlusion.visible(SnapshotFixtures.snapshot(listOf(screen, node)), node, insets))
    }

    @Test
    fun visibleNodesFiltersSnapshot() {
        val screen = SnapshotFixtures.screenNode()
        val visible = SnapshotFixtures.node(key = 1, drawOrder = 1, bounds = Rect(100, 300, 400, 500))
        val hidden = SnapshotFixtures.node(key = 2, drawOrder = 2, bounds = Rect(0, 0, 0, 0))
        val covered = SnapshotFixtures.node(key = 3, drawOrder = 3, bounds = Rect(500, 300, 700, 500))
        val cover = SnapshotFixtures.node(key = 4, drawOrder = 4, bounds = Rect(450, 250, 750, 550))
        val result = Occlusion.visibleNodes(
            SnapshotFixtures.snapshot(listOf(screen, visible, hidden, covered, cover)),
            insets,
        )
        assertEquals(listOf(screen, visible, cover), result)
    }
}
