package app.maya.text

object PhoneticFold {
    private val RELATION_ALIASES = mapOf(
        "mom" to "amma", "mummy" to "amma", "mommy" to "amma", "mother" to "amma",
        "amma" to "amma", "ammi" to "amma", "ammai" to "amma", "ammaa" to "amma",
        "dad" to "appa", "daddy" to "appa", "father" to "appa", "appa" to "appa",
        "appaa" to "appa", "papa" to "appa", "pappa" to "appa",
    )

    private val RELATION_OWNERS = mapOf(
        "m" to "amma", "ma" to "amma", "mi" to "amma", "mai" to "amma", "am" to "amma",
        "ap" to "appa", "pa" to "appa", "pap" to "appa", "papi" to "appa",
    )

    private val HONORIFICS = setOf("sir", "madam", "madom", "ji", "garu", "swami", "shri", "sri")

    fun fold(text: String): String = words(text).joinToString(" ")

    fun words(text: String): List<String> {
        val latin = normalizeLetters(Transliteration.toLatin(text))
        return latin.split(' ')
            .filter { it.isNotEmpty() && it !in HONORIFICS }
            .map { RELATION_ALIASES[it] ?: collapse(it).let { f -> RELATION_OWNERS[f] ?: f } }
            .distinct()
    }

    fun normalizeLetters(latin: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < latin.length) {
            val cp = latin.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.isLetterOrDigit(cp) -> out.append(Character.toString(cp).lowercase())
                cp == '-'.code || cp == '_'.code || cp == ' '.code || Character.isWhitespace(cp) ->
                    out.append(' ')
            }
        }
        return out.toString().trim().replace(Regex(" +"), " ")
    }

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
