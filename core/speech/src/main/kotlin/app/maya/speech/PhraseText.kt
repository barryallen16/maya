package app.maya.speech

import app.maya.contracts.Lang

/**
 * Script rules for phrase text. Base design §6.2 (PhraseTable: ta `tts` in Tamil script with
 * `ta-IN`, `display` romanised; hi Devanagari `hi-IN`; en `en-IN`).
 *
 * [isTamilScript] and [isDevanagari] answer whether the text is made of that script's letters;
 * [validate] rejects a row whose [PhraseEntry.tts] or [PhraseEntry.ttsLang] breaks its [Lang]'s rule.
 */
object PhraseText {

    private const val TAMIL_START = 0x0B80
    private const val TAMIL_END = 0x0BFF
    private const val DEVANAGARI_START = 0x0900
    private const val DEVANAGARI_END = 0x097F

    private val PLACEHOLDER = Regex("\\{[A-Za-z0-9_]+\\}")

    /** True when [text] contains at least one Tamil letter and no letter of another script. */
    fun isTamilScript(text: String): Boolean =
        lettersMatch(text.replace(PLACEHOLDER, "")) { cp -> cp in TAMIL_START..TAMIL_END }

    /** True when [text] contains at least one Devanagari letter and no letter of another script. */
    fun isDevanagari(text: String): Boolean =
        lettersMatch(text.replace(PLACEHOLDER, "")) { cp -> cp in DEVANAGARI_START..DEVANAGARI_END }

    /** True when [text] has Latin letters and no Indic (Tamil or Devanagari) letters. */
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

    /**
     * The `ttsLang` a [lang] row must advertise: `ta-IN`, `hi-IN`, `en-IN`. Base design §6.2.
     *
     * `ml-IN` is an STT locale tag, not this value; the script class is what decides acceptance
     * (see [acceptsIndianScript]).
     */
    fun ttsLangOf(lang: Lang): String = when (lang) {
        Lang.TA -> "ta-IN"
        Lang.EN -> "en-IN"
        Lang.HI -> "hi-IN"
    }

    /** True when [tag] is an Indian-language TTS locale (`ta-IN` or `ml-IN`). */
    fun acceptsIndianScript(tag: String): Boolean = tag == "ta-IN" || tag == "ml-IN"

    /** True when [text] has at least one letter and none of it is outside Tamil, Devanagari or Latin. */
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

    /**
     * Checks one row against its [lang]'s script rule. Throws [IllegalArgumentException] with
     * `<id>: <field>: <reason>` when the row breaks the rule.
     *
     * The script check runs on the row's literal text with placeholders removed, so a row that is
     * only a placeholder (`ANSWER` = `{text}`) is admitted; the fillers it carries are the
     * caller's typed argument, not this row's own script.
     */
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
