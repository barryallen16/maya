package app.maya.resolve.apps

import app.maya.contracts.AppRef
import app.maya.contracts.Candidate
import app.maya.contracts.IntentSpec
import app.maya.contracts.PackagesPort
import app.maya.contracts.TwinChoice
import app.maya.contracts.Value
import app.maya.text.PhoneticFold

/**
 * App alias, equivalent-package and web-link table. Base design §4.4 ("Live labels + model aliases +
 * equivalent packages (Morphe, Maps forks); enabled official → enabled equivalent → web link; no
 * hardcoded packages; twins via `whatsappAccount`; missing → NotInstalled, never a substitute").
 */
object AppCatalog {
    /** One app family: official package first, equivalents in fallback order, spoken aliases and web link. */
    class Family(val key: String, val aliases: List<String>, val packages: List<String>, val webLink: String?)

    /** Known families; official packages and Morphe/Maps fork equivalents live here only, never in callers. */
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

    /** Family whose alias folds to [query], if any. */
    fun familyFor(query: String): Family? {
        val key = compact(query)
        if (key.isEmpty()) return null
        return FAMILIES.firstOrNull { family -> family.aliases.any { compact(it) == key } }
            ?: FAMILIES.firstOrNull { compact(it.key) == key }
    }

    /** Folded, space-free spoken key; a trailing `app` word is dropped. */
    fun compact(spoken: String): String =
        PhoneticFold.fold(spoken.trim().lowercase().replace(Regex("\\s+app$"), "")).replace(" ", "")

    /** Web-link intent for a family, used to check for a browser handler via [PackagesPort.resolves]. */
    fun webLinkIntent(webLink: String): IntentSpec =
        IntentSpec("android.intent.action.VIEW", webLink, null, setOf("android.intent.category.BROWSABLE"))
}

/** Result of resolving an APP span. Base design §4.4. */
sealed interface AppMatch {
    /** A launchable app: enabled official or enabled equivalent. */
    data class Resolved(val app: AppRef) : AppMatch

    /** No launchable package, but the web link has a handler; [app] names the official app. */
    data class WebLink(val app: AppRef) : AppMatch

    /** Several launchable apps match equally; ask the user. */
    data class Ambiguous(val candidates: List<Candidate>) : AppMatch

    /** No app and no web-link handler; the app name is read back. */
    data class NotFound(val appName: String) : AppMatch
}

/**
 * Resolves an APP span against live `PackagesPort.launchable()` labels, the alias table and the
 * equivalence table; disabled packages are skipped; twins follow `whatsappAccount`. Base design §4.4.
 */
class AppResolver(
    private val packages: PackagesPort,
    private val whatsappAccount: () -> TwinChoice,
) {
    /** Resolves [query] to a launchable app, a web link, an ambiguity or NotFound. */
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

    /** MAIN/ASK keeps the main twin first; CLONE picks the twin-clone label when one is launchable. */
    private fun twins(pool: List<AppRef>): List<AppRef> {
        val wantClone = whatsappAccount() == TwinChoice.CLONE
        val isClone = { app: AppRef -> AppCatalog.compact(app.label).contains("clon") }
        return if (wantClone) pool.sortedByDescending(isClone) else pool.sortedBy(isClone)
    }
}
