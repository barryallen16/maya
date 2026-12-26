package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActionTest {
    @Test
    fun parsesCoreActions() {
        assertEquals(Action.Tap(14), Action.parse("tap 14"))
        assertEquals(Action.Tap(4), Action.parse("tap [4]"))
        assertEquals(Action.Type(4, "DJ"), Action.parse("type [4] DJ"))
        assertNull(Action.parse("type #search_edit_text DJ"))
        assertNull(Action.parse("type [foo] DJ"))
        assertEquals(Action.Point(500, 820), Action.parse("point 500 820"))
        assertEquals(Action.Type(3, "hello amma"), Action.parse("type 3 hello amma"))
        assertEquals(Action.Type(null, "hi"), Action.parse("type hi"))
        assertEquals(Action.Scroll("down", null), Action.parse("scroll down"))
        assertEquals(Action.Scroll("up", 5), Action.parse("scroll 5 up"))
        assertEquals(Action.Look, Action.parse("look"))
        assertEquals(Action.Done("Timer set"), Action.parse("done Timer set"))
        assertNull(Action.parse("unknown action"))
    }

    @Test
    fun clampsPointCoordinates() {
        assertEquals(Action.Point(0, 1000), Action.parse("point -10 1500"))
    }
}
