package app.maya.memory.facts

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.KeyValueStore
import app.maya.contracts.canonical
import app.maya.memory.ContentHash

/** Result of teaching or forgetting a fact; overflow is reported, never silently dropped (§7). */
sealed interface FactsOutcome {
    /** Facts after the change. */
    data class Applied(val facts: List<String>) : FactsOutcome

    /** Rejected with [reason]: more than [PersonalFacts.MAX_FACTS] facts or a fact over [PersonalFacts.MAX_FACT_LENGTH]. */
    data class Rejected(val reason: Reason) : FactsOutcome

    /** Why a fact change was rejected. */
    enum class Reason { TOO_MANY, TOO_LONG, EMPTY }
}

/**
 * Taught/forgotten personal facts. Base design §7: "taught/forgotten by voice, ≤ 20 × 60 into the
 * labeller prefix". Each fact is ≤ [MAX_FACT_LENGTH] characters; at most [MAX_FACTS] facts are kept.
 * Overflow is rejected with a [FactsOutcome.Rejected], never silently dropped. [prefix] renders the
 * facts as the labeller prefix with no personal data beyond the facts themselves. Persisted under a
 * content-hash key in [store].
 */
class PersonalFacts(private val store: KeyValueStore) {

    private val facts = ArrayList<String>()

    init {
        facts.addAll(load())
    }

    /** Facts in teaching order. */
    fun facts(): List<String> = facts.toList()

    /** Renders the labeller prefix: one line per fact, no personal data beyond the facts. */
    fun prefix(): List<String> = facts.toList()

    /** Teaches [fact]; rejects an empty, over-long or over-capacity fact. */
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

    /** Forgets the fact at [index] (zero-based); out-of-range indices are rejected. */
    fun forget(index: Int): FactsOutcome {
        val fact = facts.getOrNull(index) ?: return FactsOutcome.Rejected(FactsOutcome.Reason.EMPTY)
        return forget(fact)
    }

    /** Forgets every fact equal to [fact]; rejects when none matched. */
    fun forget(fact: String): FactsOutcome {
        val removed = facts.removeAll { it == fact }
        if (!removed) return FactsOutcome.Rejected(FactsOutcome.Reason.EMPTY)
        save()
        return FactsOutcome.Applied(facts.toList())
    }

    /** Facts as a [KeyValueStore] blob under a content-hash key. */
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

        /** Encodes [facts] as canonical JSON. */
        internal fun encode(facts: List<String>): String =
            JsonValue.Arr(facts.map { JsonValue.Str(it) }).canonical()

        /** Decodes a blob; malformed input yields an empty list. */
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
