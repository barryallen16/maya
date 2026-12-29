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

/** Outcome of matching a stored flow cursor against a fresh fingerprint hash. Base design §5.3. */
sealed interface FlowCursorDecision {
    /** Same fingerprint hash: resume at the stored step. */
    data class Resume(val cursor: FlowCursor) : FlowCursorDecision

    /** Different hash or no cursor: start the flow again. Base design §5.3. */
    data object Restart : FlowCursorDecision
}

/**
 * DialogueManager of base design §7 (DLG-1..8) with the §6.3 yes/no and edit grammars. Owns the
 * pending question, queue, provenance and clarify budget; clock-injected, no I/O.
 */
class DefaultDialogueManager(private val clock: Clock) : DialogueManager {
    private var lastActivityAtMs: Long = clock.nowMs()

    /** True when the most recent decision was the honest limit instead of a repeated Ask (DLG-7). */
    var hitHonestLimit: Boolean = false
        private set

    /** Resumes [cursor] when [fingerprintHash] matches its stored hash, else restarts. */
    fun resumeCursor(cursor: FlowCursor?, fingerprintHash: Long): FlowCursorDecision =
        if (cursor != null && cursor.fingerprintHash == fingerprintHash) FlowCursorDecision.Resume(cursor)
        else FlowCursorDecision.Restart

    /** Fresh cursor for the current flow position against the live screen hash. */
    fun cursor(modelId: ModelId, flowId: FlowId, stepId: String, snapshotSeq: Long, fingerprintHash: Long): FlowCursor =
        FlowCursor(modelId, flowId, stepId, snapshotSeq, fingerprintHash)

    /** Clears a pending question idle past 3 min. Base design §7 DLG-5. */
    fun expireIfIdle(d: DialogueState, nowMs: Long): DialogueState = d.expiredAt(nowMs, lastActivityAtMs)

    /** Honest limit line for an Ask that has already been asked once. Base design §7 DLG-7. */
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
