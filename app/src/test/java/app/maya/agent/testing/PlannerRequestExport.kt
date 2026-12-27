package app.maya.agent.testing

import app.maya.agent.core.AppEntry
import app.maya.agent.core.ContactEntry
import app.maya.agent.core.DirectCommand
import app.maya.agent.core.DirectCommands
import app.maya.agent.core.PersonalFacts
import app.maya.agent.core.Planner
import app.maya.agent.core.QuickIntents
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Writes the planner prompts the app builds for typed commands (the DEBUG_RUN path), so the
 * Sarvam mock's cassettes are recorded from a laptop with exactly the app's prompts. Runs only
 * when MAYA_PLANNER_EXPORT_IN and MAYA_PLANNER_EXPORT_OUT name the input and output files; see
 * testing/sarvam-mock/README.md. Routing mirrors MayaService.runTask (instant rules, taught facts,
 * direct calls, then the planner) and the app list mirrors MayaService.plannerApps.
 */
class PlannerRequestExport {
    @Test
    fun export() {
        val inPath = System.getenv("MAYA_PLANNER_EXPORT_IN")
        val outPath = System.getenv("MAYA_PLANNER_EXPORT_OUT")
        assumeTrue("set MAYA_PLANNER_EXPORT_IN and MAYA_PLANNER_EXPORT_OUT to export", !inPath.isNullOrBlank() && !outPath.isNullOrBlank())
        val input = JSONObject(File(inPath!!).readText())
        val contacts = input.getJSONArray("contacts").objects().map {
            ContactEntry(name = it.getString("name"), number = it.getString("number"), starred = it.optBoolean("starred"), mobile = true)
        }
        val apps = input.getJSONArray("apps").objects().map { AppEntry(it.getString("label"), it.getString("package")) }
        val foreground = input.optString("foreground")
        val out = JSONArray()
        for (command in input.getJSONArray("commands").objects()) {
            val goal = command.getString("say")
            val english = command.optString("english")
            val said = listOf(goal, english).filter { it.isNotBlank() }
            val route = route(goal, english)
            val entry = JSONObject().put("id", command.getString("id")).put("say", goal).put("route", route)
                .put("needs_translation", QuickIntents.needsIndicTranslation(goal))
            if (route == "planner") {
                val candidates = Planner.contactCandidates(said, contacts)
                entry.put("system", Planner.SYSTEM_PROMPT)
                    .put("user", Planner.buildUserPrompt(goal, english.ifBlank { null }, foreground, plannerApps(apps, said.joinToString(" ")), candidates, null, null))
                    .put("candidates", JSONArray(candidates.map { it.contact.name }))
            }
            out.put(entry)
        }
        File(outPath!!).writeText(JSONObject().put("requests", out).toString(1))
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun route(goal: String, english: String): String {
        val quick = QuickIntents.match(goal) ?: english.takeIf { it.isNotBlank() }?.let { QuickIntents.match(it) }
        if (quick != null) return "quick"
        if (PersonalFacts.parseCommand(goal) != null || (english.isNotBlank() && PersonalFacts.parseCommand(english) != null)) return "fact"
        val direct = DirectCommands.parse(goal) ?: DirectCommands.parse(english.ifBlank { goal })
        return if (direct is DirectCommand.Call) "direct" else "planner"
    }

    private fun plannerApps(all: List<AppEntry>, said: String): List<AppEntry> {
        val text = " " + said.lowercase() + " "
        val named = all.filter { app ->
            val label = app.label.trim().lowercase()
            label.length >= 3 && Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(label)}([^\\p{L}\\p{N}]|$)").containsMatchIn(text)
        }
        val everyday = all.filter { it.packageName in EVERYDAY_APPS }
        return (named + everyday + all.sortedBy { it.label.lowercase() }).distinctBy { it.packageName }.take(160)
    }

    private companion object {
        val EVERYDAY_APPS = setOf(
            "com.whatsapp", "com.google.android.youtube", "com.google.android.apps.maps", "com.android.chrome",
            "com.google.android.gm", "com.google.android.dialer", "com.android.contacts", "com.google.android.apps.messaging",
            "com.android.mms", "com.android.camera", "com.miui.gallery", "com.google.android.apps.photos", "com.android.settings",
            "com.android.deskclock", "com.google.android.deskclock", "com.spotify.music", "com.instagram.android",
            "in.swiggy.android", "com.application.zomato", "com.ubercab", "com.olacabs.customer", "com.rapido.passenger",
            "in.amazon.mShop.android.shopping", "com.flipkart.android", "org.telegram.messenger", "com.google.android.calendar",
            "com.google.android.keep", "com.android.vending", "com.google.android.apps.youtube.music", "com.netflix.mediaclient",
        )
    }
}
