package app.maya.memory.plancache

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.KeyValueStore
import app.maya.contracts.canonical
import app.maya.memory.ContentHash
import app.maya.text.Placeholder

/** A template item in a cached surface template: a literal token or a typed placeholder. */
internal sealed interface TemplateItem {
    data class Literal(val text: String) : TemplateItem
    data class Placeholder(val index: Int) : TemplateItem
}

/** One persisted plan template; matches the `{intent, slotPlaceholders, contentMode}` value in §7. */
internal data class CachedPlan(
    val template: String,
    val intent: IntentId,
    val placeholders: List<Placeholder.Kind>,
    val contentMode: ContentMode,
)

/**
 * Persistence for [PlanCache]. Base design §7 ("content-hash file key").
 * The blob lives under `plancache.<contentHash>` and `plancache.index` points at it, so the file
 * key is a content hash and the previous blob is deleted on write. Entries carry only the template,
 * intent, placeholder kinds and content mode — never a name, number or body (PRIV-1).
 */
internal object PlanCacheStore {
    private const val KEY_PREFIX = "plancache."
    private const val INDEX_KEY = "plancache.index"

    /** Reads all entries, or an empty list when absent or malformed. */
    fun load(store: KeyValueStore): List<CachedPlan> {
        val hash = store.get(INDEX_KEY) ?: return emptyList()
        val blob = store.get(KEY_PREFIX + hash) ?: return emptyList()
        return parse(blob)
    }

    /** Writes [entries] under their content-hash key and drops the previous blob when different. */
    fun save(store: KeyValueStore, entries: List<CachedPlan>) {
        val blob = encode(entries)
        val key = ContentHash.hex(blob)
        val previous = store.get(INDEX_KEY)
        if (previous != null && previous != key) store.put(KEY_PREFIX + previous, null)
        store.put(KEY_PREFIX + key, blob)
        store.put(INDEX_KEY, key)
    }

    /** Encodes [entries] as canonical JSON. */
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

    /** Parses a blob written by [encode]; malformed content is discarded rather than throwing. */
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

    /** The KV key holding the blob for [hash], for tests and inspection. */
    fun blobKey(hash: String): String = KEY_PREFIX + hash

    /** The index KV key. */
    fun indexKey(): String = INDEX_KEY
}
