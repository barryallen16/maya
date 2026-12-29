package app.maya.policy.grounding

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingGate
import app.maya.contracts.GroundingRule
import app.maya.contracts.Provenance
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Utterance
import app.maya.contracts.Value

/**
 * GroundingGate rules GR-1..8 of base design §4.5. The first failing rule is reported as
 * [Grounding.Violation]; [Grounding.Ok] only when all eight pass.
 */
class DefaultGroundingGate : GroundingGate {
    override fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding {
        gr5Negated(ri)?.let { return it }
        gr1VerbSpan(ri, u, d)?.let { return it }
        gr2Provenance(ri)?.let { return it }
        gr3Number(ri, u)?.let { return it }
        gr4Time(ri)?.let { return it }
        gr6Content(ri, u)?.let { return it }
        gr7ScreenText(ri)?.let { return it }
        gr8MultiIntent(ri, d)?.let { return it }
        return Grounding.Ok
    }

    /** GR-5: a negated intent never proceeds. */
    private fun gr5Negated(ri: ResolvedIntent): Grounding.Violation? =
        if (ri.label.negated) Grounding.Violation(GroundingRule.GR_5, firstSlot(ri)) else null

    /**
     * GR-1: each intent needs a non-negated verb span outside content, or a licensing pending question.
     * The verb span is the first span that is not the CONTENT slot.
     */
    private fun gr1VerbSpan(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding.Violation? {
        val pending = d.pending
        if (pending != null && pending.forIntent == ri.intent) return null
        val verbSpan = ri.label.spans.entries.firstOrNull { it.key != Slot.CONTENT }?.value
        if (verbSpan == null || verbSpan.isEmpty || !verbSpan.inRange(u.text.length)) {
            return Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT)
        }
        return null
    }

    /** GR-2: every Arg has provenance; `policyDefaults` are exempt because the confirm reads them back. */
    private fun gr2Provenance(ri: ResolvedIntent): Grounding.Violation? {
        for ((slot, arg) in ri.args) {
            if (arg.prov is Provenance.FromPolicyDefault) continue
            val grounded = when (val prov = arg.prov) {
                is Provenance.FromSpan -> !prov.span.isEmpty
                is Provenance.FromDialogue -> true
                is Provenance.FromMemory -> true
                is Provenance.FromUserChoice -> true
                is Provenance.FromRephrase -> !prov.sourceSpan.isEmpty
                is Provenance.FromPolicyDefault -> true
            }
            if (!grounded) return Grounding.Violation(GroundingRule.GR_2, slot)
        }
        return null
    }

    /** GR-3: a dialled or messaged number equals NUMBER-span digits or a resolved contact's number. */
    private fun gr3Number(ri: ResolvedIntent, u: Utterance): Grounding.Violation? {
        val number = ri.args[Slot.NUMBER]?.value as? Value.Number ?: return null
        val span = ri.label.spans[Slot.NUMBER] ?: return Grounding.Violation(GroundingRule.GR_3, Slot.NUMBER)
        val fromSpan = digits(span.substringOf(u.text)) == digits(number.n.e164)
        val contact = (ri.args[Slot.RECIPIENT]?.value as? Value.Contact)?.ref?.number
        val fromContact = contact != null && digits(contact.e164) == digits(number.n.e164)
        return if (fromSpan || fromContact) null else Grounding.Violation(GroundingRule.GR_3, Slot.NUMBER)
    }

    /** GR-4: TIME/DURATION come from a span or a dialogue answer. */
    private fun gr4Time(ri: ResolvedIntent): Grounding.Violation? {
        for (slot in listOf(Slot.TIME, Slot.DURATION)) {
            val arg = ri.args[slot] ?: continue
            when (arg.prov) {
                is Provenance.FromSpan, is Provenance.FromDialogue -> Unit
                else -> return Grounding.Violation(GroundingRule.GR_4, slot)
            }
        }
        return null
    }

    /** GR-6: CONTENT never adds recipients or intents: content is verbatim, not a source of args. */
    private fun gr6Content(ri: ResolvedIntent, u: Utterance): Grounding.Violation? {
        val content = ri.args[Slot.CONTENT] ?: return null
        val text = (content.value as? Value.Text)?.s ?: return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (ri.label.contentMode == ContentMode.NONE) {
            return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        }
        val span = ri.label.spans[Slot.CONTENT] ?: return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (!span.inRange(u.text.length)) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        // Any other arg span inside CONTENT means content could add a recipient or an intent (SPAN-1).
        val contentSpan = span
        val inner = ri.label.spans.entries
            .filter { it.key != Slot.CONTENT }
            .any { it.value.start >= contentSpan.start && it.value.end <= contentSpan.end }
        if (inner) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (text.isBlank()) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        return null
    }

    /**
     * GR-7: screen text never licenses an action or supplies an argument except via a spoken CHOICE.
     * A numbered overlay item ([Value.Choice]) is screen-derived, so a spoken provenance (span,
     * dialogue answer or the user's choice) is the only way it may supply an argument. Memory is not
     * screen text and stays governed by GR-2.
     */
    private fun gr7ScreenText(ri: ResolvedIntent): Grounding.Violation? {
        for ((slot, arg) in ri.args) {
            if (arg.value !is Value.Choice) continue
            val spoken = arg.prov is Provenance.FromSpan ||
                arg.prov is Provenance.FromDialogue ||
                arg.prov is Provenance.FromUserChoice
            if (!spoken) return Grounding.Violation(GroundingRule.GR_7, slot)
        }
        return null
    }

    /**
     * GR-8: each intent of a multi-intent command passes GR-1..7 and gets its own yes. The queue holds
     * every intent of the command; an intent without its own unique order cannot be confirmed alone.
     */
    private fun gr8MultiIntent(ri: ResolvedIntent, d: DialogueState): Grounding.Violation? {
        if (d.queue.size <= 1) return null
        val shared = d.queue.count { it.label.order == ri.label.order }
        if (shared != 1) return Grounding.Violation(GroundingRule.GR_8, firstSlot(ri))
        return null
    }

    private fun firstSlot(ri: ResolvedIntent): Slot =
        ri.label.spans.keys.firstOrNull() ?: Slot.CONTENT

    private fun digits(raw: String): String = raw.filter { it.isDigit() }
}
