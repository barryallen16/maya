package app.maya.agent.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reminders that are still to come, kept in an app-private file so they can be scheduled again
 * after a restart (Android clears alarms on reboot). Past reminders are dropped.
 */
class ReminderStore(entries: List<Reminder> = emptyList()) {
    private val items = entries.sortedBy { it.triggerAtMillis }.toMutableList()

    val all: List<Reminder> get() = items.toList()

    fun add(reminder: Reminder) {
        items.removeAll { it == reminder }
        items.add(reminder)
        items.sortBy { it.triggerAtMillis }
        while (items.size > MAX_ENTRIES) items.removeAt(items.lastIndex)
    }

    fun remove(text: String, triggerAtMillis: Long): Boolean = items.removeAll { it.text == text && it.triggerAtMillis == triggerAtMillis }

    /** Forgets reminders whose time has passed; returns the ones still to come. */
    fun upcoming(nowMillis: Long): List<Reminder> {
        items.removeAll { it.triggerAtMillis <= nowMillis }
        return items.toList()
    }

    fun toJson(): String = JSONArray().apply {
        for (r in items) put(JSONObject().put("text", r.text).put("at", r.triggerAtMillis))
    }.toString()

    companion object {
        const val MAX_ENTRIES = 50

        fun fromJson(raw: String?): ReminderStore {
            val arr = raw?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return ReminderStore()
            val out = ArrayList<Reminder>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text").trim()
                val at = o.optLong("at", 0L)
                if (text.isNotEmpty() && at > 0L) out.add(Reminder(text, at))
            }
            return ReminderStore(out)
        }
    }
}
