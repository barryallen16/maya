package app.maya.dialogue

import app.maya.text.Fillers
import app.maya.text.OffsetTokenizer
import app.maya.text.Transliteration

/**
 * Control, SOS and yes/no vocabulary of base design §4.2 tier 1 and §6.3, in ta, Tanglish, en
 * and hi. Script spellings transliterate to Latin; multi-word entries match as adjacent tokens.
 */
object DialogueVocabulary {
    /** Whole-utterance control words. Base design §4.2 tier 1. */
    val CONTROL_WORDS: Set<String> = setOf(
        "cancel", "stop", "abort", "quit", "exit", "nevermind", "never mind", "forget it",
        "podhum", "pothum", "bas", "enough", "nirutthu", "chodo", "band karo", "ruko", "leave it",
    )

    /** SOS phrases from §8; phrase plus at most two fillers. Base design §4.2 tier 1. */
    val SOS_WORDS: Set<String> = setOf(
        "help", "help me", "udhavi", "udhavi pannunga", "bachao", "maya help", "emergency",
    )

    /** Yes words of §6.3; bare `send` counts as yes (§11.2 row DLG). */
    val YES_WORDS: Set<String> = setOf(
        "yes", "yeah", "ok", "okay", "sure", "send", "call", "book", "do it",
        "anuppu", "anuppunga", "seri", "sari", "aamaa", "aama", "podu", "pannu", "pannunga",
        "haan", "haanji", "ha", "ji", "theek hai", "bhejo", "kar do", "allow",
    )

    /** No words of §6.3; `don't` matches with or without the apostrophe. */
    val NO_WORDS: Set<String> = setOf(
        "no", "cancel", "stop", "wait", "dont", "vendaam", "venaam", "vendam", "illa",
        "illai", "nahi", "mat", "ruko", "rehne do",
    )

    /** Rising question forms answered `Unclear` when the text carries a question mark. */
    val RISING_WORDS: Set<String> = setOf("haan", "enna", "what")

    private val YES_PHRASES = YES_WORDS.filter { it.contains(' ') }.map { it.split(' ') }
    private val NO_PHRASES = NO_WORDS.filter { it.contains(' ') }.map { it.split(' ') }

    /** Normalised Latin tokens of [text]; punctuation folded, fillers kept for the caller to strip. */
    internal fun tokens(text: String): List<String> =
        Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
            .split(' ').map { collapse(it.trim(',', '.', '!', '?')) }.filter { it.isNotEmpty() }

    /** True when the token sequence [tokens] contains a no-word or negation phrase. */
    internal fun containsNoWord(tokens: List<String>): Boolean =
        tokens.any { it in NO_WORDS || collapse(it) in NO_WORDS } || containsPhrase(tokens, NO_PHRASES)

    /** True when every token is a yes-word, alone or as adjacent phrase tokens. */
    internal fun allYes(tokens: List<String>): Boolean =
        tokens.isNotEmpty() && (tokens.all { it in YES_WORDS } || coveredByPhrase(tokens, YES_PHRASES))

    /** True when every token is covered by a yes single word or yes phrase. */
    private fun coveredByPhrase(tokens: List<String>, phrases: List<List<String>>): Boolean {
        fun walk(i: Int): Boolean = i >= tokens.size ||
            (tokens[i] in YES_WORDS && walk(i + 1)) ||
            phrases.any { p -> i + p.size <= tokens.size && tokens.subList(i, i + p.size) == p && walk(i + p.size) }
        return walk(0)
    }

    /** True when [tokens] contains [phrases] as a contiguous run. */
    internal fun containsPhrase(tokens: List<String>, phrases: List<List<String>>): Boolean =
        phrases.any { p -> tokens.windowed(p.size).any { it == p } }

    /** True when the fillers-stripped tokens equal one vocabulary entry, single- or multi-word. */
    internal fun isWholePhrase(tokens: List<String>, set: Set<String>): Boolean {
        val stripped = Fillers.stripFillers(tokens).map { collapse(it) }
        if (stripped.isEmpty()) return false
        if (stripped.size == 1 && stripped[0] in set) return true
        val joined = stripped.joinToString(" ")
        return set.any { it.contains(' ') && it == joined }
    }

    /** Folds apostrophes so `don't` and `dont` compare equal. */
    internal fun collapse(token: String): String = token.replace("'", "").replace("\u2019", "")
}
