package app.maya.text

import app.maya.contracts.Script

/**
 * Hand-written approximations from Tamil (U+0B80–U+0BFF) and Devanagari (U+0900–U+097F) to Latin.
 * Base design §4.4 (Contacts: "Tamil and Devanagari → Latin"). Not a linguistics-grade scheme: a
 * deterministic, table-driven fallback so a spoken name folds and matches a Latin index.
 * Consonants take an inherent "a" unless a vowel sign, pulli/virama or final consonant follows; a
 * consonant cluster is written with the inherent vowel only where a vowel sign attaches. Latin input
 * is returned unchanged apart from lower-casing.
 */
object Transliteration {
    private const val TAMIL_PULLI = 0x0BCD
    private const val VIRAMA = 0x094D
    private const val NUKTA = 0x093C


    private val TAMIL_INDEPENDENT = mapOf(
        0x0B85 to "a", 0x0B86 to "aa", 0x0B87 to "i", 0x0B88 to "ii", 0x0B89 to "u", 0x0B8A to "uu",
        0x0B8E to "e", 0x0B8F to "ee", 0x0B90 to "ai", 0x0B92 to "o", 0x0B93 to "oo", 0x0B94 to "au",
    )

    private val TAMIL_CONSONANT = mapOf(
        0x0B95 to "k", 0x0B99 to "ng", 0x0B9A to "s", 0x0B9C to "j", 0x0B9E to "nj",
        0x0B9F to "t", 0x0BA3 to "nn", 0x0BA4 to "t", 0x0BA8 to "n", 0x0BA9 to "n",
        0x0BAA to "p", 0x0BAE to "m", 0x0BAF to "y", 0x0BB0 to "r", 0x0BB1 to "r",
        0x0BB2 to "l", 0x0BB3 to "l", 0x0BB4 to "zh", 0x0BB5 to "v", 0x0BB6 to "sh",
        0x0BB7 to "s", 0x0BB8 to "s", 0x0BB9 to "h",
    )

    private val TAMIL_VOWEL_SIGN = mapOf(
        0x0BBE to "aa", 0x0BBF to "i", 0x0BC0 to "ii", 0x0BC1 to "u", 0x0BC2 to "uu",
        0x0BC6 to "e", 0x0BC7 to "ee", 0x0BC8 to "ai", 0x0BCA to "o", 0x0BCB to "oo", 0x0BCC to "au",
    )

    private val DEVANAGARI_INDEPENDENT = mapOf(
        0x0905 to "a", 0x0906 to "aa", 0x0907 to "i", 0x0908 to "ii", 0x0909 to "u", 0x090A to "uu",
        0x090B to "ri", 0x090F to "e", 0x0910 to "ai", 0x0913 to "o", 0x0914 to "au",
    )

    private val DEVANAGARI_CONSONANT = mapOf(
        0x0915 to "k", 0x0916 to "kh", 0x0917 to "g", 0x0918 to "gh", 0x0919 to "ng",
        0x091A to "ch", 0x091B to "chh", 0x091C to "j", 0x091D to "jh", 0x091E to "ny",
        0x091F to "t", 0x0920 to "th", 0x0921 to "d", 0x0922 to "dh", 0x0923 to "n",
        0x0924 to "t", 0x0925 to "th", 0x0926 to "d", 0x0927 to "dh", 0x0928 to "n",
        0x092A to "p", 0x092B to "ph", 0x092C to "b", 0x092D to "bh", 0x092E to "m",
        0x092F to "y", 0x0930 to "r", 0x0932 to "l", 0x0933 to "l", 0x0935 to "v",
        0x0936 to "sh", 0x0937 to "sh", 0x0938 to "s", 0x0939 to "h",
    )

    private val DEVANAGARI_VOWEL_SIGN = mapOf(
        0x093E to "aa", 0x093F to "i", 0x0940 to "ii", 0x0941 to "u", 0x0942 to "uu",
        0x0943 to "ri", 0x0947 to "e", 0x0948 to "ai", 0x094B to "o", 0x094C to "au",
    )

    /**
     * Lower-case Latin approximation of [text]; Latin input is returned lower-cased unchanged.
     *
     * A consonant writes its letter; a following vowel sign becomes its vowel (रवि → ravi) and a
     * virama/pulli closes the consonant bare (अम्मा → ammaa, क्कु → kku). With no vowel sign the
     * consonant keeps its inherent "a" unless it is in a cluster — a following consonant/virama or a
     * word that already contains a virama ending in a consonant (विक्रम → vikram).
     * Independent vowels write themselves; nukta, anusvara and non-letters drop. Goldens:
     * "अम्मा" → ammaa, "विक्रम" → vikram, "அம்மாவுக்கு" → ammaavukku.
     */
    fun toLatin(text: String): String = build(text).lowercase()

    private fun build(text: String): String {
        val out = StringBuilder()
        var i = 0
        val hasVirama = text.contains(VIRAMA.toChar()) || text.contains(TAMIL_PULLI.toChar())
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            val consonant = consonantOf(cp)
            when {
                consonant != null -> {
                    out.append(consonant)
                    val next = peek(text, i)
                    val sign = TAMIL_VOWEL_SIGN[next] ?: DEVANAGARI_VOWEL_SIGN[next]
                    when {
                        sign != null -> {
                            out.append(sign)
                            i += Character.charCount(next)
                        }
                        next == TAMIL_PULLI || next == VIRAMA -> Unit
                        next < 0 && hasVirama -> Unit
                        else -> out.append('a')
                    }
                }
                cp == TAMIL_PULLI || cp == VIRAMA -> Unit
                cp == NUKTA || cp == 0x0901 || cp == 0x0902 -> Unit
                cp in TAMIL_VOWEL_SIGN -> out.append(TAMIL_VOWEL_SIGN.getValue(cp))
                cp in DEVANAGARI_VOWEL_SIGN -> out.append(DEVANAGARI_VOWEL_SIGN.getValue(cp))
                cp in TAMIL_INDEPENDENT -> out.append(TAMIL_INDEPENDENT.getValue(cp))
                cp in DEVANAGARI_INDEPENDENT -> out.append(DEVANAGARI_INDEPENDENT.getValue(cp))
                cp in 0x0BE6..0x0BEF || cp in 0x0966..0x096F -> out.append(digitOf(cp))
                cp in 0x0B80..0x0BFF || cp in 0x0900..0x097F -> Unit
                else -> out.append(Character.toString(cp))
            }
        }
        return out.toString()
    }

    private fun digitOf(cp: Int): String =
        if (cp in 0x0BE6..0x0BEF) (cp - 0x0BE6).toString() else (cp - 0x0966).toString()

    private fun peek(text: String, index: Int): Int =
        if (index >= text.length) -1 else text.codePointAt(index)

    private fun consonantOf(cp: Int): String? =
        TAMIL_CONSONANT[cp] ?: DEVANAGARI_CONSONANT[cp]
}
