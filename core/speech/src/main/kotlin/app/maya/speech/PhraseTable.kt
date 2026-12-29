package app.maya.speech

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

data class RenderedPhrase(val tts: String, val display: String, val ttsLang: String)

data class PhraseEntry(val id: String, val lang: Lang, val tts: String, val display: String, val ttsLang: String)

data class PhraseArgs(val id: String, val args: List<String>, val owner: String)

class PhraseTable internal constructor(
    private val rows: Map<Pair<String, Lang>, PhraseEntry>,
    private val registry: Map<String, PhraseArgs>,
) {

    fun render(spec: LineSpec, lang: Lang): RenderedPhrase {
        val id = spec.id.v
        val declared = registry[id]
            ?: throw IllegalArgumentException("$id: id: not in phrases/ids.json")
        val entry = rows[id to lang]
            ?: throw IllegalArgumentException("$id: lang: missing ${lang.name} row")
        val values = LinkedHashMap<String, String>()
        for (name in spec.args.keys) {
            val arg = spec.args.getValue(name)
            val actual = typeName(arg)
            if (actual !in declared.args) {
                throw IllegalArgumentException("$id: $name: declared ${declared.args}, got $actual")
            }
            values[name] = substitute(id, name, actual, arg)
        }
        for (type in declared.args) {
            val supplied = spec.args.values.any { typeName(it) == type }
            if (!supplied) {
                throw IllegalArgumentException("$id: $type: missing argument")
            }
        }
        return RenderedPhrase(
            tts = fill(entry.tts, values),
            display = fill(entry.display, values),
            ttsLang = entry.ttsLang,
        )
    }

    fun checkComplete(): List<String> =
        registry.keys.sorted().flatMap { id ->
            Lang.entries.filter { lang -> rows[id to lang] == null }.map { lang -> "$id: ${lang.name}" }
        }

    fun ids(): List<String> = rows.keys.map { it.first }.toSortedSet().toList()

    fun missingIn(lang: Lang): List<String> =
        registry.keys.filter { id -> rows[id to lang] == null }.sorted()

    private fun typeName(arg: LineArg): String = when (arg) {
        is LineArg.Name -> "Name"
        is LineArg.Num -> "Num"
        is LineArg.Money -> "Money"
        is LineArg.Duration -> "Duration"
        is LineArg.Verbatim -> "Verbatim"
    }

    private fun substitute(id: String, argName: String, declared: String, arg: LineArg): String {
        val actual = typeName(arg)
        if (declared != actual) {
            throw IllegalArgumentException("$id: $argName: declared $declared, got $actual")
        }
        return when (arg) {
            is LineArg.Name -> arg.s
            is LineArg.Num -> arg.n.toString()
            is LineArg.Money -> money(arg.paise)
            is LineArg.Duration -> duration(arg.ms)
            is LineArg.Verbatim -> arg.s
        }
    }

    private fun money(paise: Long): String {
        val whole = paise / 100
        val frac = paise % 100
        return if (frac == 0L) "₹$whole" else "₹$whole.${frac.toString().padStart(2, '0')}"
    }

    private fun duration(ms: Long): String =
        if (ms % 60_000 == 0L) "${ms / 60_000} min" else "${ms / 1000} s"

    private fun fill(template: String, values: Map<String, String>): String =
        Regex("\\{([A-Za-z0-9_]+)\\}").replace(template) { match -> values[match.groupValues[1]] ?: match.value }

    companion object {
        private val LANGS = listOf(Lang.TA, Lang.EN, Lang.HI)

        fun load(): PhraseTable {
            val rows = HashMap<Pair<String, Lang>, PhraseEntry>()
            for (lang in LANGS) {
                val name = lang.name.lowercase()
                val stream = PhraseTable::class.java.getResourceAsStream("/phrases/$name.json")
                    ?: throw IllegalStateException("missing phrase resource /phrases/$name.json")
                stream.use { parse(lang, it.bufferedReader().readText()) }.forEach { rows[it.id to lang] = it }
            }
            return PhraseTable(rows, loadRegistry())
        }

        fun parse(lang: Lang, document: String): List<PhraseEntry> {
            val root = Json.parse(document)
            require(root is JsonValue.Arr) { "phrases/${lang.name.lowercase()}.json must be a JSON array" }
            return root.items.mapIndexed { index, item ->
                val row = item as? JsonValue.Obj
                    ?: throw IllegalArgumentException("phrases[${lang.name}] index $index: expected object")
                val id = (row.entries["id"] as? JsonValue.Str)?.value ?: error("missing id at $index")
                val tts = (row.entries["tts"] as? JsonValue.Str)?.value ?: error("$id: missing tts")
                val display = (row.entries["display"] as? JsonValue.Str)?.value ?: error("$id: missing display")
                val ttsLang = (row.entries["ttsLang"] as? JsonValue.Str)?.value ?: error("$id: missing ttsLang")
                PhraseText.validate(id, lang, tts, ttsLang)
                PhraseEntry(id, lang, tts, display, ttsLang)
            }
        }

        private fun loadRegistry(): Map<String, PhraseArgs> {
            val stream = PhraseTable::class.java.getResourceAsStream("/phrases/ids.json")
                ?: throw IllegalStateException("missing phrase registry /phrases/ids.json")
            val root = Json.parse(stream.use { it.bufferedReader().readText() })
            require(root is JsonValue.Arr) { "phrases/ids.json must be a JSON array" }
            return root.items.associate { item ->
                val row = item as JsonValue.Obj
                val id = (row.entries["id"] as JsonValue.Str).value
                val args = (row.entries["args"] as JsonValue.Arr).items.map { (it as JsonValue.Str).value }
                val owner = (row.entries["owner"] as? JsonValue.Str)?.value.orEmpty()
                id to PhraseArgs(id, args, owner)
            }
        }
    }
}
