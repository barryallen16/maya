package app.maya.platform.screen

import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowType
import app.maya.screen.snapshot.Occlusion

/** A gesture point in screen pixels. */
data class ScreenPoint(val x: Int, val y: Int)

/**
 * Gesture hazard policy. Base design §5.1, SAFE-10: a point must lie inside the screen and outside
 * every overlay window's bounds; a tap on a row avoids the bounds of its clickable children.
 */
object GesturePolicy {
    private const val GRID_STEPS = 6

    /** True when a gesture at `(x, y)` must be rejected. */
    fun rejects(snapshot: ScreenSnapshot, x: Int, y: Int): Boolean {
        val screen = Occlusion.screenRect(snapshot)
        if (!screen.isVisible || !screen.contains(x, y)) return true
        val overlayWindows = snapshot.windows
            .filter { it.type == WindowType.SYSTEM || it.type == WindowType.ACCESSIBILITY_OVERLAY }
            .map { it.id }
            .toSet()
        return snapshot.nodes.any { it.windowId in overlayWindows && it.bounds.contains(x, y) }
    }

    /**
     * First safe point inside [node]'s bounds, preferring the centre and staying outside every
     * clickable descendant's bounds, or null when no such point exists.
     */
    fun tapPoint(snapshot: ScreenSnapshot, node: Node): ScreenPoint? {
        val bounds = node.bounds
        if (!bounds.isVisible) return null
        val childButtons = clickableDescendantBounds(snapshot, node)
        val candidates = ArrayList<ScreenPoint>()
        candidates += ScreenPoint((bounds.l + bounds.r) / 2, (bounds.t + bounds.b) / 2)
        for (row in 1 until GRID_STEPS) {
            for (col in 1 until GRID_STEPS) {
                candidates += ScreenPoint(
                    bounds.l + bounds.width * col / GRID_STEPS,
                    bounds.t + bounds.height * row / GRID_STEPS,
                )
            }
        }
        return candidates.firstOrNull { point ->
            bounds.contains(point.x, point.y) &&
                childButtons.none { it.contains(point.x, point.y) } &&
                !rejects(snapshot, point.x, point.y)
        }
    }

    private fun clickableDescendantBounds(snapshot: ScreenSnapshot, node: Node): List<Rect> {
        val childrenByParent = snapshot.nodes.groupBy { it.parent }
        val out = ArrayList<Rect>()
        fun visit(key: NodeKey, depth: Int) {
            if (depth > MAX_DESCENDANT_DEPTH) return
            for (child in childrenByParent[key].orEmpty()) {
                if (clickable(child)) out += child.bounds
                visit(child.key, depth + 1)
            }
        }
        visit(node.key, 0)
        return out
    }

    private fun clickable(node: Node): Boolean = node.flags.enabled && node.flags.clickable

    private const val MAX_DESCENDANT_DEPTH = 6
}
