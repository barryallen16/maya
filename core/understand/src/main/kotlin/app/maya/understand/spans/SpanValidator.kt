package app.maya.understand.spans

import app.maya.contracts.ContentMode
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.SpanRule
import app.maya.contracts.Utterance
import app.maya.text.Fillers
import app.maya.text.ScriptDetector

/**
 * Enforces SPAN-1..SPAN-4 of base design §4.3 (U7).
 *
 * SPAN-1 every span is in range (`0 <= start < end <= raw.length`) and per intent no two spans
 * overlap. SPAN-2 a CONTENT span is `raw.substring(start, end)` verbatim, only trimmed of edge
 * quote markers ("nu", "appadinnu", "apdinu", "-nu", "ன்னு") and fillers: the bounds must sit on the
 * quoted characters, not include the marker; the RECIPIENT envelope also never covers a framing
 * verb or particle ("call", "message", "to", "kitta", "sollu", "vidu", "-ku", "-kku"). SPAN-3 an
 * INDIRECT label needs a non-empty `rephrase` in the utterance's script class (`ScriptDetector`),
 * else the content falls back to VERBATIM with read-back. SPAN-4 a NUMBER span is digits only,
 * optionally prefixed by a single leading `+` for an E.164 number.
 *
 * `raw` is never rewritten: every finding points at bounds into `utterance.text` and the utterance
 * stays the caller's object. SPAN-5..7 (verb scope, negation, multi-intent order) belong to the
 * rules and resolver, not to span bounds, so they are not checked here.
 */
object SpanValidator {
    /** All SPAN-1..4 findings, in slot order per intent, with one spot per failed slot. */
    fun validate(utterance: Utterance, items: List<LabelledIntent>): List<SpanViolation> {
        val out = ArrayList<SpanViolation>()
        items.forEachIndexed { index, item -> validateItem(utterance, item, index, out) }
        return out
    }

    /** Throws [IllegalStateException] with every finding when SPAN-1..4 fails; returns [items]. */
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

    /** SPAN-2: the span's leading or trailing whole word is a quote marker or a filler. */
    private fun includesEdgeMarker(raw: String, span: Span): Boolean {
        val text = raw.substring(span.start, span.end)
        val markers = SpanTools.QUOTE_MARKERS.map { it.lowercase() }.toSet()
        val first = edgeWord(text.trimStart(), fromEnd = false)
        val last = edgeWord(text.trimEnd(), fromEnd = true)
        return first in markers || last in markers || Fillers.isFiller(first) || Fillers.isFiller(last)
    }

    /** First (or last) whitespace-delimited word of [text], lowercased and punctuation-trimmed. */
    private fun edgeWord(text: String, fromEnd: Boolean): String {
        val word = if (fromEnd) text.takeLastWhile { !it.isWhitespace() } else text.takeWhile { !it.isWhitespace() }
        return word.lowercase().trim('-', ',', '.', '?', '!')
    }

    /**
     * SPAN-2: a RECIPIENT span's raw text contains a framing verb or particle, either as a whole
     * word or as the Tamil dative ending ("-ku", "-kku") glued to a name.
     */
    private fun spansFramingWords(raw: String, span: Span): Boolean {
        val text = raw.substring(span.start, span.end)
        for (word in text.split(' ', '\t').map { it.lowercase().trim(',', '.', '?', '!') }) {
            if (word.isEmpty()) continue
            if (word in SpanTools.RECIPIENT_FRAMING) return true
            if (word.endsWith("-ku") || word.endsWith("-kku")) return true
        }
        return false
    }

    /** SPAN-3: an INDIRECT rephrase is non-empty and in the utterance's script class. */
    private fun indirectRephraseMatchesScript(u: Utterance, rephrase: String?): Boolean {
        if (rephrase.isNullOrBlank()) return false
        val utteranceScript = ScriptDetector.detect(u.text)
        return ScriptDetector.detect(rephrase) == utteranceScript
    }

    /** SPAN-4: digits only, optionally prefixed by a single leading `+` (E.164, matches CallMessageRules). */
    private fun isDigitsOnly(text: String): Boolean {
        if (text.isEmpty()) return false
        val digits = if (text[0] == '+') text.substring(1) else text
        return digits.isNotEmpty() && digits.all { it in '0'..'9' }
    }
}
