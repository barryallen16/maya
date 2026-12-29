package app.maya.dialogue

import app.maya.contracts.AnswerType
import app.maya.contracts.Arg
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.DialogueStep
import app.maya.contracts.PendingQuestion
import app.maya.contracts.Provenance
import app.maya.contracts.Slot
import app.maya.contracts.Utterance
import app.maya.contracts.Value

/**
 * Pending-answer paths of base design §7 DLG-1/DLG-2/DLG-4 and §6.3. DialogueManager applies them
 * after tier-1 pre-checks: TextAns is CONTENT verbatim, ContactAns/ChoiceAns are one span, YesNo
 * goes through [YesNoGrammar], Edit frames replace a slot and re-Decide.
 */
internal object PendingAnswers {
    /** YesNo pending: Yes applies, No cancels, Unclear re-asks once, Edit applies a replacement. */
    fun yesNo(d: DialogueState, u: Utterance, pending: PendingQuestion): DialogueStep {
        EditGrammar.detect(u.text)?.let { return editStep(d, pending, it) }
        return when (YesNoGrammar().classify(u.text, d.lang)) {
            YesNoResult.Yes -> DialogueStep.AnswerApplied(
                d.copy(pending = null, filled = answerValue(d, pending, u.text)),
                resumed = true,
            )
            YesNoResult.No -> DialogueStep.Cancelled(d.copy(pending = null), DialogueLines.CANCELLED)
            YesNoResult.Unclear, is YesNoResult.Edit -> unclearStep(d, pending)
        }
    }

    /** TextAns: the WHOLE utterance verbatim as CONTENT, never re-planned (DLG-1). */
    fun text(d: DialogueState, u: Utterance, pending: PendingQuestion): DialogueStep {
        val slot = pending.slot ?: Slot.CONTENT
        val label = DialogueExpected.dialogueIntent(pending.forIntent).copy(
            spans = mapOf(slot to DialogueExpected.wholeSpan(u)),
            contentMode = ContentMode.VERBATIM,
        )
        return DialogueStep.Continue(d.copy(pending = null, filled = answerValue(d, pending, u.text)), listOf(label))
    }

    /** ContactAns / ChoiceAns / SlotAns: one span covering the utterance; the resolver resolves it. */
    fun single(d: DialogueState, u: Utterance, pending: PendingQuestion): DialogueStep {
        val slot = pending.slot ?: Slot.CONTENT
        val label = DialogueExpected.dialogueIntent(pending.forIntent).copy(
            spans = mapOf(slot to DialogueExpected.wholeSpan(u)),
            contentMode = ContentMode.VERBATIM,
        )
        return DialogueStep.Continue(d.copy(pending = null), listOf(label))
    }

    /** Unclear once → re-ask with the same question; twice → no (base design §6.3). */
    private fun unclearStep(d: DialogueState, pending: PendingQuestion): DialogueStep =
        if (pending.askCount == 0) {
            DialogueStep.Continue(d.copy(pending = pending.copy(askCount = 1)), emptyList())
        } else {
            DialogueStep.Cancelled(d.copy(pending = null), DialogueLines.CANCELLED)
        }

    /** Edit frame answer: the replacement slot value is applied and the caller re-Decides. */
    private fun editStep(d: DialogueState, pending: PendingQuestion, edit: EditResult): DialogueStep {
        val arg = Arg(Value.Text(edit.rawValue), Provenance.FromDialogue(d.turnId, edit.newValueSlot))
        return DialogueStep.Continue(d.copy(pending = pending, filled = d.filled + (edit.newValueSlot to arg)), emptyList())
    }

    /** Applies [text] to the pending slot with provenance FromDialogue. */
    internal fun answerValue(d: DialogueState, pending: PendingQuestion, text: String): Map<Slot, Arg> {
        val slot = pending.slot ?: Slot.CONTENT
        val value = when (val expected = pending.expected) {
            AnswerType.YesNo -> Value.Flag(true)
            is AnswerType.ChoiceAns -> Value.Choice(expected.n)
            AnswerType.ContactAns, AnswerType.TextAns -> Value.Text(text)
            is AnswerType.SlotAns -> Value.Text(text)
        }
        return d.filled + (slot to Arg(value, Provenance.FromDialogue(d.turnId, slot)))
    }
}
