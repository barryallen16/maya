package app.maya.dialogue

import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.Outcome
import app.maya.contracts.OutcomeSummary
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Value

internal object OutcomeRules {
    fun apply(d: DialogueState, o: Outcome): DialogueState {
        val cleared = d.copy(pending = null, clarifyBudget = CLARIFY_BUDGET)
        if (o !is Outcome.Verified) return cleared
        val head = d.queue.firstOrNull()
        val intent: IntentId = head?.intent ?: d.partial?.intent ?: return cleared
        val target: Value? = head?.args?.get(Slot.RECIPIENT)?.value
        val contentRef: Span? = head?.label?.spans?.get(Slot.CONTENT)
        val summary = OutcomeSummary(intent, target, contentRef, d.turnId, verified = true)
        return cleared.copy(lastOutcome = summary)
    }
}
