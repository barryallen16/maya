package app.maya.agent.rebuild

import app.maya.contracts.AudioQuality
import app.maya.contracts.Lang
import app.maya.contracts.Route
import app.maya.contracts.UttSource
import app.maya.contracts.Utterance
import app.maya.contracts.Word
import app.maya.text.ScriptDetector

object RebuildUtterance {
    fun build(text: String, lang: Lang, source: UttSource): Utterance {
        val detected = ScriptDetector.detect(text)
        return Utterance(
            text = text,
            words = words(text),
            script = detected,
            lang = lang,
            sttLangTag = null,
            quality = AudioQuality(rmsDb = 0f, speechMs = 0, clipped = false, route = Route.PHONE_MIC),
            source = source,
        )
    }

    private fun words(text: String): List<Word> {
        val out = ArrayList<Word>()
        var i = 0
        var index = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            val start = i
            while (i < text.length && !text[i].isWhitespace()) i++
            if (i > start) {
                out += Word(text.substring(start, i), index * 100, index * 100 + 100, start, i)
                index++
            }
        }
        return out
    }
}
