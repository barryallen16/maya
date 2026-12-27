package app.maya.agent.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.maya.agent.MainActivity

/**
 * Delivers a reminder: Maya says it aloud when the accessibility service is running and idle, and
 * a notification shows it either way. The reminder text is never run as a command and never
 * logged.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = intent.getStringExtra(EXTRA_TEXT)?.trim().orEmpty()
        if (text.isEmpty()) return
        val triggerAtMillis = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L)
        ReminderScheduler.forget(context, text, triggerAtMillis)
        val spoken = MayaService.instance?.speakReminder(text) == true
        val notified = notify(context, text, requestCode(text, triggerAtMillis))
        val lateSec = if (triggerAtMillis > 0L) (System.currentTimeMillis() - triggerAtMillis) / 1000L else -1L
        RawLog.log("reminder", "fired spoken=$spoken notified=$notified lateSec=$lateSec chars=${text.length}")
    }

    private fun notify(context: Context, text: String, id: Int): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Maya reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Reminders you asked Maya for"
            },
        )
        val open = PendingIntent.getActivity(
            context,
            id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Maya reminder")
            .setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        return runCatching { manager.notify(id, notification) }.isSuccess
    }

    companion object {
        const val CHANNEL_ID = "maya_reminders"
        const val EXTRA_TEXT = "app.maya.agent.extra.REMINDER_TEXT"
        const val EXTRA_TRIGGER_AT = "app.maya.agent.extra.REMINDER_AT"

        /** One pending alarm and notification per reminder text and time. */
        fun requestCode(text: String, triggerAtMillis: Long): Int = text.hashCode() xor triggerAtMillis.hashCode()
    }
}
