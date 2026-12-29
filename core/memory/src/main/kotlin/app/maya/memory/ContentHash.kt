package app.maya.memory

import app.maya.contracts.JsonValue
import app.maya.contracts.canonical
import java.security.MessageDigest

/** Stable content-hash keys for app-private memory files. Base design §3.2, §7. */
internal object ContentHash {

    /** SHA-256 of the canonical JSON of [text], folded to a Long for `MemoryKey`/file keys. */
    fun of(text: String): Long = ofCanonical(JsonValue.Str(text).canonical())

    /** SHA-256 of an already-canonical JSON document as lowercase hex. */
    fun hex(canonicalJson: String): String =
        MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** SHA-256 of an already-canonical JSON document folded to a Long. */
    fun ofCanonical(canonicalJson: String): Long {
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (digest[i].toLong() and 0xFF)
        return value
    }
}
