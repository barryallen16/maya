package app.maya.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RectTest {
    @Test
    fun dimensionsAndVisibility() {
        val rect = Rect(10, 20, 110, 220)
        assertEquals(100, rect.width)
        assertEquals(200, rect.height)
        assertTrue(rect.isVisible)
    }

    @Test
    fun zeroBoundsAreNotVisible() {
        assertFalse(Rect(0, 0, 0, 0).isVisible)
        assertFalse(Rect(5, 5, 5, 50).isVisible)
        assertFalse(Rect(5, 5, 50, 5).isVisible)
        assertEquals(0, Rect(5, 5, 5, 50).width)
    }

    @Test
    fun reversedBoundsAreNotVisible() {
        val reversed = Rect(50, 50, 10, 10)
        assertEquals(-40, reversed.width)
        assertEquals(-40, reversed.height)
        assertFalse(reversed.isVisible)
    }

    @Test
    fun negativeCoordinatesWorkLikeAnyOther() {
        val rect = Rect(-20, -10, 0, 10)
        assertEquals(20, rect.width)
        assertEquals(20, rect.height)
        assertTrue(rect.isVisible)
        assertTrue(rect.contains(-1, 0))
        assertFalse(rect.contains(0, 0))
    }

    @Test
    fun containsIsHalfOpen() {
        val rect = Rect(10, 20, 110, 220)
        assertTrue(rect.contains(10, 20))
        assertTrue(rect.contains(109, 219))
        assertFalse(rect.contains(110, 220))
        assertFalse(rect.contains(9, 20))
        assertFalse(rect.contains(10, 19))
    }

    @Test
    fun intersectsRequiresOverlapAndVisibility() {
        val a = Rect(0, 0, 100, 100)
        assertTrue(a.intersects(Rect(50, 50, 150, 150)))
        assertTrue(a.intersects(Rect(10, 10, 20, 20)))
        assertTrue(a.intersects(a))
        assertFalse(a.intersects(Rect(100, 0, 200, 100)))
        assertFalse(a.intersects(Rect(0, 100, 100, 200)))
        assertFalse(a.intersects(Rect(0, 0, 0, 0)))
        assertFalse(Rect(0, 0, 0, 0).intersects(a))
        assertFalse(a.intersects(Rect(200, 200, 100, 100)))
    }
}
