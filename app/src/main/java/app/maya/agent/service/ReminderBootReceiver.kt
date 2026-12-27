package app.maya.agent.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Android clears alarms on restart; this schedules the reminders still to come again. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val count = ReminderScheduler.rescheduleAll(context)
        RawLog.log("reminder", "rescheduled count=$count")
    }
}
