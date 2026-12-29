package app.maya.testkit

import app.maya.contracts.KeyValueStore

/** In-memory key-value store; records reads and writes, null writes remove the key. */
class FakeKeyValueStore : KeyValueStore {
    val entries = linkedMapOf<String, String>()
    val gets = mutableListOf<String>()
    val puts = mutableListOf<Pair<String, String?>>()

    override fun get(k: String): String? {
        gets += k
        return entries[k]
    }

    override fun put(k: String, v: String?) {
        puts += k to v
        if (v == null) entries.remove(k) else entries[k] = v
    }
}
