package app.maya.screen.snapshot

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.Selector
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser

object OverlayEvaluator {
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
