package app.maya.platform.screen

import app.maya.contracts.Rect
import app.maya.contracts.WindowInfo
import app.maya.contracts.WindowType
import app.maya.platform.screen.ScreenFixtures.applicationWindow
import app.maya.platform.screen.ScreenFixtures.flags
import app.maya.platform.screen.ScreenFixtures.node
import app.maya.platform.screen.ScreenFixtures.snapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturePolicyTest {
    @Test
    fun pointsOutsideTheScreenAreRejected() {
        val snap = snapshot(listOf(node(key = 1, bounds = Rect(0, 0, 200, 100))))
        assertTrue(GesturePolicy.rejects(snap, 200, 50))
        assertTrue(GesturePolicy.rejects(snap, 100, 100))
        assertTrue(GesturePolicy.rejects(snap, -1, 10))
        assertFalse(GesturePolicy.rejects(snap, 100, 50))
    }

    @Test
    fun pointsCoveredByAnOverlayWindowAreRejected() {
        val overlay = WindowInfo(2, WindowType.ACCESSIBILITY_OVERLAY, "app.maya", null, 2, active = false, focused = false)
        val snap = snapshot(
            nodes = listOf(
                node(key = 1, windowId = 1, bounds = Rect(0, 0, 200, 200)),
                node(key = 2, windowId = 2, bounds = Rect(60, 60, 120, 120)),
            ),
            windows = listOf(applicationWindow(), overlay),
        )
        assertTrue(GesturePolicy.rejects(snap, 80, 80))
        assertFalse(GesturePolicy.rejects(snap, 20, 20))
    }

    @Test
    fun tapPointAvoidsClickableChildBounds() {
        val row = node(key = 1, bounds = Rect(0, 0, 200, 100))
        val childButton = node(
            key = 2,
            parent = 1,
            bounds = Rect(80, 25, 120, 75),
            flags = flags(clickable = true),
            drawOrder = 1,
        )
        val snap = snapshot(listOf(row, childButton))
        val point = GesturePolicy.tapPoint(snap, row)
        assertNotNull(point)
        assertTrue(row.bounds.contains(point!!.x, point.y))
        assertFalse(childButton.bounds.contains(point.x, point.y))
    }

    @Test
    fun tapPointUsesTheCentreWhenNothingCoversIt() {
        val row = node(key = 1, bounds = Rect(0, 0, 200, 100), text = "Row")
        val point = GesturePolicy.tapPoint(snapshot(listOf(row)), row)
        assertEquals(ScreenPoint(100, 50), point)
    }

    @Test
    fun tapPointOfAZeroBoundsNodeIsNull() {
        val node = node(key = 1, bounds = Rect(0, 0, 0, 0), text = "Row")
        assertNull(GesturePolicy.tapPoint(snapshot(listOf(node)), node))
    }
}
