package app.maya.dialogue

import app.maya.contracts.AnswerType
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueStep
import app.maya.contracts.IntentId
import app.maya.contracts.PhraseId
import app.maya.contracts.PendingQuestion
import app.maya.contracts.Slot
import app.maya.contracts.TurnId
import app.maya.contracts.Understanding
import app.maya.dialogue.DialogueSupport.state
import app.maya.dialogue.DialogueSupport.utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultDialogueManagerTest {
    private val clock = TestClock()
    private val manager = DefaultDialogueManager(clock)

    @Test
    fun textAnswerIsContentVerbatimAndNeverRePlanned() {
        val pending = PendingQuestion(
            forIntent = IntentId.MESSAGE_SEND,
            slot = Slot.CONTENT,
            expected = AnswerType.TextAns,
            askedTurn = TurnId(1),
            askCount = 0,
            lineId = PhraseId("test.ask"),
        )
        val d = state(pending = pending)
        val step = manager.onUnderstanding(d, utterance("I'm on the way"), Understanding.Labels(emptyList())) as DialogueStep.Continue
        val label = step.labels.single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertEquals(ContentMode.VERBATIM, label.contentMode)
        assertEquals("I'm on the way", label.spans.getValue(Slot.CONTENT).substringOf("I'm on the way"))
        assertNull(step.state.pending)
    }

    @Test
    fun pendingExpiresAfterThreeMinutesIdle() {
        // DLG-5: pending expires after 3 min idle, so an old Ask does not leak into a later turn.
        val pending = PendingQuestion(
            forIntent = IntentId.MESSAGE_SEND,
            slot = Slot.CONTENT,
            expected = AnswerType.TextAns,
            askedTurn = TurnId(1),
            askCount = 0,
            lineId = PhraseId("test.ask"),
        )
        clock.advance(PENDING_IDLE_MS + 1)
        val d = state(pending = pending)
        val step = manager.onUnderstanding(d, utterance("hello there"), Understanding.Labels(emptyList())) as DialogueStep.Continue
        assertNull(step.state.pending)
    }

    @Test
    fun pendingSurvivesWithinThreeMinutesIdle() {
        // A short gap keeps the pending question so the next utterance answers it (DLG-5).
        val pending = PendingQuestion(
            forIntent = IntentId.MESSAGE_SEND,
            slot = Slot.CONTENT,
            expected = AnswerType.TextAns,
            askedTurn = TurnId(1),
            askCount = 0,
            lineId = PhraseId("test.ask"),
        )
        clock.advance(PENDING_IDLE_MS - 1)
        val d = state(pending = pending)
        val step = manager.onUnderstanding(d, utterance("I'm on the way"), Understanding.Labels(emptyList()))
        val label = (step as DialogueStep.Continue).labels.single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertEquals(ContentMode.VERBATIM, label.contentMode)
    }

    @Test
    fun expiredPendingDoesNotLeakIntoNextUtterance() {
        // A Long move: the Ask is cleared and a fresh utterance is read as an ordinary command.
        val pending = PendingQuestion(
            forIntent = IntentId.MESSAGE_SEND,
            slot = Slot.RECIPIENT,
            expected = AnswerType.ContactAns,
            askedTurn = TurnId(1),
            askCount = 0,
            lineId = PhraseId("test.ask"),
        )
        clock.advance(PENDING_IDLE_MS + 10_000)
        val d = state(pending = pending)
        val labels = listOf(DialogueSupport.label(IntentId.ALARM_SET))
        val step = manager.onUnderstanding(d, utterance("set alarm"), Understanding.Labels(labels)) as DialogueStep.Continue
        assertNull(step.state.pending)
        assertEquals(listOf(IntentId.ALARM_SET), step.labels.map { it.intent })
    }
}
