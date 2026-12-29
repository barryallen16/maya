package app.maya.understand.cascade

import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Utterance
import app.maya.text.Fillers
import app.maya.text.OffsetTokenizer
import app.maya.text.Transliteration

/**
 * Dialogue tier-1 pre-check ownership for the cascade (base design §4.2 step 1).
 *
 * A rule label for SOS or a tier-1 control word is never second-guessed by a later tier: [pinned]
 * lists those intents, [ownsTierOne] reports whether the tier-1 pre-check committed the utterance,
 * and [merge] keeps the pinned labels at the front of a later tier's result.
 */
object Combine {
    /** Intents a tier-1 pre-check fixes before any later tier runs: SOS (§8) and control labels. */
    val PINNED: Set<IntentId> = setOf(IntentId.SOS, IntentId.ANSWER_ONLY)

    /** SOS and control phrases of base design §4.2 tier 1 and §8, in ta/en/hi. */
    private val SOS_WORDS: Set<String> = setOf(
        "help", "help me", "udhavi", "udhavi pannunga", "bachao", "maya help", "emergency",
    )

    private val CONTROL_WORDS: Set<String> = setOf(
        "cancel", "stop", "abort", "quit", "exit", "nevermind", "never mind", "forget it",
        "podhum", "pothum", "bas", "enough", "nirutthu", "chodo", "band karo", "ruko", "leave it",
    )

    /** Labels from [items] that a tier-1 pre-check owns; a later tier must keep them unchanged. */
    fun pinned(items: List<LabelledIntent>): List<LabelledIntent> = items.filter { it.intent in PINNED }

    /** True when [items] carry a tier-1 owned label, so no later tier may overwrite it. */
    fun ownsTierOne(items: List<LabelledIntent>): Boolean = pinned(items).isNotEmpty()

    /** True when the utterance tokens, fillers stripped, are one SOS or control phrase. */
    fun isTierOnePhrase(u: Utterance): Boolean {
        val tokens = fillersStripped(u.text)
        if (tokens.isEmpty()) return false
        val joined = tokens.joinToString(" ")
        return joined in SOS_WORDS || joined in CONTROL_WORDS
    }

    /**
     * Merges a later tier's [later] labels with the rules' [rules] labels: pinned tier-1 labels stay
     * at the front and [later] never replaces one. An empty [later] falls back to [rules].
     */
    fun merge(rules: List<LabelledIntent>, later: List<LabelledIntent>): List<LabelledIntent> {
        val pinned = pinned(rules)
        return if (pinned.isEmpty()) later else pinned + later.filter { it.intent !in PINNED }
    }

    private fun fillersStripped(text: String): List<String> =
        Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
            .split(' ').map { it.trim(',', '.', '!', '?') }.filter { it.isNotEmpty() }
            .let { Fillers.stripFillers(it) }
}
