package app.maya.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SpanTest {
    @Test
    fun coversHalfOpenRange() {
        val span = Span(2, 7)
        assertEquals(5, span.length)
        assertFalse(span.isEmpty)
        assertTrue(span.inRange(7))
        assertFalse(span.inRange(6))
        assertTrue(2 in span)
        assertTrue(6 in span)
        assertFalse(7 in span)
        assertEquals("llo w", span.substringOf("hello world"))
    }

    @Test
    fun emptySpanIsValidAtTextEnd() {
        val span = Span(3, 3)
        assertEquals(0, span.length)
        assertTrue(span.isEmpty)
        assertTrue(span.inRange(3))
        assertFalse(3 in span)
        assertEquals("", span.substringOf("abc"))
    }

    @Test
    fun malformedSpanIsPreservedAndRejectedByHelpers() {
        val reversed = Span(5, 2)
        assertEquals(-3, reversed.length)
        assertTrue(reversed.isEmpty)
        assertFalse(reversed.inRange(10))
        assertFalse(5 in reversed)
        try {
            reversed.substringOf("919000000004")
            fail("reversed span must not slice text")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("out of range"))
        }

        val negative = Span(-1, 2)
        assertFalse(negative.inRange(10))
        try {
            negative.substringOf("919000000004")
            fail("negative span must not slice text")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("out of range"))
        }
    }

    @Test
    fun dataClassEquality() {
        assertEquals(Span(1, 4), Span(1, 4))
        assertFalse(Span(1, 4) == Span(1, 5))
    }
}
