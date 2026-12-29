package app.maya.understand.rules.control

import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

/**
 * Control frames of base design §4.2 tier 2 (`ControlRules`): the whole utterance is a control word
 * ("cancel", "stop", "podhum", "bas", bare "illa"/"vendaam", "repeat") and becomes a control label.
 *
 * This family mirrors the DialogueExpected whole-utterance pre-check so the rules tier alone still
 * produces the same label shape; the dialogue manager still decides the cancel line. A bare "help"
 * is SOS (§8) and is owned by [SosRules], never by this family.
 */
internal object ControlRules : RuleFamily {
    private val CONTROL_WORDS: Set<String> = setOf(
        "cancel", "stop", "abort", "quit", "exit", "nevermind", "podhum", "pothum", "bas",
        "enough", "nirutthu", "niruthu", "chodo", "ruko", "illa", "illai", "vendaam", "venaam", "vendam",
        "repeat", "thirumba", "again",
    )
    private val MULTI_WORD_CONTROL: List<List<String>> = listOf(
        listOf("never", "mind"), listOf("forget", "it"), listOf("leave", "it"),
        listOf("band", "karo"), listOf("rehne", "do"),
    )
    private val SOS_ONLY = setOf("help", "emergency", "bachao", "udhavi")

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.isNoise) return emptyList()
        if (t.latin.any { it in SOS_ONLY }) return emptyList()
        if (!isWholeControl(t.latin)) return emptyList()
        val spans = mutableMapOf<Slot, Span>()
        t.contentSpan()?.let { spans[Slot.CHOICE] = it }
        return listOf(RuleLabel.intent(IntentId.ANSWER_ONLY, spans))
    }

    /** True when every content token is a control word, alone or as an adjacent multi-word phrase. */
    private fun isWholeControl(latin: List<String>): Boolean =
        latin.all { it in CONTROL_WORDS } || MULTI_WORD_CONTROL.any { it == latin }
}
