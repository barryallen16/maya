package app.maya.understand.cascade

import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Utterance
import app.maya.text.Fillers
import app.maya.text.OffsetTokenizer
import app.maya.text.Transliteration

object Combine {
    val PINNED: Set<IntentId> = setOf(IntentId.SOS, IntentId.ANSWER_ONLY)

    private val SOS_WORDS: Set<String> = setOf(
        "help", "help me", "udhavi", "udhavi pannunga", "bachao", "maya help", "emergency",
    )

    private val CONTROL_WORDS: Set<String> = setOf(
        "cancel", "stop", "abort", "quit", "exit", "nevermind", "never mind", "forget it",
        "podhum", "pothum", "bas", "enough", "nirutthu", "chodo", "band karo", "ruko", "leave it",
    )

    fun pinned(items: List<LabelledIntent>): List<LabelledIntent> = items.filter { it.intent in PINNED }

    fun ownsTierOne(items: List<LabelledIntent>): Boolean = pinned(items).isNotEmpty()

    fun isTierOnePhrase(u: Utterance): Boolean {
        val tokens = fillersStripped(u.text)
        if (tokens.isEmpty()) return false
        val joined = tokens.joinToString(" ")
        return joined in SOS_WORDS || joined in CONTROL_WORDS
    }

    fun merge(rules: List<LabelledIntent>, later: List<LabelledIntent>): List<LabelledIntent> {
        val pinned = pinned(rules)
        return if (pinned.isEmpty()) later else pinned + later.filter { it.intent !in PINNED }
    }

    private fun fillersStripped(text: String): List<String> =
        Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
            .split(' ').map { it.trim(',', '.', '!', '?') }.filter { it.isNotEmpty() }
            .let { Fillers.stripFillers(it) }
}
