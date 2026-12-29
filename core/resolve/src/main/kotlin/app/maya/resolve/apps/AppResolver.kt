package app.maya.resolve.apps

import app.maya.contracts.AppRef
import app.maya.contracts.Candidate
import app.maya.contracts.IntentSpec
import app.maya.contracts.PackagesPort
import app.maya.contracts.TwinChoice
import app.maya.contracts.Value
import app.maya.text.PhoneticFold

object AppCatalog {
    class Family(val key: String, val aliases: List<String>, val packages: List<String>, val webLink: String?)

    val FAMILIES: List<Family> = listOf(
        Family("youtube", listOf("youtube", "yt", "youtube morphe", "morphe youtube"),
            listOf("com.google.android.youtube", "app.morphe.android.youtube"), "https://www.youtube.com/"),
        Family("youtube music", listOf("youtube music", "yt music", "ytmusic", "ytm"),
            listOf("com.google.android.apps.youtube.music", "app.morphe.android.apps.youtube.music"),
            "https://music.youtube.com/"),
        Family("maps", listOf("maps", "google maps", "gmaps"),
            listOf("com.google.android.apps.maps", "com.google.android.apps.mapslite"), null),
        Family("whatsapp", listOf("whatsapp", "whats app"), listOf("com.whatsapp"), "https://wa.me/"),
        Family("chrome", listOf("chrome"), listOf("com.android.chrome"), null),
        Family("spotify", listOf("spotify"), listOf("com.spotify.music"), null),
        Family("swiggy", listOf("swiggy"), listOf("in.swiggy.android"), null),
        Family("zomato", listOf("zomato"), listOf("com.application.zomato"), null),
        Family("blinkit", listOf("blinkit"), listOf("com.grofers.customerapp"), null),
        Family("uber", listOf("uber"), listOf("com.ubercab"), null),
        Family("netflix", listOf("netflix"), listOf("com.netflix.mediaclient"), null),
        Family("instagram", listOf("instagram", "insta", "ig"), listOf("com.instagram.android"), null),
        Family("telegram", listOf("telegram", "tg"), listOf("org.telegram.messenger"), null),
        Family("gmail", listOf("gmail", "mail"), listOf("com.google.android.gm"), null),
        Family("play store", listOf("play store", "google play"), listOf("com.android.vending"), null),
        Family("google tasks", listOf("google tasks", "tasks", "gtasks", "to do list", "todo list"),
            listOf("com.google.android.apps.tasks"), null),
        Family("rapido", listOf("rapido", "rapido bike", "rapido auto", "rapido cab"),
            listOf("com.rapido.passenger"), null),
    )

    fun familyFor(query: String): Family? {
        val key = compact(query)
        if (key.isEmpty()) return null
        return FAMILIES.firstOrNull { family -> family.aliases.any { compact(it) == key } }
            ?: FAMILIES.firstOrNull { compact(it.key) == key }
    }

    fun compact(spoken: String): String =
        PhoneticFold.fold(spoken.trim().lowercase().replace(Regex("\\s+app$"), "")).replace(" ", "")

    fun webLinkIntent(webLink: String): IntentSpec =
        IntentSpec("android.intent.action.VIEW", webLink, null, setOf("android.intent.category.BROWSABLE"))
}

sealed interface AppMatch {
    data class Resolved(val app: AppRef) : AppMatch

    data class WebLink(val app: AppRef) : AppMatch

    data class Ambiguous(val candidates: List<Candidate>) : AppMatch

    data class NotFound(val appName: String) : AppMatch
}

class AppResolver(
    private val packages: PackagesPort,
    private val whatsappAccount: () -> TwinChoice,
) {
    fun resolve(query: String): AppMatch {
        val key = AppCatalog.compact(query)
        if (key.isEmpty()) return AppMatch.NotFound(query.trim())
        val launchable = packages.launchable()
        val family = AppCatalog.familyFor(query)
        if (family != null) return resolveFamily(family, launchable)
        val byLabel = launchable.filter { AppCatalog.compact(it.label) == key }
        return when {
            byLabel.size == 1 -> AppMatch.Resolved(byLabel[0])
            byLabel.size > 1 -> AppMatch.Ambiguous(
                byLabel.map { Candidate(Value.App(it), 1f, it.label) },
            )
            else -> AppMatch.NotFound(query.trim())
        }
    }

    private fun resolveFamily(family: AppCatalog.Family, launchable: List<AppRef>): AppMatch {
        val ordered = family.packages.mapNotNull { pkg -> launchable.firstOrNull { it.pkg == pkg } }
        val enabled = ordered.filter { packages.isEnabled(it.pkg) }
        if (family.key == "whatsapp") {
            val pool = launchable.filter {
                it in enabled || AppCatalog.compact(it.label).startsWith("whatsap")
            }.filter { packages.isEnabled(it.pkg) && !AppCatalog.compact(it.label).contains("busines") }
            twins(pool).firstOrNull()?.let { return AppMatch.Resolved(it) }
        }
        if (enabled.isNotEmpty()) return AppMatch.Resolved(enabled.first())
        val webLink = family.webLink
        if (webLink != null && packages.resolves(AppCatalog.webLinkIntent(webLink)).isNotEmpty()) {
            val official = launchable.firstOrNull { it.pkg == family.packages.first() }
                ?: AppRef(family.packages.first(), family.key, null)
            return AppMatch.WebLink(official)
        }
        return AppMatch.NotFound(family.key)
    }

    private fun twins(pool: List<AppRef>): List<AppRef> {
        val wantClone = whatsappAccount() == TwinChoice.CLONE
        val isClone = { app: AppRef -> AppCatalog.compact(app.label).contains("clon") }
        return if (wantClone) pool.sortedByDescending(isClone) else pool.sortedBy(isClone)
    }
}
