package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import app.maya.contracts.LineSpec


data class PreSynthItem(val cacheKey: String, val line: LineSpec, val lang: Lang)

enum class ConfirmChannel { CALL, WHATSAPP, SMS }

sealed interface FirstByteAction {
    data object FromRest : FirstByteAction

    data object PlayCached : FirstByteAction

    data class Fail(val fellBackToCache: Boolean) : FirstByteAction
}

enum class VoiceMode { BULBUL, CLONED }

data class SpeakerChoice(val mode: VoiceMode, val speakerId: String) {
    val isCloned: Boolean get() = mode == VoiceMode.CLONED
    val voiceIdentity: String get() = VoiceSelection.voiceIdentity(mode, speakerId)
}

enum class TtsSource { BULBUL, CLONED }

object TtsFormat {
    val BULBUL_RATE_HZ: Int = 22050
    val CLONED_RATE_HZ: Int = 24000

    private val ALLOWED = setOf(22050, 24000)

    fun defaultRateFor(source: TtsSource): Int = when (source) {
        TtsSource.BULBUL -> BULBUL_RATE_HZ
        TtsSource.CLONED -> CLONED_RATE_HZ
    }

    fun isValid(rateHz: Int): Boolean = rateHz in ALLOWED

    fun requireValid(rateHz: Int): Int {
        require(isValid(rateHz)) { "unsupported TTS sample rate $rateHz" }
        return rateHz
    }
}

object VoiceSelection {
    fun defaultSpeaker(lang: Lang): String? = when (lang) {
        Lang.TA -> "gokul_ta_narration"
        Lang.HI -> null
        Lang.EN -> null
    }

    fun requireSpeaker(lang: Lang, speakerId: String? = null): String =
        speakerId ?: defaultSpeaker(lang) ?: throw IllegalArgumentException(
            "no Bulbul speaker id for ${lang.name}: base design §6.2 names only the Tamil default"
        )

    fun voiceIdentity(mode: VoiceMode, speakerId: String): String {
        require(speakerId.isNotEmpty()) { "speakerId must not be empty" }
        return when (mode) {
            VoiceMode.BULBUL -> "bulbul:$speakerId"
            VoiceMode.CLONED -> "cloned:$speakerId"
        }
    }

    fun voiceIdentity(lang: Lang): String = voiceIdentity(VoiceMode.BULBUL, requireSpeaker(lang))

    fun ttsLang(lang: Lang): String = when (lang) {
        Lang.TA -> "ta-IN"
        Lang.HI -> "hi-IN"
        Lang.EN -> "en-IN"
    }

    fun isTamilScript(text: String): Boolean {
        var tamil = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            if (cp !in 0x0B80..0x0BFF) return false
            tamil = true
        }
        return tamil
    }
}
