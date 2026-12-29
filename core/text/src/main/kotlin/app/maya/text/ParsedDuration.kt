package app.maya.text

/** A duration parsed from words with a unit, in milliseconds. Base design §4.2 ("ara mani" = 30 min). */
data class ParsedDuration(val value: Int, val unit: DurationUnit, val ms: Long)

/** Duration units the number-word parser recognises. */
enum class DurationUnit { SECOND, MINUTE, HOUR, DAY }
