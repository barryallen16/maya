package app.maya.agent.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import app.maya.agent.core.Reminder
import app.maya.agent.core.ReminderStore

/**
 * Schedules a reminder with AlarmManager, on the minute. That needs the exact-alarm permission on
 * Android 12 and later, which Android 14 no longer grants at install; [canBeExact] tells the caller
 * when to use a labelled clock-app alarm instead, since an inexact alarm may come up to an hour late.
 */
object ReminderScheduler {
    private const val FILE_NAME = "reminders.json"

    private fun file(context: Context) = java.io.File(context.filesDir, FILE_NAME)

    @Synchronized
    private fun update(context: Context, change: (ReminderStore) -> Unit): ReminderStore {
        val f = file(context)
        val store = ReminderStore.fromJson(f.takeIf { it.exists() }?.let { runCatching { it.readText() }.getOrNull() })
        change(store)
        runCatching { f.writeText(store.toJson()) }
        return store
    }

    /** Remembers a scheduled reminder so a restart does not lose it. */
    fun remember(context: Context, reminder: Reminder) {
        update(context) { it.add(reminder) }
    }

    /** Forgets a reminder that has been delivered. */
    fun forget(context: Context, text: String, triggerAtMillis: Long) {
        update(context) { it.remove(text, triggerAtMillis) }
    }

    /** After a restart: schedules every reminder still to come again; returns how many. */
    fun rescheduleAll(context: Context): Int {
        val upcoming = update(context) { it.upcoming(System.currentTimeMillis()) }.all
        for (r in upcoming) schedule(context, r.text, r.triggerAtMillis)
        return upcoming.size
    }

    fun canBeExact(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
    }

    /** Schedules the reminder; true when it is exact, false when Android may deliver it late. */
    fun schedule(context: Context, text: String, triggerAtMillis: Long): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java)
            .putExtra(ReminderReceiver.EXTRA_TEXT, text)
            .putExtra(ReminderReceiver.EXTRA_TRIGGER_AT, triggerAtMillis)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            ReminderReceiver.requestCode(text, triggerAtMillis),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exactAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (exactAllowed) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
                return true
            } catch (_: SecurityException) {
                // The permission was revoked in the meantime: fall back to an inexact reminder.
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        return false
    }
}
