package app.maya.memory.plancache

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.KeyValueStore
import app.maya.contracts.canonical
import app.maya.memory.ContentHash
import app.maya.text.Placeholder

internal sealed interface TemplateItem {
    data class Literal(val text: String) : TemplateItem
    data class Placeholder(val index: Int) : TemplateItem
}

internal data class CachedPlan(
    val template: String,
    val intent: IntentId,
    val placeholders: List<Placeholder.Kind>,
    val contentMode: ContentMode,
)

internal object PlanCacheStore {
    private const val KEY_PREFIX = "plancache."
    private const val INDEX_KEY = "plancache.index"

    fun load(store: KeyValueStore): List<CachedPlan> {
        val hash = store.get(INDEX_KEY) ?: return emptyList()
        val blob = store.get(KEY_PREFIX + hash) ?: return emptyList()
        return parse(blob)
    }

    fun save(store: KeyValueStore, entries: List<CachedPlan>) {
        val blob = encode(entries)
        val key = ContentHash.hex(blob)
        val previous = store.get(INDEX_KEY)
        if (previous != null && previous != key) store.put(KEY_PREFIX + previous, null)
        store.put(KEY_PREFIX + key, blob)
        store.put(INDEX_KEY, key)
    }

    fun encode(entries: List<CachedPlan>): String {
        val array = JsonValue.Arr(
            entries.map { entry ->
                JsonValue.Obj(
                    mapOf(
                        "template" to JsonValue.Str(entry.template),
                        "intent" to JsonValue.Str(entry.intent.name),
                        "slotPlaceholders" to JsonValue.Arr(
                            entry.placeholders.map { JsonValue.Str(it.name) },
                        ),
                        "contentMode" to JsonValue.Str(entry.contentMode.name),
                    ),
                )
            },
        )
        return array.canonical()
    }

    fun parse(blob: String): List<CachedPlan> {
        val tree = try {
            Json.parse(blob)
        } catch (e: IllegalArgumentException) {
            return emptyList()
        }
        if (tree !is JsonValue.Arr) return emptyList()
        return tree.items.mapNotNull { parseEntry(it) }
    }

    private fun parseEntry(item: JsonValue): CachedPlan? {
        if (item !is JsonValue.Obj) return null
        val template = (item.entries["template"] as? JsonValue.Str)?.value ?: return null
        val intent = (item.entries["intent"] as? JsonValue.Str)?.value
            ?.let { IntentId.fromNameOrNull(it) } ?: return null
        val placeholders = (item.entries["slotPlaceholders"] as? JsonValue.Arr)?.items
            ?.mapNotNull { (it as? JsonValue.Str)?.value }
            ?.mapNotNull { runCatching { Placeholder.Kind.valueOf(it) }.getOrNull() }
            ?: return null
        val contentMode = (item.entries["contentMode"] as? JsonValue.Str)?.value
            ?.let { runCatching { ContentMode.valueOf(it) }.getOrNull() } ?: return null
        return CachedPlan(template, intent, placeholders, contentMode)
    }

    fun blobKey(hash: String): String = KEY_PREFIX + hash

    fun indexKey(): String = INDEX_KEY
}
