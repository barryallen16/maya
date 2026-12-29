package app.maya.screen.state

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.selector.Selector
import app.maya.screen.selector.SelectorMatcher
import app.maya.screen.selector.SelectorParser
import app.maya.screen.snapshot.OverlayEvaluator

data class StateMatch(
    val stateId: String,
    val overlays: Set<String> = emptySet(),
)

object StateMatcher {
    fun match(
        snapshot: ScreenSnapshot,
        states: List<StateSpec>,
        resolve: (String) -> String? = { null },
        overlays: Map<String, String> = emptyMap(),
    ): StateMatch? {
        val state = states.firstOrNull { matches(snapshot, it, resolve) } ?: return null
        return StateMatch(state.id, OverlayEvaluator.evaluate(snapshot, overlays, resolve))
    }

    fun matches(
        snapshot: ScreenSnapshot,
        spec: StateSpec,
        resolve: (String) -> String? = { null },
    ): Boolean {
        if (spec.allOf.isEmpty() && spec.anyOf.isEmpty()) return false
        if (spec.allOf.any { !exists(snapshot, it, resolve) }) return false
        if (spec.anyOf.isNotEmpty() && spec.anyOf.none { alt -> alt.isNotEmpty() && alt.all { exists(snapshot, it, resolve) } }) {
            return false
        }
        return spec.noneOf.none { exists(snapshot, it, resolve) }
    }

    fun exists(snapshot: ScreenSnapshot, raw: String, resolve: (String) -> String? = { null }): Boolean {
        val selector = SelectorParser.parse(raw)
        return SelectorMatcher.exists(snapshot, selector, refResolver(resolve))
    }

    internal fun refResolver(resolve: (String) -> String?): (String) -> Selector? {
        val cache = HashMap<String, Selector?>()
        return { name ->
            cache.getOrPut(name) {
                resolve(name)?.trim()?.takeIf { it.isNotEmpty() }?.let(SelectorParser::parse)
            }
        }
    }
}
