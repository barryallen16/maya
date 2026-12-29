package app.maya.text

import java.text.Normalizer

data class Token(val text: String, val start: Int, val end: Int)

object OffsetTokenizer {
    private val WHITESPACE = Regex("\\s+")

    fun normalise(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).trim().replace(WHITESPACE, " ")

    fun tokenize(text: String): List<Token> {
        val normalized = normalise(text)
        if (normalized.isEmpty()) return emptyList()
        val tokens = ArrayList<Token>()
        var start = 0
        for (part in normalized.split(' ')) {
            tokens += Token(part, start, start + part.length)
            start += part.length + 1
        }
        return tokens
    }

    fun tokenizeRaw(text: String): List<Token> {
        val tokens = ArrayList<Token>()
        var start = 0
        for (match in WHITESPACE.findAll(text)) {
            if (match.range.first > start) tokens += rawToken(text, start, match.range.first)
            start = match.range.last + 1
        }
        if (start < text.length) tokens += rawToken(text, start, text.length)
        return tokens
    }

    private fun rawToken(text: String, start: Int, end: Int): Token {
        val raw = text.substring(start, end)
        val composed = Normalizer.normalize(raw, Normalizer.Form.NFC)
        return Token(composed, start, end)
    }
}
