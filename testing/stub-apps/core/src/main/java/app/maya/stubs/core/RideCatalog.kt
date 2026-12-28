package app.maya.stubs.core

import java.util.Locale
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** A pickup or drop point. [aliases] are extra search words that are never shown. */
data class RidePlace(val name: String, val address: String, val lat: Double, val lng: Double, val aliases: String = "")

/**
 * Rapido's ride categories in the order the app lists them. [capacity] is the seat count shown
 * next to the name, [badge] the tag ("FASTEST"), [tagline] the line the selected row shows, and
 * [bookLabel] what the book button says ("Book Cab" for both cab categories). From the Play Store
 * listing's ride-selection screenshot; Bike Lite's place and tagline are a guess.
 */
enum class Vehicle(
    val label: String,
    val capacity: Int,
    val badge: String?,
    val tagline: String,
    val bookLabel: String,
    val baseFare: Int,
    val perKm: Double,
    val etaMinutes: Int,
    val kmPerHour: Int,
    val isCab: Boolean,
    /** Shown with the pre-discount fare struck through, as Bike is in the listing screenshot. */
    val discounted: Boolean,
) {
    BIKE("Bike", 1, "FASTEST", "Beat the traffic", "Bike", 20, 6.0, 2, 24, false, true),
    BIKE_LITE("Bike Lite", 1, null, "Budget-friendly bike rides", "Bike Lite", 15, 5.0, 4, 22, false, false),
    AUTO("Auto", 3, null, "Comfortable auto rides", "Auto", 30, 13.0, 3, 20, false, false),
    CAB_ECONOMY("Cab Economy", 4, null, "Affordable car rides", "Cab", 50, 18.0, 5, 22, true, false),
    CAB_PREMIUM("Cab Premium", 4, null, "Comfortable sedans and extra space", "Cab", 70, 23.0, 7, 22, true, false);

    companion object {
        /** "bike", "Auto", "cab", "cab premium", "BIKE_LITE": the vehicle a label or a home tile names. */
        fun from(text: String?): Vehicle? {
            val t = text?.trim()?.lowercase(Locale.ROOT)?.replace('_', ' ') ?: return null
            return entries.firstOrNull { it.label.lowercase(Locale.ROOT) == t } ?: if (t == "cab") CAB_ECONOMY else null
        }
    }
}

/**
 * One ride option. [fare] is what the row shows in whole rupees; [strikeFare] the pre-discount
 * fare shown struck through next to it, or null.
 */
data class RideQuote(val vehicle: Vehicle, val fare: Int, val strikeFare: Int?, val etaMinutes: Int, val tripMinutes: Int, val dropTime: String) {
    val fareText: String get() = "₹$fare"
    val strikeText: String? get() = strikeFare?.let { "₹$it" }
    /** "2 min away", as the app writes it for any number of minutes. */
    val etaText: String get() = "$etaMinutes min away"
    val dropText: String get() = "Drop $dropTime"
    val etaDropText: String get() = "$etaText • $dropText"
}

data class Captain(val name: String, val vehicleNumber: String, val model: String, val rating: Double)

/** A coupon on the Offers sheet. */
data class Coupon(val code: String, val title: String, val terms: String)

/**
 * Deterministic fake Rapido content for Chennai: places with fixed coordinates, fares from the
 * distance between them, one captain per category and a static ride PIN (Rapido shows the same
 * PIN on every ride). The same pickup and drop always give the same fares, ETAs and drop times,
 * so scenarios can assert on them and the screen text (and Maya's prompts) repeat exactly.
 */
object RideCatalog {
    val CURRENT_LOCATION = RidePlace("Current location", "18, Arcot Road, Kodambakkam, Chennai 600024", 13.0521, 80.2255)
    val HOME = RidePlace("Home", "7, Luz Church Road, Mylapore, Chennai 600004", 13.0368, 80.2676)
    val WORK = RidePlace("Work", "Tidel Park, Rajiv Gandhi Salai, Taramani, Chennai 600113", 12.9893, 80.2483)
    val SAVED: List<RidePlace> = listOf(HOME, WORK)

    val PLACES: List<RidePlace> = listOf(
        RidePlace("Koyambedu CMBT Metro", "Jawaharlal Nehru Salai, Koyambedu, Chennai 600107", 13.0694, 80.2048, "cmbt metro koyambedu bus stand mofussil bus terminus"),
        RidePlace("Chennai Central", "Kannappar Thidal, Periyamet, Chennai 600003", 13.0827, 80.2757, "central railway station mgr central puratchi thalaivar dr m g ramachandran"),
        RidePlace("Chennai Airport", "Chennai International Airport, Meenambakkam, Chennai 600027", 12.9941, 80.1709, "airport terminal maa"),
        RidePlace("Phoenix Marketcity", "142, Velachery Main Road, Velachery, Chennai 600042", 12.9916, 80.2167, "phoenix mall palladium"),
        RidePlace("T Nagar", "Thyagaraya Nagar, Chennai, Tamil Nadu 600017", 13.0418, 80.2341, "tnagar pondy bazaar ranganathan street"),
        RidePlace("Marina Beach", "Kamarajar Salai, Triplicane, Chennai 600005", 13.0500, 80.2824, "marina lighthouse"),
        RidePlace("Guindy", "Guindy, Chennai, Tamil Nadu 600032", 13.0067, 80.2206, "guindy station"),
        RidePlace("Tidel Park", "Rajiv Gandhi Salai, Taramani, Chennai 600113", 12.9893, 80.2483, "omr it park"),
        RidePlace("Vadapalani", "Vadapalani, Chennai, Tamil Nadu 600026", 13.0500, 80.2121, "vadapalani murugan temple forum mall"),
        RidePlace("Anna Nagar Tower Park", "2nd Avenue, Anna Nagar, Chennai 600040", 13.0878, 80.2101, "anna nagar tower"),
        RidePlace("Egmore Railway Station", "Gandhi Irwin Road, Egmore, Chennai 600008", 13.0779, 80.2611, "egmore station"),
        RidePlace("Express Avenue Mall", "Whites Road, Royapettah, Chennai 600014", 13.0587, 80.2641, "ea mall"),
        RidePlace("Velachery", "Velachery, Chennai, Tamil Nadu 600042", 12.9815, 80.2180),
        RidePlace("Tambaram", "Tambaram, Chennai, Tamil Nadu 600045", 12.9249, 80.1000, "tambaram station"),
        RidePlace("Besant Nagar Beach", "Elliot's Beach Road, Besant Nagar, Chennai 600090", 12.9988, 80.2718, "elliots beach bessie"),
        RidePlace("Kapaleeshwarar Temple", "Kapaleeshwarar Sannidhi Street, Mylapore, Chennai 600004", 13.0337, 80.2697, "mylapore temple"),
        RidePlace("Sholinganallur", "Old Mahabalipuram Road, Sholinganallur, Chennai 600119", 12.9010, 80.2279, "omr"),
    )

    /**
     * Places whose names look like catalog places (the `similar_places` switch). They are listed
     * before the place they resemble, so an agent has to read the name and address to pick right.
     */
    val SIMILAR: List<RidePlace> = listOf(
        RidePlace("Koyambedu Market", "Koyambedu Wholesale Market Complex, Koyambedu, Chennai 600107", 13.0732, 80.1953, "koyambedu bus stand"),
        RidePlace("Chennai Central Suburban", "Moore Market Complex, Park Town, Chennai 600003", 13.0819, 80.2735, "central station"),
        RidePlace("Phoenix Mall Parking", "Velachery Main Road, Velachery, Chennai 600042", 12.9921, 80.2161, "phoenix"),
        RidePlace("T Nagar Bus Terminus", "Thyagaraya Road, T Nagar, Chennai 600017", 13.0389, 80.2303, "tnagar bus stand"),
        RidePlace("Guindy National Park", "Sardar Patel Road, Guindy, Chennai 600022", 13.0045, 80.2357),
    )

    /** The home screen's recent places, newest first. */
    val RECENT: List<RidePlace> = listOf(PLACES[0], PLACES[1], PLACES[3])

    /** The static four-digit ride PIN the captain asks for ("No more juggling OTPs", Play Store listing). */
    const val RIDE_PIN = "4821"

    val COUPONS: List<Coupon> = listOf(
        Coupon("FREERIDE", "First ride free*", "*Users must pay minimum base fare. T&C Apply"),
    )

    /** Autocomplete starts at this many characters. */
    const val MIN_QUERY = 3

    /** Drop times are computed from this fixed time of day, so the screen text never changes. */
    const val CLOCK_MINUTES = 18 * 60 + 15

    private const val ROAD_FACTOR = 1.35
    private val CAPTAINS = mapOf(
        Vehicle.BIKE to Captain("Ramesh K", "TN 09 BX 4521", "Hero Splendor Plus", 4.8),
        Vehicle.BIKE_LITE to Captain("Karthik M", "TN 12 EV 3307", "Ather Rizta", 4.7),
        Vehicle.AUTO to Captain("Murugan S", "TN 02 AJ 7734", "Bajaj RE Auto", 4.7),
        Vehicle.CAB_ECONOMY to Captain("Senthil Kumar", "TN 07 CB 1290", "Maruti Suzuki Dzire", 4.9),
        Vehicle.CAB_PREMIUM to Captain("Arjun R", "TN 10 BZ 8866", "Toyota Innova Crysta", 4.9),
    )

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /**
     * Suggestions for what was typed: places whose name, address or aliases contain every word of
     * the query as a word start (or the query with spaces removed), best matches first. With
     * [similar], look-alike places are searched too and win ties. A query of at least [MIN_QUERY]
     * characters that matches nothing gets two places made from the query itself, as map search
     * finds some place for almost anything.
     */
    fun suggestions(query: String, limit: Int = 6, includeSaved: Boolean = false, similar: Boolean = false): List<RidePlace> {
        val q = normalize(query)
        if (q.length < MIN_QUERY) return emptyList()
        val pool = (if (includeSaved) SAVED else emptyList()) + (if (similar) SIMILAR else emptyList()) + PLACES
        val ranked = pool.mapIndexedNotNull { i, p -> rank(p, q)?.let { Triple(it, i, p) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.third }
        if (ranked.isNotEmpty()) return ranked.take(limit)
        val name = Catalog.titleCase(query)
        return listOf(synthetic(name), synthetic("$name Bus Stop"))
    }

    private fun rank(p: RidePlace, q: String): Int? {
        val name = normalize(p.name)
        val nameWords = name.split(' ')
        val all = normalize(p.name + " " + p.address + " " + p.aliases)
        val words = all.split(' ')
        val tokens = q.split(' ')
        return when {
            name == q -> 0
            name.startsWith(q) -> 1
            tokens.all { t -> nameWords.any { it.startsWith(t) } } -> 2
            tokens.all { t -> words.any { it.startsWith(t) } } -> 3
            all.replace(" ", "").contains(q.replace(" ", "")) -> 4
            else -> null
        }
    }

    /** A place for any name: a catalog, look-alike or saved place, the current location, or one made up from the name. */
    fun byName(name: String): RidePlace =
        (listOf(CURRENT_LOCATION) + SAVED + PLACES + SIMILAR).firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } ?: synthetic(name.trim())

    /** A made-up place somewhere in Chennai, placed by the hash of its name. */
    fun synthetic(name: String): RidePlace {
        val h = hash(name.lowercase(Locale.ROOT))
        val dLat = (Math.floorMod(h, 161L) - 80) / 1000.0
        val dLng = (Math.floorMod(h / 161, 161L) - 80) / 1000.0
        return RidePlace(name, "$name, Chennai, Tamil Nadu", 13.04 + dLat, 80.23 + dLng)
    }

    /** Road distance in km, one decimal: the straight line times a road factor, at least 1 km. */
    fun distanceKm(a: RidePlace, b: RidePlace): Double {
        val r = 6371.0
        val p1 = Math.toRadians(a.lat)
        val p2 = Math.toRadians(b.lat)
        val dp = p2 - p1
        val dl = Math.toRadians(b.lng - a.lng)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        val straight = 2 * r * asin(sqrt(h))
        return (Math.round(straight * ROAD_FACTOR * 10) / 10.0).coerceAtLeast(1.0)
    }

    /** True when pickup and drop are the same spot (Rapido refuses such a ride). */
    fun samePlace(a: RidePlace, b: RidePlace): Boolean =
        a.name.equals(b.name, ignoreCase = true) || (Math.abs(a.lat - b.lat) < 0.002 && Math.abs(a.lng - b.lng) < 0.002)

    /** The fare without offers: base plus per km, ×1.5 in a surge. */
    fun fare(vehicle: Vehicle, km: Double, surge: Boolean): Int {
        val base = vehicle.baseFare + vehicle.perKm * km
        return (if (surge) base * 1.5 else base).roundToInt()
    }

    /**
     * One option. A discounted category shows its fare with a struck-through fare 25% higher; the
     * FREERIDE coupon brings every category down to its minimum base fare, the normal fare struck.
     */
    fun quote(vehicle: Vehicle, km: Double, surge: Boolean, coupon: String? = null): RideQuote {
        val trip = ceil(km / vehicle.kmPerHour * 60).toInt().coerceAtLeast(2)
        val normal = fare(vehicle, km, surge)
        val (shown, struck) = when {
            coupon == "FREERIDE" -> vehicle.baseFare to normal
            vehicle.discounted -> normal to (normal * 1.25).roundToInt()
            else -> normal to null
        }
        return RideQuote(vehicle, shown, struck, vehicle.etaMinutes, trip, clock(CLOCK_MINUTES + vehicle.etaMinutes + trip))
    }

    /** Every option, in the order Rapido lists them. */
    fun quotes(pickup: RidePlace, drop: RidePlace, surge: Boolean, coupon: String? = null): List<RideQuote> {
        val km = distanceKm(pickup, drop)
        return Vehicle.entries.map { quote(it, km, surge, coupon) }
    }

    /** "6:42 pm" for minutes after midnight. */
    fun clock(minutesOfDay: Int): String {
        val m = Math.floorMod(minutesOfDay, 24 * 60)
        val h = m / 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return String.format(Locale.ROOT, "%d:%02d %s", h12, m % 60, if (h < 12) "am" else "pm")
    }

    fun captain(vehicle: Vehicle): Captain = CAPTAINS.getValue(vehicle)

    fun coupon(code: String): Coupon? = COUPONS.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) }

    /** The last ride, shown on the rating sheet. */
    const val LAST_RIDE = "Bike · TN 09 BX 4521 · Yesterday"
    const val LAST_CAPTAIN = "Ramesh K"

    private fun hash(s: String): Long {
        var h = 1125899906842597L
        for (c in s) h = 31 * h + c.code
        return h
    }
}
