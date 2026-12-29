package app.maya.platform.audio.speak

import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.canonical
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * SHA-256 cache key for a pre-synthesised line (base design §6.2: keyed by SHA-256 of
 * (text, speaker, pace, language, voice identity)).
 *
 * Canonical form is the contracts `JsonValue.canonical()` encoding of one object with the
 * five fields: sorted keys, no whitespace, NFC strings, exact integers. Same inputs give the
 * same key on JVM and device; any change in any of the five values gives a different key.
 */
object SpeakerCacheKey {
    /** Sarvam Bulbul pace range, from `pace.coerceIn(0.5, 2.0)` in `StreamingTts.buildPayload`. */
    val MIN_PACE_PERCENT: Int = 50
    val MAX_PACE_PERCENT: Int = 200

    fun isValidPace(pacePercent: Int): Boolean = pacePercent in MIN_PACE_PERCENT..MAX_PACE_PERCENT

    fun of(text: String, speakerId: String, pacePercent: Int, lang: Lang, voiceIdentity: String): String {
        require(text.isNotEmpty()) { "text must not be empty" }
        require(speakerId.isNotEmpty()) { "speakerId must not be empty" }
        require(isValidPace(pacePercent)) { "pacePercent out of range $MIN_PACE_PERCENT..$MAX_PACE_PERCENT" }
        require(voiceIdentity.isNotEmpty()) { "voiceIdentity must not be empty" }
        val payload = JsonValue.obj(
            "text" to JsonValue.Str(text),
            "speaker" to JsonValue.Str(speakerId),
            "pacePercent" to JsonValue.IntNum(java.math.BigInteger.valueOf(pacePercent.toLong())),
            "lang" to JsonValue.Str(lang.name),
            "voiceIdentity" to JsonValue.Str(voiceIdentity),
        ).canonical()
        return sha256Hex(payload)
    }

    /** SHA-256 of the UTF-8 bytes of [payload] as lowercase hex. */
    internal fun sha256Hex(payload: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
