package app.maya.platform.audio.speak

import app.maya.contracts.Lang

/**
 * Cloned-voice chunking and fallback rules (CLONED_VOICE_REQUIREMENTS.md R11–R14; base design §6.2).
 *
 * A cloning request accepts at most 1000 characters of text, so long output is split on
 * sentence then word boundaries without breaking a surrogate pair. A clamping request
 * failure never leaves the user in silence: the same line falls back to the default Bulbul
 * speaker for the language in the same turn.
 */
object ClonedVoiceSupport {
    /** Maximum characters per cloning request (CLONED_VOICE_REQUIREMENTS.md I5). */
    const val MAX_CHARS: Int = 1000

    private val SENTENCE_END = setOf('.', '!', '?', '।', '|')

    /**
     * Splits [text] into chunks of at most [maxChars] characters. Empty input gives an empty list.
     * Never exceeds the limit and never splits a surrogate pair.
     */
    fun chunk(text: String, maxChars: Int = MAX_CHARS): List<String> {
        require(maxChars >= 2) { "maxChars must allow one code point" }
        if (text.isEmpty()) return emptyList()
        val chunks = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val remaining = text.length - start
            if (remaining <= maxChars) {
                chunks += text.substring(start)
                break
            }
            val limit = start + maxChars
            val cut = boundaryAt(text, start, limit)
            chunks += text.substring(start, cut).trim()
            start = cut + (if (cut < text.length && text[cut].isWhitespace()) 1 else 0)
        }
        return chunks.filter { it.isNotEmpty() }
    }

    /**
     * The last split point in `[start, limit]`: prefer the last sentence end, else the last
     * whitespace, else the raw limit; never inside a surrogate pair. Always > start when the
     * remaining text is longer than the limit, since `maxChars >= 2`.
     */
    private fun boundaryAt(text: String, start: Int, limit: Int): Int {
        // A cut at index c splits a pair when text[c-1] is a high surrogate: back up until the
        // cut no longer lands between a high and a low surrogate.
        var safeLimit = limit
        while (safeLimit > start + 1 && Character.isHighSurrogate(text[safeLimit - 1])) safeLimit -= 1
        var sentence = -1
        var word = -1
        var i = safeLimit - 1
        while (i > start) {
            val c = text[i]
            if (c.isWhitespace() && word < 0) word = i
            if (c in SENTENCE_END) { sentence = i + 1; break }
            i--
        }
        if (sentence > start) return sentence
        return if (word > start) word else safeLimit
    }

    /**
     * Speaker choice for a line: the cloned voice [clonedVoiceId] when [cloneOk], else the Bulbul
     * speaker for [lang]. The two modes carry different ids, so a cloned voice id is never reported
     * as a Bulbul speaker. A cloned failure never breaks playback (CLONED_VOICE_REQUIREMENTS R12,
     * R13). [speakerId] is the caller-supplied Bulbul id, required for languages the design does
     * not name (hi/en).
     */
    fun fallback(
        cloneOk: Boolean,
        lang: Lang,
        clonedVoiceId: String,
        speakerId: String? = null,
    ): SpeakerChoice {
        require(clonedVoiceId.isNotEmpty()) { "clonedVoiceId must not be empty" }
        return if (cloneOk) {
            SpeakerChoice(VoiceMode.CLONED, clonedVoiceId)
        } else {
            SpeakerChoice(VoiceMode.BULBUL, VoiceSelection.requireSpeaker(lang, speakerId))
        }
    }

    /** Languages Sarvam cloning supports observed in testing: ta, hi, en (CLONED_VOICE_REQUIREMENTS.md). */
    fun supportsCloning(lang: Lang): Boolean = when (lang) {
        Lang.TA, Lang.HI, Lang.EN -> true
    }

    /** The Bulbul speaker [fallback] lands on for [lang], so callers never see silence. */
    fun fallbackSpeaker(lang: Lang, speakerId: String? = null): String = VoiceSelection.requireSpeaker(lang, speakerId)
}
