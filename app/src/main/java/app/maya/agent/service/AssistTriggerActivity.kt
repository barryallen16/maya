package app.maya.agent.service

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import app.maya.agent.MainActivity

internal fun triggerMayaFromAssistant(context: Context, source: String) {
    val service = MayaService.instance
    RawLog.log("assist", "source=$source active=${service != null}")
    if (service != null) {
        val started = service.listenIfIdle()
        if (started && (source == "voice_command" || source == "assist") && service.recording.get()) {
            service.audioIO.warmBtMic(
                context = service.applicationContext,
                isCancelled = { service.stopped.get() || !service.recording.get() },
            )
        }
        return
    }
    Toast.makeText(context, "Enable Maya in Accessibility settings", Toast.LENGTH_SHORT).show()
    context.startActivity(
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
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
        triggerMayaFromAssistant(this, source)
        finish()
    }
}
