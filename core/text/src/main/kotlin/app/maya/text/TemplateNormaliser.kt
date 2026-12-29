package app.maya.text

data class Placeholder(val kind: Kind, val start: Int, val end: Int) {
    enum class Kind { CONTACT, NUMBER, TIME }
}

data class SurfaceTemplate(val template: String, val placeholders: List<Placeholder>)

data class CandidateSpan(val start: Int, val end: Int, val kind: Placeholder.Kind)

object TemplateNormaliser {

    fun template(text: String, spans: List<CandidateSpan>): SurfaceTemplate {
        val normalized = OffsetTokenizer.normalise(text)
        if (normalized.isEmpty()) return SurfaceTemplate("", emptyList())
        val accepted = acceptedSpans(normalized, spans)
        if (accepted.isEmpty()) return SurfaceTemplate(normalized, emptyList())
        val out = StringBuilder()
        val placeholders = ArrayList<Placeholder>()
        var cursor = 0
        var written = false
        for (span in accepted) {
            if (appendLiteral(out, normalized.substring(cursor, span.start), written)) written = true
            if (written) out.append(' ')
            val start = out.length
            out.append('{').append(span.kind.name).append('}')
            placeholders += Placeholder(span.kind, start, out.length)
            written = true
            cursor = span.end
        }
        appendLiteral(out, normalized.substring(cursor), written)
        return SurfaceTemplate(out.toString(), placeholders)
    }

    private fun acceptedSpans(normalized: String, spans: List<CandidateSpan>): List<CandidateSpan> {
        val tokens = OffsetTokenizer.tokenize(normalized)
        val starts = tokens.map { it.start }.toSet()
        val ends = tokens.map { it.end }.toSet()
        val valid = spans
            .filter { it.start in 0..it.end && it.end <= normalized.length && it.start < it.end }
            .filter { it.start in starts && it.end in ends }
            .sortedWith(compareBy<CandidateSpan> { it.end - it.start }.thenBy { it.start })
        val kept = ArrayList<CandidateSpan>()
        for (span in valid) {
            if (kept.none { span.start < it.end && it.start < span.end }) kept += span
        }
        return kept.sortedBy { it.start }
    }

    private fun appendLiteral(out: StringBuilder, literal: String, written: Boolean): Boolean {
        val trimmed = literal.trim()
        if (trimmed.isEmpty()) return false
        if (written) out.append(' ')
        out.append(trimmed)
        return true
    }
}
