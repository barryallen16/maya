package app.maya.agent.core

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Mayura translations of Maya's own lines, by language. Fixed phrases are kept in a small
 * app-private file so each is translated once per language; lines that carry a name or place stay
 * in memory only. The key is derived from the line, its source language and the target language.
 */
class PhraseTranslations(private val file: File?, private val maxEntries: Int = MAX_ENTRIES) {
    private val saved = LinkedHashMap<String, String>()
    private val session = LinkedHashMap<String, String>()

    @Synchronized
    fun get(part: SpokenPart.Translate, lang: ReplyLanguage): String? {
        val key = key(part, lang)
        return saved[key] ?: session[key]
    }

    /** Remembers a translation; [persist] only for lines without the user's names or places. */
    @Synchronized
    fun put(part: SpokenPart.Translate, lang: ReplyLanguage, translated: String, persist: Boolean) {
        val clean = translated.trim()
        if (clean.isEmpty()) return
        val key = key(part, lang)
        val target = if (persist) saved else session
        target.remove(key)
        target[key] = clean
        while (target.size > maxEntries) target.remove(target.keys.first())
        if (persist) write()
    }

    private fun write() {
        val f = file ?: return
        runCatching {
            val o = JSONObject()
            for ((k, v) in saved) o.put(k, v)
            f.writeText(o.toString())
        }
    }

    companion object {
        const val MAX_ENTRIES = 300

        fun key(part: SpokenPart.Translate, lang: ReplyLanguage): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${part.source}|${lang.code}|${part.text}".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }.take(24)
        }

        fun load(file: File?): PhraseTranslations {
            val cache = PhraseTranslations(file)
            val raw = file?.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() } ?: return cache
            val o = runCatching { JSONObject(raw) }.getOrNull() ?: return cache
            for (k in o.keys()) {
                val v = o.optString(k)
                if (v.isNotBlank()) cache.saved[k] = v
            }
            return cache
        }
    }
}
