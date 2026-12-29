package app.maya.understand.rules.control

import app.maya.understand.rules.RuleTokens

internal object NegationRules {
    private val WORDS: Set<String> = setOf(
        "dont", "vendaam", "venaam", "vendam", "pannadhe", "pannadha", "pannaadha", "mat", "nahi", "illa", "illai",
    )

    fun isNegation(word: String): Boolean = word in WORDS

    fun negatesAt(t: RuleTokens, verbAt: Int): Boolean {
        val latin = t.latin
        if (latin.isEmpty() || verbAt !in latin.indices) return false
        if (latin.subList(verbAt, latin.size).any { isNegation(it) }) return true
        return latin.subList(0, verbAt).any { isNegation(it) }
    }
}
