package app.maya.stubs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Chennai One stub's stations, CMRL fares and Journey Planner routes. */
class TransitCatalogTest {
    private fun s(name: String) = MetroCatalog.byName(name)!!

    @Test fun networkHasBothLinesAndTwoInterchanges() {
        assertEquals(41, MetroCatalog.STATIONS.size)
        assertEquals(26, MetroCatalog.STATIONS.count { MetroLine.BLUE in it.lines })
        assertEquals(17, MetroCatalog.STATIONS.count { MetroLine.GREEN in it.lines })
        assertEquals(listOf(MetroCatalog.CENTRAL, MetroCatalog.ALANDUR), MetroCatalog.STATIONS.filter { it.lines.size == 2 }.map { it.name })
        assertEquals("Wimco Nagar Depot", MetroCatalog.STATIONS.first().name)
        assertEquals("Chennai Central · Blue Line · Green Line", s("Chennai Central").subtitle)
        assertEquals("Green Line", s("Koyambedu").subtitle)
        for (n in listOf("Koyambedu", "CMBT", "Alandur", "Guindy", "Vadapalani", "Arumbakkam", "Ashok Nagar", "Egmore", "Central")) {
            assertTrue(n, MetroCatalog.search(n).isNotEmpty())
        }
    }

    @Test fun searchRanksNamesThenAliases() {
        assertEquals(listOf("Koyambedu", MetroCatalog.CMBT), MetroCatalog.search("koyambedu").map { it.name })
        assertEquals(MetroCatalog.CENTRAL, MetroCatalog.search("central").first().name)
        assertEquals(listOf("Little Mount", "St. Thomas Mount"), MetroCatalog.search("mount").map { it.name })
        assertEquals(MetroCatalog.AIRPORT, MetroCatalog.search("airport").first().name)
        assertEquals(MetroCatalog.STATIONS, MetroCatalog.search(" "))
        assertEquals(s("Guindy"), MetroCatalog.strongMatch("guindy"))
        // A loose word match (T Nagar ~ Anna Nagar Tower) is not a station the user named.
        assertNull(MetroCatalog.strongMatch("T Nagar"))
    }

    @Test fun distancesChangeLinesAtTheNearestInterchange() {
        assertEquals(11.0, MetroCatalog.distanceKm(s("Koyambedu"), s("Chennai Central")), 0.0)
        assertEquals(10.2, MetroCatalog.distanceKm(s("Koyambedu"), s("Guindy")), 0.0)
        assertEquals("Green Line, change at Alandur for Blue Line", MetroCatalog.lineSummary(s("Koyambedu"), s("Guindy")))
        assertEquals("Green Line", MetroCatalog.lineSummary(s("Chennai Central"), s("Koyambedu")))
        assertEquals(0.0, MetroCatalog.distanceKm(s("Egmore"), s("Egmore")), 0.0)
    }

    @Test fun faresUseCmrlSlabsReturnAndPassengers() {
        assertEquals(listOf(10, 20, 20, 30, 30, 40, 40, 50), listOf(2.0, 2.1, 5.0, 5.1, 12.0, 12.1, 21.0, 21.1).map { MetroCatalog.farePerPerson(it) })
        val f = MetroCatalog.fare(s("Koyambedu"), s("Chennai Central"), returnJourney = true, passengers = 2)
        assertEquals(30, f.perPerson)
        assertEquals(120, f.total)
        assertEquals(6, MetroCatalog.fare(s("Koyambedu"), s("Chennai Central"), false, 9).passengers)
        assertEquals(40, MetroCatalog.fare(s("Koyambedu"), s("Chennai Airport"), false, 1).total)
    }

    @Test fun routesLookLikeRouteOptionsAndRepeat() {
        val r = JourneyPlanner.routes("Kodambakkam", "Koyambedu")
        assertEquals(r, JourneyPlanner.routes("Kodambakkam", "Koyambedu"))
        assertEquals(listOf("EARLIEST", "AFFORDABLE", "HYBRID"), r.map { it.tag })
        assertEquals("4.6km Trip", r[0].title)
        assertEquals("Starting in 5 mins", r[0].startText)
        assertEquals(listOf("Walk 960m", "Metro ₹20"), r[0].legs.map { it.text })
        assertEquals(listOf("Walk 350m", "49 ₹10", "Walk 450m"), r[1].legs.map { it.text })
        assertEquals("Bus + Metro", r[2].modes)
        assertTrue(r[0].minutes < r[2].minutes)
        assertTrue(r[1].fare <= r.minOf { it.fare })
        assertEquals(1, r[2].transfers)
        assertEquals(800, r[1].walkMeters)
    }

    @Test fun routesNeedTwoDifferentPlaces() {
        assertTrue(JourneyPlanner.routes("Guindy", "Guindy").isEmpty())
        assertTrue(JourneyPlanner.routes("", "Guindy").isEmpty())
        assertEquals("20km Trip", JourneyRoute(20.0, "HYBRID", 8, 60, 85, emptyList(), "a", "b").title)
    }
}
