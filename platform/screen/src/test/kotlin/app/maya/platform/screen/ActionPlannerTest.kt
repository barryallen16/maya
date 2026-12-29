package app.maya.platform.screen

import android.accessibilityservice.AccessibilityService
import app.maya.contracts.A11yAction
import app.maya.contracts.GlobalAction
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.platform.screen.ScreenFixtures.NO_INSETS
import app.maya.platform.screen.ScreenFixtures.flags
import app.maya.platform.screen.ScreenFixtures.node
import app.maya.platform.screen.ScreenFixtures.snapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionPlannerTest {
    @Test
    fun clickableTargetUsesTheClickAction() {
        val target = node(key = 1, bounds = Rect(0, 0, 200, 100), flags = flags(clickable = true))
        val plan = ActionPlanner.tap(snapshot(listOf(target)), NodeKey(1), NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(1), A11yAction.CLICK, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun clickableFalseListViewRowStillAttemptsClick() {
        val list = node(key = 1, cls = "android.widget.ListView", bounds = Rect(0, 0, 200, 200))
        val row = node(key = 2, parent = 1, bounds = Rect(0, 0, 200, 50), text = "Row", drawOrder = 1)
        val plan = ActionPlanner.tap(snapshot(listOf(list, row)), NodeKey(2), NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(2), A11yAction.CLICK, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun nearestClickableAncestorWithinThreeHopsIsTapped() {
        val container = node(key = 1, bounds = Rect(0, 0, 200, 200), flags = flags(clickable = true))
        val row = node(key = 2, parent = 1, bounds = Rect(0, 0, 200, 50), text = "Row", drawOrder = 1)
        val plan = ActionPlanner.tap(snapshot(listOf(container, row)), NodeKey(2), NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(1), A11yAction.CLICK, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun clickableAncestorBeyondThreeHopsFallsToGesture() {
        val clickable = node(key = 1, bounds = Rect(0, 0, 300, 300), flags = flags(clickable = true))
        val a = node(key = 2, parent = 1, bounds = Rect(0, 0, 300, 60), drawOrder = 1)
        val b = node(key = 3, parent = 2, bounds = Rect(0, 0, 300, 60), drawOrder = 2, depth = 2)
        val c = node(key = 4, parent = 3, bounds = Rect(0, 0, 300, 60), drawOrder = 3, depth = 3)
        val row = node(key = 5, parent = 4, bounds = Rect(0, 0, 300, 60), text = "Row", drawOrder = 4, depth = 4)
        val plan = ActionPlanner.tap(snapshot(listOf(clickable, a, b, c, row)), NodeKey(5), NO_INSETS)
        assertEquals(ActionPlan.Gesture(150, 30, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun aSingleClickableDescendantIsTapped() {
        val container = node(key = 1, bounds = Rect(0, 0, 200, 200))
        val button = node(key = 2, parent = 1, bounds = Rect(0, 0, 200, 50), flags = flags(clickable = true), drawOrder = 1)
        val label = node(key = 3, parent = 1, bounds = Rect(0, 50, 200, 100), text = "Row", drawOrder = 2)
        val plan = ActionPlanner.tap(snapshot(listOf(container, button, label)), NodeKey(1), NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(2), A11yAction.CLICK, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun multipleClickableDescendantsFallToGesture() {
        val container = node(key = 1, bounds = Rect(0, 0, 200, 200), text = "Row")
        val left = node(key = 2, parent = 1, bounds = Rect(0, 0, 100, 50), flags = flags(clickable = true), drawOrder = 1)
        val right = node(key = 3, parent = 1, bounds = Rect(100, 0, 200, 50), flags = flags(clickable = true), drawOrder = 2)
        val plan = ActionPlanner.tap(snapshot(listOf(container, left, right)), NodeKey(1), NO_INSETS)
        assertEquals(ActionPlan.Gesture(100, 100, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun zeroBoundsNodeTapsItsVisibleClickableAncestor() {
        val container = node(key = 1, bounds = Rect(0, 0, 200, 100), flags = flags(clickable = true))
        val hidden = node(key = 2, parent = 1, bounds = Rect(0, 0, 0, 0), text = "Hidden", drawOrder = 1)
        val plan = ActionPlanner.tap(snapshot(listOf(container, hidden)), NodeKey(2), NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(1), A11yAction.CLICK, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun nonClickableLeafFallsToGestureAtItsCentre() {
        val row = node(key = 1, bounds = Rect(0, 0, 200, 100), text = "Row")
        val plan = ActionPlanner.tap(snapshot(listOf(row)), NodeKey(1), NO_INSETS)
        assertEquals(ActionPlan.Gesture(100, 50, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun globalActionsMapToThePlatformConstants() {
        assertEquals(AccessibilityService.GLOBAL_ACTION_BACK, ActionPlanner.globalConstant(GlobalAction.BACK))
        assertEquals(AccessibilityService.GLOBAL_ACTION_HOME, ActionPlanner.globalConstant(GlobalAction.HOME))
        assertEquals(AccessibilityService.GLOBAL_ACTION_RECENTS, ActionPlanner.globalConstant(GlobalAction.RECENTS))
        assertEquals(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, ActionPlanner.globalConstant(GlobalAction.NOTIFICATIONS))
        assertEquals(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, ActionPlanner.globalConstant(GlobalAction.QUICK_SETTINGS))
    }

    @Test
    fun tapOfAnUnknownKeyIsNotActionable() {
        val row = node(key = 1, bounds = Rect(0, 0, 200, 100), text = "Row")
        assertEquals(ActionPlan.NotActionable, ActionPlanner.tap(snapshot(listOf(row)), NodeKey(99), NO_INSETS))
    }

    @Test
    fun longPressUsesLongClickActionWhenDeclared() {
        val target = node(key = 1, bounds = Rect(0, 0, 200, 100), flags = flags(longClickable = true))
        val plan = ActionPlanner.longPress(snapshot(listOf(target)), NodeKey(1), 800)
        assertEquals(ActionPlan.NodeAction(NodeKey(1), A11yAction.LONG_CLICK, 800), plan)
    }

    @Test
    fun longPressFallsToGestureWhenNotDeclared() {
        val target = node(key = 1, bounds = Rect(0, 0, 200, 100), text = "Row")
        val plan = ActionPlanner.longPress(snapshot(listOf(target)), NodeKey(1), 600)
        assertEquals(ActionPlan.Gesture(100, 50, 600), plan)
    }

    @Test
    fun scrollOnAScrollableNodeUsesTheScrollAction() {
        val target = node(key = 1, bounds = Rect(0, 0, 200, 200), flags = flags(scrollable = true))
        assertEquals(
            ActionPlan.NodeAction(NodeKey(1), A11yAction.SCROLL_FORWARD, ActionPlanner.TAP_DURATION_MS),
            ActionPlanner.scroll(snapshot(listOf(target)), NodeKey(1), forward = true, insets = NO_INSETS),
        )
        assertEquals(
            ActionPlan.NodeAction(NodeKey(1), A11yAction.SCROLL_BACKWARD, ActionPlanner.TAP_DURATION_MS),
            ActionPlanner.scroll(snapshot(listOf(target)), NodeKey(1), forward = false, insets = NO_INSETS),
        )
    }

    @Test
    fun scrollWalksUpToAScrollableAncestor() {
        val list = node(key = 1, bounds = Rect(0, 0, 200, 200), flags = flags(scrollable = true))
        val row = node(key = 2, parent = 1, bounds = Rect(0, 0, 200, 50), text = "Row", drawOrder = 1)
        val plan = ActionPlanner.scroll(snapshot(listOf(list, row)), NodeKey(2), forward = false, insets = NO_INSETS)
        assertEquals(ActionPlan.NodeAction(NodeKey(1), A11yAction.SCROLL_BACKWARD, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun scrollWithoutAKeyPicksTheLargestVisibleScrollableInTheTopApplicationWindow() {
        val small = node(key = 1, bounds = Rect(0, 0, 100, 100), flags = flags(scrollable = true))
        val large = node(key = 2, bounds = Rect(0, 100, 400, 500), flags = flags(scrollable = true), drawOrder = 1)
        val plan = ActionPlanner.scroll(
            snapshot(listOf(small, large)),
            key = null,
            forward = true,
            insets = NO_INSETS,
        )
        assertEquals(ActionPlan.NodeAction(NodeKey(2), A11yAction.SCROLL_FORWARD, ActionPlanner.TAP_DURATION_MS), plan)
    }

    @Test
    fun scrollWithNoScrollableIsNotActionable() {
        val row = node(key = 1, bounds = Rect(0, 0, 200, 100), text = "Row")
        assertEquals(ActionPlan.NotActionable, ActionPlanner.scroll(snapshot(listOf(row)), key = null, forward = true, insets = NO_INSETS))
        assertEquals(ActionPlan.NotActionable, ActionPlanner.scroll(snapshot(listOf(row)), key = NodeKey(99), forward = true, insets = NO_INSETS))
    }
}
