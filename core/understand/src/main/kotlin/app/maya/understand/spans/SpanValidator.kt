package app.maya.understand.spans

import app.maya.contracts.ContentMode
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.SpanRule
import app.maya.contracts.Utterance
import app.maya.text.Fillers
import app.maya.text.ScriptDetector

object SpanValidator {
    fun validate(utterance: Utterance, items: List<LabelledIntent>): List<SpanViolation> {
        val out = ArrayList<SpanViolation>()
        items.forEachIndexed { index, item -> validateItem(utterance, item, index, out) }
        return out
    }

    fun assertValid(utterance: Utterance, items: List<LabelledIntent>): List<LabelledIntent> {
        val violations = validate(utterance, items)
        check(violations.isEmpty()) { "SPAN violations: $violations" }
        return items
    }

    private fun validateItem(u: Utterance, item: LabelledIntent, index: Int, out: MutableList<SpanViolation>) {
        val raw = u.text
        var inRangeFails = false
        for ((slot, span) in item.spans) {
            if (!span.inRange(raw.length) || span.isEmpty) {
                out += SpanViolation(index, slot, SpanRule.SPAN_1, "span out of range or empty")
                inRangeFails = true
            }
        }
        if (!inRangeFails && SpanTools.overlap(item.spans.values.toList()).isNotEmpty()) {
            out += SpanViolation(index, null, SpanRule.SPAN_1, "spans overlap")
        }
        item.spans[Slot.CONTENT]?.takeIf { it.inRange(raw.length) }?.let { span ->
            if (includesEdgeMarker(raw, span)) {
                out += SpanViolation(index, Slot.CONTENT, SpanRule.SPAN_2, "content span includes an edge quote marker")
            }
        }
        item.spans[Slot.RECIPIENT]?.takeIf { it.inRange(raw.length) }?.let { span ->
            if (spansFramingWords(raw, span)) {
                out += SpanViolation(index, Slot.RECIPIENT, SpanRule.SPAN_2, "recipient span covers framing words")
            }
        }
        if (item.contentMode == ContentMode.INDIRECT && !indirectRephraseMatchesScript(u, item.rephrase)) {
            out += SpanViolation(index, Slot.CONTENT, SpanRule.SPAN_3, "indirect rephrase missing or wrong script class")
        }
        item.spans[Slot.NUMBER]?.takeIf { it.inRange(raw.length) }?.let { span ->
            if (!isDigitsOnly(raw.substring(span.start, span.end))) {
                out += SpanViolation(index, Slot.NUMBER, SpanRule.SPAN_4, "number span is not digits only")
            }
        }
    }

    private fun includesEdgeMarker(raw: String, span: Span): Boolean {
        val text = raw.substring(span.start, span.end)
        val markers = SpanTools.QUOTE_MARKERS.map { it.lowercase() }.toSet()
        val first = edgeWord(text.trimStart(), fromEnd = false)
        val last = edgeWord(text.trimEnd(), fromEnd = true)
        return first in markers || last in markers || Fillers.isFiller(first) || Fillers.isFiller(last)
    }

    private fun edgeWord(text: String, fromEnd: Boolean): String {
        val word = if (fromEnd) text.takeLastWhile { !it.isWhitespace() } else text.takeWhile { !it.isWhitespace() }
        return word.lowercase().trim('-', ',', '.', '?', '!')
    }

    private fun spansFramingWords(raw: String, span: Span): Boolean {
        val text = raw.substring(span.start, span.end)
        for (word in text.split(' ', '\t').map { it.lowercase().trim(',', '.', '?', '!') }) {
            if (word.isEmpty()) continue
            if (word in SpanTools.RECIPIENT_FRAMING) return true
            if (word.endsWith("-ku") || word.endsWith("-kku")) return true
        }
        return false
    }

    private fun indirectRephraseMatchesScript(u: Utterance, rephrase: String?): Boolean {
        if (rephrase.isNullOrBlank()) return false
        val utteranceScript = ScriptDetector.detect(u.text)
        return ScriptDetector.detect(rephrase) == utteranceScript
    }

    private fun isDigitsOnly(text: String): Boolean {
        if (text.isEmpty()) return false
        val digits = if (text[0] == '+') text.substring(1) else text
        return digits.isNotEmpty() && digits.all { it in '0'..'9' }
    }
}
