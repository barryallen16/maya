package app.maya.agent.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.maya.agent.service.MayaService

/**
 * Debug-only test hook. Runs a typed command through the same pipeline a spoken one takes:
 *   adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent \
 *     --es goal "call jaya" --es confirm no --ez dryrun true
 * confirm: yes|no answers Maya's spoken yes/no question without the mic.
 * dryrun: calls and message sends are logged instead of performed.
 * fresh: forget the previous command first (default true; false to test follow-ups).
 */
class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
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
        // fresh=true (default): no previous command, so test runs do not influence each other.
        if (intent.getBooleanExtra("fresh", true)) service.resetConversation()
        Log.d("Maya", "[debug] run confirm=$confirm dryrun=${service.debugDryRun} chars=${goal.length}")
        Handler(Looper.getMainLooper()).post {
            service.runTask(goal, speakOutcome = intent.getBooleanExtra("speak", true))
        }
    }
}
