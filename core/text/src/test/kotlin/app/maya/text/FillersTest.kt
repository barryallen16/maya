package app.maya.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FillersTest {
    @Test
    fun fillerSetsCoverAllThreeLanguages() {
        listOf("umm", "aa", "adhu", "apdiye", "uh", "hmm", "okay so", "like", "haan-haan", "matlab", "accha")
            .forEach { assertTrue("$it should be a filler", Fillers.isFiller(it)) }
    }

    @Test
    fun fillerOnlyUtteranceIsDetected() {
        assertTrue(Fillers.isFillerOnly(listOf("umm", "aa", "adhu", "apdiye")))
        assertTrue(Fillers.isFillerOnly(listOf("uh", "hmm")))
        assertTrue(Fillers.isFillerOnly(listOf("haan-haan", "matlab", "accha", "hmm")))
    }

    @Test
    fun refusalTokensAreNotFillers() {
        assertFalse(Fillers.isFillerOnly(listOf("call", "Amma")))
        assertFalse(Fillers.isFillerOnly(listOf("umm", "call", "Amma")))
        assertFalse(Fillers.isFillerOnly(emptyList()))
        assertFalse(Fillers.isFiller("call"))
    }

    @Test
    fun stripFillersKeepsContentInOrder() {
        assertEquals(listOf("call", "Amma"), Fillers.stripFillers(listOf("umm", "call", "aa", "Amma", "adhu")))
        assertEquals(listOf("ravi"), Fillers.stripFillers(listOf("like", "ravi", "hmm")))
        assertEquals(emptyList<String>(), Fillers.stripFillers(listOf("umm", "aa")))
    }

    @Test
    fun fillerMatchingIsNormalisedAndCaseInsensitive() {
        assertTrue(Fillers.isFiller("UMM"))
        assertTrue(Fillers.isFiller("  okay   so  "))
        assertTrue(Fillers.isFiller("matlab,"))
    }

    @Test
    fun fillerTokensAreDocumentedPerLanguage() {
        assertEquals(setOf("umm", "aa", "adhu", "apdiye", "uh", "hmm", "okay so", "like",
            "haan-haan", "matlab", "accha"), Fillers.TOKENS)
    }
}
