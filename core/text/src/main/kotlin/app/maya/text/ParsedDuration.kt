package app.maya.text

data class ParsedDuration(val value: Int, val unit: DurationUnit, val ms: Long)

enum class DurationUnit { SECOND, MINUTE, HOUR, DAY }
