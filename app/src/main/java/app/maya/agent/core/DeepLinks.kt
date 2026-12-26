package app.maya.agent.core

enum class LinkAction { SEARCH, ENTITY }

data class IntentSpec(
    val action: String,
    val data: String? = null,
    val packageName: String? = null,
    val type: String? = null,
    val extras: Map<String, String> = emptyMap(),
)

object DeepLinks {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_DIAL = "android.intent.action.DIAL"
    const val ACTION_SENDTO = "android.intent.action.SENDTO"
    const val ACTION_WEB_SEARCH = "android.intent.action.WEB_SEARCH"
    const val EXTRA_QUERY = "query"

    const val SWIGGY = "in.swiggy.android"
    const val ZOMATO = "com.application.zomato"
    const val BLINKIT = "com.grofers.customerapp"
    const val UBER = "com.ubercab"
    const val SPOTIFY = "com.spotify.music"
    const val YOUTUBE = "com.google.android.youtube"
    const val YOUTUBE_MORPHE = "app.morphe.android.youtube"
    const val YOUTUBE_MUSIC = "com.google.android.apps.youtube.music"
    const val NETFLIX = "com.netflix.mediaclient"
    const val INSTAGRAM = "com.instagram.android"
    const val TELEGRAM = "org.telegram.messenger"
    const val GMAIL = "com.google.android.gm"
    const val MAPS = "com.google.android.apps.maps"
    const val PLAY_STORE = "com.android.vending"
    const val CHROME = "com.android.chrome"
    const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
    const val DIALER = "tel"
    const val SMS = "sms"

    private val SEARCH_APPS = setOf(
        SWIGGY, ZOMATO, BLINKIT, UBER, SPOTIFY, YOUTUBE, YOUTUBE_MORPHE,
        YOUTUBE_MUSIC, NETFLIX, MAPS, PLAY_STORE, CHROME, GOOGLE_APP,
    )
    private val ENTITY_APPS = setOf(
        UBER, YOUTUBE, YOUTUBE_MORPHE, INSTAGRAM, TELEGRAM, GMAIL, MAPS, PLAY_STORE, DIALER, SMS,
    )

    private const val MAX_QUERY = 200
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val PACKAGE = Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")
    private const val HEX = "0123456789ABCDEF"

    val PACKAGES: Set<String> = SEARCH_APPS + ENTITY_APPS

    fun supports(packageName: String, action: LinkAction): Boolean =
        packageName in (if (action == LinkAction.SEARCH) SEARCH_APPS else ENTITY_APPS)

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
            UBER -> uberRide(q)
            SPOTIFY -> view(pkg, "https://open.spotify.com/search/$e")
            YOUTUBE, YOUTUBE_MORPHE -> view(pkg, "https://www.youtube.com/results?search_query=$e")
            YOUTUBE_MUSIC -> view(pkg, "https://music.youtube.com/search?q=$e")
            NETFLIX -> view(pkg, "https://www.netflix.com/search?q=$e")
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
        MAPS -> view(pkg, "google.navigation:q=${encode(q)}")
        PLAY_STORE -> q.takeIf { PACKAGE.matches(it) }?.let { view(pkg, "market://details?id=$it") }
        DIALER -> phone(q)?.let { IntentSpec(ACTION_DIAL, data = "tel:$it") }
        SMS -> phone(q)?.let { IntentSpec(ACTION_SENDTO, data = "smsto:$it") }
        else -> null
    }

    private fun uberRide(destination: String) = view(
        UBER,
        "https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff%5Bformatted_address%5D=${encode(destination)}",
    )

    private fun handle(q: String, allowed: Regex): String? {
        val h = q.removePrefix("@").replace(" ", "")
        return h.takeIf { allowed.matches(it) }
    }

    private fun phone(q: String): String? {
        val digits = q.filter { it.isDigit() || it == '+' }
        val plusOk = digits.indexOf('+').let { it <= 0 } && digits.count { it == '+' } <= 1
        return digits.takeIf { plusOk && it.count(Char::isDigit) in 3..15 && q.none { c -> c.isLetter() } }
    }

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

    fun handoffGoal(action: LinkAction, query: String, remaining: String): String {
        val q = query.trim().take(MAX_QUERY)
        val opened = if (action == LinkAction.SEARCH) {
            "The app was opened on its search for \"$q\". If those results are not showing, search for \"$q\" first."
        } else {
            "The app was opened on \"$q\". If it is not showing, search for \"$q\" and open it first."
        }
        return "$opened Then: $remaining"
    }

    fun fallbackGoal(action: LinkAction, query: String): String {
        val q = query.trim().take(MAX_QUERY)
        return if (action == LinkAction.SEARCH) {
            "Search for \"$q\" in this app and show the results"
        } else {
            "Find and open \"$q\" in this app"
        }
    }
}
