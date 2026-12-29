package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerifyLoopTest {
    private fun node(
        id: Int,
        pkg: String = "com.example.app",
        label: String = "Button",
        viewId: String? = "com.example.app:id/btn",
        left: Int = 100,
        top: Int = 200,
        right: Int = 300,
        bottom: Int = 280,
    ) = ScreenNode(
        id = id,
        packageName = pkg,
        label = label,
        role = "Button",
        viewId = viewId,
        bounds = Bounds(left, top, right, bottom),
        clickable = true,
        editable = false,
        scrollable = false,
    )

    @Test
    fun classifiesAllFiveOutcomes() {
        val before = ScreenTree("com.example.app", listOf(node(1, label = "Off")))
        val same = ScreenTree("com.example.app", listOf(node(1, label = "Off")))
        val toggled = ScreenTree("com.example.app", listOf(node(1, label = "On")))
        val otherApp = ScreenTree("com.other.app", listOf(node(1, pkg = "com.other.app", label = "Home")))

        assertEquals(VerifyOutcome.SUCCESS, VerifyLoop.classify(before, toggled, Action.Tap(1), executed = true))
        assertEquals(VerifyOutcome.FAILED, VerifyLoop.classify(before, same, Action.Tap(1), executed = true))
        assertEquals(VerifyOutcome.FAILED, VerifyLoop.classify(before, toggled, Action.Tap(1), executed = false))
        assertEquals(
            VerifyOutcome.DRIFTED,
            VerifyLoop.classify(before, otherApp, Action.Tap(1), executed = true, expectedPackage = "com.example.app"),
        )
        assertEquals(VerifyOutcome.UNEXPECTED, VerifyLoop.classify(before, otherApp, Action.Tap(1), executed = true))
        assertEquals(VerifyOutcome.UNKNOWN, VerifyLoop.classify(before, null, Action.Tap(1), executed = true))
        assertEquals(VerifyOutcome.UNKNOWN, VerifyLoop.classify(before, same, Action.Wait(300L), executed = true))
    }

    @Test
    fun streakIgnoresUnknownAndUnexpectedAndResetsOnSuccess() {
        val tracker = FailureStreakTracker(limit = 3)
        assertFalse(tracker.record(VerifyOutcome.FAILED, "tap:btn", "s1"))
        assertFalse(tracker.record(VerifyOutcome.UNKNOWN, "wait", "s1"))
        assertFalse(tracker.record(VerifyOutcome.UNEXPECTED, "tap:btn", "s2"))
        assertEquals(1, tracker.currentStreak())
        assertFalse(tracker.record(VerifyOutcome.DRIFTED, "tap:btn", "s1"))
        assertTrue(tracker.record(VerifyOutcome.FAILED, "tap:btn", "s1"))
        assertFalse(tracker.record(VerifyOutcome.SUCCESS, "tap:btn", "s1"))
        assertEquals(0, tracker.currentStreak())
    }

    @Test
    fun targetKeyUsesViewIdOrQuantizedCell() {
        val withId = node(1, viewId = "com.example.app:id/submit")
        val noId = node(2, viewId = null, left = 100, top = 200, right = 180, bottom = 280)
        assertEquals("tap:com.example.app:id/submit", VerifyLoop.targetKey(Action.Tap(1), withId))
        assertEquals("tap:3_3", VerifyLoop.targetKey(Action.Tap(2), noId))
    }
}
