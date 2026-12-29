package app.maya.screen.snapshot

import app.maya.contracts.A11yAction
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenSnapshot

/** Decision for acting on a zero-bounds node. Base design §5.1 zero-bounds rule. */
sealed interface ZeroBoundsOutcome {
    /** Tap [ancestor]: the nearest visible clickable ancestor within 3 hops, no scroll. */
    data class TapAncestor(val ancestor: NodeKey) : ZeroBoundsOutcome

    /** No clickable ancestor within 3 hops, and the node sits in a scrollable: scroll [scrollable] into view. */
    data class ScrollIntoView(val scrollable: NodeKey) : ZeroBoundsOutcome

    /** No ancestor to tap and no scrollable ancestor. */
    data object NotActionable : ZeroBoundsOutcome
}

/**
 * A zero-bounds node is never a state marker alone. To act on one: tap a visible clickable
 * ancestor within 3 hops; otherwise scroll it into view if it sits inside a scrollable;
 * otherwise it is not actionable. Base design §5.1.
 */
object ZeroBoundsRule {
    const val MAX_ANCESTOR_HOPS: Int = 3

    fun resolve(snapshot: ScreenSnapshot, node: Node, insets: ScreenInsets): ZeroBoundsOutcome {
        val byKey = snapshot.nodes.associateBy { it.key }
        val ancestors = ancestors(byKey, node, MAX_ANCESTOR_HOPS)
        val clickable = ancestors.firstOrNull {
            it.flags.clickable && hasClickAction(it) && Occlusion.visible(snapshot, it, insets)
        }
        if (clickable != null) return ZeroBoundsOutcome.TapAncestor(clickable.key)
        val scrollable = ancestors.firstOrNull { it.flags.scrollable } ?: return ZeroBoundsOutcome.NotActionable
        return ZeroBoundsOutcome.ScrollIntoView(scrollable.key)
    }

    private fun hasClickAction(node: Node): Boolean =
        node.actions.isEmpty() || A11yAction.CLICK in node.actions

    private fun ancestors(byKey: Map<NodeKey, Node>, node: Node, maxHops: Int): List<Node> {
        val out = mutableListOf<Node>()
        var current: NodeKey? = node.parent
        var hops = 0
        while (current != null && hops < maxHops) {
            val parent = byKey[current] ?: break
            out += parent
            current = parent.parent
            hops += 1
        }
        return out
    }
}
