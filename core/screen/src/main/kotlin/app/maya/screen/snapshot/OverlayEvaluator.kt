package app.maya.screen.snapshot

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.Selector
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser

/**
 * Evaluates a model's `overlays` map (overlay name -> selector) against a snapshot. Base design
 * §5.2: orthogonal flags reported next to the one exclusive state, in declaration order.
 */
object OverlayEvaluator {
    /**
     * Returns the declared overlay names whose selector matches a node, in the map's order.
     * `@sel` references resolve through [resolve]; an unresolved reference matches nothing.
     */
    fun evaluate(
        snapshot: ScreenSnapshot,
        overlays: Map<String, String>,
        resolve: (String) -> String? = { null },
    ): Set<String> {
        val cache = HashMap<String, Selector?>()
        fun resolver(name: String): Selector? =
            cache.getOrPut(name) { resolve(name)?.trim()?.takeIf { it.isNotEmpty() }?.let(SelectorParser::parse) }
        val matched = LinkedHashSet<String>()
        for ((name, raw) in overlays) {
            val selector = raw.trim().takeIf { it.isNotEmpty() }?.let(SelectorParser::parse) ?: continue
            if (SelectorMatcher.findAll(snapshot, selector, ::resolver).isNotEmpty()) matched += name
        }
        return matched
    }
}
