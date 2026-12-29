package app.maya.platform.screen

import android.accessibilityservice.AccessibilityService
import app.maya.contracts.A11yAction
import app.maya.contracts.GlobalAction
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowType
import app.maya.screen.snapshot.Occlusion
import app.maya.screen.snapshot.ScreenInsets
import app.maya.screen.snapshot.ZeroBoundsOutcome
import app.maya.screen.snapshot.ZeroBoundsRule

/** One way to dispatch an action chosen by [ActionPlanner]; the platform port executes it. */
sealed interface ActionPlan {
    /** Invoke an accessibility node action; [durationMs] is the fallback gesture press length. */
    data class NodeAction(val key: NodeKey, val action: A11yAction, val durationMs: Int) : ActionPlan

    /** Dispatch a gesture press at screen `(x, y)` for [durationMs]. */
    data class Gesture(val x: Int, val y: Int, val durationMs: Int) : ActionPlan

    /** No safe way to perform the action on this snapshot. */
    data object NotActionable : ActionPlan
}

/**
 * Pure tap-chain and action-target selection. Base design §5.1: tap chain is the target's
 * `ACTION_CLICK` (also clickable=false ListView rows, PR-1), the nearest clickable ancestor within
 * 3 hops, the single clickable descendant, then a gesture on the row's safe sub-rect.
 */
object ActionPlanner {
    const val MAX_ANCESTOR_HOPS = 3
    const val TAP_DURATION_MS = 60
    const val DEFAULT_LONG_PRESS_MS = 600
    private const val MAX_DESCENDANT_DEPTH = 6

    /** Resolves a tap on [key] to a node action or a gesture. */
    fun tap(snapshot: ScreenSnapshot, key: NodeKey, insets: ScreenInsets): ActionPlan {
        val node = snapshot.nodes.firstOrNull { it.key == key } ?: return ActionPlan.NotActionable
        if (!node.bounds.isVisible) return zeroBoundsTap(snapshot, node, insets)
        if (canClick(node)) return ActionPlan.NodeAction(node.key, A11yAction.CLICK, TAP_DURATION_MS)
        if (node.flags.enabled && isListViewRow(snapshot, node)) {
            return ActionPlan.NodeAction(node.key, A11yAction.CLICK, TAP_DURATION_MS)
        }
        clickableAncestor(snapshot, node, insets)?.let {
            return ActionPlan.NodeAction(it.key, A11yAction.CLICK, TAP_DURATION_MS)
        }
        singleClickableDescendant(snapshot, node, insets)?.let {
            return ActionPlan.NodeAction(it.key, A11yAction.CLICK, TAP_DURATION_MS)
        }
        val point = GesturePolicy.tapPoint(snapshot, node) ?: return ActionPlan.NotActionable
        return ActionPlan.Gesture(point.x, point.y, TAP_DURATION_MS)
    }

    /** Resolves a long press on [key] to `ACTION_LONG_CLICK` or a gesture of [ms] milliseconds. */
    fun longPress(snapshot: ScreenSnapshot, key: NodeKey, ms: Int): ActionPlan {
        val node = snapshot.nodes.firstOrNull { it.key == key } ?: return ActionPlan.NotActionable
        if (!node.flags.enabled || !node.bounds.isVisible) return ActionPlan.NotActionable
        val duration = ms.coerceIn(1, MAX_LONG_PRESS_MS)
        if (node.flags.longClickable || A11yAction.LONG_CLICK in node.actions) {
            return ActionPlan.NodeAction(node.key, A11yAction.LONG_CLICK, duration)
        }
        val point = GesturePolicy.tapPoint(snapshot, node) ?: return ActionPlan.NotActionable
        return ActionPlan.Gesture(point.x, point.y, duration)
    }

    /** Resolves a scroll on [key] (or the best visible scrollable when null) in [forward] direction. */
    fun scroll(snapshot: ScreenSnapshot, key: NodeKey?, forward: Boolean, insets: ScreenInsets): ActionPlan {
        val action = if (forward) A11yAction.SCROLL_FORWARD else A11yAction.SCROLL_BACKWARD
        val target: Node = when (key) {
            null -> bestScrollable(snapshot, insets) ?: return ActionPlan.NotActionable
            else -> {
                val node = snapshot.nodes.firstOrNull { it.key == key } ?: return ActionPlan.NotActionable
                if (node.flags.scrollable && node.flags.enabled) node
                else scrollableAncestor(snapshot, node) ?: bestScrollable(snapshot, insets) ?: return ActionPlan.NotActionable
            }
        }
        return ActionPlan.NodeAction(target.key, action, TAP_DURATION_MS)
    }

    /** Maps a [GlobalAction] to the platform `AccessibilityService.GLOBAL_ACTION_*` constant. */
    fun globalConstant(g: GlobalAction): Int = when (g) {
        GlobalAction.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
        GlobalAction.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
        GlobalAction.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
        GlobalAction.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        GlobalAction.QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
    }

    private fun zeroBoundsTap(snapshot: ScreenSnapshot, node: Node, insets: ScreenInsets): ActionPlan =
        when (val outcome = ZeroBoundsRule.resolve(snapshot, node, insets)) {
            is ZeroBoundsOutcome.TapAncestor ->
                ActionPlan.NodeAction(outcome.ancestor, A11yAction.CLICK, TAP_DURATION_MS)
            else -> ActionPlan.NotActionable
        }

    private fun canClick(node: Node): Boolean =
        node.flags.enabled && node.flags.clickable &&
            (node.actions.isEmpty() || A11yAction.CLICK in node.actions)

    private fun clickableAncestor(snapshot: ScreenSnapshot, node: Node, insets: ScreenInsets): Node? =
        ancestors(snapshot, node).firstOrNull { canClick(it) && Occlusion.visible(snapshot, it, insets) }

    private fun scrollableAncestor(snapshot: ScreenSnapshot, node: Node): Node? =
        ancestors(snapshot, node).firstOrNull { it.flags.scrollable && it.flags.enabled }

    private fun ancestors(snapshot: ScreenSnapshot, node: Node): List<Node> {
        val byKey = snapshot.nodes.associateBy { it.key }
        val out = ArrayList<Node>()
        var current: NodeKey? = node.parent
        while (current != null && out.size < MAX_ANCESTOR_HOPS) {
            val parent = byKey[current] ?: break
            out += parent
            current = parent.parent
        }
        return out
    }

    private fun isListViewRow(snapshot: ScreenSnapshot, node: Node): Boolean =
        ancestors(snapshot, node).any { it.cls.contains("ListView") }

    private fun singleClickableDescendant(snapshot: ScreenSnapshot, node: Node, insets: ScreenInsets): Node? {
        val clickable = clickableDescendants(snapshot, node)
        val only = clickable.singleOrNull() ?: return null
        return only.takeIf { Occlusion.visible(snapshot, it, insets) }
    }

    private fun clickableDescendants(snapshot: ScreenSnapshot, node: Node): List<Node> {
        val childrenByParent = snapshot.nodes.groupBy { it.parent }
        val out = ArrayList<Node>()
        fun visit(key: NodeKey, depth: Int) {
            if (depth > MAX_DESCENDANT_DEPTH) return
            for (child in childrenByParent[key].orEmpty()) {
                if (canClick(child)) out += child
                visit(child.key, depth + 1)
            }
        }
        visit(node.key, 0)
        return out
    }

    private fun bestScrollable(snapshot: ScreenSnapshot, insets: ScreenInsets): Node? {
        val visible = snapshot.nodes.filter {
            it.flags.scrollable && it.flags.enabled && Occlusion.visible(snapshot, it, insets)
        }
        if (visible.isEmpty()) return null
        val topAppId = snapshot.windows.filter { it.type == WindowType.APPLICATION }.maxByOrNull { it.layer }?.id
        val inTop = visible.filter { it.windowId == topAppId }
        val pool = if (inTop.isNotEmpty()) inTop else visible
        return pool.maxByOrNull { it.bounds.width.toLong() * it.bounds.height.toLong() }
    }

    private const val MAX_LONG_PRESS_MS = 30_000
}
