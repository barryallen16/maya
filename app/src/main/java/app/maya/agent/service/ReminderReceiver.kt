package app.maya.agent.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import app.maya.agent.MainActivity

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val goal = intent.getStringExtra(MainActivity.EXTRA_REMINDER_GOAL)?.trim().orEmpty()
        if (goal.isEmpty()) return
        val triggerAtMillis = intent.getLongExtra(EXTRA_TRIGGER_AT, 0L)

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.areNotificationsEnabled()) {
            RawLog.log("reminder", "notifications_disabled goal=\"$goal\"")
            Toast.makeText(context, "Maya reminder: $goal", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Maya reminders",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Scheduled Maya reminders"
                },
            )
        }
        val requestCode = goal.hashCode() xor triggerAtMillis.hashCode()
        val contentIntent = PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_REMINDER_GOAL, goal),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Maya reminder")
            .setContentText(goal)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        manager.notify(requestCode, notification)
    }

    companion object {
        const val CHANNEL_ID = "maya_reminders"
        const val EXTRA_TRIGGER_AT = "extra_reminder_trigger_at"
    }
}
