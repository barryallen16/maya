package app.maya.speech

/** One phrase template: its cited source [id], its [text] and the named [slots] it fills. */
data class Template(val id: String, val text: String, val slots: List<String>) {
    init {
        require(slots.isNotEmpty()) { "template $id has no slot" }
    }
}

/** One expanded phrase: filled [text], source [templateId] and the slot [args] used to fill it. */
data class CitedPhrase(val text: String, val templateId: String, val args: Map<String, String>)

/**
 * Ranks expanded variants so the best one is spoken first. Base design §6.2.
 *
 * The default [TemplateExpander.defaultScorer] is a deterministic order so `:core:*` stays free
 * of ONNX; a trained ranker is a platform concern (`:platform:*`).
 */
fun interface VariantScorer {
    fun score(text: String): Float
}

/**
 * Expands phrase templates into cited variants. Base design §6.2 (PhraseTable), §7.
 *
 * Rules implemented:
 * - A [Template] must have at least one slot; a slotless template is rejected by `Template`'s
 *   `init` (`require` throws [IllegalArgumentException]).
 * - At most [maxVariants] variants are produced per template; more are truncated to that cap
 *   (the design caps expansion at 4 without saying reject vs truncate; truncation keeps the
 *   cited list stable).
 * - [prefix] is stripped from the template text before it is matched and filled, so a
 *   "Maya, ..." style prefix never reaches the spoken variant.
 * - `ta-IN` and `ml-IN` are accepted for Indian-language templates on script class, not the STT
 *   locale tag; English rows keep only Latin (English) variants, `ta`/`ml` accept both scripts.
 * - Every expanded phrase keeps its source template id and slot fillers in a [CitedPhrase].
 * - Variants are ranked by the injected [scorer] descending; equal scores keep source order.
 */
class TemplateExpander(
    templates: List<Template>,
    private val scorer: VariantScorer = defaultScorer(),
    private val prefix: String = "",
    private val maxVariants: Int = MAX_VARIANTS,
) {
    private val templates: List<Template> = templates

    /** Expands the templates with [args], returning cited phrases ranked by [scorer]. */
    fun expand(args: Map<String, String>): List<CitedPhrase> =
        templates.map { template -> expand(template, args) }
            .sortedByDescending { scorer.score(it.text) }
            .take(maxVariants)

    /**
     * Expands [args] and keeps only variants matching [accept]. For `en` rows pass
     * `TemplateExpander::acceptsEnglish`; for `ta`/`ml` rows pass `TemplateExpander::acceptsIndianOrLatin`.
     */
    fun expandFiltered(args: Map<String, String>, accept: (String) -> Boolean): List<CitedPhrase> =
        expand(args).filter { accept(it.text) }

    private fun expand(template: Template, args: Map<String, String>): CitedPhrase {
        val body = if (prefix.isNotEmpty() && template.text.startsWith(prefix)) {
            template.text.removePrefix(prefix)
        } else {
            template.text
        }
        val used = LinkedHashMap<String, String>()
        val text = Regex("\\{([A-Za-z0-9_]+)\\}").replace(body) { match ->
            val name = match.groupValues[1]
            val value = args[name] ?: match.value
            if (args.containsKey(name)) used[name] = value
            value
        }
        return CitedPhrase(text, template.id, used)
    }

    companion object {
        /** Expansion cap per template. Base design §6.2. */
        const val MAX_VARIANTS = 4

        /** Deterministic default ranking: keeps the source order (score 0 for every text). */
        fun defaultScorer(): VariantScorer = VariantScorer { 0f }

        /** True when an `en` row may accept [text]: Latin letters only. */
        fun acceptsEnglish(text: String): Boolean = PhraseText.isLatinOnly(text)

        /** True when a `ta`/`ml` row may accept [text]: Tamil, Devanagari or Latin script. */
        fun acceptsIndianOrLatin(text: String): Boolean = PhraseText.isAnyAcceptableScript(text)

        /** True when [tag] is an Indian-language tag accepted on script class (`ta-IN` or `ml-IN`). */
        fun acceptsIndianLanguage(tag: String): Boolean = PhraseText.acceptsIndianScript(tag)
    }
}
