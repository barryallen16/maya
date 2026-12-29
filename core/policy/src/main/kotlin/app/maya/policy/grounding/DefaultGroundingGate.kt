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

    private fun gr5Negated(ri: ResolvedIntent): Grounding.Violation? =
        if (ri.label.negated) Grounding.Violation(GroundingRule.GR_5, firstSlot(ri)) else null

    private fun gr1VerbSpan(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding.Violation? {
        val pending = d.pending
        if (pending != null && pending.forIntent == ri.intent) return null
        val verbSpan = ri.label.spans.entries.firstOrNull { it.key != Slot.CONTENT }?.value
        if (verbSpan == null || verbSpan.isEmpty || !verbSpan.inRange(u.text.length)) {
            return Grounding.Violation(GroundingRule.GR_1, Slot.CONTENT)
        }
        return null
    }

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

    private fun gr3Number(ri: ResolvedIntent, u: Utterance): Grounding.Violation? {
        val number = ri.args[Slot.NUMBER]?.value as? Value.Number ?: return null
        val span = ri.label.spans[Slot.NUMBER] ?: return Grounding.Violation(GroundingRule.GR_3, Slot.NUMBER)
        val fromSpan = digits(span.substringOf(u.text)) == digits(number.n.e164)
        val contact = (ri.args[Slot.RECIPIENT]?.value as? Value.Contact)?.ref?.number
        val fromContact = contact != null && digits(contact.e164) == digits(number.n.e164)
        return if (fromSpan || fromContact) null else Grounding.Violation(GroundingRule.GR_3, Slot.NUMBER)
    }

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

    private fun gr6Content(ri: ResolvedIntent, u: Utterance): Grounding.Violation? {
        val content = ri.args[Slot.CONTENT] ?: return null
        val text = (content.value as? Value.Text)?.s ?: return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (ri.label.contentMode == ContentMode.NONE) {
            return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        }
        val span = ri.label.spans[Slot.CONTENT] ?: return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (!span.inRange(u.text.length)) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        val contentSpan = span
        val inner = ri.label.spans.entries
            .filter { it.key != Slot.CONTENT }
            .any { it.value.start >= contentSpan.start && it.value.end <= contentSpan.end }
        if (inner) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        if (text.isBlank()) return Grounding.Violation(GroundingRule.GR_6, Slot.CONTENT)
        return null
    }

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
