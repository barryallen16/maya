package app.maya.platform.audio.speak

import app.maya.contracts.Lang

object ClonedVoiceSupport {
    const val MAX_CHARS: Int = 1000

    private val SENTENCE_END = setOf('.', '!', '?', '।', '|')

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

    private fun boundaryAt(text: String, start: Int, limit: Int): Int {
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

    fun supportsCloning(lang: Lang): Boolean = when (lang) {
        Lang.TA, Lang.HI, Lang.EN -> true
    }

    fun fallbackSpeaker(lang: Lang, speakerId: String? = null): String = VoiceSelection.requireSpeaker(lang, speakerId)
}
