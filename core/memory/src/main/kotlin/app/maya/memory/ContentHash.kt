package app.maya.memory

import app.maya.contracts.JsonValue
import app.maya.contracts.canonical
import java.security.MessageDigest

internal object ContentHash {

    fun of(text: String): Long = ofCanonical(JsonValue.Str(text).canonical())

    fun hex(canonicalJson: String): String =
        MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun ofCanonical(canonicalJson: String): Long {
        val digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson.toByteArray(Charsets.UTF_8))
        var value = 0L
        for (i in 0 until 8) value = (value shl 8) or (digest[i].toLong() and 0xFF)
        return value
    }
}
