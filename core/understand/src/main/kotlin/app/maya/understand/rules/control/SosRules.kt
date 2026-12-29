package app.maya.understand.rules.control

import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TurnCtx
import app.maya.text.Fillers
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

/**
 * SOS phrase owner of base design §4.2 tier 2 (`SosRules`) and §8.
 *
 * §8 lists the exact trigger phrases: "help", "help me", "udhavi", "udhavi pannunga", "bachao",
 * "Maya help", "emergency". A phrase counts only when the utterance is the phrase plus at most two
 * fillers, so a follow-up window utterance never triggers. Bare "help" is SOS here, never
 * HELP_QUERY and never a control word.
 */
internal object SosRules : RuleFamily {
    private val PHRASES: List<List<String>> = listOf(
        listOf("help"),
        listOf("help", "me"),
        listOf("udhavi"),
        listOf("udhavi", "pannunga"),
        listOf("bachao"),
        listOf("maya", "help"),
        listOf("emergency"),
    )
    private const val MAX_FILLERS = 2

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.isNoise) return emptyList()
        val fillerCount = match(t.all.map { it.latin }) ?: return emptyList()
        if (fillerCount > MAX_FILLERS) return emptyList()
        return listOf(RuleLabel.intent(IntentId.SOS))
    }

    /**
     * Number of filler tokens before and after the first matching phrase, or null when none.
     * The whole utterance is walked (fillers included) so the "phrase plus at most two fillers"
     * bound of §8 is exact.
     */
    private fun match(latin: List<String>): Int? {
        for (phrase in PHRASES.sortedByDescending { it.size }) {
            val at = (0..latin.size - phrase.size)
                .firstOrNull { i -> latin.subList(i, i + phrase.size) == phrase } ?: continue
            val rest = latin.take(at) + latin.drop(at + phrase.size)
            if (rest.all { Fillers.isFiller(it) }) return rest.size
        }
        return null
    }
}
