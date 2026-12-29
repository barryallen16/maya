package app.maya.platform.audio.speak

import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.canonical
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object SpeakerCacheKey {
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

    internal fun sha256Hex(payload: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
