package app.maya.memory

import app.maya.contracts.AudioQuality
import app.maya.contracts.KeyValueStore
import app.maya.contracts.Lang
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.contracts.Word

/** Shared test fixtures for `:core:memory` tests. */
internal object Tests {

    /** In-memory [KeyValueStore] with no listing API; null writes remove the key. */
    class FakeStore : KeyValueStore {
        val entries = linkedMapOf<String, String>()
        var gets = 0
            private set

        override fun get(k: String): String? {
            gets++
            return entries[k]
        }

        override fun put(k: String, v: String?) {
            if (v == null) entries.remove(k) else entries[k] = v
        }
    }
}

/** A single-utterance fixture whose words sit on the utterance text. */
internal fun utterance(text: String): Utterance = Utterance(
    text = text,
    words = text.split(' ').filter { it.isNotEmpty() }.mapIndexed { i, w ->
        Word(w, i * 10, i * 10 + 9, 0, w.length)
    },
    script = Script.LATIN,
    lang = Lang.EN,
    sttLangTag = null,
    quality = AudioQuality(0f, text.length * 10, clipped = false, route = Route.SPEAKER_OUT),
    source = UttSource.STREAM_FINAL,
)
