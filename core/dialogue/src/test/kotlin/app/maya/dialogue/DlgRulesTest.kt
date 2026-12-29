package app.maya.dialogue

import app.maya.contracts.AnswerType
import app.maya.contracts.ContentMode
import app.maya.contracts.Decision
import app.maya.contracts.DialogueStep
import app.maya.contracts.IntentId
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.PendingQuestion
import app.maya.contracts.Slot
import app.maya.contracts.TurnId
import app.maya.contracts.Understanding
import app.maya.contracts.Value
import app.maya.dialogue.DialogueSupport.label
import app.maya.dialogue.DialogueSupport.resolved
import app.maya.dialogue.DialogueSupport.state
import app.maya.dialogue.DialogueSupport.utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlgRulesTest {
    private val clock = TestClock()
    private val manager = DefaultDialogueManager(clock)
    private val askLine = LineSpec(PhraseId("test.ask"))

    private fun pending(
        expected: AnswerType = AnswerType.YesNo,
        slot: Slot? = Slot.RECIPIENT,
        askCount: Int = 0,
    ) = PendingQuestion(IntentId.MESSAGE_SEND, slot, expected, TurnId(1), askCount, askLine.id)

    private fun labels(vararg items: app.maya.contracts.LabelledIntent) = Understanding.Labels(items.toList())

    @Test
    fun dlg1_controlWordCancelsWithLine() {
        val d = state(pending = pending())
        val step = manager.onUnderstanding(d, utterance("cancel"), labels()) as DialogueStep.Cancelled
        assertEquals(DialogueLines.CANCELLED, step.line)
        assertNull(step.state.pending)
    }

    @Test
    fun dlg1_freshIntentCancelsPendingAndClearsQueue() {
        val d = state(queue = listOf(resolved(IntentId.MESSAGE_SEND)), pending = pending())
        val step = manager.onUnderstanding(d, utterance("call Amma"),
            labels(label(IntentId.CALL))) as DialogueStep.Continue
        assertNull(step.state.pending)
        assertNull(step.state.partial)
        assertTrue(step.state.queue.isEmpty())
        assertEquals(IntentId.CALL, step.labels.single().intent)
    }

    @Test
    fun dlg1_yesAppliedToPendingWithResume() {
        val d = state(queue = listOf(resolved(IntentId.MESSAGE_SEND)), pending = pending())
        val step = manager.onUnderstanding(d, utterance("send"), labels()) as DialogueStep.AnswerApplied
        assertTrue(step.resumed)
        assertNull(step.state.pending)
        assertEquals(Value.Flag(true), step.state.filled.getValue(Slot.RECIPIENT).value)
    }

    @Test
    fun dlg1_noCancelsPending() {
        val d = state(pending = pending())
        val step = manager.onUnderstanding(d, utterance("vendaam"), labels()) as DialogueStep.Cancelled
        assertNull(step.state.pending)
    }

    @Test
    fun dlg2_editReplacesRecipientKeepsContent() {
        val d = state(pending = pending()).copy(filled = mapOf(
            Slot.CONTENT to app.maya.contracts.Arg(Value.Text("saapadu ready"),
                app.maya.contracts.Provenance.FromDialogue(TurnId(1), Slot.CONTENT)),
        ))
        val step = manager.onUnderstanding(d, utterance("illa, Ravi-kku anuppu"), labels()) as DialogueStep.Continue
        val recipient = step.state.filled.getValue(Slot.RECIPIENT)
        assertEquals(Value.Text("Ravi"), recipient.value)
        assertEquals(Value.Text("saapadu ready"), step.state.filled.getValue(Slot.CONTENT).value)
    }

    @Test
    fun dlg3_askSuspendsQueueAndKeepsItem() {
        val d = state(queue = listOf(resolved(IntentId.MESSAGE_SEND)))
        val next = manager.onDecision(d, Decision.Ask(Slot.CONTENT, askLine, AnswerType.TextAns))
        assertEquals(1, next.queue.size)
        assertNotNull(next.pending)
        assertEquals(Slot.CONTENT, next.pending?.slot)
    }

    @Test
    fun dlg4_unrelatedAsksDoNotAccumulateGuesses() {
        val d = state()
        val once = manager.onDecision(d, Decision.Ask(Slot.CONTENT, askLine, AnswerType.TextAns))
        assertEquals(0, once.pending?.askCount ?: 0)
    }

    @Test
    fun dlg5_pendingExpiresAfterThreeMinutesIdle() {
        val d = state(pending = pending(), lastUtteranceText = "hello")
        val fresh = manager.expireIfIdle(d, clock.nowMs())
        assertNotNull(fresh.pending)
        clock.advance(PENDING_IDLE_MS)
        val expired = manager.expireIfIdle(d, clock.nowMs())
        assertNull(expired.pending)
    }

    @Test
    fun dlg5_idleGapMeasuredFromDecisionCallExpiresPending() {
        // Time spent in onDecision counts as activity: the pending it sets is fresh, then ages out.
        val d = state()
        val asked = manager.onDecision(d, Decision.Ask(Slot.CONTENT, askLine, AnswerType.TextAns))
        assertNotNull(asked.pending)
        val withinMs = PENDING_IDLE_MS - 1
        clock.advance(withinMs)
        assertNotNull(manager.expireIfIdle(asked, clock.nowMs()).pending)
        clock.advance(1)
        assertNull(manager.expireIfIdle(asked, clock.nowMs()).pending)
    }

    @Test
    fun dlg6_outcomeClearsPending() {
        val d = state(pending = pending())
        val next = manager.onOutcome(d, Outcome.Stopped)
        assertNull(next.pending)
    }

    @Test
    fun dlg7_repeatedAskBecomesHonestLimit() {
        val d = state(pending = pending(askCount = 1))
        val next = manager.onDecision(d, Decision.Ask(Slot.RECIPIENT, askLine, AnswerType.YesNo))
        assertNull(next.pending)
        assertTrue(manager.hitHonestLimit)
        assertEquals(DialogueLines.limit("recipient"), manager.limitLine(pending(askCount = 1)))
    }

    @Test
    fun dlg8_readsNeverBecomeSendsInSummary() {
        val d = state(queue = listOf(resolved(IntentId.MESSAGE_READ)))
        val verified = Outcome.Verified(app.maya.contracts.Evidence.ApiReadback("read"), askLine, emptyList())
        val next = manager.onOutcome(d, verified)
        assertEquals(IntentId.MESSAGE_READ, next.lastOutcome?.intent)
        assertTrue(next.lastOutcome?.verified == true)
    }

    @Test
    fun clarifyRecordsAtMostThreeCandidatesAndSpendsBudget() {
        val d = state(clarifyBudget = CLARIFY_BUDGET)
        val candidates = (1..5).map { DialogueSupport.candidate("c$it") }
        val next = manager.onDecision(d, Decision.Clarify(Slot.RECIPIENT, candidates, askLine))
        assertEquals(CLARIFY_BUDGET - 1, next.clarifyBudget)
        assertEquals(3, next.pending?.let { (it.expected as AnswerType.ChoiceAns).n })
    }

    @Test
    fun cursorResumesOnEqualHashAndRestartsOnDifferentHash() {
        val cursor = manager.cursor(
            app.maya.contracts.ModelId("m"), app.maya.contracts.FlowId("f"), "step", 7, 1234L,
        )
        assertEquals(FlowCursorDecision.Resume(cursor), manager.resumeCursor(cursor, 1234L))
        assertEquals(FlowCursorDecision.Restart, manager.resumeCursor(cursor, 9999L))
        assertEquals(FlowCursorDecision.Restart, manager.resumeCursor(null, 1234L))
    }

    @Test
    fun textAnswerFreshContentIsVerbatimAndStrongerThanRePlan() {
        val d = state(pending = pending(expected = AnswerType.TextAns, slot = Slot.CONTENT))
        val step = manager.onUnderstanding(d, utterance("I'm on the way"), labels()) as DialogueStep.Continue
        assertEquals(ContentMode.VERBATIM, step.labels.single().contentMode)
        assertEquals("I'm on the way", step.labels.single().spans.getValue(Slot.CONTENT).substringOf("I'm on the way"))
    }

    @Test
    fun unclearTwiceCancelsAsNo() {
        val d = state(pending = pending(askCount = 1))
        val step = manager.onUnderstanding(d, utterance("maybe"), labels()) as DialogueStep.Cancelled
        assertNull(step.state.pending)
    }

    @Test
    fun sosPhraseLabelsSos() {
        val d = state()
        val step = manager.onUnderstanding(d, utterance("help me"), labels()) as DialogueStep.Continue
        assertEquals(IntentId.SOS, step.labels.single().intent)
    }
}
