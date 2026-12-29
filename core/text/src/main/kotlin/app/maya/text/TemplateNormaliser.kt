package app.maya.text

/** One typed placeholder inside [SurfaceTemplate.template]; offsets are half-open in that string. */
data class Placeholder(val kind: Kind, val start: Int, val end: Int) {
    /** The placeholder's type name in the PlanCache surface template (§7). */
    enum class Kind { CONTACT, NUMBER, TIME }
}

/** The template string plus the placeholder offsets a caller uses to re-span a cached plan (§7). */
data class SurfaceTemplate(val template: String, val placeholders: List<Placeholder>)

/** A resolver candidate span in the normalised utterance, typed for the template placeholder. */
data class CandidateSpan(val start: Int, val end: Int, val kind: Placeholder.Kind)

/**
 * Builds the PlanCache surface template. Base design §7: "normalised; resolver candidate spans →
 * typed placeholders: "Amma-kku call pannu" → `{CONTACT} -kku call pannu`".
 *
 * The utterance is normalised with [OffsetTokenizer.normalise] and spans map on that form. A span is
 * accepted only when both ends fall on token boundaries and it does not overlap an earlier span
 * (tighter token-boundary spans win over a wide one so literal text is never swallowed by mistake);
 * accepted spans are replaced by `{CONTACT}`, `{NUMBER}` or `{TIME}` and the remaining literal text is
 * joined with exactly one U+0020 between items. Because a span boundary must be a token boundary, no
 * literal text is ever a fragment of a mapped span.
 */
object TemplateNormaliser {

    /** Normalised utterance with [spans] replaced by typed placeholders. */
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
