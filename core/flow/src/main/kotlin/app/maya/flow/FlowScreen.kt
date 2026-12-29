package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.appmodels.Predicate
import app.maya.appmodels.StateDef
import app.maya.contracts.Node
import app.maya.contracts.NodeKey
import app.maya.contracts.Rect
import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.Selector
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser
import app.maya.screen.state.MarkerVariant
import app.maya.screen.state.MarkerVariants
import app.maya.screen.state.StateMatcher
import app.maya.screen.state.StateSpec
import app.maya.screen.state.VariantEnvironment

internal class FlowScreen(
    private val snapshot: ScreenSnapshot,
    private val model: AppModel,
    env: VariantEnvironment,
) {
    private val variant: MarkerVariant? = MarkerVariants.choose(snapshot, model.variants.map { it.toMarker() }, env)
    private val selectors: Map<String, String> = MarkerVariants.applySelectors(model.selectors, variant)
    private val states: List<StateSpec> = MarkerVariants.applyStates(model.stateSpecs(), variant)

    private val byKey: Map<NodeKey, Node> = snapshot.nodes.associateBy { it.key }
    private val index: Map<NodeKey, Int> = snapshot.nodes.withIndex().associate { it.value.key to it.index }
    private val children: Map<NodeKey, List<Node>> =
        snapshot.nodes.groupBy { it.parent ?: NodeKey(-1) }
    private val selectorCache: MutableMap<String, Selector?> = HashMap()

    fun variantKey(): String? = variant?.key

    fun parse(raw: String): Selector? {
        if (!selectorCache.containsKey(raw)) {
            selectorCache[raw] = raw.trim().takeIf { it.isNotEmpty() }?.let(SelectorParser::parse)
        }
        return selectorCache[raw]
    }

    fun resolve(name: String): Selector? {
        val raw = selectors[name] ?: return null
        return parse(raw)
    }

    fun findNodes(raw: String): List<Node> = parse(raw)?.let { SelectorMatcher.findAll(snapshot, it, ::resolve) }.orEmpty()

    fun findFirst(raw: String): Node? = findNodes(raw).firstOrNull()

    fun findUnique(raw: String): Node? = findNodes(raw).singleOrNull()

    fun exists(raw: String): Boolean = findNodes(raw).isNotEmpty()

    fun findByKey(key: NodeKey): Node? = byKey[key]

    fun matchesAny(node: Node, raws: List<String>): Boolean =
        raws.any { raw -> findNodes(raw).any { it.key == node.key } }

    fun scrollableContainer(): Node? = ordered(snapshot.nodes).firstOrNull { it.flags.scrollable && isVisible(it) }

    fun matches(predicate: Predicate): Boolean {
        val nodes = findNodes(predicate.selector)
        if (nodes.size < predicate.minCount) return false
        val max = predicate.maxCount
        if (max != null && nodes.size > max) return false
        if (!predicate.visible) return true
        return nodes.any { isVisible(it) }
    }

    fun matchesAll(predicates: List<Predicate>): Boolean = predicates.all(::matches)

    fun stateId(states: List<StateSpec> = this.states, resolve: (String) -> String? = ::resolveRaw): String? =
        StateMatcher.match(snapshot, states, resolve)?.stateId

    fun systemStateId(specs: List<StateSpec>): String? = StateMatcher.match(snapshot, specs)?.stateId

    fun resolveRaw(name: String): String? = selectors[name]

    fun rootOf(node: Node): Node {
        var current = node
        var hops = 0
        while (hops < 64) {
            val parent = current.parent?.let { byKey[it] } ?: break
            current = parent
            hops += 1
        }
        return current
    }

    fun descendants(node: Node): List<Node> = subtree(node).drop(1)

    fun subtree(node: Node): List<Node> {
        val out = mutableListOf(node)
        val stack = ArrayDeque<Node>()
        children[node.key]?.forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val next = stack.removeLast()
            out += next
            children[next.key]?.forEach { stack.addLast(it) }
        }
        return out
    }

    fun clickableAncestors(node: Node, hops: Int): List<Node> {
        val out = mutableListOf<Node>()
        var current = node.parent
        var count = 0
        while (current != null && count < hops) {
            val parent = byKey[current] ?: break
            if (parent.flags.clickable) out += parent
            current = parent.parent
            count += 1
        }
        return out
    }

    fun clickableDescendants(node: Node): List<Node> = descendants(node).filter { it.flags.clickable && isVisible(it) }

    fun isVisible(node: Node): Boolean {
        if (!node.bounds.isVisible) return false
        if (node.flags.visibleToUser) return true
        val layer = snapshot.windows.firstOrNull { it.id == node.windowId }?.layer ?: 0
        val cx = (node.bounds.l + node.bounds.r) / 2
        val cy = (node.bounds.t + node.bounds.b) / 2
        val higher = snapshot.nodes.filter { other ->
            other.key != node.key &&
                (other.windowId != node.windowId &&
                    (snapshot.windows.firstOrNull { it.id == other.windowId }?.layer ?: 0) > layer &&
                    other.bounds.contains(cx, cy))
        }
        return higher.isEmpty()
    }

    fun ordered(nodes: List<Node>): List<Node> = nodes.sortedWith(compareBy({ it.drawOrder }, { index[it.key] ?: 0 }))

    companion object {
        fun intersects(a: Rect, b: Rect): Boolean = a.isVisible && b.isVisible && a.l < b.r && a.r > b.l && a.t < b.b && a.b > b.t
    }
}

internal fun AppModel.stateSpecs(): List<StateSpec> = states.map { it.toSpec() }

private fun StateDef.toSpec(): StateSpec =
    StateSpec(
        id = id,
        allOf = allOf.map { it.selector },
        anyOf = anyOf.map { set -> set.map { it.selector } },
        noneOf = noneOf.map { it.selector },
    )

internal fun app.maya.appmodels.VariantDef.toMarker(): MarkerVariant =
    MarkerVariant(
        key = key,
        markers = markers.map { it.selector },
        selectorsOverride = selectorsOverride,
        statesOverride = statesOverride.map { it.toSpec() },
        oem = oem,
        appVersionRange = appVersionRange,
    )
