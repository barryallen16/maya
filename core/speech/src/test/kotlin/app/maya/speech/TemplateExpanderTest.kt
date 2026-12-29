package app.maya.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TemplateExpanderTest {

    private val templates = listOf(
        Template("T1", "Maya, {name} is not installed.", listOf("name")),
        Template("T2", "Maya, I need {grant} permission.", listOf("grant")),
        Template("T3", "Maya, {name} needs {grant}.", listOf("name", "grant")),
    )

    @Test
    fun templateWithNoSlotIsRejected() {
        try {
            Template("T0", "no slots here", emptyList())
            fail("expected rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.startsWith("template T0 has no slot"))
        }
    }

    @Test
    fun expansionIsCappedAtFourVariants() {
        val five = listOf(
            Template("A", "{name} one", listOf("name")),
            Template("B", "{name} two", listOf("name")),
            Template("C", "{name} three", listOf("name")),
            Template("D", "{name} four", listOf("name")),
            Template("E", "{name} five", listOf("name")),
        )
        val expander = TemplateExpander(five, prefix = "")
        assertEquals(4, expander.expand(mapOf("name" to "WhatsApp")).size)
        assertEquals(4, TemplateExpander.MAX_VARIANTS)
    }

    @Test
    fun prefixIsStrippedBeforeMatching() {
        val expander = TemplateExpander(templates, prefix = "Maya, ")
        val out = expander.expand(mapOf("name" to "WhatsApp", "grant" to "LOCATION"))
        assertEquals(listOf("WhatsApp is not installed.", "I need LOCATION permission.", "WhatsApp needs LOCATION."),
            out.map { it.text })
    }

    @Test
    fun citedPhraseKeepsTemplateIdAndArgs() {
        val expander = TemplateExpander(templates, prefix = "Maya, ")
        val out = expander.expand(mapOf("name" to "WhatsApp", "grant" to "LOCATION"))
        assertEquals("T1", out.first().templateId)
        assertEquals(mapOf("name" to "WhatsApp"), out.first().args)
        assertEquals("T2", out[1].templateId)
        assertEquals(mapOf("grant" to "LOCATION"), out[1].args)
        assertEquals(setOf("name", "grant"), out[2].args.keys)
    }

    @Test
    fun indianLanguageTagsAcceptedOnScriptClass() {
        assertTrue(TemplateExpander.acceptsIndianLanguage("ta-IN"))
        assertTrue(TemplateExpander.acceptsIndianLanguage("ml-IN"))
        assertFalse(TemplateExpander.acceptsIndianLanguage("en-IN"))
    }

    @Test
    fun englishFilterKeepsOnlyLatinVariants() {
        val mixed = listOf(
            Template("E", "{name} is not installed.", listOf("name")),
            Template("T", "நான் {name} திறக்கிறேன்.", listOf("name")),
            Template("H", "मैं {name} खोलती हूँ.", listOf("name")),
        )
        val expander = TemplateExpander(mixed, prefix = "")
        val english = expander.expandFiltered(mapOf("name" to "WhatsApp")) { TemplateExpander.acceptsEnglish(it) }
        assertEquals(1, english.size)
        assertEquals("E", english.first().templateId)
        val indian = expander.expandFiltered(mapOf("name" to "WhatsApp")) {
            TemplateExpander.acceptsIndianOrLatin(it)
        }
        assertEquals(3, indian.size)
    }

    @Test
    fun variantRankingOrderFollowsFakeScorer() {
        val scored = listOf(
            Template("S1", "{name} one", listOf("name")),
            Template("S2", "{name} two", listOf("name")),
        )
        val fake = VariantScorer { text -> if (text.endsWith("two")) 2.0f else 1.0f }
        val expander = TemplateExpander(scored, scorer = fake, prefix = "")
        val ranked = expander.expand(mapOf("name" to "X"))
        assertEquals("X two", ranked.first().text)
        assertEquals("X one", ranked.last().text)
    }

    @Test
    fun defaultScorerIsDeterministic() {
        val a = TemplateExpander(templates, prefix = "Maya, ")
        val b = TemplateExpander(templates, prefix = "Maya, ")
        assertEquals(a.expand(mapOf("name" to "X", "grant" to "Y")).map { it.text },
            b.expand(mapOf("name" to "X", "grant" to "Y")).map { it.text })
    }

    @Test
    fun unfilledSlotStaysAsPlaceholder() {
        val expander = TemplateExpander(templates.take(1), prefix = "Maya, ")
        assertEquals("{name} is not installed.", expander.expand(emptyMap()).first().text)
    }
}
