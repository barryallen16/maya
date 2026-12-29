package app.maya.dialogue

import app.maya.contracts.AnswerType
import app.maya.contracts.Decision
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.PendingQuestion

internal object DecisionRules {
    fun apply(d: DialogueState, dec: Decision): DialogueState {
        val previous = d.pending
        val base = d.copy(pending = null)
        return when (dec) {
            is Decision.Ask -> ask(base, dec, previous)
            is Decision.Clarify -> clarify(base, dec, previous)
            is Decision.Proceed -> base
            is Decision.Refuse -> base
        }
    }

    private fun ask(d: DialogueState, dec: Decision.Ask, previous: PendingQuestion?): DialogueState {
        val askCount = previous?.askCount ?: 0
        val forIntent = d.partial?.intent ?: previous?.forIntent ?: IntentId.ANSWER_ONLY
        if (previous != null && previous.forIntent == forIntent && previous.slot == dec.slot &&
            previous.expected == dec.expected && askCount >= 1
        ) {
            return d.copy(pending = null)
        }
        val asked = PendingQuestion(
            forIntent = forIntent,
            slot = dec.slot,
            expected = dec.expected,
            askedTurn = d.turnId,
            askCount = askCount + if (previous != null) 1 else 0,
            lineId = dec.line.id,
        )
        return d.copy(pending = asked)
    }

    private fun clarify(d: DialogueState, dec: Decision.Clarify, previous: PendingQuestion?): DialogueState {
        val candidates = dec.candidates.take(MAX_CLARIFY_CANDIDATES)
        val budget = (d.clarifyBudget - 1).coerceAtLeast(0)
        val forIntent = d.partial?.intent ?: previous?.forIntent ?: IntentId.ANSWER_ONLY
        val pending = if (budget == 0) null else PendingQuestion(
            forIntent = forIntent,
            slot = dec.slot,
            expected = AnswerType.ChoiceAns(candidates.size),
            askedTurn = d.turnId,
            askCount = previous?.askCount ?: 0,
            lineId = dec.line.id,
        )
        return d.copy(pending = pending, clarifyBudget = budget)
    }
}
