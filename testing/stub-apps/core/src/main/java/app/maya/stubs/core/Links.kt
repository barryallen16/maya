package app.maya.stubs.core

/**
 * Parsers for the links and intents the stubs accept, kept free of Android classes so the unit
 * tests pin down exactly what each stub understands. Every parser accepts the forms Maya sends
 * (see DeepLinks.kt and MayaService.kt in the Maya repo) plus the common public variants.
 */
private val WEB = setOf("http", "https")

private fun digits(s: String?): String? = s?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }

/** A chat to open: [phone] in international digits without '+', [text] to pre-fill. */
data class WhatsAppChat(val phone: String?, val text: String?)

object WhatsAppLinks {
    private val SEND_HOSTS = setOf("api.whatsapp.com", "whatsapp.com", "www.whatsapp.com", "web.whatsapp.com")
    private val SHORT_HOSTS = setOf("wa.me", "www.wa.me")

    /** The chat a link asks for, or null when the link is not a WhatsApp chat link. */
    fun parse(link: String?): WhatsAppChat? {
        if (link.isNullOrBlank()) return null
        val u = LinkUri.parse(link)
        return when {
            // whatsapp://send?phone=...&text=...
            u.scheme == "whatsapp" && (u.host == "send" || u.rawPath.trim('/') == "send") ->
                WhatsAppChat(digits(u.query("phone")), u.query("text"))
            u.scheme in WEB && u.host in SEND_HOSTS && u.pathSegments.firstOrNull() == "send" ->
                WhatsAppChat(digits(u.query("phone")), u.query("text"))
            u.scheme in WEB && u.host in SHORT_HOSTS ->
                WhatsAppChat(digits(u.pathSegments.firstOrNull()), u.query("text"))
            else -> null
        }
    }

    /** WhatsApp wants a full international number: country code plus subscriber number. */
    fun isValidPhone(phone: String?): Boolean = phone != null && phone.all { it.isDigit() } && phone.length in 8..15

    /** "+91 98765 43210" for Indian numbers, "+<digits>" otherwise, as WhatsApp shows unsaved numbers. */
    fun displayNumber(phone: String): String =
        if (phone.length == 12 && phone.startsWith("91")) "+91 ${phone.substring(2, 7)} ${phone.substring(7)}" else "+$phone"

    /** True when two numbers are the same subscriber (last ten digits), as WhatsApp matches contacts. */
    fun samePerson(a: String, b: String): Boolean {
        val da = a.filter { it.isDigit() }
        val db = b.filter { it.isDigit() }
        if (da.length < 7 || db.length < 7) return false
        return da.takeLast(10) == db.takeLast(10)
    }
}

sealed interface YouTubeTarget {
    data class Search(val query: String) : YouTubeTarget
    data class Channel(val handle: String) : YouTubeTarget
    data class Watch(val videoId: String) : YouTubeTarget
    data object Home : YouTubeTarget
}

object YouTubeLinks {
    private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com")

    /** What an ACTION_VIEW link asks for; anything unrecognised opens the home feed, as the app does. */
    fun parse(link: String?): YouTubeTarget {
        if (link.isNullOrBlank()) return YouTubeTarget.Home
        val u = LinkUri.parse(link)
        if (u.scheme == "vnd.youtube") {
            val id = u.rawPath.trim('/').ifEmpty { u.query("v").orEmpty() }
            return if (id.isNotEmpty()) YouTubeTarget.Watch(id) else YouTubeTarget.Home
        }
        if (u.scheme !in WEB) return YouTubeTarget.Home
        if (u.host == "youtu.be") {
            return u.pathSegments.firstOrNull()?.let { YouTubeTarget.Watch(it) } ?: YouTubeTarget.Home
        }
        if (u.host !in HOSTS) return YouTubeTarget.Home
        val segs = u.pathSegments
        val first = segs.firstOrNull().orEmpty()
        return when {
            first == "results" -> (u.query("search_query") ?: u.query("q"))?.trim()?.takeIf { it.isNotEmpty() }
                ?.let { YouTubeTarget.Search(it) } ?: YouTubeTarget.Home
            first.startsWith("@") && first.length > 1 -> YouTubeTarget.Channel(first.substring(1))
            first in setOf("c", "user", "channel") && segs.size > 1 -> YouTubeTarget.Channel(segs[1])
            first == "watch" -> u.query("v")?.takeIf { it.isNotEmpty() }?.let { YouTubeTarget.Watch(it) } ?: YouTubeTarget.Home
            first in setOf("shorts", "live", "embed") && segs.size > 1 -> YouTubeTarget.Watch(segs[1])
            else -> YouTubeTarget.Home
        }
    }

    /** ACTION_SEARCH carries the text in SearchManager.QUERY ("query"). */
    fun fromSearch(query: String?): YouTubeTarget =
        query?.trim()?.takeIf { it.isNotEmpty() }?.let { YouTubeTarget.Search(it) } ?: YouTubeTarget.Home
}

sealed interface SwiggyTarget {
    data class Search(val query: String) : SwiggyTarget
    data object Home : SwiggyTarget
}

object SwiggyLinks {
    private val HOSTS = setOf("swiggy.com", "www.swiggy.com")

    fun parse(link: String?): SwiggyTarget {
        if (link.isNullOrBlank()) return SwiggyTarget.Home
        val u = LinkUri.parse(link)
        val q = when {
            u.scheme in WEB && u.host in HOSTS && u.pathSegments.firstOrNull() == "search" -> u.query("query") ?: u.query("q")
            u.scheme == "swiggy" -> u.query("query") ?: u.query("q")
            else -> null
        }
        return q?.trim()?.takeIf { it.isNotEmpty() }?.let { SwiggyTarget.Search(it) } ?: SwiggyTarget.Home
    }
}

sealed interface SpotifyTarget {
    data class Search(val query: String) : SpotifyTarget
    /** A track, artist, album or playlist page: [kind] is the path word, [id] the Spotify id. */
    data class Item(val kind: String, val id: String) : SpotifyTarget
    data object Home : SpotifyTarget
}

object SpotifyLinks {
    private val KINDS = setOf("track", "artist", "album", "playlist", "show", "episode")

    fun parse(link: String?): SpotifyTarget {
        if (link.isNullOrBlank()) return SpotifyTarget.Home
        val u = LinkUri.parse(link)
        if (u.scheme == "spotify") {
            // spotify:search:query words  /  spotify:track:<id>
            val parts = u.rawPath.split(':', limit = 2)
            val kind = parts.getOrNull(0).orEmpty()
            val rest = LinkUri.decode(parts.getOrNull(1).orEmpty(), plusAsSpace = true).trim()
            return when {
                kind == "search" && rest.isNotEmpty() -> SpotifyTarget.Search(rest)
                kind in KINDS && rest.isNotEmpty() -> SpotifyTarget.Item(kind, rest)
                else -> SpotifyTarget.Home
            }
        }
        if (u.scheme !in WEB || u.host != "open.spotify.com") return SpotifyTarget.Home
        val segs = u.pathSegments.dropWhile { it.startsWith("intl-") }
        val kind = segs.firstOrNull().orEmpty()
        return when {
            kind == "search" && segs.size > 1 -> SpotifyTarget.Search(segs.drop(1).joinToString("/").trim())
            kind in KINDS && segs.size > 1 -> SpotifyTarget.Item(kind, segs[1])
            else -> SpotifyTarget.Home
        }
    }
}

sealed interface MapsTarget {
    /** Turn-by-turn navigation. [mode] is the google.navigation travel mode letter ("d", "w", "b", "l") or null. */
    data class Navigate(val destination: String, val mode: String?) : MapsTarget
    data class Search(val query: String) : MapsTarget
    data class Point(val lat: Double, val lng: Double) : MapsTarget
    data object Home : MapsTarget
}

object MapsLinks {
    private val COORDS = Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)")

    fun parse(link: String?): MapsTarget {
        if (link.isNullOrBlank()) return MapsTarget.Home
        val u = LinkUri.parse(link)
        return when (u.scheme) {
            // google.navigation:q=Chennai+Central&mode=d is opaque: its "path" is the query string.
            "google.navigation" -> {
                val params = LinkUri.parseQuery(listOfNotNull(u.rawPath, u.rawQuery).joinToString("&"))
                val dest = params.firstOrNull { it.first == "q" }?.second ?: params.firstOrNull { it.first == "ll" }?.second
                val mode = params.firstOrNull { it.first == "mode" }?.second?.takeIf { it.isNotEmpty() }
                dest?.trim()?.takeIf { it.isNotEmpty() }?.let { MapsTarget.Navigate(it, mode) } ?: MapsTarget.Home
            }
            "geo" -> {
                val q = u.query("q")?.trim()
                when {
                    !q.isNullOrEmpty() -> MapsTarget.Search(q)
                    else -> COORDS.find(u.rawPath)?.let { m ->
                        val lat = m.groupValues[1].toDouble()
                        val lng = m.groupValues[2].toDouble()
                        if (lat == 0.0 && lng == 0.0) MapsTarget.Home else MapsTarget.Point(lat, lng)
                    } ?: MapsTarget.Home
                }
            }
            "http", "https" -> parseWeb(u)
            else -> MapsTarget.Home
        }
    }

    private fun parseWeb(u: LinkUri): MapsTarget {
        val google = u.host == "maps.google.com" || u.host == "www.google.com" || u.host == "google.com" ||
            u.host == "maps.app.goo.gl"
        if (!google) return MapsTarget.Home
        val segs = u.pathSegments
        val mapsPath = if (u.host == "maps.google.com") segs else segs.drop(1).takeIf { segs.firstOrNull() == "maps" } ?: return MapsTarget.Home
        val dest = u.query("destination") ?: u.query("daddr")
        if (!dest.isNullOrBlank() || mapsPath.firstOrNull() == "dir") {
            return dest?.trim()?.takeIf { it.isNotEmpty() }?.let { MapsTarget.Navigate(it, u.query("travelmode")) } ?: MapsTarget.Home
        }
        val q = u.query("query") ?: u.query("q")
        if (!q.isNullOrBlank()) return MapsTarget.Search(q.trim())
        if (mapsPath.size >= 2 && (mapsPath[0] == "place" || mapsPath[0] == "search")) return MapsTarget.Search(mapsPath[1].replace('+', ' '))
        return MapsTarget.Home
    }
}

sealed interface InstagramTarget {
    data class Profile(val handle: String) : InstagramTarget
    data object Home : InstagramTarget
}

object InstagramLinks {
    private val HOSTS = setOf("instagram.com", "www.instagram.com")
    private val NOT_PROFILES = setOf("p", "reel", "reels", "explore", "stories", "accounts", "direct", "tv")
    private val HANDLE = Regex("[A-Za-z0-9._]{1,30}")

    fun parse(link: String?): InstagramTarget {
        if (link.isNullOrBlank()) return InstagramTarget.Home
        val u = LinkUri.parse(link)
        val handle = when {
            u.scheme == "instagram" && u.host == "user" -> u.query("username")
            u.scheme in WEB && u.host in HOSTS -> u.pathSegments.firstOrNull()?.takeIf { it !in NOT_PROFILES }
            else -> null
        }
        return handle?.takeIf { HANDLE.matches(it) }?.let { InstagramTarget.Profile(it) } ?: InstagramTarget.Home
    }
}
