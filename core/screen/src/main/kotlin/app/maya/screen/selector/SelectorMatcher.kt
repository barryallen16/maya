package app.maya.screen.selector

import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.WindowInfo

/**
 * Evaluates parsed selectors against a [ScreenSnapshot].
 *
 * - `@name` references and `within:@name` resolve through `resolve`; unresolved references match nothing.
 * - `nth:<k>` is zero-based and `last` is the final match in document order (`drawOrder`, ties keep
 *   snapshot order).
 * - After matching, a parent/child pair carrying the same id or normalised label collapses to the
 *   clickable one (deepest clickable when both are clickable, deepest node when neither is), so the
 *   row counts once for `findUnique` and for `findAll`.
 * - All parent walks use a visited set capped at 64 hops.
 * - `visible` requires non-empty bounds, no zero-bounds ancestor, no higher-layer window covering the
 *   node centre, and no later-drawn unrelated node in the same window covering the centre.
 */
object SelectorMatcher {
    fun findAll(
        snapshot: ScreenSnapshot,
        selector: Selector,
        resolve: (String) -> Selector? = { null },
    ): List<Node> {
        val ctx = MatchContext(snapshot, resolve)
        val matched = snapshot.nodes.filter { matches(ctx, it, selector.expr) }
        return collapse(ctx, matched)
    }

    fun findFirst(
        snapshot: ScreenSnapshot,
        selector: Selector,
        resolve: (String) -> Selector? = { null },
    ): Node? = findAll(snapshot, selector, resolve).firstOrNull()

    fun findUnique(
        snapshot: ScreenSnapshot,
        selector: Selector,
        resolve: (String) -> Selector? = { null },
    ): Node? = findAll(snapshot, selector, resolve).singleOrNull()

    fun exists(
        snapshot: ScreenSnapshot,
        selector: Selector,
        resolve: (String) -> Selector? = { null },
    ): Boolean = findAll(snapshot, selector, resolve).isNotEmpty()
}

private class MatchContext(
    val snapshot: ScreenSnapshot,
    val resolve: (String) -> Selector?,
) {
    val byKey: Map<NodeKey, Node> = snapshot.nodes.associateBy { it.key }
    val indexByKey: Map<NodeKey, Int> = snapshot.nodes.withIndex().associate { it.value.key to it.index }
    val windows: Map<Int, WindowInfo> = snapshot.windows.associateBy { it.id }
    val activeRefs: MutableSet<String> = mutableSetOf()
}

private fun matches(ctx: MatchContext, node: Node, expr: SelectorExpr): Boolean = when (expr) {
    is And -> matchesAnd(ctx, node, expr)
    is Child -> matches(ctx, node, expr.child) &&
        node.parent?.let { ctx.byKey[it] }?.let { matches(ctx, it, expr.parent) } == true
    is Descendant -> matches(ctx, node, expr.descendant) &&
        ancestors(ctx, node).any { matches(ctx, it, expr.ancestor) }
    is RefAtom -> matchesRef(ctx, node, expr.name)
    is IdAtom -> matchesId(node, expr)
    is TextAtom -> matchesText(node, expr)
    is ClassAtom -> node.cls.equals(expr.name, ignoreCase = true) ||
        node.cls.substringAfterLast('.').equals(expr.name, ignoreCase = true)
    is PkgAtom -> node.pkg == expr.pkg
    is WindowAtom -> ctx.windows[node.windowId]?.type == expr.type
    is FlagAtom -> flagValue(ctx, node, expr.flag) == expr.expected
    is NthAtom -> nthNode(expr, orderedNodes(ctx, ctx.snapshot.nodes))?.key == node.key
    is HasAtom -> ctx.snapshot.nodes.any { d ->
        d.key != node.key && isDescendantOf(ctx, d, node.key) && matches(ctx, d, expr.expr)
    }
    is WithinAtom -> matchesWithin(ctx, node, expr.name)
    is TopLtAtom -> node.bounds.t < expr.value
    is BottomGtAtom -> node.bounds.b > expr.value
    is CoversScreenGeAtom -> coversScreen(ctx, node) >= expr.fraction
}

private fun matchesAnd(ctx: MatchContext, node: Node, expr: And): Boolean {
    val nth = expr.terms.filterIsInstance<NthAtom>()
    if (nth.isEmpty()) return expr.terms.all { matches(ctx, node, it) }
    val rest = expr.terms.filterNot { it is NthAtom }
    val base: SelectorExpr? = when (rest.size) {
        0 -> null
        1 -> rest[0]
        else -> And(rest)
    }
    val candidates = ctx.snapshot.nodes.filter { base == null || matches(ctx, it, base) }
    val ordered = orderedNodes(ctx, candidates)
    return nth.all { nthNode(it, ordered)?.key == node.key }
}

private fun matchesId(node: Node, expr: IdAtom): Boolean {
    val viewId = node.viewId ?: return false
    val stripped = viewId.substringAfter(":id/", viewId)
    val regex = expr.regex
    if (regex != null) return regex.matches(stripped)
    val value = expr.value ?: return false
    return if (value.contains(":id/")) viewId == value else stripped == value
}

private fun matchesText(node: Node, expr: TextAtom): Boolean {
    val raw = when (expr.field) {
        TextField.TEXT -> node.text
        TextField.DESC -> node.desc
        TextField.LABEL -> node.label
    }
    val value = normalizeText(raw)
    val regex = expr.regex
    if (regex != null) {
        return if (expr.substring) regex.containsMatchIn(value) else regex.matches(value)
    }
    val expected = expr.text ?: return false
    return if (expr.substring) {
        value.contains(expected, ignoreCase = true)
    } else {
        value.equals(expected, ignoreCase = true)
    }
}

private fun matchesRef(ctx: MatchContext, node: Node, name: String): Boolean {
    if (name in ctx.activeRefs) return false
    val selector = ctx.resolve(name) ?: return false
    ctx.activeRefs += name
    return try {
        matches(ctx, node, selector.expr)
    } finally {
        ctx.activeRefs -= name
    }
}

private fun matchesWithin(ctx: MatchContext, node: Node, name: String): Boolean {
    if (name in ctx.activeRefs) return false
    val selector = ctx.resolve(name) ?: return false
    ctx.activeRefs += name
    return try {
        ctx.snapshot.nodes.any { target ->
            target.key != node.key &&
                matches(ctx, target, selector.expr) &&
                (isDescendantOf(ctx, node, target.key) || containsBounds(node.bounds, target.bounds))
        }
    } finally {
        ctx.activeRefs -= name
    }
}

private fun containsBounds(inner: Rect, outer: Rect): Boolean =
    inner.isVisible && outer.isVisible &&
        inner.l >= outer.l && inner.t >= outer.t && inner.r <= outer.r && inner.b <= outer.b

private fun ancestors(ctx: MatchContext, node: Node): List<Node> {
    val out = mutableListOf<Node>()
    val visited = HashSet<NodeKey>()
    visited += node.key
    var current: NodeKey? = node.parent
    var hops = 0
    while (current != null && hops < 64 && visited.add(current)) {
        val parent = ctx.byKey[current] ?: break
        out += parent
        current = parent.parent
        hops += 1
    }
    return out
}

private fun isDescendantOf(ctx: MatchContext, node: Node, ancestorKey: NodeKey): Boolean =
    ancestors(ctx, node).any { it.key == ancestorKey }

private fun orderedNodes(ctx: MatchContext, nodes: List<Node>): List<Node> =
    nodes.sortedWith(compareBy({ it.drawOrder }, { ctx.indexByKey[it.key] ?: 0 }))

private fun nthNode(atom: NthAtom, ordered: List<Node>): Node? {
    val index = atom.index ?: (ordered.size - 1)
    return ordered.getOrNull(index)
}

private fun flagValue(ctx: MatchContext, node: Node, flag: NodeFlag): Boolean = when (flag) {
    NodeFlag.CLICKABLE -> node.flags.clickable
    NodeFlag.LONG_CLICKABLE -> node.flags.longClickable
    NodeFlag.EDITABLE -> node.flags.editable
    NodeFlag.SCROLLABLE -> node.flags.scrollable
    NodeFlag.CHECKABLE -> node.flags.checkable
    NodeFlag.CHECKED -> node.flags.checked
    NodeFlag.ENABLED -> node.flags.enabled
    NodeFlag.SELECTED -> node.flags.selected
    NodeFlag.FOCUSED -> node.flags.focused
    NodeFlag.FOCUSABLE -> node.flags.focusable
    NodeFlag.PASSWORD -> node.flags.password
    NodeFlag.VISIBLE -> isVisible(ctx, node)
}

private fun isVisible(ctx: MatchContext, node: Node): Boolean {
    if (!node.bounds.isVisible) return false
    if (ancestors(ctx, node).any { !it.bounds.isVisible }) return false
    val cx = (node.bounds.l + node.bounds.r) / 2
    val cy = (node.bounds.t + node.bounds.b) / 2
    val nodeLayer = ctx.windows[node.windowId]?.layer ?: Int.MIN_VALUE
    val nodeIndex = ctx.indexByKey[node.key] ?: 0
    for (other in ctx.snapshot.nodes) {
        if (other.key == node.key) continue
        val otherLayer = ctx.windows[other.windowId]?.layer ?: Int.MIN_VALUE
        if (otherLayer > nodeLayer && other.bounds.contains(cx, cy)) return false
        if (other.windowId != node.windowId) continue
        val otherIndex = ctx.indexByKey[other.key] ?: 0
        val later = other.drawOrder > node.drawOrder ||
            (other.drawOrder == node.drawOrder && otherIndex > nodeIndex)
        if (!later || !other.bounds.contains(cx, cy)) continue
        if (isDescendantOf(ctx, node, other.key) || isDescendantOf(ctx, other, node.key)) continue
        return false
    }
    return true
}

private fun coversScreen(ctx: MatchContext, node: Node): Double {
    if (!node.bounds.isVisible) return 0.0
    // Screen rect is (0,0) to the max right/bottom extent across snapshot nodes.
    val screenR = ctx.snapshot.nodes.maxOfOrNull { it.bounds.r } ?: 0
    val screenB = ctx.snapshot.nodes.maxOfOrNull { it.bounds.b } ?: 0
    val screenArea = screenR.toLong() * screenB.toLong()
    if (screenArea <= 0L) return 0.0
    val area = node.bounds.width.toLong() * node.bounds.height.toLong()
    return area.toDouble() / screenArea.toDouble()
}

private fun collapse(ctx: MatchContext, matched: List<Node>): List<Node> {
    if (matched.size < 2) return matched
    val matchedKeys = matched.mapTo(HashSet()) { it.key }
    val removed = HashSet<NodeKey>()
    for (node in matched) {
        val chain = mutableListOf(node)
        var current = node
        while (true) {
            val parent = current.parent?.let { ctx.byKey[it] } ?: break
            if (parent.key !in matchedKeys || !sameRow(parent, current)) break
            chain.add(0, parent)
            current = parent
        }
        if (chain.size < 2) continue
        val clickables = chain.filter { it.flags.clickable }
        val winner = when {
            clickables.isEmpty() -> chain.last()
            clickables.size == 1 -> clickables[0]
            else -> clickables.last()
        }
        chain.filter { it.key != winner.key }.forEach { removed += it.key }
    }
    return matched.filterNot { it.key in removed }
}

private fun sameRow(parent: Node, child: Node): Boolean {
    val id = parent.viewId
    if (id != null && id == child.viewId) return true
    val label = normalizeText(parent.label)
    return label.isNotEmpty() && label == normalizeText(child.label)
}
