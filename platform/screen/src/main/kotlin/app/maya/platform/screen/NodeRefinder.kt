package app.maya.platform.screen

import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenSnapshot

/**
 * Re-finds a node from a basis snapshot in a fresh snapshot by key path. Base design §5.1:
 * identity is package, class, viewId, description and text; an ambiguous match is narrowed by the
 * ancestor chain, and a mismatch is a stale node.
 */
object NodeRefinder {
    private const val MAX_ANCESTOR_HOPS = 8

    /** The fresh node for [old] from [basis], or null when absent or ambiguous. */
    fun find(basis: ScreenSnapshot, old: Node, fresh: ScreenSnapshot): Node? {
        val candidates = fresh.nodes.filter { sameIdentity(it, old) }
        if (candidates.size <= 1) return candidates.firstOrNull()
        val chain = ancestorSignature(basis, old)
        return candidates.filter { ancestorSignature(fresh, it) == chain }.singleOrNull()
    }

    private fun sameIdentity(a: Node, b: Node): Boolean =
        a.pkg == b.pkg && a.cls == b.cls && a.viewId == b.viewId && a.desc == b.desc && a.text == b.text

    private fun ancestorSignature(snapshot: ScreenSnapshot, node: Node): List<String> {
        val byKey = snapshot.nodes.associateBy { it.key }
        val out = ArrayList<String>()
        var current: NodeKey? = node.parent
        var hops = 0
        while (current != null && hops < MAX_ANCESTOR_HOPS) {
            val parent = byKey[current] ?: break
            out += "${parent.cls}|${parent.viewId.orEmpty()}|${parent.desc}"
            current = parent.parent
            hops += 1
        }
        return out
    }
}
