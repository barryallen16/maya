package app.maya.agent.service

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

class MayaRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        RawLog.init(this, RawLog.isEnabled(this))
        RawLog.log("recog", "start action=${recognizerIntent?.action}")
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) {
    }

    override fun onStopListening(listener: Callback?) {
    }
}
