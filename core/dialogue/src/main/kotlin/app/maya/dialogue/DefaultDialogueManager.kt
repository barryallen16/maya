package app.maya.dialogue

import app.maya.contracts.Clock
import app.maya.contracts.Decision
import app.maya.contracts.DialogueManager
import app.maya.contracts.DialogueState
import app.maya.contracts.DialogueStep
import app.maya.contracts.FlowCursor
import app.maya.contracts.FlowId
import app.maya.contracts.ModelId
import app.maya.contracts.Outcome
import app.maya.contracts.PendingQuestion
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance

sealed interface FlowCursorDecision {
    data class Resume(val cursor: FlowCursor) : FlowCursorDecision

    data object Restart : FlowCursorDecision
}

class DefaultDialogueManager(private val clock: Clock) : DialogueManager {
    private var lastActivityAtMs: Long = clock.nowMs()

    var hitHonestLimit: Boolean = false
        private set

    fun resumeCursor(cursor: FlowCursor?, fingerprintHash: Long): FlowCursorDecision =
        if (cursor != null && cursor.fingerprintHash == fingerprintHash) FlowCursorDecision.Resume(cursor)
        else FlowCursorDecision.Restart

    fun cursor(modelId: ModelId, flowId: FlowId, stepId: String, snapshotSeq: Long, fingerprintHash: Long): FlowCursor =
        FlowCursor(modelId, flowId, stepId, snapshotSeq, fingerprintHash)

    fun expireIfIdle(d: DialogueState, nowMs: Long): DialogueState = d.expiredAt(nowMs, lastActivityAtMs)

    fun limitLine(pending: PendingQuestion): app.maya.contracts.LineSpec =
        DialogueLines.limit(slotWord(pending.slot))

    override fun onUnderstanding(d: DialogueState, u: Utterance, x: Understanding): DialogueStep {
        val now = clock.nowMs()
        val previousAt = lastActivityAtMs
        lastActivityAtMs = now
        val state = d.expiredAt(now, previousAt).copy(lastUtteranceText = u.text)
        return DialogueExpected.step(state, u, x)
    }

    override fun onDecision(d: DialogueState, dec: Decision): DialogueState {
        val next = DecisionRules.apply(d, dec)
        lastActivityAtMs = clock.nowMs()
        hitHonestLimit = dec is Decision.Ask && next.pending == null && d.pending != null
        return next
    }

    override fun onOutcome(d: DialogueState, o: Outcome): DialogueState =
        OutcomeRules.apply(d, o)
}
