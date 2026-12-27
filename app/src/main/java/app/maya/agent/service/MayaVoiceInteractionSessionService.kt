package app.maya.agent.service

import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService

class MayaVoiceInteractionSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = MayaVoiceInteractionSession(this)
}

private class MayaVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val keys = args?.keySet()?.joinToString(",").orEmpty()
        triggerMayaFromAssistant(context, "vis", "flags=$showFlags keys=$keys")
        hide()
    }
}
