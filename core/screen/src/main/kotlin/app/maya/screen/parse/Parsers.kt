package app.maya.screen.parse

import app.maya.screen.snapshot.SnapshotNormaliser

/**
 * Registry of named parsers with typed capture groups. Base design §5.2 (`parsers`).
 *
 * Every parser runs on text normalised by [SnapshotNormaliser.normalise] first; an unknown parser
 * id returns null.
 */
object Parsers {
    /** Rapido fare row description; categories observed: Bike Rated by Women, Scooty, Auto Lite, Auto, Cab Economy. */
    val RAPIDO_FARE = "rapido_fare_row"

    /** Rapido drop-location field description. */
    val RAPIDO_DROP_FIELD = "rapido_drop_field"

    /** Maps mode tab: "<mode> mode: <duration>" with min and hour forms. */
    val MAPS_MODE_TAB = "maps_mode_tab"

    /** Tasks list chip: "<list>, <n> active tasks" with a singular form. */
    val TASKS_CHIP = "tasks_chip"

    /** YouTube feed row: "TITLE – DURATION – – CHANNEL[, verified|, Official Artist Channel] - VIEWS - AGE – play video". */
    val YOUTUBE_ROW = "youtube_row"

    /** WhatsApp outgoing tick state: Sent, Delivered, Read. */
    val WHATSAPP_STATUS = "whatsapp_status"

    private val specs: Map<String, ParserSpec> = listOf(
        ParserSpec(
            id = RAPIDO_FARE,
            pattern = """^(?<category>.+?) ride\. Estimated fare ₹(?<fare>[\d,]+)(?<selected>Selected|Not selected)\.$""",
            types = mapOf("category" to "text", "fare" to "money", "selected" to "bool:Selected"),
        ),
        ParserSpec(
            id = RAPIDO_DROP_FIELD,
            pattern = """^Drop Location is (?<v>.+)\. Double tap to change$""",
            types = mapOf("v" to "text"),
        ),
        ParserSpec(
            id = MAPS_MODE_TAB,
            pattern = """^(?<mode>.+?) mode: (?<dur>.+)$""",
            types = mapOf("mode" to "text", "dur" to "duration"),
        ),
        ParserSpec(
            id = TASKS_CHIP,
            pattern = """^(?<list>.+?)(?:, (?<n>\d+|One|No) active tasks?)?\s*$""",
            types = mapOf("list" to "text", "n" to "int"),
        ),
        ParserSpec(
            id = YOUTUBE_ROW,
            pattern = """^(?<title>.+?) – (?<duration>.+?) – – (?<channel>.+?)(?:, (?<suffix>verified|Official Artist Channel))? - (?<views>.+?) - (?<age>.+?) – (?<kind>play video|play Short)$""",
            types = mapOf(
                "title" to "text",
                "duration" to "duration",
                "channel" to "text",
                "suffix" to "text",
                "views" to "views",
                "age" to "text",
                "kind" to "text",
            ),
        ),
        ParserSpec(
            id = WHATSAPP_STATUS,
            pattern = """^(?<status>Sent|Delivered|Read)$""",
            types = mapOf("status" to "text"),
        ),
    ).associateBy { it.id }

    /** Parses [text] with [id]; returns null for an unknown id, no match, or an unparseable typed group. */
    fun parse(id: String, text: String): ParserResult? = specs[id]?.let { parse(it, text) }

    /** Parses [text] with an explicit [spec] on normalised text. */
    fun parse(spec: ParserSpec, text: String): ParserResult? {
        val normalised = SnapshotNormaliser.normalise(text)
        val match = compiled.getOrPut(spec.pattern) { Regex(spec.pattern) }.matchEntire(normalised) ?: return null
        val raw = LinkedHashMap<String, String>()
        val values = LinkedHashMap<String, ParserValue>()
        val groupNames = NAMED_GROUP.findAll(spec.pattern).map { it.groupValues[1] }.toList()
        for ((index, name) in groupNames.withIndex()) {
            val group = match.groups[index + 1] ?: continue
            val value = group.value
            raw[name] = value
            val type = spec.types[name] ?: "text"
            values[name] = typedValue(name, type, value) ?: return null
        }
        return ParserResult(spec.id, values, raw)
    }

    /** Parser ids known to the registry. */
    fun ids(): Set<String> = specs.keys

    /** Compiled spec for [id], or null when the id is unknown. */
    fun specOf(id: String): ParserSpec? = specs[id]

    private val compiled: MutableMap<String, Regex> = HashMap()

    /** Durations in whole minutes from forms such as `34 min`, `2 hr 53`, `1 hour 5 mins`, `12:30`. */
    fun durationMinutes(text: String): Int? {
        val normalised = SnapshotNormaliser.normalise(text).lowercase()
        CLOCK_DURATION.matchEntire(normalised)?.let { match ->
            val parts = match.groupValues.drop(1).mapNotNull { it.takeIf(String::isNotEmpty)?.toIntOrNull() }
            return when (parts.size) {
                3 -> parts[0] * 60 + parts[1] + parts[2] / 60
                2 -> parts[0] * 60 + parts[1]
                else -> parts[0] * 60
            }
        }
        val duration = DURATION_SHAPE.matchEntire(normalised) ?: return null
        val hours = duration.groupValues[1].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val minutes = duration.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        if (hours == 0 && minutes == 0) return null
        return hours * 60 + minutes
    }

    private fun typedValue(name: String, type: String, value: String): ParserValue? = when {
        type == "money" -> value.replace(",", "").toDoubleOrNull()?.let { ParserValue.Money(it, value) }
        type == "int" -> intOf(name, value)?.let { ParserValue.IntValue(it) }
        type == "duration" -> durationMinutes(value)?.let { ParserValue.Duration(it, value) }
        type == "views" || type == "text" -> ParserValue.TextValue(value)
        type.startsWith("bool:") -> ParserValue.BoolValue(value == type.removePrefix("bool:"))
        else -> null
    }

    private fun intOf(name: String, value: String): Long? = when (value) {
        "No" -> 0L
        "One" -> 1L
        else -> value.toLongOrNull()
    }

    private val NAMED_GROUP = Regex("""\(\?<([A-Za-z][A-Za-z0-9]*)>""")

    private val DURATION_SHAPE = Regex(
        """^(?:(\d+)\s*(?:hours?|hrs?|h))?(?:\s*(\d+)\s*(?:minutes?|mins?|min|m)?)?$""",
    )
    private val CLOCK_DURATION = Regex("""^(?:(\d+):)?(\d+):(\d+)$""")
}
