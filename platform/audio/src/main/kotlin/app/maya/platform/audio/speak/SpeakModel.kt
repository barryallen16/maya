package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import app.maya.contracts.LineSpec

/**
 * Pure data and rules for the Speaker path (base design §6.2, §11.2 PA3).
 *
 * Real playback (AudioTrack, streaming HTTP, cache files, AudioSession leases) needs device
 * probes PR-8 and PR-14 and lives outside this package; nothing here opens an audio device,
 * a socket or a file. All functions are deterministic and take plain values, so the rules
 * run on the JVM.
 */

/** One line scheduled for pre-synthesis: the rendered key plus the phrase it came from. */
data class PreSynthItem(val cacheKey: String, val line: LineSpec, val lang: Lang)

/** Channel of a pre-synthesised confirm template (base design §6.2: call/WhatsApp/SMS). */
enum class ConfirmChannel { CALL, WHATSAPP, SMS }

/** What the Speaker does after the first-byte timeout rule runs (base design §6.2). */
sealed interface FirstByteAction {
    /** The first audio byte arrived within the timeout; speak the streamed line. */
    data object FromRest : FirstByteAction

    /** The timeout expired and a pre-synthesised cached line exists; play it instead. */
    data object PlayCached : FirstByteAction

    /** The timeout expired and no cached line exists; the turn fails without audio. */
    data class Fail(val fellBackToCache: Boolean) : FirstByteAction
}

/** Voice mode: the cloned voice is optional and never required (CLONED_VOICE_REQUIREMENTS R7). */
enum class VoiceMode { BULBUL, CLONED }

/**
 * Which voice and speaker synthesises a line. [speakerId] is the Bulbul speaker id when
 * [mode] is [VoiceMode.BULBUL], and the cloned voice id when [mode] is [VoiceMode.CLONED]; the
 * two identities never mix so cached Bulbul audio cannot play for a cloned line
 * (CLONED_VOICE_REQUIREMENTS R15).
 */
data class SpeakerChoice(val mode: VoiceMode, val speakerId: String) {
    val isCloned: Boolean get() = mode == VoiceMode.CLONED
    val voiceIdentity: String get() = VoiceSelection.voiceIdentity(mode, speakerId)
}

/** Source of a TTS request; it decides the sample rate (base design §11.2 PA3: 22050/24000 Hz). */
enum class TtsSource { BULBUL, CLONED }

/** Sample-rate rules for TTS audio. */
object TtsFormat {
    /** Shortcut: base design names 22050/24000 Hz only; the mapping to source is not stated, so
     * Bulbul uses 22050 and the cloned WAV stream uses 24000 until a device probe says otherwise. */
    val BULBUL_RATE_HZ: Int = 22050
    val CLONED_RATE_HZ: Int = 24000

    private val ALLOWED = setOf(22050, 24000)

    fun defaultRateFor(source: TtsSource): Int = when (source) {
        TtsSource.BULBUL -> BULBUL_RATE_HZ
        TtsSource.CLONED -> CLONED_RATE_HZ
    }

    fun isValid(rateHz: Int): Boolean = rateHz in ALLOWED

    /** Returns [rateHz] when it is one of the two allowed rates; throws otherwise. */
    fun requireValid(rateHz: Int): Int {
        require(isValid(rateHz)) { "unsupported TTS sample rate $rateHz" }
        return rateHz
    }
}

/** Language to default Bulbul speaker and `ttsLang` rules (base design §6.2). */
object VoiceSelection {
    /**
     * Default Bulbul speaker per language, or null when the design names none. Tamil is named in
     * base design §6.2 (`gokul_ta_narration`); hi and en need a caller-supplied id.
     * `shortcut: the design names no hi/en Bulbul speaker ids, so hi/en return null until the
     * design/native review adds them; callers pass the id explicitly instead of inventing one.`
     */
    fun defaultSpeaker(lang: Lang): String? = when (lang) {
        Lang.TA -> "gokul_ta_narration"
        Lang.HI -> null
        Lang.EN -> null
    }

    /** [speakerId] when supplied, else the design-named default for [lang]; throws when neither exists. */
    fun requireSpeaker(lang: Lang, speakerId: String? = null): String =
        speakerId ?: defaultSpeaker(lang) ?: throw IllegalArgumentException(
            "no Bulbul speaker id for ${lang.name}: base design §6.2 names only the Tamil default"
        )

    /**
     * Voice identity used in the cache key (base design §6.2): the mode plus the id that actually
     * speaks the line. A cloned voice id is a different identity, so cached Bulbul audio is never
     * played for a cloned line (CLONED_VOICE_REQUIREMENTS R15), and vice versa.
     */
    fun voiceIdentity(mode: VoiceMode, speakerId: String): String {
        require(speakerId.isNotEmpty()) { "speakerId must not be empty" }
        return when (mode) {
            VoiceMode.BULBUL -> "bulbul:$speakerId"
            VoiceMode.CLONED -> "cloned:$speakerId"
        }
    }

    /** The default Bulbul speaker for [lang] as a cache identity; throws when the design names none. */
    fun voiceIdentity(lang: Lang): String = voiceIdentity(VoiceMode.BULBUL, requireSpeaker(lang))

    /** The `ttsLang` a row must advertise: `ta-IN`, `hi-IN`, `en-IN`. Base design §6.2. */
    fun ttsLang(lang: Lang): String = when (lang) {
        Lang.TA -> "ta-IN"
        Lang.HI -> "hi-IN"
        Lang.EN -> "en-IN"
    }

    /** True when every letter in [text] is Tamil script (ta tts is Tamil script, §6.2). */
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
