package app.maya.text

object Fillers {
    val TOKENS: Set<String> = setOf(
        "umm", "aa", "adhu", "apdiye",
        "uh", "hmm", "okay so", "like",
        "haan-haan", "matlab", "accha",
    )

    private val LOWER: Set<String> = TOKENS.map { it.lowercase() }.toSet()

    fun isFillerOnly(tokens: List<String>): Boolean =
        tokens.isNotEmpty() && tokens.all { isFiller(it) }

    fun stripFillers(tokens: List<String>): List<String> = tokens.filterNot { isFiller(it) }

    fun isFiller(token: String): Boolean {
        val normalized = OffsetTokenizer.normalise(token).lowercase()
        if (normalized.isEmpty()) return true
        if (normalized in LOWER) return true
        return normalized.replace(Regex("[-,.?!]"), "").replace(Regex(" +"), " ") in LOWER
    }
}
