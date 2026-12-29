package app.maya.probe

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.view.inputmethod.InputMethodManager

/** adb broadcast entry for the action probes; each command writes one results/<prefix>_<id>.json. */
class ActionReceiver : BroadcastReceiver() {

    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action ?: return
        val extras = Extras(intent)
        val id = extras.str("id") ?: "out"
        val pending = goAsync()
        Thread {
            val prefix = prefixFor(action)
            val json = try {
                dispatch(ctx.applicationContext, action, extras)
            } catch (t: Throwable) {
                ProbeJson.obj("ok" to false, "error" to t.javaClass.simpleName)
            }
            try {
                ProbeFiles.writeResult(ctx.applicationContext, prefix + ProbeFiles.safeName(id), json)
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }.start()
    }

    private fun prefixFor(action: String): String = when (action) {
        "app.maya.probe.INPUT" -> "input_"
        "app.maya.probe.FIRE_INTENT" -> "intent_"
        "app.maya.probe.AUDIO_TIMING" -> "audio_"
        "app.maya.probe.FGS" -> "fgs_"
        "app.maya.probe.IME" -> "ime_"
        else -> "unknown_"
    }

    private fun dispatch(ctx: Context, action: String, e: Extras): String = when (action) {
        "app.maya.probe.INPUT" -> input(ctx, e)
        "app.maya.probe.FIRE_INTENT" -> intentCommand(ctx, e)
        "app.maya.probe.AUDIO_TIMING" -> audio(ctx, e)
        "app.maya.probe.FGS" -> fgs(ctx, e)
        "app.maya.probe.IME" -> ime(ctx, e)
        else -> ProbeJson.obj("ok" to false, "error" to "UNKNOWN_ACTION")
    }

    private fun input(ctx: Context, e: Extras): String {
        val service = ProbeAccessibilityService.instance
            ?: return ProbeJson.obj("ok" to false, "error" to "NO_SERVICE")
        val result = when (val kind = e.str("kind")) {
            "tap" -> InputRunner.tap(service, e.int("x") ?: 0, e.int("y") ?: 0)
            "longTap" -> InputRunner.longTap(service, e.int("x") ?: 0, e.int("y") ?: 0, e.long("durationMs") ?: 500L)
            "swipe" -> InputRunner.swipe(
                service,
                e.int("x1") ?: 0, e.int("y1") ?: 0, e.int("x2") ?: 0, e.int("y2") ?: 0,
                e.long("durationMs") ?: 300L,
            )
            "global" -> InputRunner.global(service, e.str("global") ?: "")
            "setText" -> InputRunner.setText(
                service, ctx, e.str("viewId"), e.str("desc"), e.str("text") ?: "", e.str("strategy") ?: "action",
            )
            "tapNode" -> InputRunner.tapNode(service, e.str("viewId"), e.str("desc"), e.str("mode") ?: "click")
            else -> InputRunner.Result(false, "UNKNOWN_KIND")
        }
        return ProbeJson.obj("ok" to result.performed, "performed" to result.performed, "error" to result.error)
    }

    private fun intentCommand(ctx: Context, e: Extras): String {
        val action = e.str("action") ?: return ProbeJson.obj("ok" to false, "error" to "MISSING_ACTION")
        if (e.str("mode") == "query") {
            val q = IntentFirer.query(ctx, action, e.str("uri"), e.str("targetPkg"))
            val acts = q.activities.joinToString(",", "[", "]") {
                ProbeJson.obj("pkg" to it.pkg, "name" to it.name, "exported" to it.exported)
            }
            val services = q.services.joinToString(",", "[", "]") {
                ProbeJson.obj("pkg" to it.pkg, "name" to it.name)
            }
            return ProbeJson.obj(
                "ok" to true,
                "activities" to ProbeJson.Raw(acts),
                "services" to ProbeJson.Raw(services),
                "count" to q.count,
            )
        }
        val f = IntentFirer.fire(
            ctx, action, e.str("uri"), e.str("targetPkg"),
            e.int("hour"), e.int("minute"), e.bool("skipUi"),
            e.str("searchMode"), e.str("message"), e.int("snoozeMinutes"),
        )
        return ProbeJson.obj("ok" to f.ok, "error" to f.error)
    }

    private fun audio(ctx: Context, e: Extras): String {
        return when (val mode = e.str("mode")) {
            "playback" -> {
                val usage = e.str("usage") ?: "media"
                val route = e.str("route") ?: "none"
                val rate = e.int("sampleRate") ?: 24000
                val r = AudioTimingProbe.playback(ctx, usage, route, rate)
                ProbeJson.obj(
                    "ok" to r.ok, "mode" to mode, "usage" to r.usage, "route" to r.route,
                    "sampleRate" to r.sampleRate, "firstPlaybackMs" to r.firstPlaybackMs,
                    "status" to r.status, "error" to r.error,
                )
            }
            "capture" -> {
                val source = e.str("source") ?: "default"
                val route = e.str("route") ?: "none"
                val rate = e.int("sampleRate") ?: 16000
                val r = AudioTimingProbe.capture(ctx, source, route, rate)
                ProbeJson.obj(
                    "ok" to r.ok, "mode" to mode, "source" to r.source, "route" to r.route,
                    "sampleRate" to r.sampleRate, "firstBufferMs" to r.firstBufferMs,
                    "firstAudibleMs" to r.firstAudibleMs, "status" to r.status, "error" to r.error,
                )
            }
            else -> ProbeJson.obj("ok" to false, "error" to "UNKNOWN_MODE")
        }
    }

    private fun fgs(ctx: Context, e: Extras): String {
        val service = Intent(ctx, ProbeFgsService::class.java)
        for (key in listOf("id", "cmd", "types", "durationMs")) e.str(key)?.let { service.putExtra(key, it) }
        try {
            ctx.startService(service)
        } catch (t: Throwable) {
            return ProbeJson.obj("ok" to false, "error" to t.javaClass.simpleName)
        }
        return ProbeJson.obj("ok" to true)
    }

    private fun ime(ctx: Context, e: Extras): String {
        return when (val cmd = e.str("cmd")) {
            "status" -> {
                val imm = ctx.getSystemService(InputMethodManager::class.java)
                val enabled = imm?.enabledInputMethodList?.any { it.packageName == ctx.packageName } ?: false
                ProbeJson.obj("ok" to true, "active" to (ProbeImeService.instance != null), "enabled" to enabled)
            }
            "type" -> ProbeJson.obj("ok" to (ProbeImeService.instance?.commitText(e.str("text") ?: "") == true))
            "show", "hide" -> ProbeJson.obj("ok" to false, "error" to "NEEDS_ACTIVITY")
            else -> ProbeJson.obj("ok" to false, "error" to "UNKNOWN_CMD")
        }
    }

    /** Typed extras read as strings with numeric fallbacks; adb --es arrives as String extras. */
    private class Extras(private val intent: Intent) {
        fun str(key: String): String? = intent.getStringExtra(key)
        fun int(key: String): Int? = intent.getStringExtra(key)?.toIntOrNull()
        fun long(key: String): Long? = intent.getStringExtra(key)?.toLongOrNull()
        fun bool(key: String): Boolean? = when (intent.getStringExtra(key)?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
    }
}
