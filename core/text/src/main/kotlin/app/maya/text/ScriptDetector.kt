package app.maya.text

import app.maya.contracts.Script

object ScriptDetector {
    private const val TAMIL_START = 0x0B80
    private const val TAMIL_END = 0x0BFF
    private const val DEVANAGARI_START = 0x0900
    private const val DEVANAGARI_END = 0x097F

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
