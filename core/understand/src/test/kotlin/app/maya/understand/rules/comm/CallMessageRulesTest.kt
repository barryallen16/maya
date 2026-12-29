package app.maya.understand.rules.comm

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.understand.rules.RuleTestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * U1–U4 call/message acceptance of base design §11.2.
 *
 * The ≥ 119/129 comm-row acceptance bullet is `blocked:K0.7` (no experiment set in the repo yet),
 * so the rows below cover the bullets that are not blocked: Tamil-script verb endings, raw phone
 * numbers as spans, "call me after 6" yielding no number, and the "saapadu ready" span.
 */
class CallMessageRulesTest {
    private fun labels(text: String, lang: Lang = Lang.EN): List<LabelledIntent> =
        RuleTestSupport.labels(text, lang)

    @Test
    fun callAmmaIsCallWithRecipient() {
        val text = "call Amma"
        val label = labels(text).single()
        assertEquals(IntentId.CALL, label.intent)
        assertEquals("Amma", label.spans.getValue(Slot.RECIPIENT).substringOf(text))
        assertFalse(Slot.NUMBER in label.spans)
    }

    @Test
    fun tanglishCallPannuIsCall() {
        val text = "Amma-vukku call pannu"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.CALL, label.intent)
        assertTrue(Slot.RECIPIENT in label.spans)
    }

    @Test
    fun tamilScriptCallIsCall() {
        val text = "அம்மாவைக் கூப்பிடு"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.CALL, label.intent)
        assertTrue(Slot.RECIPIENT in label.spans)
        assertEquals(text.substring(0, label.spans.getValue(Slot.RECIPIENT).length), label.spans.getValue(Slot.RECIPIENT).substringOf(text))
    }

    @Test
    fun donTCallAmmaIsNegated() {
        val label = labels("don't call Amma").single()
        assertEquals(IntentId.CALL, label.intent)
        assertTrue(label.negated)
    }

    @Test
    fun callMeAfterSixYieldsNoNumber() {
        // SPAN-4: digits come only from a NUMBER span; "call me after 6" has none.
        val result = labels("call me after 6")
        assertTrue(result.isEmpty())
        val digits = result.flatMap { it.spans.filterKeys { k -> k == Slot.NUMBER }.values }
        assertTrue(digits.isEmpty())
    }

    @Test
    fun rawPhoneNumberIsItsDigitsSpan() {
        val text = "call +919000000004"
        val label = labels(text).single()
        assertEquals(IntentId.CALL, label.intent)
        val span = label.spans.getValue(Slot.NUMBER)
        assertEquals("+919000000004", span.substringOf(text))
    }

    @Test
    fun quotedContentSpanTrimsEdgeQuoteMarker() {
        // SPAN-2: VERBATIM is text.substring(span) trimmed only of edge quote markers.
        val text = "Ravi-kku WhatsApp-la 'saapadu ready' nu anuppu"
        val label = labels(text, Lang.TA).single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertEquals(ContentMode.VERBATIM, label.contentMode)
        val span = label.spans.getValue(Slot.CONTENT)
        assertEquals("'saapadu ready'", text.substring(span.start, span.end))
    }

    @Test
    fun nnuAndTamilScriptQuoteMarkersTrimByteExact() {
        for (text in listOf(
            "Ravi-kku WhatsApp-la saapadu ready nnu anuppu",
            "Ravi-kku WhatsApp-la saapadu ready \u0BA8\u0BCD\u0BA9\u0BC1 anuppu",
        )) {
            val label = labels(text, Lang.TA).single()
            assertEquals(IntentId.MESSAGE_SEND, label.intent)
            val span = label.spans.getValue(Slot.CONTENT)
            assertEquals(text, "saapadu ready", text.substring(span.start, span.end))
        }
    }

    @Test
    fun messageMeenaWithoutContentHasNoContentSpan() {
        val label = labels("message Meena").single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertFalse("missing CONTENT is Ask, never defaulted", Slot.CONTENT in label.spans)
        assertEquals("Meena", label.spans.getValue(Slot.RECIPIENT).substringOf("message Meena"))
    }

    @Test
    fun smsWithSayingContentIsVerbatim() {
        val text = "send an SMS to Appa saying I'll be late"
        val label = labels(text).single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertEquals(ContentMode.VERBATIM, label.contentMode)
        assertEquals("I'll be late", label.spans.getValue(Slot.CONTENT).substringOf(text))
        assertEquals("SMS", label.spans.getValue(Slot.CHANNEL).substringOf(text))
    }

    @Test
    fun replyToNagaSayingOkIsReply() {
        val text = "reply to Naga saying ok"
        val label = labels(text).single()
        assertEquals(IntentId.MESSAGE_REPLY, label.intent)
        assertEquals("ok", label.spans.getValue(Slot.CONTENT).substringOf(text))
        assertEquals("Naga", label.spans.getValue(Slot.RECIPIENT).substringOf(text))
    }

    @Test
    fun readMyMessagesIsReadNotSend() {
        assertEquals(IntentId.MESSAGE_READ, labels("read my new messages").single().intent)
    }

    @Test
    fun whatDidISendIsRead() {
        assertEquals(IntentId.MESSAGE_READ, labels("what did I send").single().intent)
    }

    @Test
    fun whoDidICallIsRead() {
        assertEquals(IntentId.MESSAGE_READ, labels("who did I call").single().intent)
    }

    @Test
    fun recipientAndContentSpansDoNotOverlap() {
        val text = "Ravi-kku WhatsApp-la 'saapadu ready' nu anuppu"
        val label = labels(text, Lang.TA).single()
        assertNoOverlap(label)
    }

    @Test
    fun allSpansAreInRange() {
        val text = "Ravi-kku WhatsApp-la 'saapadu ready' nu anuppu"
        val label = labels(text, Lang.TA).single()
        label.spans.values.forEach { assertTrue(it.inRange(text.length)) }
    }

    @Test
    fun callControlFramesAreOwnedByTheCallFamily() {
        assertEquals(IntentId.CALL_ANSWER, labels("answer the call").single().intent)
        assertEquals(IntentId.CALL_END, labels("end the call").single().intent)
        assertEquals(IntentId.CALL_SPEAKER, labels("speaker podu", Lang.TA).single().intent)
        assertEquals(IntentId.CALL_DECLINE, labels("போன் பிக்காத", Lang.TA).single().intent)
    }

    @Test
    fun teachSetsFactSpan() {
        val text = "remember my wifi password is swordfish"
        val label = labels(text).single()
        assertEquals(IntentId.TEACH, label.intent)
        assertEquals("wifi password is swordfish", label.spans.getValue(Slot.FACT).substringOf(text))
    }

    @Test
    fun forgetSetsFactSpan() {
        val text = "forget my wifi password"
        val label = labels(text).single()
        assertEquals(IntentId.FORGET_FACT, label.intent)
        assertTrue(Slot.FACT in label.spans)
    }

    private fun assertNoOverlap(label: LabelledIntent) {
        val spans = label.spans.values.toList()
        for (i in spans.indices) for (j in i + 1 until spans.size) {
            val (a, b) = spans[i] to spans[j]
            assertFalse("spans overlap: $a vs $b", a.start < b.end && b.start < a.end)
        }
    }
}
