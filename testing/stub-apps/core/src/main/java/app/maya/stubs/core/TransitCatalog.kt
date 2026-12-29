package app.maya.stubs.core

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class MetroLine(val label: String) {
    BLUE("Blue Line"),
    GREEN("Green Line"),
}

data class MetroStation(val name: String, val shortName: String, val lines: List<MetroLine>, val aliases: List<String> = emptyList()) {
    val linesLabel: String get() = lines.joinToString(" · ") { it.label }

    val subtitle: String get() = if (shortName != name) "$shortName · $linesLabel" else linesLabel
}

data class MetroFare(val km: Double, val perPerson: Int, val total: Int, val returnJourney: Boolean, val passengers: Int)

object MetroCatalog {
    const val CENTRAL = "Puratchi Thalaivar Dr. M.G. Ramachandran Central"
    const val CMBT = "Puratchi Thalaivi Dr. J. Jayalalithaa CMBT"
    const val ALANDUR = "Arignar Anna Alandur"
    const val AIRPORT = "Chennai International Airport"
    const val MAX_PASSENGERS = 6

    private val BLUE: List<Pair<String, Double>> = listOf(
        "Wimco Nagar Depot" to 0.0, "Wimco Nagar" to 0.9, "Thiruvotriyur" to 1.9, "Thiruvotriyur Theradi" to 2.9,
        "Kaladipet" to 3.9, "Tollgate" to 5.0, "New Washermanpet" to 6.0, "Tondiarpet" to 7.0,
        "Sir Theagaraya College" to 8.0, "Washermanpet" to 9.0, "Mannadi" to 10.2, "High Court" to 11.0,
        CENTRAL to 12.1, "Government Estate" to 13.3, "LIC" to 14.2, "Thousand Lights" to 15.1,
        "AG-DMS" to 16.3, "Teynampet" to 17.2, "Nandanam" to 18.4, "Saidapet" to 20.1,
        "Little Mount" to 21.3, "Guindy" to 22.6, ALANDUR to 24.2, "Nanganallur Road" to 26.2,
        "Meenambakkam" to 29.1, AIRPORT to 31.9,
    )
    private val GREEN: List<Pair<String, Double>> = listOf(
        CENTRAL to 0.0, "Egmore" to 1.8, "Nehru Park" to 2.9, "Kilpauk Medical College" to 4.1,
        "Pachaiyappa's College" to 5.1, "Shenoy Nagar" to 6.1, "Anna Nagar East" to 7.3, "Anna Nagar Tower" to 8.4,
        "Thirumangalam" to 9.7, "Koyambedu" to 11.0, CMBT to 12.1, "Arumbakkam" to 13.2,
        "Vadapalani" to 14.6, "Ashok Nagar" to 16.2, "Ekkattuthangal" to 17.6, ALANDUR to 19.6,
        "St. Thomas Mount" to 21.4,
    )
    private val INTERCHANGES = listOf(CENTRAL, ALANDUR)

    private val SHORT = mapOf(CENTRAL to "Chennai Central", CMBT to "CMBT", ALANDUR to "Alandur", AIRPORT to "Chennai Airport")
    private val ALIASES = mapOf(
        CENTRAL to listOf("central", "chennai central", "mgr central", "central metro", "central station", "central railway station"),
        CMBT to listOf("cmbt", "koyambedu bus stand", "mofussil bus terminus"),
        ALANDUR to listOf("alandur"),
        AIRPORT to listOf("airport", "meenambakkam airport"),
        "AG-DMS" to listOf("dms", "ag dms"),
        "St. Thomas Mount" to listOf("st thomas mount", "parangimalai"),
        "Pachaiyappa's College" to listOf("pachaiyappas college"),
        "Kilpauk Medical College" to listOf("kilpauk", "kmc"),
        "Ekkattuthangal" to listOf("ekkaduthangal"),
        "Egmore" to listOf("egmore station", "egmore railway station"),
        "Sir Theagaraya College" to listOf("theagaraya college", "thiyagaraya college"),
    )

    private val blueKm = BLUE.toMap()
    private val greenKm = GREEN.toMap()

    val STATIONS: List<MetroStation> = (BLUE.map { it.first } + GREEN.map { it.first }).distinct().map { name ->
        val lines = listOfNotNull(MetroLine.BLUE.takeIf { name in blueKm }, MetroLine.GREEN.takeIf { name in greenKm })
        MetroStation(name, SHORT[name] ?: name, lines, ALIASES[name].orEmpty())
    }

    fun normalize(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    fun byName(name: String): MetroStation? {
        val n = normalize(name)
        return STATIONS.firstOrNull { normalize(it.name) == n || normalize(it.shortName) == n }
    }

    fun search(query: String): List<MetroStation> {
        val q = normalize(query)
        if (q.isEmpty()) return STATIONS
        return ranked(q).map { it.second }
    }

    private fun ranked(q: String): List<Pair<Int, MetroStation>> =
        STATIONS.mapIndexedNotNull { i, s -> rank(s, q)?.let { Triple(it, i, s) } }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .map { it.first to it.third }

    private fun rank(s: MetroStation, q: String): Int? {
        val names = listOf(normalize(s.name), normalize(s.shortName))
        val aliases = s.aliases.map { normalize(it) }
        fun wordStart(text: String) = q.split(' ').all { t -> text.split(' ').any { it.startsWith(t) } }
        return when {
            q in names || q in aliases -> 0
            names.any { it.startsWith(q) } -> 1
            names.any { wordStart(it) } -> 2
            aliases.any { it.startsWith(q) || wordStart(it) } -> 3
            names.any { it.replace(" ", "").contains(q.replace(" ", "")) } -> 4
            else -> null
        }
    }

    fun strongMatch(text: String): MetroStation? {
        val q = normalize(text)
        if (q.isEmpty()) return null
        return ranked(q).firstOrNull()?.takeIf { it.first <= 1 }?.second
    }

    fun distanceKm(a: MetroStation, b: MetroStation): Double {
        if (a.name == b.name) return 0.0
        val direct = listOfNotNull(
            if (a.name in blueKm && b.name in blueKm) abs(blueKm.getValue(a.name) - blueKm.getValue(b.name)) else null,
            if (a.name in greenKm && b.name in greenKm) abs(greenKm.getValue(a.name) - greenKm.getValue(b.name)) else null,
        )
        val km = direct.minOrNull() ?: INTERCHANGES.minOf { x -> onLine(a, x) + onLine(b, x) }
        return Math.round(km * 10) / 10.0
    }

    private fun onLine(s: MetroStation, interchange: String): Double = when {
        s.name in blueKm -> abs(blueKm.getValue(s.name) - blueKm.getValue(interchange))
        else -> abs(greenKm.getValue(s.name) - greenKm.getValue(interchange))
    }

    fun interchange(a: MetroStation, b: MetroStation): String? {
        if (a.lines.any { it in b.lines }) return null
        return INTERCHANGES.minBy { x -> onLine(a, x) + onLine(b, x) }
    }

    fun lineSummary(a: MetroStation, b: MetroStation): String {
        val x = interchange(a, b) ?: return (a.lines.firstOrNull { it in b.lines } ?: a.lines.first()).label
        return "${a.lines.first().label}, change at ${SHORT[x] ?: x} for ${b.lines.first().label}"
    }

    fun farePerPerson(km: Double): Int = when {
        km <= 2.0 -> 10
        km <= 5.0 -> 20
        km <= 12.0 -> 30
        km <= 21.0 -> 40
        else -> 50
    }

    fun fare(a: MetroStation, b: MetroStation, returnJourney: Boolean, passengers: Int): MetroFare {
        val km = distanceKm(a, b)
        val per = farePerPerson(km)
        val n = passengers.coerceIn(1, MAX_PASSENGERS)
        return MetroFare(km, per, per * (if (returnJourney) 2 else 1) * n, returnJourney, n)
    }
}

data class Leg(val mode: String, val detail: String) {
    val text: String get() = "$mode $detail"
    val isWalk: Boolean get() = mode == "Walk"
}

data class JourneyRoute(
    val km: Double,
    val tag: String,
    val startsInMinutes: Int,
    val minutes: Int,
    val fare: Int,
    val legs: List<Leg>,
    val from: String,
    val to: String,
) {
    val title: String get() = (if (km == Math.floor(km)) km.toInt().toString() else km.toString()) + "km Trip"
    val startText: String get() = "Starting in $startsInMinutes mins"
    val fareText: String get() = "₹$fare"
    val transfers: Int get() = (legs.count { !it.isWalk } - 1).coerceAtLeast(0)
    val walkMeters: Int get() = legs.filter { it.isWalk }.sumOf { it.detail.removeSuffix("m").toIntOrNull() ?: 0 }
    val modes: String get() = legs.filter { !it.isWalk }.map { if (it.mode == "Metro") "Metro" else "Bus" }.distinct().joinToString(" + ")
    val summary: String get() = "$title $tag $fareText"
}

object JourneyPlanner {
    private val BUS_ROUTES = listOf("21G", "27C", "70V", "15B", "47A", "5C", "M70", "12B", "29C", "52A", "D70", "49")

    private val LANDMARKS: Map<String, Pair<String, Int>> = mapOf(
        "kodambakkam" to ("Vadapalani" to 12),
        "olympia cyberspace guindy" to ("Guindy" to 10),
        "t nagar" to ("Nandanam" to 12),
        "pondy bazaar" to ("Nandanam" to 14),
        "marina beach" to ("Government Estate" to 15),
        "express avenue" to ("Thousand Lights" to 5),
        "express avenue mall" to ("Thousand Lights" to 5),
        "phoenix marketcity" to ("Guindy" to 18),
        "velachery" to ("Guindy" to 16),
        "tidel park" to ("Guindy" to 20),
        "thiruvanmiyur" to ("Guindy" to 22),
        "anna nagar tower park" to ("Anna Nagar Tower" to 6),
        "koyambedu market" to ("Koyambedu" to 8),
        "koyambedu cmbt metro" to (MetroCatalog.CMBT to 0),
        "chennai airport" to (MetroCatalog.AIRPORT to 0),
        "mylapore" to ("AG-DMS" to 15),
        "kapaleeshwarar temple" to ("AG-DMS" to 16),
        "besant nagar beach" to ("Little Mount" to 20),
    )

    private val CITY_STATIONS = listOf(
        "Thousand Lights", "Teynampet", "Nandanam", "Saidapet", "Guindy", "Vadapalani",
        "Ashok Nagar", "Anna Nagar East", "Egmore", "Kilpauk Medical College", "Arumbakkam", "Little Mount",
    )

    data class End(val text: String, val station: MetroStation, val walkMinutes: Int) {
        val walkMeters: Int get() = walkMinutes * 80
    }

    fun resolve(text: String): End? {
        val t = text.trim()
        val n = MetroCatalog.normalize(t)
        if (n.isEmpty()) return null
        LANDMARKS[n]?.let { (name, walk) -> return End(t, MetroCatalog.byName(name)!!, walk) }
        MetroCatalog.strongMatch(t)?.let { return End(t, it, 0) }
        val h = hash(n)
        val station = MetroCatalog.byName(CITY_STATIONS[Math.floorMod(h, CITY_STATIONS.size.toLong()).toInt()])!!
        return End(t, station, 5 + Math.floorMod(h / 7, 10L).toInt())
    }

    fun routes(fromText: String, toText: String): List<JourneyRoute> {
        val from = resolve(fromText) ?: return emptyList()
        val to = resolve(toText) ?: return emptyList()
        if (from.station.name == to.station.name && from.walkMinutes == 0 && to.walkMinutes == 0) return emptyList()
        val metroKm = MetroCatalog.distanceKm(from.station, to.station).coerceAtLeast(1.0)
        val metroFare = MetroCatalog.farePerPerson(metroKm)
        val h = hash("${from.text}|${to.text}".lowercase(Locale.ROOT))
        val bus1 = BUS_ROUTES[Math.floorMod(h, BUS_ROUTES.size.toLong()).toInt()]
        val bus2 = BUS_ROUTES[Math.floorMod(h / 13, BUS_ROUTES.size.toLong()).toInt()].let { if (it == bus1) "M70" else it }
        fun walks(first: Int, last: Int, middle: List<Leg>): List<Leg> =
            listOfNotNull(Leg("Walk", "${first}m").takeIf { first > 0 }) + middle + listOfNotNull(Leg("Walk", "${last}m").takeIf { last > 0 })
        val walkMinutes = from.walkMinutes + to.walkMinutes
        val walkKm = (from.walkMeters + to.walkMeters) / 1000.0

        val earliestMinutes = 4 + (metroKm * 2.0).roundToInt() + walkMinutes
        val earliest = JourneyRoute(
            round1(metroKm + walkKm), "EARLIEST", 5, earliestMinutes, metroFare,
            walks(from.walkMeters, to.walkMeters, listOf(Leg("Metro", "₹$metroFare"))), from.text, to.text,
        )
        val busKm = round1(metroKm * 1.2 + 0.8)
        val busFare = busFare(busKm)
        val busLegs = if (busKm > 10) {
            val half = (busFare / 2).coerceAtLeast(5)
            listOf(Leg(bus1, "₹$half"), Leg(bus2, "₹${busFare - half}"))
        } else listOf(Leg(bus1, "₹$busFare"))
        val affordable = JourneyRoute(
            busKm, "AFFORDABLE", 12, 12 + (busKm * 3.0).roundToInt(), busFare,
            walks(350, 450, busLegs), from.text, to.text,
        )
        val hybrid = JourneyRoute(
            round1(metroKm + 2.5), "HYBRID", 8, earliestMinutes + 6, metroFare + 10,
            walks(300, to.walkMeters, listOf(Leg(bus1, "₹10"), Leg("Metro", "₹$metroFare"))), from.text, to.text,
        )
        return listOf(earliest, affordable, hybrid)
    }

    private fun round1(v: Double): Double = Math.round(v * 10) / 10.0

    fun busFare(km: Double): Int = when {
        km <= 3.0 -> 5
        km <= 6.0 -> 10
        km <= 10.0 -> 15
        km <= 15.0 -> 20
        else -> 25
    }

    private fun hash(s: String): Long {
        var h = 1125899906842597L
        for (c in s) h = 31 * h + c.code
        return h
    }
}
