package app.maya.speech

import app.maya.contracts.Lang

object PhraseText {

    private const val TAMIL_START = 0x0B80
    private const val TAMIL_END = 0x0BFF
    private const val DEVANAGARI_START = 0x0900
    private const val DEVANAGARI_END = 0x097F

    private val PLACEHOLDER = Regex("\\{[A-Za-z0-9_]+\\}")

    fun isTamilScript(text: String): Boolean =
        lettersMatch(text.replace(PLACEHOLDER, "")) { cp -> cp in TAMIL_START..TAMIL_END }

    fun isDevanagari(text: String): Boolean =
        lettersMatch(text.replace(PLACEHOLDER, "")) { cp -> cp in DEVANAGARI_START..DEVANAGARI_END }

    fun isLatinOnly(text: String): Boolean {
        val bare = text.replace(PLACEHOLDER, "")
        var latin = false
        var i = 0
        while (i < bare.length) {
            val cp = bare.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            when {
                cp in TAMIL_START..TAMIL_END -> return false
                cp in DEVANAGARI_START..DEVANAGARI_END -> return false
                Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN -> latin = true
                else -> return false
            }
        }
        return latin
    }

    fun ttsLangOf(lang: Lang): String = when (lang) {
        Lang.TA -> "ta-IN"
        Lang.EN -> "en-IN"
        Lang.HI -> "hi-IN"
    }

    fun acceptsIndianScript(tag: String): Boolean = tag == "ta-IN" || tag == "ml-IN"

    fun isAnyAcceptableScript(text: String): Boolean {
        val bare = text.replace(PLACEHOLDER, "")
        var letters = false
        var i = 0
        while (i < bare.length) {
            val cp = bare.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            letters = true
            when {
                cp in TAMIL_START..TAMIL_END -> Unit
                cp in DEVANAGARI_START..DEVANAGARI_END -> Unit
                Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN -> Unit
                else -> return false
            }
        }
        return letters
    }

    fun validate(id: String, lang: Lang, tts: String, ttsLang: String) {
        if (ttsLang != ttsLangOf(lang)) {
            throw IllegalArgumentException(
                "$id: ttsLang: ${ttsLangOf(lang)} required for ${lang.name}, got $ttsLang",
            )
        }
        val bare = tts.replace(PLACEHOLDER, "")
        if (bare.isBlank()) return
        when (lang) {
            Lang.TA -> if (!isTamilScript(tts)) {
                throw IllegalArgumentException("$id: tts: Tamil script required, got Latin/other text")
            }
            Lang.HI -> if (!isDevanagari(tts)) {
                throw IllegalArgumentException("$id: tts: Devanagari script required, got Latin/other text")
            }
            Lang.EN -> Unit
        }
    }

    private fun lettersMatch(text: String, inScript: (Int) -> Boolean): Boolean {
        var found = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isLetter(cp)) continue
            if (inScript(cp)) {
                found = true
            } else if (Character.UnicodeScript.of(cp) != Character.UnicodeScript.COMMON) {
                return false
            }
        }
        return found
    }
}
