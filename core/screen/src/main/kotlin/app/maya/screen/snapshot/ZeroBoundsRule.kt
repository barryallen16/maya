package app.maya.screen.snapshot

import app.maya.contracts.A11yAction
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenSnapshot

sealed interface ZeroBoundsOutcome {
    data class TapAncestor(val ancestor: NodeKey) : ZeroBoundsOutcome

    data class ScrollIntoView(val scrollable: NodeKey) : ZeroBoundsOutcome

    data object NotActionable : ZeroBoundsOutcome
}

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
