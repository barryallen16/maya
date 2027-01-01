package app.maya.agent.service

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.widget.Toast
import app.maya.agent.MainActivity

private const val ASSIST_BT_WARM_WAIT_MS = 1_200L
private const val ASSIST_DISABLED_VIBRATE_MS = 120L

@Suppress("DEPRECATION")
private fun vibrateAssistDisabled(context: Context) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vibrator.hasVibrator()) return
        vibrator.vibrate(VibrationEffect.createOneShot(ASSIST_DISABLED_VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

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
    val isAssistTrigger = source == "voice_command" || source == "assist"
    if (isAssistTrigger &&
        (service.running.get() || service.transcribing.get() || service.audioIO.isPlaying() || service.activeStreamTts != null || service.overlay?.isConfirmPending() == true)
    ) {
        RawLog.log("interrupt", "source=assist_toggle")
        service.stopTask()
        return
    }
    if (!isAssistTrigger || service.running.get() || service.recording.get() || service.transcribing.get()) {
        service.listenIfIdle()
        return
    }
    val appCtx = service.applicationContext
    if (!service.audioIO.canWarmBtMic(appCtx)) {
        service.listenIfIdle()
        return
    }
    val stopsBefore = service.stopCount.get()
    val warmCancelled = { service.stopCount.get() != stopsBefore }
    service.audioIO.warmBtMic(context = appCtx, isCancelled = warmCancelled)
    Thread({
        val startMs = System.currentTimeMillis()
        val ready = service.audioIO.awaitBtReady(
            timeoutMs = ASSIST_BT_WARM_WAIT_MS,
            isCancelled = warmCancelled,
        )
        val waitedMs = System.currentTimeMillis() - startMs
        RawLog.log("assist_bt", "ready=$ready waitedMs=$waitedMs cancelled=${warmCancelled()}")
        if (warmCancelled()) return@Thread
        Handler(Looper.getMainLooper()).post {
            if (!warmCancelled() && MayaService.instance === service) {
                service.listenIfIdle()
            }
        }
    }, "maya-assist-bt-wait").apply { isDaemon = true }.start()
}

internal fun triggerMayaFromAssistant(context: Context, source: String, detail: String = "") {
    val appCtx = context.applicationContext ?: context
    RawLog.init(appCtx, RawLog.isEnabled(appCtx))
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
        vibrateAssistDisabled(appCtx)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appCtx, "Enable Maya in Accessibility settings", Toast.LENGTH_SHORT).show()
            appCtx.startActivity(
                Intent(appCtx, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(AssistTriggerActivity.EXTRA_FROM_ASSIST_DISABLED, true),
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

    companion object {
        const val EXTRA_FROM_ASSIST_DISABLED = "from_assist_disabled"
    }
}
