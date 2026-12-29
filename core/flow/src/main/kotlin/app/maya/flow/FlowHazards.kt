package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot

internal enum class HazardVerdict {
    BLOCKED,
    CONFIRM,
    CONFIRM_YES,
    SAFE,
}

internal class FlowHazards(private val snapshot: ScreenSnapshot, private val model: AppModel, private val screen: FlowScreen) {

    fun verdictFor(target: Node): HazardVerdict {
        if (matchesBlocked(target) || matchesNeverDismiss(target)) return HazardVerdict.BLOCKED
        if (matchesRequireYes(target)) return HazardVerdict.CONFIRM_YES
        if (matchesConfirm(target)) return HazardVerdict.CONFIRM
        for (descendant in screen.descendants(target)) {
            if (matchesBlocked(descendant) || matchesNeverDismiss(descendant)) return HazardVerdict.BLOCKED
            if (matchesRequireYes(descendant)) return HazardVerdict.CONFIRM_YES
            if (matchesConfirm(descendant)) return HazardVerdict.CONFIRM
        }
        val row = nearestClickableAncestor(target)
        if (row != null && row.key != target.key) {
            if (matchesBlocked(row) || matchesNeverDismiss(row)) return HazardVerdict.BLOCKED
            if (matchesRequireYes(row)) return HazardVerdict.CONFIRM_YES
            if (matchesConfirm(row)) return HazardVerdict.CONFIRM
        }
        return HazardVerdict.SAFE
    }

    fun pointBlocked(x: Int, y: Int): Boolean {
        val hit = hazardNodes()
        return hit.any { it.bounds.isVisible && it.bounds.contains(x, y) }
    }

    fun hazardNodes(): List<Node> =
        (model.hazards.blocked + model.hazards.confirmBefore).flatMap { screen.findNodes(it) }.distinctBy { it.key }

    fun hazardBounds(): List<Rect> = hazardNodes().filter { it.bounds.isVisible }.map { it.bounds }

    private fun matchesBlocked(node: Node): Boolean = matchesAny(model.hazards.blocked, node)

    private fun matchesNeverDismiss(node: Node): Boolean = matchesAny(model.hazards.neverDismiss, node)

    private fun matchesRequireYes(node: Node): Boolean = matchesAny(model.hazards.requireYesFor, node)

    private fun matchesConfirm(node: Node): Boolean = matchesAny(model.hazards.confirmBefore, node)

    private fun matchesAny(raws: List<String>, node: Node): Boolean =
        raws.any { raw -> screen.findNodes(raw).any { it.key == node.key } }

    private fun nearestClickableAncestor(node: Node): Node? {
        var current = node.parent
        var hops = 0
        while (current != null && hops < 3) {
            val parent = screen.findByKey(current) ?: break
            if (parent.flags.clickable) return parent
            current = parent.parent
            hops += 1
        }
        return null
    }
}
