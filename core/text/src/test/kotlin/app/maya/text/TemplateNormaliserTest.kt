package app.maya.text

import app.maya.text.Placeholder.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateNormaliserTest {
    @Test
    fun contactSpanBecomesTypedPlaceholder() {
        val text = "Amma call pannu"
        val contact = CandidateSpan(0, 4, Kind.CONTACT)
        val result = TemplateNormaliser.template(text, listOf(contact))
        assertEquals("{CONTACT} call pannu", result.template)
        assertEquals(listOf(Placeholder(Kind.CONTACT, 0, 9)), result.placeholders)
    }

    @Test
    fun multipleSpansKeepOrder() {
        val text = "call Ravi at 7 30"
        val ravi = CandidateSpan(text.indexOf("Ravi"), text.indexOf("Ravi") + 4, Kind.CONTACT)
        val time = CandidateSpan(text.indexOf("7 30"), text.indexOf("7 30") + 4, Kind.TIME)
        val result = TemplateNormaliser.template(text, listOf(time, ravi))
        assertEquals("call {CONTACT} at {TIME}", result.template)
        assertEquals(2, result.placeholders.size)
        assertEquals(Kind.CONTACT, result.placeholders[0].kind)
        assertEquals(Kind.TIME, result.placeholders[1].kind)
        result.placeholders.forEach {
            assertTrue(result.template.substring(it.start, it.end).startsWith("{"))
        }
    }

    @Test
    fun normalisedUtteranceIsTemplateBase() {
        val text = "  Amma   call pannu  "
        val contact = CandidateSpan(0, 4, Kind.CONTACT)
        val result = TemplateNormaliser.template(text, listOf(contact))
        assertEquals("{CONTACT} call pannu", result.template)
    }

    @Test
    fun overlappingSpansKeepTheFirstAndDropTheRest() {
        val text = "call Ravi now"
        val first = CandidateSpan(text.indexOf("Ravi"), text.indexOf("Ravi") + 4, Kind.CONTACT)
        val overlapping = CandidateSpan(text.indexOf("Ravi"), text.indexOf("Ravi") + 8, Kind.CONTACT)
        val result = TemplateNormaliser.template(text, listOf(first, overlapping))
        assertEquals("call {CONTACT} now", result.template)
        assertEquals(1, result.placeholders.size)
    }

    @Test
    fun spanOffTokenBoundaryIsDroppedSoLiteralTextStaysWhole() {
        val text = "call Ravi now"
        val broken = CandidateSpan(6, 8, Kind.CONTACT)
        val result = TemplateNormaliser.template(text, listOf(broken))
        assertEquals("call Ravi now", result.template)
        assertTrue(result.placeholders.isEmpty())
    }

    @Test
    fun noSpansReturnsTheNormalisedText() {
        val result = TemplateNormaliser.template("  Amma-kku   call  ", emptyList())
        assertEquals("Amma-kku call", result.template)
        assertTrue(result.placeholders.isEmpty())
    }

    @Test
    fun placeholderOffsetsAreInTheTemplateString() {
        val text = "Amma call Ravi"
        val amma = CandidateSpan(0, 4, Kind.CONTACT)
        val ravi = CandidateSpan(text.indexOf("Ravi"), text.indexOf("Ravi") + 4, Kind.CONTACT)
        val result = TemplateNormaliser.template(text, listOf(amma, ravi))
        assertEquals("{CONTACT} call {CONTACT}", result.template)
        assertEquals("{CONTACT}", result.template.substring(result.placeholders[0].start, result.placeholders[0].end))
        assertEquals("{CONTACT}", result.template.substring(result.placeholders[1].start, result.placeholders[1].end))
    }

    @Test
    fun outOfRangeAndEmptySpansAreIgnored() {
        val text = "call Ravi now"
        val result = TemplateNormaliser.template(
            text,
            listOf(CandidateSpan(-1, 4, Kind.CONTACT), CandidateSpan(50, 60, Kind.CONTACT),
                CandidateSpan(3, 3, Kind.CONTACT)),
        )
        assertEquals("call Ravi now", result.template)
        assertTrue(result.placeholders.isEmpty())
    }

    @Test
    fun templateIsDeterministic() {
        val text = "call Ravi at 7 30"
        val spans = listOf(
            CandidateSpan(text.indexOf("Ravi"), text.indexOf("Ravi") + 4, Kind.CONTACT),
            CandidateSpan(text.indexOf("7 30"), text.indexOf("7 30") + 4, Kind.TIME),
        )
        assertEquals(
            TemplateNormaliser.template(text, spans),
            TemplateNormaliser.template(text, spans),
        )
    }
}
