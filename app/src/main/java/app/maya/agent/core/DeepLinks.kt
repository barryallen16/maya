package app.maya.agent.core

/** What the user wants inside an app: its search results, or one named thing (a profile, chat, number, destination). */
enum class LinkAction { SEARCH, ENTITY }

/**
 * Everything needed to build an Android Intent, kept free of Android classes so it can be unit tested.
 * [packageName] null means any app that handles the intent (dialer, SMS, web search).
 */
data class IntentSpec(
    val action: String,
    val data: String? = null,
    val packageName: String? = null,
    val type: String? = null,
    val extras: Map<String, String> = emptyMap(),
)

/**
 * Direct intents and app links that open an app on the right screen, so the screen agent does not
 * have to find and type into the search box (the main source of failed tasks). Every entry here
 * resolved to an activity of that app with `pm resolve-activity` on a test phone; the caller still
 * checks resolution at runtime and falls back to opening the app plus a screen task.
 */
object DeepLinks {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_DIAL = "android.intent.action.DIAL"
    const val ACTION_SENDTO = "android.intent.action.SENDTO"
    const val ACTION_WEB_SEARCH = "android.intent.action.WEB_SEARCH"
    /** SearchManager.QUERY. */
    const val EXTRA_QUERY = "query"

    const val SWIGGY = "in.swiggy.android"
    const val ZOMATO = "com.application.zomato"
    const val BLINKIT = "com.grofers.customerapp"
    const val UBER = "com.ubercab"
    const val SPOTIFY = "com.spotify.music"
    const val YOUTUBE = "com.google.android.youtube"
    /** Morphe-patched YouTube: same app and same links under its own package name. */
    const val YOUTUBE_MORPHE = "app.morphe.android.youtube"
    const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
    /** Morphe-patched YouTube Music: same app and same links under its own package name. */
    const val YOUTUBE_MUSIC_MORPHE = "app.morphe.android.apps.youtube.music"
    const val RAPIDO = "com.rapido.passenger"
    const val GOOGLE_TASKS = "com.google.android.apps.tasks"
    const val NETFLIX = "com.netflix.mediaclient"
    const val INSTAGRAM = "com.instagram.android"
    const val TELEGRAM = "org.telegram.messenger"
    const val GMAIL = "com.google.android.gm"
    const val MAPS = "com.google.android.apps.maps"
    const val PLAY_STORE = "com.android.vending"
    const val CHROME = "com.android.chrome"
    const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

    /** Dialer and SMS apps differ per phone maker, so their intents carry no package. */
    const val DIALER = "tel"
    const val SMS = "sms"

    private val SEARCH_APPS = setOf(
        SWIGGY, ZOMATO, BLINKIT, UBER, SPOTIFY, YOUTUBE, YOUTUBE_MORPHE, YOUTUBE_MUSIC, YOUTUBE_MUSIC_MORPHE, NETFLIX, MAPS, PLAY_STORE, CHROME, GOOGLE_APP,
    )
    private val ENTITY_APPS = setOf(UBER, YOUTUBE, YOUTUBE_MORPHE, INSTAGRAM, TELEGRAM, GMAIL, MAPS, PLAY_STORE, DIALER, SMS)

    private const val MAX_QUERY = 200

    fun supports(packageName: String, action: LinkAction): Boolean =
        packageName in (if (action == LinkAction.SEARCH) SEARCH_APPS else ENTITY_APPS)

    /** Packages with at least one link, for the planner's app list check. */
    val PACKAGES: Set<String> = SEARCH_APPS + ENTITY_APPS

    private val PACKAGE_ALIAS_PHRASES: Map<String, List<String>> = linkedMapOf(
        YOUTUBE_MUSIC to listOf("youtube music", "yt music", "ytmusic", "ytm"),
        YOUTUBE_MUSIC_MORPHE to listOf("youtube music", "yt music", "ytmusic", "ytm"),
        YOUTUBE to listOf("youtube", "yt"),
        YOUTUBE_MORPHE to listOf("youtube", "youtube morphe", "morphe youtube", "yt"),
        GOOGLE_TASKS to listOf("google tasks", "tasks", "gtasks", "to do list", "todo list"),
        RAPIDO to listOf("rapido", "rapido bike", "rapido auto", "rapido cab"),
        SPOTIFY to listOf("spotify"),
        SWIGGY to listOf("swiggy"),
        ZOMATO to listOf("zomato"),
        BLINKIT to listOf("blinkit"),
        UBER to listOf("uber"),
        NETFLIX to listOf("netflix"),
        INSTAGRAM to listOf("instagram", "insta", "ig"),
        TELEGRAM to listOf("telegram", "tg"),
        GMAIL to listOf("gmail", "mail"),
        MAPS to listOf("google maps", "maps", "gmaps"),
        PLAY_STORE to listOf("play store", "google play"),
        CHROME to listOf("chrome"),
        "com.whatsapp" to listOf("whatsapp", "whats app"),
        "com.whatsapp.w4b" to listOf("whatsapp business", "wa business"),
        "com.android.settings" to listOf("settings", "setting"),
    )

    private val ALIAS_TO_PACKAGES: Map<String, List<String>> by lazy {
        val map = LinkedHashMap<String, MutableList<String>>()
        for ((pkg, phrases) in PACKAGE_ALIAS_PHRASES) {
            for (phrase in phrases) {
                map.getOrPut(compactAppKey(phrase)) { ArrayList() }.add(pkg)
            }
        }
        map
    }

    private fun compactAppKey(spoken: String): String =
        ContactResolver.normalize(spoken)
            .replace(Regex("\\s+app$"), "")
            .replace(" ", "")

    private val EQUIVALENT_PACKAGES: Map<String, List<String>> = mapOf(
        YOUTUBE_MUSIC to listOf(YOUTUBE_MUSIC_MORPHE),
        YOUTUBE_MUSIC_MORPHE to listOf(YOUTUBE_MUSIC),
        "org.youtube.music" to listOf(YOUTUBE_MUSIC_MORPHE, YOUTUBE_MUSIC),
        "org.youtube.youtubemusic" to listOf(YOUTUBE_MUSIC_MORPHE, YOUTUBE_MUSIC),
        YOUTUBE to listOf(YOUTUBE_MORPHE),
        YOUTUBE_MORPHE to listOf(YOUTUBE),
    )

    fun resolvePackageAlias(spoken: String, availablePackages: Set<String>): String? {
        val raw = spoken.trim()
        if (raw.isEmpty()) return null
        if (raw in availablePackages) return raw
        EQUIVALENT_PACKAGES[raw]?.firstOrNull { it in availablePackages }?.let { return it }
        val key = compactAppKey(raw)
        if (key.length < 2) return null
        return ALIAS_TO_PACKAGES[key]?.firstOrNull { it in availablePackages }
    }

    fun matchInstalledApp(spoken: String, apps: List<AppEntry>): AppEntry? {
        val want = compactAppKey(spoken)
        if (want.length < 2) return null
        val unique = apps.distinctBy { it.packageName }
        unique.filter { compactAppKey(it.label) == want }.singleOrNull()?.let { return it }
        val byPkg = unique.associateBy { it.packageName }
        resolvePackageAlias(spoken, byPkg.keys)?.let { pkg -> return byPkg[pkg] }
        val normWant = ContactResolver.normalize(spoken).replace(Regex("\\s+app$"), "").trim()
        if (normWant.length < 3) return null
        return unique.filter { app ->
            val label = ContactResolver.normalize(app.label)
            label == normWant || label.startsWith("$normWant ")
        }.singleOrNull()
    }

    fun mentionedPackages(texts: List<String>, apps: List<AppEntry>): Set<String> {
        val combined = texts.joinToString(" ") { " " + ContactResolver.normalize(it) + " " }
        if (combined.isBlank()) return emptySet()
        val found = LinkedHashSet<String>()
        for (app in apps) {
            val label = ContactResolver.normalize(app.label)
            if (label.length >= 3 && combined.contains(" $label ")) {
                found.add(app.packageName)
                continue
            }
            val aliases = PACKAGE_ALIAS_PHRASES[app.packageName].orEmpty()
            if (aliases.any { alias -> combined.contains(" ${ContactResolver.normalize(alias)} ") }) {
                found.add(app.packageName)
            }
        }
        return found
    }

    /** The intent for [query] in [packageName], or null when there is no reliable link or the query does not fit it. */
    fun build(packageName: String, action: LinkAction, query: String): IntentSpec? {
        val q = query.trim().replace(Regex("\\s+"), " ").take(MAX_QUERY)
        if (q.isEmpty() || !supports(packageName, action)) return null
        return if (action == LinkAction.SEARCH) search(packageName, q) else entity(packageName, q)
    }

    private fun view(pkg: String?, uri: String) = IntentSpec(ACTION_VIEW, data = uri, packageName = pkg)

    private fun search(pkg: String, q: String): IntentSpec? {
        val e = encode(q)
        return when (pkg) {
            SWIGGY -> view(pkg, "https://www.swiggy.com/search?query=$e")
            ZOMATO -> view(pkg, "https://www.zomato.com/search?q=$e")
            BLINKIT -> view(pkg, "https://blinkit.com/s/?q=$e")
            // Uber's documented universal link; "search" for a ride is the destination.
            UBER -> uberRide(q)
            SPOTIFY -> view(pkg, "https://open.spotify.com/search/$e")
            YOUTUBE, YOUTUBE_MORPHE -> view(pkg, "https://www.youtube.com/results?search_query=$e")
            YOUTUBE_MUSIC, YOUTUBE_MUSIC_MORPHE -> view(pkg, "https://music.youtube.com/search?q=$e")
            NETFLIX -> view(pkg, "https://www.netflix.com/search?q=$e")
            // Google Maps intents: geo with a query shows matching places.
            MAPS -> view(pkg, "geo:0,0?q=$e")
            PLAY_STORE -> view(pkg, "market://search?q=$e&c=apps")
            CHROME -> view(pkg, "https://www.google.com/search?q=$e")
            GOOGLE_APP -> IntentSpec(ACTION_WEB_SEARCH, packageName = pkg, extras = mapOf(EXTRA_QUERY to q))
            else -> null
        }
    }

    private fun entity(pkg: String, q: String): IntentSpec? = when (pkg) {
        UBER -> uberRide(q)
        YOUTUBE, YOUTUBE_MORPHE -> handle(q, Regex("[A-Za-z0-9._-]{3,30}"))?.let { view(pkg, "https://www.youtube.com/@$it") }
        INSTAGRAM -> handle(q, Regex("[A-Za-z0-9._]{1,30}"))?.let { view(pkg, "https://www.instagram.com/$it/") }
        TELEGRAM -> handle(q, Regex("[A-Za-z0-9_]{5,32}"))?.let { view(pkg, "https://t.me/$it") }
        GMAIL -> q.takeIf { EMAIL.matches(it) }?.let { IntentSpec(ACTION_SENDTO, data = "mailto:$it", packageName = pkg) }
        // Turn-by-turn navigation to a named place.
        MAPS -> view(pkg, "google.navigation:q=${encode(q)}")
        PLAY_STORE -> q.takeIf { PACKAGE.matches(it) }?.let { view(pkg, "market://details?id=$it") }
        // DIAL only fills the number in; placing a call stays with the call tool and its spoken confirmation.
        DIALER -> phone(q)?.let { IntentSpec(ACTION_DIAL, data = "tel:$it") }
        SMS -> phone(q)?.let { IntentSpec(ACTION_SENDTO, data = "smsto:$it") }
        else -> null
    }

    private fun uberRide(destination: String) = view(
        UBER,
        "https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff%5Bformatted_address%5D=${encode(destination)}",
    )

    /** A username or handle as spoken ("@mr beast" -> "mrbeast"), or null when it cannot be one. */
    private fun handle(q: String, allowed: Regex): String? {
        val h = q.removePrefix("@").replace(" ", "")
        return h.takeIf { allowed.matches(it) }
    }

    private fun phone(q: String): String? {
        val digits = q.filter { it.isDigit() || it == '+' }
        val plusOk = digits.indexOf('+').let { it <= 0 } && digits.count { it == '+' } <= 1
        return digits.takeIf { plusOk && it.count(Char::isDigit) in 3..15 && q.none { c -> c.isLetter() } }
    }

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val PACKAGE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")

    /**
     * Percent-encodes UTF-8 text for a URI query value or path segment. Only RFC 3986 unreserved
     * characters stay literal, so spaces become %20 (not '+', which some apps read literally) and
     * '&', '#', '?' and '/' in a spoken query cannot break the link.
     */
    fun encode(text: String): String {
        val sb = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            val ch = c.toChar()
            if (c < 0x80 && (ch.isLetterOrDigit() || ch in "-._~")) {
                sb.append(ch)
            } else {
                sb.append('%').append(HEX[c shr 4]).append(HEX[c and 0x0F])
            }
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    /**
     * The screen agent's goal after a link opened. Some apps open their home screen instead of the
     * results, so the agent is told how to recover before doing what is left.
     */
    fun handoffGoal(action: LinkAction, query: String, remaining: String): String {
        val q = query.trim().take(MAX_QUERY)
        val opened = if (action == LinkAction.SEARCH) {
            "The app was opened on its search for \"$q\". If those results are not showing, search for \"$q\" first."
        } else {
            "The app was opened on \"$q\". If it is not showing, search for \"$q\" and open it first."
        }
        return "$opened Then: $remaining"
    }

    /** The screen agent's goal when no link resolved and the app was opened on its home screen. */
    fun fallbackGoal(action: LinkAction, query: String): String {
        val q = query.trim().take(MAX_QUERY)
        return if (action == LinkAction.SEARCH) {
            "Search for \"$q\" in this app and show the results"
        } else {
            "Find and open \"$q\" in this app"
        }
    }
}
