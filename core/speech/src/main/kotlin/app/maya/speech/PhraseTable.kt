package app.maya.speech

import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

/** One rendered row: the spoken form, the on-screen form and the TTS locale. Base design §6.2. */
data class RenderedPhrase(val tts: String, val display: String, val ttsLang: String)

/** One phrase row as stored in `resources/phrases/{ta,en,hi}.json`. Base design §6.2. */
data class PhraseEntry(val id: String, val lang: Lang, val tts: String, val display: String, val ttsLang: String)

/** One phrase id's declared argument types in `phrases/ids.json`. Base design §3.3, §6.2. */
data class PhraseArgs(val id: String, val args: List<String>, val owner: String)

/**
 * Renders every [LineSpec] into [RenderedPhrase]. Base design §6.2 (PhraseTable).
 *
 * The table is the sole place that turns a phrase id into text, so no literal reaches
 * `Speaker` or `OverlayPort` outside this module (lint `speaker_literal_guard`). Entries are
 * loaded from `phrases/{ta,en,hi}.json` on the classpath; the reply language is the caller's
 * turn [lang], never the device locale.
 *
 * Placeholder syntax: the design text names the entry shape but not the placeholder grammar, so
 * this table uses `{name}` keyed by the key the caller passes in [LineSpec.args] (`{slot}`,
 * `{n}`, `{name}`, `{grant}`). The registry row's argument list is the set of *types* a phrase
 * accepts, in order; [render] validates the supplied values against those declared types (so
 * `POLICY_CLARIFY_CHOICE` takes one `Name` and one `Num`). A wrong type, a missing argument or
 * an undeclared key throws [IllegalArgumentException] with `<id>: <arg>: <reason>`.
 */
class PhraseTable internal constructor(
    private val rows: Map<Pair<String, Lang>, PhraseEntry>,
    private val registry: Map<String, PhraseArgs>,
) {

    /** Renders [spec] in turn language [lang]. Base design §6.2: reply language = turn language. */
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

    /** Missing `(id, lang)` rows across the registry ids; empty means complete. Base design §6.2. */
    fun checkComplete(): List<String> =
        registry.keys.sorted().flatMap { id ->
            Lang.entries.filter { lang -> rows[id to lang] == null }.map { lang -> "$id: ${lang.name}" }
        }

    /** Phrase ids loaded from the resources, in sorted order. */
    fun ids(): List<String> = rows.keys.map { it.first }.toSortedSet().toList()

    /** The registry ids that have no row in [lang]. */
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

        /** Loads the table from the classpath phrase resources and `phrases/ids.json`. */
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

        /** Parses one `phrases/<lang>.json` document. Base design §6.2. */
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
