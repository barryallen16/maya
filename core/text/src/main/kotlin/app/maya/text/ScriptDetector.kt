package app.maya.text

import app.maya.contracts.Script

/**
 * Script class of an utterance. Base design §3.2 (`:core:text`), §3.3 (`Script`), §4.2 noise guard.
 *
 * The count is per code point: any Tamil letter (U+0B80–U+0BFF) or Devanagari letter (U+0900–U+097F)
 * makes the utterance that script even when the STT tag says something else, so Tamil script is always
 * accepted when tagged `ml-IN`. Both present together is MIXED; letters in another script are OTHER.
 */
object ScriptDetector {
    private const val TAMIL_START = 0x0B80
    private const val TAMIL_END = 0x0BFF
    private const val DEVANAGARI_START = 0x0900
    private const val DEVANAGARI_END = 0x097F

    /** Returns the [Script] of [text]; an utterance with no letters is [Script.OTHER]. */
    fun detect(text: String): Script {
        var tamil = false
        var devanagari = false
        var latin = false
        var other = false
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isLetter(cp)) {
                when {
                    cp in TAMIL_START..TAMIL_END -> tamil = true
                    cp in DEVANAGARI_START..DEVANAGARI_END -> devanagari = true
                    Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN -> latin = true
                    else -> other = true
                }
            }
        }
        val scripts = listOf(tamil, devanagari, latin, other).count { it }
        return when {
            scripts == 0 -> Script.OTHER
            scripts > 1 -> Script.MIXED
            tamil -> Script.TAMIL
            devanagari -> Script.DEVANAGARI
            latin -> Script.LATIN
            else -> Script.OTHER
        }
    }
}
