package app.maya.dialogue

import app.maya.contracts.AnswerType
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.DialogueStep
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.PendingQuestion
import app.maya.contracts.Span
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance

internal object DialogueExpected {
    fun step(d: DialogueState, u: Utterance, x: Understanding): DialogueStep {
        val tokens = DialogueVocabulary.tokens(u.text)
        controlStep(d, tokens)?.let { return it }
        sosStep(d, tokens)?.let { return it }
        freshCommand(d, labels(x))?.let { return it }
        val pending = d.pending
        if (pending != null) return pendingStep(d, u, pending)
        return DialogueStep.Continue(d, labels(x))
    }

    private fun freshCommand(d: DialogueState, labels: List<LabelledIntent>): DialogueStep? {
        val pending = d.pending ?: return null
        if (labels.isEmpty() || labels.any { it.intent == pending.forIntent }) return null
        return DialogueStep.Continue(
            d.copy(pending = null, partial = null, queue = emptyList()),
            labels,
        )
    }

    private fun controlStep(d: DialogueState, tokens: List<String>): DialogueStep? {
        if (!DialogueVocabulary.isWholePhrase(tokens, DialogueVocabulary.CONTROL_WORDS)) return null
        return DialogueStep.Cancelled(d.copy(pending = null), DialogueLines.CANCELLED)
    }

    private fun sosStep(d: DialogueState, tokens: List<String>): DialogueStep? {
        if (!DialogueVocabulary.isWholePhrase(tokens, DialogueVocabulary.SOS_WORDS)) return null
        return DialogueStep.Continue(d.copy(pending = null), listOf(dialogueIntent(IntentId.SOS)))
    }

    private fun labels(x: Understanding): List<LabelledIntent> =
        (x as? Understanding.Labels)?.items ?: emptyList()

    internal fun wholeSpan(u: Utterance): Span = Span(0, u.text.length)

    internal fun dialogueIntent(id: IntentId, order: Int = 0): LabelledIntent = LabelledIntent(
        intent = id,
        negated = false,
        spans = emptyMap(),
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.DIALOGUE,
        confidence = 1.0f,
        order = order,
    )

    private fun pendingStep(d: DialogueState, u: Utterance, pending: PendingQuestion): DialogueStep =
        when (pending.expected) {
            AnswerType.YesNo -> PendingAnswers.yesNo(d, u, pending)
            AnswerType.TextAns -> PendingAnswers.text(d, u, pending)
            AnswerType.ContactAns, is AnswerType.ChoiceAns, is AnswerType.SlotAns -> PendingAnswers.single(d, u, pending)
        }
}
