package app.maya.understand.spans

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.SpanRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * U7 SPAN-1..4 acceptance of base design §11.2: verbatim slices, in-range bounds, quote-marker
 * trimming, the RECIPIENT envelope, NUMBER digits-only and overlapping spans, with `raw` untouched.
 */
class SpanValidatorTest {
    private fun span(raw: String, start: Int, end: Int) = Span(start, end).substringOf(raw)

    @Test
    fun verbatimSliceEqualsRawWithNoNormalisation() {
        val raw = "send an SMS to Appa saying I'll be late"
        val content = raw.indexOf("I'll be late")
        val label = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to Span(content, content + "I'll be late".length)),
            contentMode = ContentMode.VERBATIM,
        )
        val violations = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(label))
        assertTrue(violations.isEmpty())
        assertEquals("I'll be late", content.let { raw.substring(it, it + 12) })
    }

    @Test
    fun outOfRangeStartOrEndIsRejected() {
        val raw = "call Amma"
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(5, 99)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertEquals(SpanRule.SPAN_1, v.single().rule)
        assertEquals(Slot.RECIPIENT, v.single().slot)
        assertEquals(0, v.single().labelledIndex)
    }

    @Test
    fun reversedAndNegativeSpansAreRejectedAsSpan1() {
        val raw = "call Amma"
        for (span in listOf(Span(9, 5), Span(-1, 4), Span(3, 3))) {
            val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to span))
            val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
            assertTrue("$span must fail SPAN-1", v.any { it.rule == SpanRule.SPAN_1 })
        }
    }

    @Test
    fun overlappingSpansAreDetected() {
        val raw = "Ravi kitta sollu saapadu ready nu"
        val spans = listOf(Span(0, 4), Span(3, 10))
        assertEquals(1, SpanTools.overlap(spans).size)
        val label = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, 8), Slot.CONTENT to Span(5, 12)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(label))
        assertTrue(v.any { it.rule == SpanRule.SPAN_1 && it.slot == null })
    }

    @Test
    fun touchingSpansDoNotOverlap() {
        assertTrue(SpanTools.overlap(listOf(Span(0, 4), Span(4, 8))).isEmpty())
    }

    @Test
    fun quoteMarkerTrimmedFromSpanBoundsForSolliVidu() {
        // SPAN-2: "saapadu ready nu solli vidu" sends "saapadu ready", marker excluded.
        val raw = "Ravi kitta sollu saapadu ready nu"
        val start = raw.indexOf("saapadu ready")
        val end = start + "saapadu ready".length
        assertEquals("saapadu ready", raw.substring(start, end))
        val trimmed = SpanTools.trimQuoteMarkers(raw, start, end + 3)
        assertEquals(Span(start, end), trimmed)
    }

    @Test
    fun appadinnuAndApdinuAreTrimmed() {
        for (marker in listOf("appadinnu", "apdinu", "nu", "ன்னு")) {
            val raw = "Ravi kitta sollu saapadu ready $marker"
            val start = raw.indexOf("saapadu ready")
            val end = raw.length
            val trimmed = SpanTools.trimQuoteMarkers(raw, start, end)
            assertEquals("marker '$marker'", Span(start, start + "saapadu ready".length), trimmed)
        }
    }

    @Test
    fun spanThatIsOnlyAMarkerTrimsToNothing() {
        val raw = "nu"
        assertEquals(null, SpanTools.trimQuoteMarkers(raw, 0, raw.length))
    }

    @Test
    fun recipientSpanExcludesFramingVerbsAndParticles() {
        // SPAN-2 envelope trim: RECIPIENT spans never cover "call", "message", "to", "kitta", "sollu", "vidu", "-ku".
        val raw = "call Amma"
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, raw.length)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertEquals(SpanRule.SPAN_2, v.single().rule)
        val good = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(5, 9)))
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(good)).isEmpty())
    }

    @Test
    fun recipientSpanWithTamilKittaIsRejected() {
        val raw = "Amma-kku message anuppu"
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, raw.length)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertTrue(v.any { it.rule == SpanRule.SPAN_2 })
    }

    @Test
    fun recipientSpanWithDativeEndingGluedToNameIsRejected() {
        val raw = "Amma-kku message anuppu"
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, 8)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertEquals(SpanRule.SPAN_2, v.single().rule)
    }

    @Test
    fun indirectContentNeedsNonEmptyRephraseInUtteranceScript() {
        // SPAN-3: INDIRECT needs a non-empty rephrase in the utterance's script class.
        val raw = "call Amma and tell her I am late"
        val span = Span(raw.indexOf("tell"), raw.length)
        val ok = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to span),
            contentMode = ContentMode.INDIRECT,
            rephrase = "I am late",
        )
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(ok)).isEmpty())

        val emptyRephrase = ok.copy(rephrase = "")
        val emptyViolations = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(emptyRephrase))
        assertEquals(SpanRule.SPAN_3, emptyViolations.single().rule)

        val nullRephrase = ok.copy(rephrase = null)
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(nullRephrase)).any { it.rule == SpanRule.SPAN_3 })
    }

    @Test
    fun indirectRephraseInWrongScriptClassIsFlagged() {
        // SPAN-3: a Latin utterance's INDIRECT rephrase must be Latin, not Tamil script.
        val raw = "message ravi I am late"
        val span = Span(raw.indexOf("I am late"), raw.length)
        val bad = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to span),
            contentMode = ContentMode.INDIRECT,
            rephrase = "\u0BA8\u0BBE\u0BA9\u0BCD \u0B9F\u0BC7\u0BB0\u0BBF \u0B86\u0B95\u0BBF\u0BB1\u0BC7\u0BA9\u0BCD",
        )
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertEquals(SpanRule.SPAN_3, v.single().rule)
        assertEquals(Slot.CONTENT, v.single().slot)
    }

    @Test
    fun numberSpanIsDigitsOnly() {
        // SPAN-4: "call me after 6" yields no number; a raw number keeps its digits.
        val raw = "call +919000000004"
        val start = raw.indexOf("+919000000004")
        val good = SpanTestSupport.label(intent = IntentId.CALL, spans = mapOf(Slot.NUMBER to Span(start, raw.length)))
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(good)).isEmpty())
    }

    @Test
    fun numberSpanWithLettersIsRejected() {
        val raw = "call 90000phone"
        val bad = SpanTestSupport.label(intent = IntentId.CALL, spans = mapOf(Slot.NUMBER to Span(0, raw.length)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad))
        assertEquals(SpanRule.SPAN_4, v.single().rule)
    }

    @Test
    fun plusIsOnlyAllowedLeading() {
        val raw = "call 91900+000004"
        val bad = SpanTestSupport.label(intent = IntentId.CALL, spans = mapOf(Slot.NUMBER to Span(5, raw.length)))
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad)).any { it.rule == SpanRule.SPAN_4 })
    }

    @Test
    fun digitsOnlyNarrowsToTheDigitRun() {
        val raw = "call at 6 pm"
        assertEquals(Span(8, 9), SpanTools.digitsOnly(raw, 5, raw.length))
        assertEquals(Span(5, 18), SpanTools.digitsOnly("call +919000000004", 0, 18))
    }

    @Test
    fun contentSpanIncludingQuoteMarkerIsFlagged() {
        val raw = "saapadu ready nu"
        val label = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to Span(0, raw.length)),
            contentMode = ContentMode.VERBATIM,
        )
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(label))
        assertEquals(SpanRule.SPAN_2, v.single().rule)
        val trimmedLabel = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to Span(0, 13)),
            contentMode = ContentMode.VERBATIM,
        )
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(trimmedLabel)).isEmpty())
    }

    @Test
    fun rawIsPreservedAndNeverRewritten() {
        val raw = "Ravi kitta sollu saapadu ready nu"
        val u = SpanTestSupport.utterance(raw)
        val label = SpanTestSupport.label(spans = mapOf(Slot.CONTENT to Span(17, 30)), contentMode = ContentMode.VERBATIM)
        SpanValidator.validate(u, listOf(label))
        assertEquals(raw, u.text)
        assertEquals("saapadu ready", label.spans.getValue(Slot.CONTENT).let { u.text.substring(it.start, it.end) })
    }

    @Test
    fun assertValidThrowsOnViolationAndReturnsItemsOtherwise() {
        val raw = "call Amma"
        val good = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(5, 9)))
        assertEquals(listOf(good), SpanValidator.assertValid(SpanTestSupport.utterance(raw), listOf(good)))
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, 4)))
        var threw = false
        try {
            SpanValidator.assertValid(SpanTestSupport.utterance(raw), listOf(bad))
        } catch (e: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun violationReasonsCarryNoUtteranceContent() {
        val raw = "call Amma secret"
        val bad = SpanTestSupport.label(spans = mapOf(Slot.RECIPIENT to Span(0, raw.length)))
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(bad)).single()
        assertFalse(v.reason.contains("Amma"))
        assertFalse(v.reason.contains("secret"))
    }

    @Test
    fun trimEdgeDropsSurroundingFillersAndWhitespace() {
        val raw = "umm  Ravi  umm"
        val trimmed = SpanTools.trimEdge(raw, 0, raw.length, setOf("umm"))
        assertEquals(Span(5, 9), trimmed)
    }

    @Test
    fun contentSpanIncludingSurroundingFillerIsFlagged() {
        val raw = "umm saapadu ready"
        val label = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to Span(0, raw.length)),
            contentMode = ContentMode.VERBATIM,
        )
        val v = SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(label))
        assertEquals(SpanRule.SPAN_2, v.single().rule)
        val trimmedLabel = SpanTestSupport.label(
            spans = mapOf(Slot.CONTENT to Span(4, raw.length)),
            contentMode = ContentMode.VERBATIM,
        )
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance(raw), listOf(trimmedLabel)).isEmpty())
    }

    @Test
    fun emptySpanMapPasses() {
        val label = SpanTestSupport.label()
        assertTrue(SpanValidator.validate(SpanTestSupport.utterance("call Amma"), listOf(label)).isEmpty())
    }
}
