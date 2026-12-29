package app.maya.understand.spans

import app.maya.contracts.Span

/**
 * Span arithmetic shared by the SPAN-1..4 checks of base design §4.3.
 *
 * Every helper returns bounds into the original transcript; nothing here rewrites [raw], so a
 * returned span still satisfies `raw.substring(start, end)` byte-exact.
 */
object SpanTools {
    /** Edge quote markers of SPAN-2: "nu", "appadinnu", "apdinu", "-nu", "ன்னு". */
    val QUOTE_MARKERS: Set<String> = setOf(
        "nu", "nuu", "nn", "appadinnu", "apdinu", "adinnu", "ennu", "ன்னு", "-nu", "nnu",
    )

    /** Framing verbs and particles of the SPAN-2 RECIPIENT envelope that are never part of the span. */
    val RECIPIENT_FRAMING: Set<String> = setOf(
        "call", "phone", "dial", "message", "msg", "text", "sms", "whatsapp", "whatsapp-la",
        "to", "for", "the", "a", "an", "my", "me", "send", "reply", "saying",
        "kitta", "kittae", "sollu", "sollunga", "solli", "vidu", "vida", "anuppu", "bhejo",
        "ku", "kku", "-ku", "-kku", "ko", "mane",
    )

    /**
     * Trims SPAN-2 edge quote markers and surrounding [fillers] from the bounds of a span.
     *
     * The returned span points at the surviving characters of [raw]; a span that trims to nothing
     * yields null. No normalisation or case change happens, so SPAN-2 verbatim equality holds.
     */
    fun trimEdge(raw: String, start: Int, end: Int, fillers: Set<String> = emptySet()): Span? =
        trimBoth(raw, start, end, QUOTE_MARKERS + fillers)

    /** Trims only SPAN-2 quote markers from both edges; the fillers-stripped form of [trimEdge]. */
    fun trimQuoteMarkers(raw: String, start: Int, end: Int): Span? =
        trimBoth(raw, start, end, QUOTE_MARKERS)

    private fun trimBoth(raw: String, start: Int, end: Int, markers: Set<String>): Span? {
        if (!Span(start, end).inRange(raw.length) || start >= end) return null
        val lower = markers.map { it.lowercase() }.toSet()
        var from = start
        var to = end
        while (true) {
            val next = dropEdge(raw, from, to, lower)
            if (next == null) break
            from = next.first
            to = next.second
        }
        while (from < to && raw[from].isWhitespace()) from++
        while (to > from && raw[to - 1].isWhitespace()) to--
        return if (from < to) Span(from, to) else null
    }

    /** Drops one matching edge token plus the whitespace it leaves; null when neither edge matches. */
    private fun dropEdge(raw: String, from: Int, to: Int, markers: Set<String>): Pair<Int, Int>? {
        val left = dropLeft(raw, from, to, markers)
        if (left > from) return left to to
        val right = dropRight(raw, from, to, markers)
        if (right < to) return from to right
        return null
    }

    /** Index after the first token when that token is a marker; [from] is unchanged otherwise. */
    private fun dropLeft(raw: String, from: Int, to: Int, markers: Set<String>): Int {
        var s = from
        while (s < to && raw[s].isWhitespace()) s++
        var e = s
        while (e < to && !raw[e].isWhitespace()) e++
        return if (s < e && raw.substring(s, e).lowercase() in markers) e else from
    }

    /** Index of the last token when that token is a marker; [to] is unchanged otherwise. */
    private fun dropRight(raw: String, from: Int, to: Int, markers: Set<String>): Int {
        var e = to
        while (e > from && raw[e - 1].isWhitespace()) e--
        var s = e
        while (s > from && !raw[s - 1].isWhitespace()) s--
        return if (s < e && raw.substring(s, e).lowercase() in markers) s else to
    }

    /**
     * SPAN-4: a NUMBER span is digits only, optionally prefixed by a leading `+` for an E.164 number.
     *
     * The rule matches the call rules' convention (`CallMessageRules.numberSpan`): a raw phone number
     * is its digit run, with a leading `+` kept when the transcript carries it. Nothing else (letters,
     * spaces, dashes) may sit inside the span; the bounds are narrowed to the digit run.
     */
    fun digitsOnly(raw: String, start: Int, end: Int): Span? {
        if (!Span(start, end).inRange(raw.length) || start >= end) return null
        var from = start
        while (from < end && raw[from] !in '0'..'9' && raw[from] != '+') from++
        if (from >= end) return null
        val digitStart = if (raw[from] == '+') from + 1 else from
        var to = digitStart
        while (to < end && raw[to] in '0'..'9') to++
        return if (to > digitStart) Span(from, to) else null
    }

    /** Pairs of spans that overlap: `a.start < b.end && b.start < a.end`. */
    fun overlap(spans: List<Span>): List<Pair<Span, Span>> {
        val out = ArrayList<Pair<Span, Span>>()
        for (i in spans.indices) for (j in i + 1 until spans.size) {
            val a = spans[i]
            val b = spans[j]
            if (a.start < b.end && b.start < a.end) out += a to b
        }
        return out
    }

}
