package app.maya.text

/**
 * Filler token sets per language from the noise guard in base design §4.2:
 * ta "umm, aa, adhu, apdiye"; en "umm, uh, hmm, okay so, like"; hi "haan-haan, matlab, accha, hmm".
 * A transcript whose tokens are all fillers after [OffsetTokenizer.normalise] is Noise, so callers
 * test [isFillerOnly] on non-empty token lists and [stripFillers] for the remaining words.
 */
object Fillers {
    /** Single-token fillers, lower-cased and folded for comparison. */
    val TOKENS: Set<String> = setOf(
        // ta
        "umm", "aa", "adhu", "apdiye",
        // en
        "uh", "hmm", "okay so", "like",
        // hi
        "haan-haan", "matlab", "accha",
    )

    private val LOWER: Set<String> = TOKENS.map { it.lowercase() }.toSet()

    /** True when every token is a filler (or empty text); false for an empty token list. */
    fun isFillerOnly(tokens: List<String>): Boolean =
        tokens.isNotEmpty() && tokens.all { isFiller(it) }

    /** Removes filler tokens, keeping order and the original token spelling. */
    fun stripFillers(tokens: List<String>): List<String> = tokens.filterNot { isFiller(it) }

    /** True when [token] is a filler after normalisation; multi-word fillers match whole phrases. */
    fun isFiller(token: String): Boolean {
        val normalized = OffsetTokenizer.normalise(token).lowercase()
        if (normalized.isEmpty()) return true
        if (normalized in LOWER) return true
        return normalized.replace(Regex("[-,.?!]"), "").replace(Regex(" +"), " ") in LOWER
    }
}
