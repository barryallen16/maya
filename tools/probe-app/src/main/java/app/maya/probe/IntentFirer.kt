package app.maya.probe

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Intent probes: fire alarm/activity intents and query what resolves them (component names only). */
internal object IntentFirer {

    private fun buildIntent(
        action: String,
        uri: String?,
        targetPkg: String?,
        hour: Int?,
        minute: Int?,
        skipUi: Boolean?,
        searchMode: String?,
        message: String?,
        snoozeMinutes: Int?,
    ): Intent {
        val intent = Intent(action)
        if (!uri.isNullOrBlank()) intent.data = Uri.parse(uri)
        if (!targetPkg.isNullOrBlank()) intent.setPackage(targetPkg)
        if (hour != null) intent.putExtra("android.intent.extra.alarm.HOUR", hour)
        if (minute != null) intent.putExtra("android.intent.extra.alarm.MINUTES", minute)
        if (skipUi != null) intent.putExtra("android.intent.extra.alarm.SKIP_UI", skipUi)
        if (!searchMode.isNullOrBlank()) intent.putExtra("android.intent.extra.alarm.SEARCH_MODE", searchMode)
        if (!message.isNullOrBlank()) intent.putExtra("android.intent.extra.alarm.MESSAGE", message)
        if (snoozeMinutes != null) intent.putExtra("android.intent.extra.alarm.SNOOZE_DURATION", snoozeMinutes)
        return intent
    }

    data class FireResult(val ok: Boolean, val error: String? = null)

    fun fire(
        ctx: Context,
        action: String,
        uri: String?,
        targetPkg: String?,
        hour: Int?,
        minute: Int?,
        skipUi: Boolean?,
        searchMode: String? = null,
        message: String? = null,
        snoozeMinutes: Int? = null,
    ): FireResult {
        val intent = buildIntent(action, uri, targetPkg, hour, minute, skipUi, searchMode, message, snoozeMinutes)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(intent)
            FireResult(true)
        } catch (t: Throwable) {
            FireResult(false, t.javaClass.simpleName)
        }
    }

    data class Component(val pkg: String, val name: String, val exported: Boolean)

    data class QueryResult(
        val activities: List<Component>,
        val services: List<Component>,
    ) {
        val count: Int get() = activities.size + services.size
    }

    fun query(ctx: Context, action: String, uri: String?, targetPkg: String?): QueryResult {
        val intent = buildIntent(action, uri, targetPkg, null, null, null, null, null, null)
        val pm = ctx.packageManager
        val activities = pm.queryIntentActivities(intent, 0).mapNotNull { ri ->
            val ai = ri.activityInfo ?: return@mapNotNull null
            Component(ai.packageName, ai.name, ai.exported)
        }
        val services = pm.queryIntentServices(intent, 0).mapNotNull { ri ->
            val si = ri.serviceInfo ?: return@mapNotNull null
            Component(si.packageName, si.name, si.exported)
        }
        return QueryResult(activities, services)
    }
}
