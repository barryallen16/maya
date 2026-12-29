package app.maya.memory.facts

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.KeyValueStore
import app.maya.contracts.canonical
import app.maya.memory.ContentHash

sealed interface FactsOutcome {
    data class Applied(val facts: List<String>) : FactsOutcome

    data class Rejected(val reason: Reason) : FactsOutcome

    enum class Reason { TOO_MANY, TOO_LONG, EMPTY }
}

class PersonalFacts(private val store: KeyValueStore) {

    private val facts = ArrayList<String>()

    init {
        facts.addAll(load())
    }

    fun facts(): List<String> = facts.toList()

    fun prefix(): List<String> = facts.toList()

    fun teach(fact: String): FactsOutcome {
        val trimmed = fact.trim()
        if (trimmed.isEmpty()) return FactsOutcome.Rejected(FactsOutcome.Reason.EMPTY)
        if (trimmed.length > MAX_FACT_LENGTH) return FactsOutcome.Rejected(FactsOutcome.Reason.TOO_LONG)
        if (facts.size >= MAX_FACTS && trimmed !in facts) {
            return FactsOutcome.Rejected(FactsOutcome.Reason.TOO_MANY)
        }
        if (trimmed !in facts) facts += trimmed
        save()
        return FactsOutcome.Applied(facts.toList())
    }

    fun forget(index: Int): FactsOutcome {
        val fact = facts.getOrNull(index) ?: return FactsOutcome.Rejected(FactsOutcome.Reason.EMPTY)
        return forget(fact)
    }

    fun forget(fact: String): FactsOutcome {
        val removed = facts.removeAll { it == fact }
        if (!removed) return FactsOutcome.Rejected(FactsOutcome.Reason.EMPTY)
        save()
        return FactsOutcome.Applied(facts.toList())
    }

    internal fun save() {
        val blob = encode(facts)
        val key = ContentHash.hex(blob)
        val previous = store.get(INDEX_KEY)
        if (previous != null && previous != key) store.put(KEY_PREFIX + previous, null)
        store.put(KEY_PREFIX + key, blob)
        store.put(INDEX_KEY, key)
    }

    private fun load(): List<String> {
        val hash = store.get(INDEX_KEY) ?: return emptyList()
        val blob = store.get(KEY_PREFIX + hash) ?: return emptyList()
        return decode(blob).take(MAX_FACTS).map { it.take(MAX_FACT_LENGTH) }
    }

    companion object {
        const val MAX_FACTS = 20
        const val MAX_FACT_LENGTH = 60

        private const val KEY_PREFIX = "facts."
        private const val INDEX_KEY = "facts.index"

        internal fun encode(facts: List<String>): String =
            JsonValue.Arr(facts.map { JsonValue.Str(it) }).canonical()

        internal fun decode(blob: String): List<String> {
            val tree = try {
                Json.parse(blob)
            } catch (e: IllegalArgumentException) {
                return emptyList()
            }
            if (tree !is JsonValue.Arr) return emptyList()
            return tree.items.mapNotNull { (it as? JsonValue.Str)?.value }
        }
    }
}
