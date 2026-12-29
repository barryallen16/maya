package app.maya.screen.parse

sealed interface ParserValue {
    data class Money(val amount: Double, val raw: String) : ParserValue

    data class IntValue(val value: Long) : ParserValue

    data class Duration(val minutes: Int, val raw: String) : ParserValue

    data class BoolValue(val value: Boolean) : ParserValue

    data class TextValue(val value: String) : ParserValue
}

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

    fun rawText(field: String): String? = raw[field]
}

data class ParserSpec(
    val id: String,
    val pattern: String,
    val types: Map<String, String>,
)
