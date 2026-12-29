package app.maya.memory.prefs

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.KeyValueStore
import app.maya.memory.ContentHash

class AccountPrefs(private val store: KeyValueStore) : AccountPrefsPort {

    private var cached: AccountPrefsData? = null

    override fun get(): AccountPrefsData = cached ?: load().also { cached = it }

    override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
        val next = f(get())
        cached = next
        save(next)
    }

    private fun load(): AccountPrefsData {
        val blob = store.get(INDEX_KEY)?.let { store.get(KEY_PREFIX + it) } ?: return AccountPrefsData()
        return AccountPrefsCodec.decode(blob) ?: AccountPrefsData()
    }

    private fun save(data: AccountPrefsData) {
        val blob = AccountPrefsCodec.encode(data)
        val key = ContentHash.hex(blob)
        val previous = store.get(INDEX_KEY)
        if (previous != null && previous != key) store.put(KEY_PREFIX + previous, null)
        store.put(KEY_PREFIX + key, blob)
        store.put(INDEX_KEY, key)
    }

    private companion object {
        const val KEY_PREFIX = "prefs."
        const val INDEX_KEY = "prefs.index"
    }
}
