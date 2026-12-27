package app.maya.stubs.core

import java.util.Locale

/**
 * Deterministic fake content: the same query always gives the same results, so a scenario can
 * assert on the exact title Maya chose. Titles reuse the query words, which is what makes the
 * screen agent's "tap the matching result" decision meaningful.
 */
object Catalog {
    fun titleCase(text: String): String = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ") { w ->
        w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    /** A stable, URL-safe id for an item, like the 11-character ids YouTube uses. */
    fun stableId(prefix: String, vararg parts: Any): String {
        var h = 1125899906842597L
        for (c in parts.joinToString("|")) h = 31 * h + c.code
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder(prefix)
        var v = h
        repeat(11 - prefix.length.coerceAtMost(10)) {
            sb.append(alphabet[(v and 63).toInt()])
            v = v ushr 6
        }
        return sb.toString()
    }
}

data class Video(
    val id: String,
    val title: String,
    val channel: String,
    val seconds: Int,
    val views: Long,
    val age: String,
) {
    /** The label YouTube gives a result row; the screen agent reads this, not the visible text. */
    val contentDescription: String
        get() = "$title - ${YouTubeCatalog.spokenDuration(seconds)} - Go to channel - $channel - " +
            "${YouTubeCatalog.compactCount(views)} views - $age - play video"
}

object YouTubeCatalog {
    private val TITLES = listOf(
        "%s - Official Video",
        "%s | Full Video Song",
        "Best of %s | Jukebox",
        "%s Live Performance",
        "%s - Lyric Video",
        "%s | Behind the Scenes",
    )
    private val CHANNELS = listOf("Sona Music Studio", "Melody Junction", "Chennai Beats", "Kaveri Records", "Daily Tunes India", "Open Stage")
    private val SECONDS = listOf(242, 315, 3725, 189, 601, 75)
    private val VIEWS = listOf(1_000_000L, 23_400_000L, 870_000L, 5_600_000L, 12_000L, 450L)
    private val AGES = listOf("2 years ago", "8 months ago", "5 years ago", "3 weeks ago", "1 day ago", "6 hours ago")

    fun results(query: String, count: Int = 5): List<Video> {
        val q = Catalog.titleCase(query).ifEmpty { "Trending" }
        return (0 until count.coerceIn(1, TITLES.size)).map { i ->
            Video(
                id = Catalog.stableId("", "yt", q.lowercase(), i),
                title = TITLES[i].format(q),
                channel = CHANNELS[i],
                seconds = SECONDS[i],
                views = VIEWS[i],
                age = AGES[i],
            )
        }
    }

    /** "4 minutes, 2 seconds", "1 hour, 2 minutes, 5 seconds", as YouTube speaks durations. */
    fun spokenDuration(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        val parts = ArrayList<String>(3)
        if (h > 0) parts.add(unit(h, "hour"))
        if (m > 0) parts.add(unit(m, "minute"))
        if (s > 0 || parts.isEmpty()) parts.add(unit(s, "second"))
        return parts.joinToString(", ")
    }

    /** "4:02" or "1:02:05", as shown on the thumbnail. */
    fun clockDuration(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s) else String.format(Locale.ROOT, "%d:%02d", m, s)
    }

    /** "1M", "23M", "870K", "5.6M", "12K", "450". */
    fun compactCount(n: Long): String {
        fun fmt(v: Double, suffix: String): String {
            val rounded = if (v < 10) Math.round(v * 10) / 10.0 else Math.round(v).toDouble()
            val text = if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
            return text + suffix
        }
        return when {
            n >= 1_000_000_000L -> fmt(n / 1e9, "B")
            n >= 1_000_000L -> fmt(n / 1e6, "M")
            n >= 1_000L -> fmt(n / 1e3, "K")
            else -> n.toString()
        }
    }

    private fun unit(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
}

data class Dish(val id: String, val name: String, val price: Int, val veg: Boolean)

data class Restaurant(
    val id: String,
    val name: String,
    val cuisine: String,
    val rating: Double,
    val minutes: Int,
    val priceForTwo: Int,
    val dishes: List<Dish>,
) {
    val contentDescription: String
        get() = "$name, $rating stars, $minutes-${minutes + 5} mins, $cuisine, ₹$priceForTwo for two"
}

object SwiggyCatalog {
    private val NAMES = listOf("%s Point", "Annapoorna Mess", "Spice Route Kitchen", "Madras Meals Co.")
    private val CUISINES = listOf("South Indian, Biryani", "South Indian", "North Indian, Chinese", "Meals, Chettinad")
    private val RATINGS = listOf(4.3, 4.5, 4.1, 3.9)
    private val MINUTES = listOf(30, 25, 40, 35)
    private val PRICES = listOf(350, 250, 400, 300)

    fun results(query: String): List<Restaurant> {
        val q = Catalog.titleCase(query).ifEmpty { "Popular" }
        return NAMES.indices.map { i ->
            val name = NAMES[i].format(q)
            Restaurant(
                id = Catalog.stableId("", "sw", q.lowercase(), i),
                name = name,
                cuisine = CUISINES[i],
                rating = RATINGS[i],
                minutes = MINUTES[i],
                priceForTwo = PRICES[i],
                dishes = listOf(
                    Dish(Catalog.stableId("", "d", name, 0), q, 180 + 20 * i, veg = i % 2 == 1),
                    Dish(Catalog.stableId("", "d", name, 1), "$q Combo", 260 + 20 * i, veg = i % 2 == 1),
                    Dish(Catalog.stableId("", "d", name, 2), "Masala Dosa", 90, veg = true),
                ),
            )
        }
    }
}

data class Track(val id: String, val title: String, val artist: String, val seconds: Int) {
    val subtitle: String get() = "Song • $artist"
}

object SpotifyCatalog {
    private val TITLES = listOf("%s", "%s (Lofi Version)", "%s - Live", "Best of %s")
    private val ARTISTS = listOf("Studio Collective", "The Monsoon Band", "Nila Strings", "Harbour Lights")
    private val SECONDS = listOf(215, 188, 274, 3600)

    fun results(query: String): List<Track> {
        val q = Catalog.titleCase(query).ifEmpty { "Daily Mix" }
        return TITLES.indices.map { i ->
            Track(Catalog.stableId("", "sp", q.lowercase(), i), TITLES[i].format(q), ARTISTS[i], SECONDS[i])
        }
    }
}

data class Place(val name: String, val address: String, val km: Double) {
    val minutes: Int get() = (km * 2.2).toInt().coerceAtLeast(3)
}

object MapsCatalog {
    fun results(query: String): List<Place> {
        val q = Catalog.titleCase(query).ifEmpty { "Nearby" }
        return listOf(
            Place(q, "Main Road", 4.2),
            Place("$q Bus Stand", "Bus Stand Road", 6.8),
            Place("$q Railway Station", "Station Road", 9.5),
        )
    }

    /** A deterministic route estimate for a destination. */
    fun route(destination: String): Place {
        val km = 3.0 + (destination.lowercase().sumOf { it.code } % 220) / 10.0
        return Place(destination, "Route via the fastest roads", Math.round(km * 10) / 10.0)
    }
}
