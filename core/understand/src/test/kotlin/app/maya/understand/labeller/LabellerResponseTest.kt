package app.maya.understand.labeller

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.Slot
import app.maya.contracts.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The response parser: closed intents, spans, INDIRECT, order, answerOnly. Base design §4.3. */
class LabellerResponseTest {
    private val u = LabellerTestSupport.utterance("Ravi kitta saapadu ready nu sollu")

    @Test
    fun `valid JSON maps spans verbatim`() {
        val out = LabellerResponse.parse(
            LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,4],"CONTENT":[11,24]}"""),
            u,
        ) as LabellerOutput.Labels
        val item = out.items.single()
        assertEquals(IntentId.MESSAGE_SEND, item.intent)
        assertEquals(mapOf(Slot.RECIPIENT to Span(0, 4), Slot.CONTENT to Span(11, 24)), item.spans)
        assertEquals(LabelSource.LABELLER, item.source)
        assertEquals(0.9f, item.confidence, 0.0001f)
    }

    @Test
    fun `answerOnly yields an Answer placeholder`() {
        val out = LabellerResponse.parse("""{"intents":[],"answerOnly":true}""", u)
        assertEquals(LabellerOutput.Answer(u.text, u.lang), out)
    }

    @Test
    fun `UNSUPPORTED yields the refusal request`() {
        val out = LabellerResponse.parse(LabellerTestSupport.json("UNSUPPORTED"), u)
        assertEquals(LabellerOutput.Unsupported, out)
    }

    @Test
    fun `unknown intent is dropped`() {
        val out = LabellerResponse.parse(LabellerTestSupport.json("NOT_AN_INTENT"), u) as LabellerOutput.Labels
        assertTrue(out.items.isEmpty())
    }

    @Test
    fun `out-of-range span drops the intent`() {
        val out = LabellerResponse.parse(
            LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,99]}"""),
            u,
        ) as LabellerOutput.Labels
        assertTrue(out.items.isEmpty())
    }

    @Test
    fun `overlapping spans drop the intent`() {
        val out = LabellerResponse.parse(
            LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,8],"CONTENT":[5,12]}"""),
            u,
        ) as LabellerOutput.Labels
        assertTrue(out.items.isEmpty())
    }

    @Test
    fun `INDIRECT with a rephrase in the utterance script is accepted`() {
        val out = LabellerResponse.parse(
            LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,4]}""", mode = "INDIRECT", rephrase = "hello"),
            u,
        ) as LabellerOutput.Labels
        assertEquals(ContentMode.INDIRECT, out.items.single().contentMode)
        assertEquals("hello", out.items.single().rephrase)
    }

    @Test
    fun `INDIRECT without a rephrase falls back to VERBATIM`() {
        val out = LabellerResponse.parse(
            LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,4]}""", mode = "INDIRECT", rephrase = null),
            u,
        ) as LabellerOutput.Labels
        assertEquals(ContentMode.VERBATIM, out.items.single().contentMode)
        assertNull(out.items.single().rephrase)
    }

    @Test
    fun `duplicate order drops the later intent`() {
        val json = """{"intents":[{"intent":"MESSAGE_SEND","negated":false,"order":0,"spans":{},"contentMode":"NONE","rephrase":null,"named":{},"confidence":0.9},""" +
            """{"intent":"ALARM_SET","negated":false,"order":0,"spans":{},"contentMode":"NONE","rephrase":null,"named":{},"confidence":0.9}],"answerOnly":false}"""
        val out = LabellerResponse.parse(json, u) as LabellerOutput.Labels
        assertEquals(1, out.items.size)
    }

    @Test
    fun `malformed JSON reports the closed reason`() {
        assertNull(LabellerResponse.parse("{not json", u))
        assertEquals(LabellerResponse.REASON_BAD_JSON, LabellerResponse.failureReason("{not json", u))
    }

    @Test
    fun `missing spans field drops the intent`() {
        val json = """{"intents":[{"intent":"MESSAGE_SEND","negated":false,"order":0,"contentMode":"NONE","confidence":0.9}],"answerOnly":false}"""
        val out = LabellerResponse.parse(json, u) as LabellerOutput.Labels
        assertTrue(out.items.isEmpty())
    }

    @Test
    fun `an intent whose order does not follow verb order is dropped`() {
        // ALARM_SET is declared order 0 but its span starts after MESSAGE_SEND's (verb order 1).
        val json = """{"intents":[{"intent":"ALARM_SET","negated":false,"order":0,"spans":{"TIME":[11,24]},"contentMode":"NONE","rephrase":null,"named":{},"confidence":0.9},""" +
            """{"intent":"MESSAGE_SEND","negated":false,"order":1,"spans":{"RECIPIENT":[0,4]},"contentMode":"NONE","rephrase":null,"named":{},"confidence":0.9}],"answerOnly":false}"""
        val out = LabellerResponse.parse(json, u) as LabellerOutput.Labels
        assertEquals(1, out.items.size)
        assertEquals(IntentId.ALARM_SET, out.items.single().intent)
    }

    @Test
    fun `an empty intent array is accepted when the model declines`() {
        val out = LabellerResponse.parse("""{"intents":[],"answerOnly":false}""", u) as LabellerOutput.Labels
        assertTrue(out.items.isEmpty())
    }
}
