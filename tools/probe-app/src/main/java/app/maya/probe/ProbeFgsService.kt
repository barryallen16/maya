package app.maya.probe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Foreground-service tester: starts with an explicit type mask so API differences show up in results. */
class ProbeFgsService : Service() {

    companion object {
        private const val CHANNEL_ID = "probe"
        private const val NOTE_ID = 1

        @JvmStatic
        fun typesMask(names: List<String>): Int? {
            if (names.isEmpty()) return null
            var mask = 0
            for (name in names) {
                val bit = when (name.trim()) {
                    "dataSync" -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    "microphone" -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    "location" -> ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    else -> return null
                }
                mask = mask or bit
            }
            return mask
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id") ?: "out"
        val cmd = intent?.getStringExtra("cmd") ?: "start"
        if (cmd == "stop") {
            stopSelf()
            writeResult(id, ProbeJson.obj("ok" to true, "stopped" to true))
            return START_NOT_STICKY
        }
        val names = (intent?.getStringExtra("types") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val mask = typesMask(names)
        if (mask == null) {
            stopSelf()
            writeResult(id, ProbeJson.obj("ok" to false, "error" to "UNKNOWN_TYPE", "sdkInt" to Build.VERSION.SDK_INT))
            return START_NOT_STICKY
        }
        val durationMs = intent?.getStringExtra("durationMs")?.toLongOrNull() ?: 0L
        val notification = buildNotification()
        var error: String? = null
        try {
            startForeground(NOTE_ID, notification, mask)
        } catch (t: Throwable) {
            error = t.javaClass.simpleName
        }
        if (error != null) {
            writeResult(id, ProbeJson.obj("ok" to false, "error" to error, "sdkInt" to Build.VERSION.SDK_INT))
            stopSelf()
            return START_NOT_STICKY
        }
        writeResult(id, ProbeJson.obj("ok" to true, "types" to ProbeJson.strList(names), "sdkInt" to Build.VERSION.SDK_INT))
        if (durationMs > 0) handler.postDelayed({ stopSelf() }, durationMs)
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(CHANNEL_ID, "Maya Probe", NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Maya Probe")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .build()
    }

    private fun writeResult(id: String, json: String) {
        try {
            ProbeFiles.writeResult(this, "fgs_" + ProbeFiles.safeName(id), json)
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
