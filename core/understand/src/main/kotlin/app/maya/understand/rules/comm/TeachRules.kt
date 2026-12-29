package app.maya.understand.rules.comm

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

internal object TeachRules : RuleFamily {
    private val TEACH_VERBS = setOf(
        "remember", "teach", "learn", "keep", "store", "save", "fact", "note", "nyabakam", "vaithu",
    )
    private val FORGET_VERBS = setOf("forget", "remove", "delete", "erase", "marandhu", "ma", "bhool")
    private val FACT_LEAD = setOf("that", "this", "me", "my", "is", "are", "the", "a", "an", "i", "ni", "na")

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.latin.isEmpty()) return emptyList()
        val forgetAt = t.latin.indexOfFirst { it in FORGET_VERBS }
        if (forgetAt >= 0) {
            val fact = factSpan(t, forgetAt + 1) ?: return emptyList()
            return listOf(RuleLabel.intent(IntentId.FORGET_FACT, mapOf(Slot.FACT to fact), contentMode = ContentMode.VERBATIM))
        }
        val teachAt = t.latin.indexOfFirst { it in TEACH_VERBS }
        if (teachAt < 0) return emptyList()
        val fact = factSpan(t, teachAt + 1) ?: return emptyList()
        return listOf(RuleLabel.intent(IntentId.TEACH, mapOf(Slot.FACT to fact), contentMode = ContentMode.VERBATIM))
    }

    private fun factSpan(t: RuleTokens, from: Int): Span? {
        val start = (from until t.content.size).firstOrNull { t.content[it].latin !in FACT_LEAD } ?: return null
        return t.spanOf(start, t.content.size - 1)
    }
}
