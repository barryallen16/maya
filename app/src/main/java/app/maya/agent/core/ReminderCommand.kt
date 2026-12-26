package app.maya.agent.core

import java.util.Calendar
import java.util.Locale

data class Reminder(val goal: String, val triggerAtMillis: Long)

object ReminderCommand {
    private val REMIND_PREFIX = Regex("^remind\\s+me\\s+to\\s+", RegexOption.IGNORE_CASE)
    private val TIME_12H = Regex(
        "^(.*?)\\s+at\\s+(\\d{1,2})(?:[:.](\\d{2}))?\\s*([ap])\\.?\\s*m\\.?$",
        RegexOption.IGNORE_CASE,
    )
    private val TIME_24H = Regex("^(.*?)\\s+at\\s+(\\d{1,2}):(\\d{2})$")

    fun parse(raw: String, nowMillis: Long): Reminder? {
        val text = raw.trim().trimEnd('.', '!', '?').trim()
        if (text.isEmpty()) return null
        if (!REMIND_PREFIX.containsMatchIn(text) && QuickIntents.match(text) != null) return null

        val hour24: Int
        val minute: Int
        val task: String
        val m12 = TIME_12H.matchEntire(text)
        if (m12 != null) {
            val hour12 = m12.groupValues[2].toIntOrNull() ?: return null
            minute = m12.groupValues[3].ifEmpty { "0" }.toIntOrNull() ?: return null
            if (hour12 !in 1..12 || minute !in 0..59) return null
            val pm = m12.groupValues[4].equals("p", ignoreCase = true)
            hour24 = (hour12 % 12) + if (pm) 12 else 0
            task = m12.groupValues[1]
        } else {
            val m24 = TIME_24H.matchEntire(text) ?: return null
            hour24 = m24.groupValues[2].toIntOrNull() ?: return null
            minute = m24.groupValues[3].toIntOrNull() ?: return null
            if (hour24 !in 0..23 || minute !in 0..59) return null
            task = m24.groupValues[1]
        }

        val goal = task.trim().replaceFirst(REMIND_PREFIX, "").trim()
        if (goal.isEmpty() || goal.equals("remind me", ignoreCase = true)) return null

        val trigger = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (trigger.timeInMillis <= nowMillis) trigger.add(Calendar.DAY_OF_YEAR, 1)
        return Reminder(goal, trigger.timeInMillis)
    }

    fun clockTime(triggerAtMillis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = triggerAtMillis }
        return String.format(
            Locale.US,
            "%02d:%02d",
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
    }
}
