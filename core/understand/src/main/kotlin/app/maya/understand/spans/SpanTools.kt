package app.maya.understand.spans

import app.maya.contracts.Span

object SpanTools {
    val QUOTE_MARKERS: Set<String> = setOf(
        "nu", "nuu", "nn", "appadinnu", "apdinu", "adinnu", "ennu", "ன்னு", "-nu", "nnu",
    )

    val RECIPIENT_FRAMING: Set<String> = setOf(
        "call", "phone", "dial", "message", "msg", "text", "sms", "whatsapp", "whatsapp-la",
        "to", "for", "the", "a", "an", "my", "me", "send", "reply", "saying",
        "kitta", "kittae", "sollu", "sollunga", "solli", "vidu", "vida", "anuppu", "bhejo",
        "ku", "kku", "-ku", "-kku", "ko", "mane",
    )

    fun trimEdge(raw: String, start: Int, end: Int, fillers: Set<String> = emptySet()): Span? =
        trimBoth(raw, start, end, QUOTE_MARKERS + fillers)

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

    private fun dropEdge(raw: String, from: Int, to: Int, markers: Set<String>): Pair<Int, Int>? {
        val left = dropLeft(raw, from, to, markers)
        if (left > from) return left to to
        val right = dropRight(raw, from, to, markers)
        if (right < to) return from to right
        return null
    }

    private fun dropLeft(raw: String, from: Int, to: Int, markers: Set<String>): Int {
        var s = from
        while (s < to && raw[s].isWhitespace()) s++
        var e = s
        while (e < to && !raw[e].isWhitespace()) e++
        return if (s < e && raw.substring(s, e).lowercase() in markers) e else from
    }

    private fun dropRight(raw: String, from: Int, to: Int, markers: Set<String>): Int {
        var e = to
        while (e > from && raw[e - 1].isWhitespace()) e--
        var s = e
        while (s > from && !raw[s - 1].isWhitespace()) s--
        return if (s < e && raw.substring(s, e).lowercase() in markers) s else to
    }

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
