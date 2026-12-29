package app.maya.screen.parse

/** Typed value read by one parser group. Schema §3 (`types: money|int|duration|bool:<lit>|text`). */
sealed interface ParserValue {
    data class Money(val amount: Double, val raw: String) : ParserValue

    data class IntValue(val value: Long) : ParserValue

    /** Duration in whole minutes, from `2 hr 53 min` / `34 min` / `1 hour 5 mins`. */
    data class Duration(val minutes: Int, val raw: String) : ParserValue

    data class BoolValue(val value: Boolean) : ParserValue

    data class TextValue(val value: String) : ParserValue
}

/**
 * Result of one parser run: typed values by group name plus the raw matched text of each group.
 * Unknown parser ids return null. Base design §5.2.
 */
data class ParserResult(
    val parserId: String,
    val values: Map<String, ParserValue>,
    val raw: Map<String, String>,
) {
    fun text(field: String): String? = (values[field] as? ParserValue.TextValue)?.value

    fun money(field: String): ParserValue.Money? = values[field] as? ParserValue.Money

    fun int(field: String): Long? = (values[field] as? ParserValue.IntValue)?.value

    fun duration(field: String): ParserValue.Duration? = values[field] as? ParserValue.Duration

    fun bool(field: String): Boolean? = (values[field] as? ParserValue.BoolValue)?.value

    /** Raw matched text for [field], typed or not. */
    fun rawText(field: String): String? = raw[field]
}

/** One compiled parser: [pattern] groups are typed per [types] (`money`, `int`, `duration`, `bool:<lit>`, `text`). */
data class ParserSpec(
    val id: String,
    val pattern: String,
    val types: Map<String, String>,
)
