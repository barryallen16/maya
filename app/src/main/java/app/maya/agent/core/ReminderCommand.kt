package app.maya.agent.core

import java.util.Calendar
import java.util.Locale

/** Something to remind the user of: [text] is in their own words, [triggerAtMillis] is when. */
data class Reminder(val text: String, val triggerAtMillis: Long)

/**
 * "Remind me to take tablets at 8", "remind me in 20 minutes to call Amma", "8 manikku tablet
 * saapda remind pannu", "8 baje dawai yaad dilana". A reminder only speaks and notifies at that
 * time; it never runs the task itself. Only an explicit reminder word counts, so "message Amma
 * that I will reach at 9" stays a message.
 */
object ReminderCommand {
    private const val TIME = "(\\d{1,2})(?:[:.](\\d{2}))?\\s*(?:([ap])\\.?\\s?m\\b\\.?)?"
    private const val UNIT = "(minutes?|mins?|hours?|hrs?)"

    private const val REMIND_ME = "(?:please\\s+)?(?:remind\\s+me|set\\s+(?:a\\s+)?reminder|add\\s+(?:a\\s+)?reminder)"
    private const val TASK_LEAD = "(?:\\s+(?:to|about|that|for))?\\s+"

    // "remind me to X at 8", "set a reminder to X at 8:30 pm"
    private val TASK_AT = Regex("^$REMIND_ME$TASK_LEAD(.+?)\\s+(?:at|by)\\s+$TIME$", RegexOption.IGNORE_CASE)
    // "remind me at 8 to X", "set a reminder for 8 pm to X"
    private val AT_TASK = Regex("^$REMIND_ME\\s+(?:at|for|by)\\s+$TIME\\s+(?:to|about|that)\\s+(.+)$", RegexOption.IGNORE_CASE)
    // "remind me to X in 20 minutes"
    private val TASK_IN = Regex("^$REMIND_ME$TASK_LEAD(.+?)\\s+in\\s+(\\d{1,3}|an?|one)\\s+$UNIT$", RegexOption.IGNORE_CASE)
    // "remind me in 20 minutes to X"
    private val IN_TASK = Regex("^$REMIND_ME\\s+in\\s+(\\d{1,3}|an?|one)\\s+$UNIT\\s+(?:to|about|that)\\s+(.+)$", RegexOption.IGNORE_CASE)
    // Tanglish: "8 manikku tablet saapda remind pannu", "tablet saapda 8 manikku remind pannu"
    private val TANGLISH = Regex(
        "^(?:(.+?)\\s+)?$TIME\\s*(?:-?\\s*)?(?:manikku|மணிக்கு)\\s+(?:(.+?)\\s+)?(?:remind|ரிமைண்ட்|ஞாபகப்படுத்து[\\p{L}\\p{M}]*)(?:\\s+(?:pannu|pannunga|panni\\s+vidu|பண்ணு|பண்ணுங்க))?$",
        RegexOption.IGNORE_CASE,
    )
    // Hinglish: "8 baje dawai lena yaad dilana", "dawai lena 8 baje yaad dilana", "mujhe 8 baje ... remind karna"
    private val HINGLISH = Regex(
        "^(?:mujhe\\s+)?(?:(.+?)\\s+)?$TIME\\s+baje\\s+(?:(.+?)\\s+)?(?:yaad\\s+dila(?:na|o|iye|dena|\\s+dena)?|remind\\s+kar(?:na|o|dena|\\s+dena)?)$",
        RegexOption.IGNORE_CASE,
    )

    fun parse(raw: String, nowMillis: Long): Reminder? {
        val text = raw.trim().trimEnd('.', '!', '?').trim().replace(Regex("\\s+"), " ")
        if (text.isEmpty()) return null
        TASK_AT.matchEntire(text)?.let { m -> return at(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4], nowMillis) }
        AT_TASK.matchEntire(text)?.let { m -> return at(m.groupValues[4], m.groupValues[1], m.groupValues[2], m.groupValues[3], nowMillis) }
        TASK_IN.matchEntire(text)?.let { m -> return after(m.groupValues[1], m.groupValues[2], m.groupValues[3], nowMillis) }
        IN_TASK.matchEntire(text)?.let { m -> return after(m.groupValues[3], m.groupValues[1], m.groupValues[2], nowMillis) }
        TANGLISH.matchEntire(text)?.let { m ->
            return at(joinTask(m.groupValues[1], m.groupValues[5]), m.groupValues[2], m.groupValues[3], m.groupValues[4], nowMillis)
        }
        HINGLISH.matchEntire(text)?.let { m ->
            return at(joinTask(m.groupValues[1], m.groupValues[5]), m.groupValues[2], m.groupValues[3], m.groupValues[4], nowMillis)
        }
        return null
    }

    /** "HH:MM" on a 24-hour clock, as Maya says it back. */
    fun clockTime(triggerAtMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAtMillis }
        return String.format(Locale.US, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    private fun joinTask(before: String, after: String): String = listOf(before, after).filter { it.isNotBlank() }.joinToString(" ")

    private fun cleanTask(task: String): String? =
        task.trim().trim(',', '-').trim()
            .replace(Regex("(?:-?\\s*(?:nu|nnu|ன்னு|னு))$", RegexOption.IGNORE_CASE), "")
            .trim()
            .takeIf { it.any(Char::isLetter) && it.length <= MAX_TEXT_CHARS }

    /** The next time the clock shows [hourText]:[minuteText]; without am/pm, whichever of the two comes first. */
    private fun at(task: String, hourText: String, minuteText: String, meridiem: String, nowMillis: Long): Reminder? {
        val text = cleanTask(task) ?: return null
        val hour = hourText.toIntOrNull() ?: return null
        val minute = minuteText.ifEmpty { "0" }.toIntOrNull() ?: return null
        if (minute !in 0..59) return null
        val candidates = when {
            meridiem.isNotEmpty() -> {
                if (hour !in 1..12) return null
                val pm = meridiem.equals("p", ignoreCase = true)
                listOf((hour % 12) + if (pm) 12 else 0)
            }
            hour in 13..23 || hour == 0 -> listOf(hour)
            hour in 1..12 -> listOf(hour % 12, hour % 12 + 12)
            else -> return null
        }
        val trigger = candidates.minOf { nextOccurrence(it, minute, nowMillis) }
        return Reminder(text, trigger)
    }

    private fun after(task: String, countText: String, unit: String, nowMillis: Long): Reminder? {
        val text = cleanTask(task) ?: return null
        val count = countText.toIntOrNull() ?: 1
        val minutes = if (unit.lowercase().startsWith("h")) count * 60 else count
        if (minutes !in 1..MAX_MINUTES) return null
        return Reminder(text, nowMillis + minutes * 60_000L)
    }

    private fun nextOccurrence(hour24: Int, minute: Int, nowMillis: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private const val MAX_TEXT_CHARS = 120
    private const val MAX_MINUTES = 24 * 60
}
