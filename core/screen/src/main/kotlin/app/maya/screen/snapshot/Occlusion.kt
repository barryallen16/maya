package app.maya.screen.snapshot

import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo

data class ScreenInsets(val left: Int, val top: Int, val right: Int, val bottom: Int, val density: Float) {
    fun safeRect(screen: Rect): Rect =
        Rect(screen.l + left, screen.t + top, screen.r - right, screen.b - bottom)
}

object Occlusion {
    const val MIN_ON_SCREEN_DP: Float = 24f

    fun visible(snapshot: ScreenSnapshot, node: Node, insets: ScreenInsets): Boolean {
        val bounds = node.bounds
        if (!bounds.isVisible) return false
        val screen = screenRect(snapshot)
        val safe = insets.safeRect(screen)
        val visibleRect = intersection(bounds, safe) ?: return false
        if (visibleRect.width.toLong() * visibleRect.height < minVisibleAreaPx(insets)) return false

        val windows = snapshot.windows
        val nodeLayer = layerOf(windows, node.windowId)
        val cx = (bounds.l + bounds.r) / 2
        val cy = (bounds.t + bounds.b) / 2
        val index = nodeIndex(snapshot)
        val byKey = snapshot.nodes.associateBy { it.key }

        for (other in snapshot.nodes) {
            if (other.key == node.key) continue
            if (layerOf(windows, other.windowId) > nodeLayer && other.bounds.contains(cx, cy)) return false
        }
        for (other in snapshot.nodes) {
            if (other.key == node.key || other.windowId != node.windowId) continue
            if (!isLaterDrawn(other, node, index)) continue
            if (!other.bounds.contains(cx, cy)) continue
            if (isAncestorOrDescendant(byKey, node, other)) continue
            return false
        }
        return true
    }

    fun visibleNodes(snapshot: ScreenSnapshot, insets: ScreenInsets): List<Node> =
        snapshot.nodes.filter { visible(snapshot, it, insets) }

    fun screenRect(snapshot: ScreenSnapshot): Rect =
        snapshot.nodes.map { it.bounds }.filter { it.isVisible }.maxByOrNull { it.width.toLong() * it.height } ?: Rect(0, 0, 0, 0)

    private fun minVisibleAreaPx(insets: ScreenInsets): Long {
        val px = Math.round(MIN_ON_SCREEN_DP * insets.density)
        return px.toLong() * px.toLong()
    }

    private fun layerOf(windows: List<WindowInfo>, windowId: Int): Int =
        windows.firstOrNull { it.id == windowId }?.layer ?: Int.MIN_VALUE

    private fun nodeIndex(snapshot: ScreenSnapshot): Map<NodeKey, Int> =
        snapshot.nodes.withIndex().associate { it.value.key to it.index }

    private fun isLaterDrawn(other: Node, node: Node, index: Map<NodeKey, Int>): Boolean =
        other.drawOrder > node.drawOrder ||
            (other.drawOrder == node.drawOrder &&
                (index[other.key] ?: 0) > (index[node.key] ?: 0))

    private fun isAncestorOrDescendant(byKey: Map<NodeKey, Node>, node: Node, other: Node): Boolean =
        isDescendantOf(byKey, node, other.key) || isDescendantOf(byKey, other, node.key)

    private fun isDescendantOf(byKey: Map<NodeKey, Node>, node: Node, ancestorKey: NodeKey): Boolean {
        var current: NodeKey? = node.parent
        var hops = 0
        while (current != null && hops < 64) {
            if (current == ancestorKey) return true
            current = byKey[current]?.parent
            hops += 1
        }
        return false
    }

    private fun intersection(a: Rect, b: Rect): Rect? {
        val l = maxOf(a.l, b.l)
        val t = maxOf(a.t, b.t)
        val r = minOf(a.r, b.r)
        val bottom = minOf(a.b, b.b)
        return if (r > l && bottom > t) Rect(l, t, r, bottom) else null
    }
}
