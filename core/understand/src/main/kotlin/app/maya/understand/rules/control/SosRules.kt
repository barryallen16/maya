package app.maya.understand.rules.control

import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TurnCtx
import app.maya.text.Fillers
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens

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
