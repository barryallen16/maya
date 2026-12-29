package app.maya.platform.audio.speak

import app.maya.contracts.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClonedVoiceSupportTest {
    @Test
    fun emptyTextGivesNoChunks() {
        assertEquals(emptyList<String>(), ClonedVoiceSupport.chunk(""))
    }

    @Test
    fun shortTextIsOneChunk() {
        assertEquals(listOf("Vanakkam."), ClonedVoiceSupport.chunk("Vanakkam."))
    }

    @Test
    fun chunkNeverExceedsLimit() {
        val text = (1..400).joinToString(" ") { "word$it" }
        val chunks = ClonedVoiceSupport.chunk(text, 100)
        assertTrue(chunks.isNotEmpty())
        chunks.forEach { assertTrue(it.length <= 100) }
        assertEquals(text.replace(Regex("\\s+"), " ").trim(), chunks.joinToString(" "))
    }

    @Test
    fun defaultLimitIsOneThousand() {
        assertEquals(1000, ClonedVoiceSupport.MAX_CHARS)
        val text = "a".repeat(2500)
        val chunks = ClonedVoiceSupport.chunk(text)
        assertEquals(3, chunks.size)
        chunks.forEach { assertTrue(it.length <= 1000) }
        assertEquals(2500, chunks.sumOf { it.length })
    }

    @Test
    fun prefersSentenceBoundaryOverHardSplit() {
        val sentence = "First sentence here. Second sentence here."
        val chunks = ClonedVoiceSupport.chunk(sentence + " " + "x".repeat(50), sentence.length + 10)
        assertTrue(chunks.first().endsWith("."))
    }

    @Test
    fun hardSplitsLongUnbrokenText() {
        val text = "z".repeat(250)
        val chunks = ClonedVoiceSupport.chunk(text, 100)
        assertEquals(3, chunks.size)
        chunks.forEach { assertTrue(it.length <= 100) }
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun emojiSurrogatePairsAreNeverSplit() {
        val text = "😀".repeat(200) // each emoji is 2 UTF-16 chars
        val chunks = ClonedVoiceSupport.chunk(text, 7)
        chunks.forEach { c ->
            assertTrue(c.length <= 7)
            assertFalse(Character.isLowSurrogate(c[0]))
            assertFalse(Character.isHighSurrogate(c[c.length - 1]))
        }
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun fallbackUsesClonedWhenOkAndBulbulWhenNot() {
        val cloned = ClonedVoiceSupport.fallback(cloneOk = true, lang = Lang.TA, clonedVoiceId = "svc-clone-1")
        assertTrue(cloned.isCloned)
        assertEquals(VoiceMode.CLONED, cloned.mode)
        assertEquals("svc-clone-1", cloned.speakerId)
        assertTrue(cloned.speakerId != "gokul_ta_narration")
        assertEquals("cloned:svc-clone-1", cloned.voiceIdentity)

        val bulbul = ClonedVoiceSupport.fallback(cloneOk = false, lang = Lang.TA, clonedVoiceId = "svc-clone-1")
        assertFalse(bulbul.isCloned)
        assertEquals(VoiceMode.BULBUL, bulbul.mode)
        assertEquals("gokul_ta_narration", bulbul.speakerId)
        assertEquals("bulbul:gokul_ta_narration", bulbul.voiceIdentity)
    }

    @Test
    fun hiAndEnFallbackRequiresAnExplicitBulbulSpeaker() {
        for (lang in listOf(Lang.HI, Lang.EN)) {
            try {
                ClonedVoiceSupport.fallback(cloneOk = false, lang = lang, clonedVoiceId = "svc-clone-1")
                throw AssertionError("expected rejection for ${lang.name}")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains(lang.name))
            }
            val bulbul = ClonedVoiceSupport.fallback(cloneOk = false, lang = lang, clonedVoiceId = "svc-clone-1", speakerId = "my-speaker")
            assertEquals(VoiceMode.BULBUL, bulbul.mode)
            assertEquals("my-speaker", bulbul.speakerId)
        }
    }

    @Test
    fun unsupportedLanguageFallsBackToBulbul() {
        assertTrue(ClonedVoiceSupport.supportsCloning(Lang.TA))
        assertEquals("gokul_ta_narration", ClonedVoiceSupport.fallbackSpeaker(Lang.TA))
        assertEquals("my-hi-speaker", ClonedVoiceSupport.fallbackSpeaker(Lang.HI, "my-hi-speaker"))
    }

    @Test
    fun noBoundaryWithinMaxCharsWithSurrogatePairAtLimitNeverSplitsPair() {
        // No sentence end and no whitespace, and the split limit lands on the low surrogate of 😀:
        // the only legal cut is before the pair, so the first chunk is shorter than maxChars.
        val text = "abcd😀efg" // UTF-16: a b c d H L e f g, so index 5 is the low surrogate
        val chunks = ClonedVoiceSupport.chunk(text, 5)
        chunks.forEach { c ->
            assertTrue(c.length <= 5)
            assertFalse(c.isEmpty())
            assertFalse(Character.isLowSurrogate(c[0]))
            assertFalse(Character.isHighSurrogate(c[c.length - 1]))
        }
        assertEquals(listOf("abcd", "😀efg"), chunks)
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun surrogatePairThatEndsExactlyAtTheLimitIsNeverSplit() {
        // maxChars = 2 and the pair occupies indices 0-1, so the raw limit falls right after it.
        val text = "😀ab"
        val chunks = ClonedVoiceSupport.chunk(text, 2)
        chunks.forEach { c ->
            assertTrue(c.length <= 2)
            assertFalse(c.isEmpty())
            assertFalse(Character.isLowSurrogate(c[0]))
            assertFalse(Character.isHighSurrogate(c[c.length - 1]))
        }
        assertEquals(text, chunks.joinToString(""))
    }
}
