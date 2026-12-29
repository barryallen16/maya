package app.maya.text

import app.maya.contracts.TimeSpec

/**
 * Number and time words for ta/hi/en. Base design §4.2 (""ara mani" = 30 min") and §4.4
 * ("ta/hi number words, kaalai/saayangaalam/raathiri").
 *
 * Recognised, in order: a duration phrase with a unit ([parseDuration]: "ara mani" = 30 min, "half
 * hour", "aadha ghanta"), a clock time ([parseTime]: "six thirty", "7 30", "7.30 pm", "athu mani"),
 * the day word ([timeWord]: "kaalai", "saayangaalam", "raathiri") and a bare number ([parseNumber]:
 * "seven", "30", "six thirty" = 0h30). Input is normalised (NFC, whitespace collapsed, lower-case).
 * Unknown input returns null — never a default.
 */
object NumberWords {
    private val ONES = mapOf(
        // ta
        "onnu" to 1, "ondru" to 1, "rendu" to 2, "irandu" to 2, "moonu" to 3, "muunru" to 3,
        "naalu" to 4, "anju" to 5, "aaru" to 6, "ezhu" to 7, "ettu" to 8, "onbadhu" to 9,
        "pathu" to 10, "paththu" to 10,
        // hi
        "ek" to 1, "do" to 2, "teen" to 3, "tin" to 3, "char" to 4, "chaar" to 4, "paanch" to 5,
        "panch" to 5, "chhe" to 6, "chhah" to 6, "saat" to 7, "saath" to 7, "aath" to 8,
        "nau" to 9, "das" to 10, "dus" to 10, "gyarah" to 11, "barah" to 12,
        // en
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
        "nineteen" to 19, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )

    private val FRACTIONS = mapOf(
        "ara" to 30, "aadha" to 30, "paathi" to 30, "paadhi" to 30, "half" to 30, "sawa" to 15,
        "quarter" to 15,
    )

    private val TIME_WORDS = mapOf(
        "kaalai" to TimeWord.MORNING, "saayangaalam" to TimeWord.EVENING,
        "saayangalam" to TimeWord.EVENING, "raathiri" to TimeWord.NIGHT, "raatri" to TimeWord.NIGHT,
        "morning" to TimeWord.MORNING, "evening" to TimeWord.EVENING, "night" to TimeWord.NIGHT,
    )

    private val DURATION_UNITS = mapOf(
        "mani" to DurationUnit.MINUTE, "minute" to DurationUnit.MINUTE, "minutes" to DurationUnit.MINUTE,
        "nimisham" to DurationUnit.MINUTE, "minat" to DurationUnit.MINUTE, "min" to DurationUnit.MINUTE,
        "mani neram" to DurationUnit.HOUR, "hour" to DurationUnit.HOUR, "hours" to DurationUnit.HOUR,
        "ghanta" to DurationUnit.HOUR, "ghante" to DurationUnit.HOUR,
        "second" to DurationUnit.SECOND, "seconds" to DurationUnit.SECOND, "nodi" to DurationUnit.SECOND,
        "sec" to DurationUnit.SECOND, "day" to DurationUnit.DAY, "days" to DurationUnit.DAY,
        "naal" to DurationUnit.DAY, "din" to DurationUnit.DAY,
    )

    private val MERIDIEM = mapOf(
        "am" to DayPart.AM, "pm" to DayPart.PM, "subah" to DayPart.AM, "savera" to DayPart.AM,
        "shaam" to DayPart.PM, "sham" to DayPart.PM, "afternoon" to DayPart.PM,
    )

    private val HOUR_MARKERS = setOf("mani", "baje", "o'clock", "oclock")

    /** A day part carried by a time word. Base design §4.4 (kaalai, saayangaalam, raathiri). */
    enum class TimeWord { MORNING, EVENING, NIGHT }

    /** AM/PM implied by a meridiem word. */
    enum class DayPart { AM, PM }

    /** Parses a duration phrase with a unit into [ParsedDuration], or null when unknown. */
    fun parseDuration(text: String): ParsedDuration? {
        val tokens = words(text)
        if (tokens.isEmpty()) return null
        val joined = tokens.joinToString(" ")
        val unitEntry = DURATION_UNITS.entries
            .filter { joined.endsWith(" ${it.key}") || joined == it.key }
            .maxByOrNull { it.key.length } ?: return null
        val head = joined.removeSuffix(unitEntry.key).trim().trimEnd(',', '.').trim()
        val amount = FRACTIONS[head] ?: parseNumber(head) ?: FRACTIONS[joined.substringBefore(' ')]
        if (amount == null) return null
        val ms = when (unitEntry.value) {
            DurationUnit.SECOND -> amount * 1_000L
            DurationUnit.MINUTE -> amount * 60_000L
            DurationUnit.HOUR -> amount * 3_600_000L
            DurationUnit.DAY -> amount * 86_400_000L
        }
        return ParsedDuration(amount, unitEntry.value, ms)
    }

    /** The time word in [text] ("kaalai", "saayangaalam", "raathiri"), or null when absent. */
    fun timeWord(text: String): TimeWord? = words(text).firstNotNullOfOrNull { TIME_WORDS[it] }

    /** Parses a clock time such as "six thirty", "7 30", "7.30 pm" or "athu mani" into [TimeSpec.AtClock]. */
    fun parseTime(text: String): TimeSpec.AtClock? {
        val tokens = words(text).map { it.trimEnd(',', '.', '?', '!') }
        val dayWord = tokens.filter { it in MERIDIEM }.lastOrNull()?.let { MERIDIEM[it] }
        val body = tokens.filterNot { it in MERIDIEM || it in TIME_WORDS }
        if (body.isEmpty()) return null
        var hour: Int
        var minute = 0
        val first = body[0]
        val digitParts = first.split('.', ':', '-').filter { it.isNotEmpty() }
        if (first == "athu") {
            hour = 0
        } else if (digitParts.all { it.all(Char::isDigit) }) {
            hour = digitParts[0].toIntOrNull() ?: return null
            minute = digitParts.getOrNull(1)?.toIntOrNull()
                ?: body.drop(1).firstOrNull()?.takeIf { it.all(Char::isDigit) }?.toIntOrNull()
                ?: 0
        } else {
            hour = parseNumber(first) ?: return null
            val rest = body.drop(1)
            val marker = rest.firstOrNull()
            minute = when {
                rest.isEmpty() -> 0
                marker in HOUR_MARKERS -> FRACTIONS[rest.getOrNull(1)] ?: 0
                else -> parseNumber(rest.first()) ?: return null
            }
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || dayWord == null && hour > 12) return null
        return TimeSpec.AtClock(hour, minute, 0, emptySet())
    }

    /** Parses a bare number ("seven", "30", "six thirty" = 0h30) into an Int, or null when unknown. */
    fun parseNumber(text: String): Int? {
        val tokens = words(text).map { it.trimEnd(',', '.', '?', '!') }
        if (tokens.isEmpty()) return null
        if (tokens.size == 1 && tokens[0].all(Char::isDigit)) {
            val value = tokens[0].toIntOrNull() ?: return null
            return if (value in 0..99_999) value else null
        }
        if (tokens.size == 2 && tokens[0] in ONES) {
            // "<hour> <minute>" ("six thirty") is a clock reading, so the bare number is the minute.
            return parseTime(tokens.joinToString(" "))?.minute ?: return null
        }
        var total = 0
        for (token in tokens) {
            val value = ONES[token] ?: FRACTIONS[token] ?: return null
            total += value
        }
        return total
    }

    /** The AM/PM implied by a meridiem word in [text], or null when absent. */
    fun dayPartOf(text: String): DayPart? =
        words(text).firstNotNullOfOrNull { MERIDIEM[it] ?: TIME_WORDS[it]?.dayPart() }

    private fun TimeWord.dayPart(): DayPart = when (this) {
        TimeWord.MORNING -> DayPart.AM
        TimeWord.EVENING, TimeWord.NIGHT -> DayPart.PM
    }

    /** Normalised words of [text]; empty when [text] is blank. */
    private fun words(text: String): List<String> {
        val normalized = OffsetTokenizer.normalise(text).lowercase()
        return if (normalized.isEmpty()) emptyList() else normalized.split(' ')
    }
}
