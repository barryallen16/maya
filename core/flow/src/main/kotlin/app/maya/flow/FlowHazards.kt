package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot

/** Why a tap or type was refused at the hazard gate. */
internal enum class HazardVerdict {
    /** Target is blocked outright (FR-10). */
    BLOCKED,
    /** Target or a gesture point needs explicit user confirmation (FR-11). */
    CONFIRM,
    /** Target requires a spoken YES even when the step is not marked `irreversible` (FR-10). */
    CONFIRM_YES,
    /** No hazard on the target, its subtree or the gesture point. */
    SAFE,
}

/**
 * FR-10/11 hazard gate. Hazards are evaluated on the node the tap chain actually resolves to
 * plus its subtree, and on every node whose fresh bounds contain a gesture point in any window.
 */
internal class FlowHazards(private val snapshot: ScreenSnapshot, private val model: AppModel) {
    private val screen = FlowScreen(snapshot, model)

    /** Verdict for [target], using the resolved node plus its subtree (and its ancestors' rows). */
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

    /** True when [x], [y] lies inside the fresh bounds of any blocked or confirmBefore node in any window. */
    fun pointBlocked(x: Int, y: Int): Boolean {
        val hit = hazardNodes()
        return hit.any { it.bounds.isVisible && it.bounds.contains(x, y) }
    }

    /** All nodes matching `hazards.blocked` or `hazards.confirmBefore` in the snapshot. */
    fun hazardNodes(): List<Node> =
        (model.hazards.blocked + model.hazards.confirmBefore).flatMap { screen.findNodes(it) }.distinctBy { it.key }

    /** Blocked or confirmBefore bounds in every window, used for gesture-point rejection. */
    fun hazardBounds(): List<Rect> = hazardNodes().filter { it.bounds.isVisible }.map { it.bounds }

    /** True when the model's `hazards.blocked` matches any node in the target's subtree. */
    private fun matchesBlocked(node: Node): Boolean = matchesAny(model.hazards.blocked, node)

    /** `hazards.neverDismiss`: the node is never tapped or dismissed (FR-5). */
    private fun matchesNeverDismiss(node: Node): Boolean = matchesAny(model.hazards.neverDismiss, node)

    /** `hazards.requireYesFor`: requires a spoken YES even when the step is not `irreversible`. */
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
