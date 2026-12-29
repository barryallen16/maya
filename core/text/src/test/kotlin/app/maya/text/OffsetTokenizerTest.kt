package app.maya.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OffsetTokenizerTest {
    @Test
    fun normaliseIsNfcTrimCollapse() {
        assertEquals("Jaya kku", OffsetTokenizer.normalise("  Jaya   kku  "))
        assertEquals("அம்மா", OffsetTokenizer.normalise("அம்மா"))
        // NFD "a" + combining acute composes to "á" under NFC.
        assertEquals("á", OffsetTokenizer.normalise("a\u0301"))
    }

    @Test
    fun tokenizeSplitsOnWhitespaceAndJoinsBack() {
        val tokens = OffsetTokenizer.tokenize("  Jaya-க்கு   call  ")
        assertEquals("Jaya-க்கு call", OffsetTokenizer.normalise("  Jaya-க்கு   call  "))
        assertEquals("Jaya-க்கு", tokens.first().text)
        assertEquals("call", tokens.last().text)
        assertEquals(OffsetTokenizer.normalise("  Jaya-க்கு   call  "), tokens.joinToString(" ") { it.text })
    }

    @Test
    fun tokenOffsetsAreHalfOpenSpansIntoTheNormalisedTextWithoutExpanding() {
        // Tokens are text values; tokenizeRaw carries offsets into the original string.
        val raw = "  Jaya-க்கு   call Amma"
        val tokens = OffsetTokenizer.tokenizeRaw(raw)
        assertEquals(listOf("Jaya-க்கு", "call", "Amma"), tokens.map { it.text })
        tokens.forEach { assertEquals(raw.substring(it.start, it.end), it.text) }
    }

    @Test
    fun joiningRawTokenTextsReproducesTheOriginalWords() {
        val raw = "Ravi kitta sollu saapadu ready nu"
        val tokens = OffsetTokenizer.tokenizeRaw(raw)
        assertEquals(raw, tokens.joinToString(" ") { raw.substring(it.start, it.end) })
        assertEquals(raw, tokens.joinToString(" ") { it.text })
    }

    @Test
    fun joiningTokenTextsEqualsNormalisedText() {
        val raw = "  Ravi   kitta  sollu   "
        val tokens = OffsetTokenizer.tokenize(raw)
        assertEquals("Ravi kitta sollu", tokens.joinToString(" ") { it.text })
        assertEquals(OffsetTokenizer.normalise(raw), tokens.joinToString(" ") { it.text })
    }

    @Test
    fun emptyAndBlankInputsYieldNoTokens() {
        assertEquals(emptyList<Token>(), OffsetTokenizer.tokenize(""))
        assertEquals(emptyList<Token>(), OffsetTokenizer.tokenize("   "))
        assertEquals("", OffsetTokenizer.normalise("  \t\n " ))
        assertTrue(OffsetTokenizer.tokenizeRaw("  ").isEmpty())
    }

    @Test
    fun offsetsAreIntoTheOriginalUtterance() {
        val raw = "  umm adhu"
        val tokens = OffsetTokenizer.tokenizeRaw(raw)
        assertEquals(Token("umm", 2, 5), tokens[0])
        assertEquals(Token("adhu", 6, 10), tokens[1])
    }
}
