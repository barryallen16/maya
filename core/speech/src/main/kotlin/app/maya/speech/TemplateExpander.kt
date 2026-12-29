package app.maya.speech

data class Template(val id: String, val text: String, val slots: List<String>) {
    init {
        require(slots.isNotEmpty()) { "template $id has no slot" }
    }
}

data class CitedPhrase(val text: String, val templateId: String, val args: Map<String, String>)

fun interface VariantScorer {
    fun score(text: String): Float
}

class TemplateExpander(
    templates: List<Template>,
    private val scorer: VariantScorer = defaultScorer(),
    private val prefix: String = "",
    private val maxVariants: Int = MAX_VARIANTS,
) {
    private val templates: List<Template> = templates

    fun expand(args: Map<String, String>): List<CitedPhrase> =
        templates.map { template -> expand(template, args) }
            .sortedByDescending { scorer.score(it.text) }
            .take(maxVariants)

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
        const val MAX_VARIANTS = 4

        fun defaultScorer(): VariantScorer = VariantScorer { 0f }

        fun acceptsEnglish(text: String): Boolean = PhraseText.isLatinOnly(text)

        fun acceptsIndianOrLatin(text: String): Boolean = PhraseText.isAnyAcceptableScript(text)

        fun acceptsIndianLanguage(tag: String): Boolean = PhraseText.acceptsIndianScript(tag)
    }
}
