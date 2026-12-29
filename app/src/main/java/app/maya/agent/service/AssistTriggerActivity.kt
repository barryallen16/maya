package app.maya.agent.service

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import app.maya.agent.MainActivity

internal fun isMayaAccessibilityEnabled(context: Context): Boolean {
    val raw = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull().orEmpty()
    if (raw.isBlank()) return false
    val shortName = "${context.packageName}/.service.MayaService"
    val fullName = ComponentName(context, MayaService::class.java).flattenToString()
    return raw.split(':').any { it.equals(shortName, ignoreCase = true) || it.equals(fullName, ignoreCase = true) }
}

private fun invokeServiceListen(service: MayaService, source: String) {
    if ((source == "voice_command" || source == "assist") &&
        (service.running.get() || service.transcribing.get() || service.audioIO.isPlaying() || service.activeStreamTts != null || service.overlay?.isConfirmPending() == true)
    ) {
        RawLog.log("interrupt", "source=assist_toggle")
        service.stopTask()
        return
    }
    val started = service.listenIfIdle()
    if (started && (source == "voice_command" || source == "assist") && service.recording.get()) {
        service.audioIO.warmBtMic(
            context = service.applicationContext,
            isCancelled = { service.stopped.get() || !service.recording.get() },
        )
    }
}

internal fun triggerMayaFromAssistant(context: Context, source: String, detail: String = "") {
    val appCtx = context.applicationContext ?: context
    RawLog.init(appCtx, app.maya.agent.BuildConfig.DEBUG)
    val service = MayaService.instance
    val a11yEnabled = isMayaAccessibilityEnabled(appCtx)
    RawLog.log("assist", "source=$source active=${service != null} a11yEnabled=$a11yEnabled detail=$detail")
    if (service != null) {
        invokeServiceListen(service, source)
        return
    }
    Thread({
        val start = System.currentTimeMillis()
        val deadline = start + 1_500L
        while (System.currentTimeMillis() < deadline) {
            val ready = MayaService.instance
            if (ready != null) {
                RawLog.log("assist", "source=$source rebound=true waitedMs=${System.currentTimeMillis() - start}")
                Handler(Looper.getMainLooper()).post { invokeServiceListen(ready, source) }
                return@Thread
            }
            try {
                Thread.sleep(100L)
            } catch (_: InterruptedException) {
                return@Thread
            }
        }
        val stillEnabled = isMayaAccessibilityEnabled(appCtx)
        if (stillEnabled) {
            RawLog.log("assist", "source=$source rebound=false reason=rebinding waitedMs=${System.currentTimeMillis() - start}")
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(appCtx, "Maya is starting, try again", Toast.LENGTH_SHORT).show()
            }
            return@Thread
        }
        RawLog.log("assist", "source=$source rebound=false reason=a11y_disabled")
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appCtx, "Enable Maya in Accessibility settings", Toast.LENGTH_SHORT).show()
            appCtx.startActivity(
                Intent(appCtx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }, "maya-assist-wait").apply { isDaemon = true }.start()
}

class AssistTriggerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        val source = when (intent?.action) {
            Intent.ACTION_VOICE_COMMAND -> "voice_command"
            Intent.ACTION_ASSIST -> "assist"
            else -> "other"
        }
        val extraKeys = intent?.extras?.keySet()?.joinToString(",").orEmpty()
        triggerMayaFromAssistant(this, source, "action=${intent?.action} extras=$extraKeys")
        finish()
    }
}
