package app.maya.agent.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.maya.agent.sarvam.SarvamEndpoint
import app.maya.agent.service.MayaService

/**
 * Debug-only test hook. Runs a typed command through the same pipeline a spoken one takes:
 *   adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent \
 *     --es goal "call jaya" --es confirm no --ez dryrun true
 * confirm: yes|no answers Maya's spoken yes/no question without the mic.
 * answers: ';'-separated replies to questions a task asks on the way ("auto;yes"), used in order.
 * dryrun: calls and message sends are logged instead of performed.
 * fresh: forget the previous command first (default true; false to test follow-ups).
 *
 * Voice mode plays audio files into the microphone path instead, one file per listening turn, and
 * starts listening as a mascot tap does (only when Maya is idle):
 *   adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent \
 *     --es audio "call_jaya.wav,yes_en.wav" --ez dryrun true
 * audio: comma-separated turns, each a file under files/voice/, an absolute path, or "silence".
 * lead_ms: silence before each file, like a user who starts speaking after the cue (default 400).
 * noise: amplitude of the noise floor after each file (default 0, digital silence).
 * Without confirm, yes/no questions are answered by the next audio turn.
 *
 * Sarvam mock (testing/sarvam-mock), kept across restarts:
 *   adb shell am broadcast -a app.maya.agent.DEBUG_SARVAM -p app.maya.agent --es base_url http://10.0.2.2:8787
 * base_url "" means the public API; --ez reset true goes back to the URL built in with
 * -Pmaya.sarvamBaseUrl. Only http(s)://10.0.2.2:<port> is accepted. The result data is "mock" or "public".
 */
class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_SARVAM) {
            onSarvamEndpoint(context, intent)
            return
        }
        val audio = intent.getStringExtra("audio")?.trim().orEmpty()
        if (audio.isNotEmpty()) {
            runVoice(context, intent, audio)
            return
        }
        val goal = intent.getStringExtra("goal")?.trim().orEmpty()
        val service = MayaService.instance
        if (goal.isEmpty() || service == null) {
            Log.d("Maya", "[debug] ignored goal=${goal.isNotEmpty()} service=${service != null}")
            return
        }
        val confirm = when (intent.getStringExtra("confirm")?.lowercase()) {
            "yes" -> true
            "no" -> false
            else -> null
        }
        service.debugConfirm = confirm
        service.debugDryRun = intent.getBooleanExtra("dryrun", true)
        // answers: replies to questions asked in the middle of a task ("which ride?"), in order, ';'-separated.
        service.debugAnswers = ArrayDeque(intent.getStringExtra("answers")?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty())
        // fresh=true (default): no previous command, so test runs do not influence each other.
        if (intent.getBooleanExtra("fresh", true)) service.resetConversation()
        Log.d("Maya", "[debug] run confirm=$confirm dryrun=${service.debugDryRun} chars=${goal.length} answers=${service.debugAnswers.size}")
        Handler(Looper.getMainLooper()).post {
            service.runTask(goal, speakOutcome = intent.getBooleanExtra("speak", true))
        }
    }

    private fun runVoice(context: Context, intent: Intent, audio: String) {
        val service = MayaService.instance
        if (service == null) {
            Log.d("Maya", "[debug] voice ignored service=false")
            return
        }
        val specs = audio.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val error = VoiceInput.arm(
            context = context,
            specs = specs,
            leadMs = intent.getIntExtra("lead_ms", 400).coerceIn(0, 5_000),
            noiseAmplitude = intent.getIntExtra("noise", 0),
        )
        if (error != null) {
            Log.d("Maya", "[debug] voice ignored $error")
            return
        }
        // Answers come from the audio turns unless confirm is given.
        service.debugConfirm = when (intent.getStringExtra("confirm")?.lowercase()) {
            "yes" -> true
            "no" -> false
            else -> null
        }
        service.debugDryRun = intent.getBooleanExtra("dryrun", true)
        if (intent.getBooleanExtra("fresh", true)) service.resetConversation()
        Handler(Looper.getMainLooper()).post {
            val started = service.listenIfIdle()
            if (!started) VoiceInput.clear()
            Log.d("Maya", "[debug] voice turns=${specs.size} started=$started confirm=${service.debugConfirm} dryrun=${service.debugDryRun}")
        }
    }

    private fun onSarvamEndpoint(context: Context, intent: Intent) {
        val requested = intent.getStringExtra("base_url")?.trim()
        val accepted = when {
            intent.getBooleanExtra("reset", false) -> true.also { SarvamEndpointOverride.set(context, null) }
            requested == null -> true.also { SarvamEndpointOverride.apply(context) }
            requested.isEmpty() || SarvamEndpoint.normalize(requested) != null -> true.also { SarvamEndpointOverride.set(context, requested) }
            else -> false
        }
        val state = if (SarvamEndpoint.isMock) "mock" else "public"
        Log.d("Maya", "[debug] sarvam endpoint=$state accepted=$accepted")
        if (isOrderedBroadcast) resultData = state
    }

    private companion object {
        const val ACTION_SARVAM = "app.maya.agent.DEBUG_SARVAM"
    }
}
