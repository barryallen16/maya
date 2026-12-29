package app.maya.understand.labeller

import app.maya.contracts.IntentId
import app.maya.contracts.LlmErrorKind
import app.maya.contracts.LlmResult
import app.maya.contracts.TierResult
import app.maya.contracts.Understanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The labeller tier: retry, failure mapping and content-free errors. Base design §4.3. */
class DefaultLabellerTest {
    private val u = LabellerTestSupport.utterance("Ravi kitta saapadu ready nu sollu")
    private val state = LabellerTestSupport.state()
    private val ctx = LabellerTestSupport.ctx

    @Test
    fun `malformed JSON retries exactly once`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Ok("{bad", 1))
        llm.enqueue(LlmResult.Ok(LabellerTestSupport.json("MESSAGE_SEND", spans = """{"RECIPIENT":[0,4]}"""), 1))
        val out = DefaultLabeller(llm).labelOutput(u, state, ctx) as LabellerOutput.Labels
        assertEquals(2, llm.requests.size)
        assertEquals(IntentId.MESSAGE_SEND, out.items.single().intent)
    }

    @Test
    fun `second malformed reply gives the unclear understanding`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Ok("{bad", 1))
        llm.enqueue(LlmResult.Ok("{bad", 1))
        val out = DefaultLabeller(llm).labelOutput(u, state, ctx)
        assertEquals(LabellerOutput.Unclear, out)
        assertEquals(2, llm.requests.size)
        assertEquals(Understanding.Labels(emptyList()), out.asUnderstanding())
    }

    @Test
    fun `network and timeout yield the offline understanding`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Err(LlmErrorKind.NETWORK))
        val out = DefaultLabeller(llm).labelOutput(u, state, ctx)
        assertEquals(LabellerOutput.Unavailable(LlmErrorKind.NETWORK), out)
        assertEquals(Understanding.LabellerUnavailable(LlmErrorKind.NETWORK), out.asUnderstanding())

        val timeout = LabellerTestSupport.FakeLlm()
        timeout.enqueue(LlmResult.Err(LlmErrorKind.TIMEOUT))
        assertEquals(
            Understanding.LabellerUnavailable(LlmErrorKind.TIMEOUT),
            DefaultLabeller(timeout).labelOutput(u, state, ctx).asUnderstanding(),
        )
    }

    @Test
    fun `request carries the stable prefix and the turn part`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Ok(LabellerTestSupport.json("OPEN_APP"), 1))
        DefaultLabeller(llm).labelOutput(u, state, ctx)
        val req = llm.requests.single()
        assertEquals(350, req.maxTokens)
        assertTrue(req.stablePrefix.contains("Intents: "))
        assertTrue(req.turnPart.contains("Foreground app:"))
    }

    @Test
    fun `tier abstains below the confidence threshold`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Ok(LabellerTestSupport.json("OPEN_APP", confidence = 0.4), 1))
        assertEquals(TierResult.Abstain, DefaultLabeller(llm).label(u, state, ctx))
    }

    @Test
    fun `tier returns confident labels`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Ok(LabellerTestSupport.json("OPEN_APP", confidence = 0.9), 1))
        val result = DefaultLabeller(llm).label(u, state, ctx) as TierResult.Labelled
        assertEquals(IntentId.OPEN_APP, result.items.single().intent)
    }

    @Test
    fun `a throwing transport does not escape the labeller`() {
        val llm = LabellerTestSupport.FakeLlm(throwing = true)
        val out = DefaultLabeller(llm).labelOutput(u, state, ctx)
        assertEquals(LabellerOutput.Unavailable(LlmErrorKind.NETWORK), out)
    }

    @Test
    fun `errors and requests carry no utterance text`() {
        val llm = LabellerTestSupport.FakeLlm()
        llm.enqueue(LlmResult.Err(LlmErrorKind.SERVER))
        val out = DefaultLabeller(llm).labelOutput(u, state, ctx)
        assertFalse(out.toString().contains(u.text))
        assertFalse(LabellerResponse.REASON_BAD_JSON.contains(u.text))
        assertFalse(LabellerPrompt.prefix(LabellerContext()).contains(u.text))
    }
}
