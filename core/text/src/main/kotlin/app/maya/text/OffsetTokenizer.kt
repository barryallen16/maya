package app.maya.text

import java.text.Normalizer

/**
 * A token with half-open character offsets into the original utterance: `text.substring(start, end)`
 * equals [text]. Base design §3.2 (`:core:text` offsets tokeniser).
 */
data class Token(val text: String, val start: Int, val end: Int)

/**
 * Offset-preserving tokeniser. Base design §3.2 (`:core:text`).
 *
 * [normalise] is NFC, trims, and collapses whitespace to single U+0020. [tokenize] normalises and then
 * splits on whitespace: token text is the normalised form and joining token texts with a single space
 * equals the normalised text. [tokenizeRaw] keeps offsets into the original utterance: it splits the
 * original on runs of Unicode whitespace, one code point per token, and NFC-composes the token text so
 * `original.substring(start, end)` still reproduces it. Whitespace runs are never tokens.
 */
object OffsetTokenizer {
    private val WHITESPACE = Regex("\\s+")

    /** NFC, trim, collapse whitespace. Base design §3.2 (`:core:text`). */
    fun normalise(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC).trim().replace(WHITESPACE, " ")

    /** Normalised tokens without offsets. Round-trip: tokens joined with a space equal [normalise]. */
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

    /** Tokens with offsets into [text]. Adjacent tokens are separated by whitespace only. */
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
