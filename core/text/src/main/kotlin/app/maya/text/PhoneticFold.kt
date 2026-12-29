package app.maya.text

/**
 * Fold used for contact matching. Base design §4.4 ("Tamil and Devanagari → Latin, phonetic fold,
 * emoji strip, relation/honorific tokens").
 *
 * Rules, applied in order:
 * 1. Transliterate Tamil/Devanagari to Latin, then lower-case.
 * 2. Strip emoji, symbols and punctuation: every code point that is not a letter or digit is dropped;
 *    whitespace and hyphens stay as separators, so "Jaya-க்கு" folds to the tokens "jay" "ku".
 * 3. Collapse vowel-length and aspiration variants: digraphs `kh gh chh jh th dh ph bh` drop the `h`,
 *    doubled vowels then fold to one (`aa` → `a`, `ee` → `e`, `oo` → `o`), long `i`/`u` fold to short.
 * 4. Relation aliases: tokens that are a relation word become the canonical relation owner — "mom",
 *    "amma", "அம்மா", "माँ" all fold to "amma"; "dad", "appa", "அப்பா", "पापा" to "appa". Honorifics
 *    ("sir", "madam", "ji", "garu", "swami") are dropped.
 *
 * The fold is deterministic and returns null-safe lowercase ASCII letters and digits only.
 */
object PhoneticFold {
    /**
     * Relation alias tokens → canonical owner ("amma" / "appa"), keyed by the normalised Latin
     * token before folding (mom/amma/அம்மா/माँ and dad/appa/அப்பா/पापा).
     */
    private val RELATION_ALIASES = mapOf(
        "mom" to "amma", "mummy" to "amma", "mommy" to "amma", "mother" to "amma",
        "amma" to "amma", "ammi" to "amma", "ammai" to "amma", "ammaa" to "amma",
        "dad" to "appa", "daddy" to "appa", "father" to "appa", "appa" to "appa",
        "appaa" to "appa", "papa" to "appa", "pappa" to "appa",
    )

    /** Folded stems → canonical owner: "amma"/"ammaa"/"ammai"/"maa" collapse to `am`/`ma`,
     *  "appa"/"appaa"/"papa" to `ap`/`pa`/`pap`; both owners are recovered from the collapsed stem. */
    private val RELATION_OWNERS = mapOf(
        "m" to "amma", "ma" to "amma", "mi" to "amma", "mai" to "amma", "am" to "amma",
        "ap" to "appa", "pa" to "appa", "pap" to "appa", "papi" to "appa",
    )

    private val HONORIFICS = setOf("sir", "madam", "madom", "ji", "garu", "swami", "shri", "sri")

    /** Folds [text] for contact matching; see the rules in the object doc comment. */
    fun fold(text: String): String = words(text).joinToString(" ")

    /** Folded tokens of [text], relation aliases applied and honorifics removed. */
    fun words(text: String): List<String> {
        val latin = normalizeLetters(Transliteration.toLatin(text))
        return latin.split(' ')
            .filter { it.isNotEmpty() && it !in HONORIFICS }
            .map { RELATION_ALIASES[it] ?: collapse(it).let { f -> RELATION_OWNERS[f] ?: f } }
            .distinct()
    }

    /** Emoji, symbols and punctuation dropped; whitespace collapsed to single spaces. */
    fun normalizeLetters(latin: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < latin.length) {
            val cp = latin.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.isLetterOrDigit(cp) -> out.append(Character.toString(cp).lowercase())
                // A hyphen joins two words ("Jaya-க்கு"); it becomes a separator, not a deletion,
                // so the two tokens keep their own fold.
                cp == '-'.code || cp == '_'.code || cp == ' '.code || Character.isWhitespace(cp) ->
                    out.append(' ')
            }
        }
        return out.toString().trim().replace(Regex(" +"), " ")
    }

    /**
     * Collapses aspiration and vowel length in one token: digraphs lose the `h` (bharat → barat),
     * long vowels fold to short (`aa`/`ee`/`oo`/`ii`/`uu` and a trailing `e`/`i` count as one
     * vowel), geminates to a single letter, and a final vowel is dropped so "amma"/"ammaa"/"ammai"
     * and "ravi"/"ravee" fold to the same stem.
     */
    fun collapse(token: String): String {
        var folded = token
            .replace("chh", "c").replace("kh", "k").replace("gh", "g").replace("jh", "j")
            .replace("th", "t").replace("dh", "d").replace("ph", "f").replace("bh", "b")
            .replace("sh", "s")
        folded = folded.replace(Regex("aa+"), "a").replace(Regex("ee+"), "e").replace(Regex("oo+"), "o")
            .replace(Regex("ii+"), "i").replace(Regex("uu+"), "u")
        folded = folded.replace(Regex("(.)\\1+"), "$1")
        if (folded.length > 1 && folded.last() == 'a') folded = folded.dropLast(1)
        if (folded.length > 1 && folded.last() == 'e') folded = folded.dropLast(1) + "i"
        return folded
    }
}
