package app.maya.understand.rules.control

import app.maya.understand.rules.RuleTokens

/**
 * Negation words and nearest-verb scope of base design §4.2 tier 2 (`NegationRules`) and SPAN-6.
 *
 * The negation words are "don't", "vendaam", "pannadhe", "mat" and "nahi". A negation applies
 * to the nearest verb, so "don't call Amma" negates CALL and "Amma ko SMS mat bhejo" negates
 * the send. Frame families call [negatesAt] with the index of their own verb so only the nearest
 * verb is marked `negated = true`; the family itself produces no intent of its own.
 */
internal object NegationRules {
    private val WORDS: Set<String> = setOf(
        "dont", "vendaam", "venaam", "vendam", "pannadhe", "pannadha", "pannaadha", "mat", "nahi", "illa", "illai",
    )

    /** True when [word] is a negation word after folding. */
    fun isNegation(word: String): Boolean = word in WORDS

    /**
     * True when a negation applies to the verb at [verbAt]: the nearest negation before it or, when
     * it trails, the first negation after it.
     */
    fun negatesAt(t: RuleTokens, verbAt: Int): Boolean {
        val latin = t.latin
        if (latin.isEmpty() || verbAt !in latin.indices) return false
        if (latin.subList(verbAt, latin.size).any { isNegation(it) }) return true
        return latin.subList(0, verbAt).any { isNegation(it) }
    }
}
