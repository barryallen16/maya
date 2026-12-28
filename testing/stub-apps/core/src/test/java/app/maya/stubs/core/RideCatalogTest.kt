package app.maya.stubs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Rapido stub's places, fares and labels: deterministic, so scenarios can assert exact values. */
class RideCatalogTest {
    private val here = RideCatalog.CURRENT_LOCATION
    private val cmbt = RideCatalog.byName("Koyambedu CMBT Metro")

    @Test fun categoriesAreInTheAppsOrderWithItsLabels() {
        assertEquals(listOf("Bike", "Bike Lite", "Auto", "Cab Economy", "Cab Premium"), Vehicle.entries.map { it.label })
        assertEquals(listOf(1, 1, 3, 4, 4), Vehicle.entries.map { it.capacity })
        assertEquals("FASTEST", Vehicle.BIKE.badge)
        assertEquals("Affordable car rides", Vehicle.CAB_ECONOMY.tagline)
        // The listing's screenshot books Cab Economy with "Book Cab".
        assertEquals("Cab", Vehicle.CAB_ECONOMY.bookLabel)
        assertEquals("Cab", Vehicle.CAB_PREMIUM.bookLabel)
        assertEquals(Vehicle.CAB_ECONOMY, Vehicle.from("cab"))
        assertEquals(Vehicle.BIKE_LITE, Vehicle.from("BIKE_LITE"))
        assertEquals(Vehicle.AUTO, Vehicle.from(" Auto "))
        assertNull(Vehicle.from("parcel"))
    }

    @Test fun faresFollowTheDistanceAndRepeat() {
        assertEquals(4.0, RideCatalog.distanceKm(here, cmbt), 0.0)
        assertEquals(11.8, RideCatalog.distanceKm(here, RideCatalog.byName("Chennai Airport")), 0.0)
        val q = RideCatalog.quotes(here, cmbt, surge = false)
        assertEquals(q, RideCatalog.quotes(here, cmbt, surge = false))
        assertEquals(listOf(44, 35, 82, 122, 162), q.map { it.fare })
        // Bike shows a struck-through pre-discount fare, as in the listing (₹38 next to ₹48).
        assertEquals(listOf(55, null, null, null, null), q.map { it.strikeFare })
        assertEquals("₹44", q[0].fareText)
        assertEquals("₹55", q[0].strikeText)
        assertEquals("2 min away • Drop 6:27 pm", q[0].etaDropText)
        assertEquals("5 min away", q[3].etaText)
    }

    @Test fun surgeAndCoupon() {
        val surge = RideCatalog.quotes(here, cmbt, surge = true)
        assertEquals(listOf(66, 53, 123, 183, 243), surge.map { it.fare })
        assertEquals(83, surge[0].strikeFare)
        val free = RideCatalog.quotes(here, cmbt, surge = false, coupon = "FREERIDE")
        assertEquals(Vehicle.entries.map { it.baseFare }, free.map { it.fare })
        assertEquals(listOf(44, 35, 82, 122, 162), free.map { it.strikeFare })
        assertEquals("FREERIDE", RideCatalog.coupon(" freeride ")?.code)
        assertNull(RideCatalog.coupon("AUTO50"))
    }

    @Test fun suggestionsStartAtThreeCharactersAndRankNamesFirst() {
        assertTrue(RideCatalog.suggestions("ko").isEmpty())
        assertEquals(listOf("Koyambedu CMBT Metro"), RideCatalog.suggestions("koya").map { it.name })
        assertEquals(listOf("Koyambedu CMBT Metro"), RideCatalog.suggestions("KOYAMBEDU").map { it.name })
        assertEquals("Chennai Airport", RideCatalog.suggestions("airport").first().name)
        assertEquals("T Nagar", RideCatalog.suggestions("tnagar").first().name)
        assertEquals(listOf("Home"), RideCatalog.suggestions("home", includeSaved = true).map { it.name })
    }

    @Test fun similarPlacesComeFirstWhenSwitchedOn() {
        assertEquals(listOf("Koyambedu Market", "Koyambedu CMBT Metro"), RideCatalog.suggestions("koya", similar = true).map { it.name })
        assertEquals(listOf("Chennai Central Suburban", "Chennai Central"), RideCatalog.suggestions("central", similar = true).map { it.name })
        assertFalse(RideCatalog.suggestions("koya").any { it.name == "Koyambedu Market" })
    }

    @Test fun unknownPlacesAreMadeFromTheQueryAndResolveAgain() {
        val made = RideCatalog.suggestions("perungudi")
        assertEquals(listOf("Perungudi", "Perungudi Bus Stop"), made.map { it.name })
        assertEquals("Perungudi, Chennai, Tamil Nadu", made[0].address)
        assertEquals(made[1], RideCatalog.byName("Perungudi Bus Stop"))
        assertEquals(RideCatalog.HOME, RideCatalog.byName("home"))
    }

    @Test fun samePlaceAndClock() {
        assertTrue(RideCatalog.samePlace(RideCatalog.WORK, RideCatalog.byName("Tidel Park")))
        assertFalse(RideCatalog.samePlace(here, RideCatalog.HOME))
        assertEquals("6:15 pm", RideCatalog.clock(RideCatalog.CLOCK_MINUTES))
        assertEquals("12:00 am", RideCatalog.clock(0))
        assertEquals("12:05 pm", RideCatalog.clock(12 * 60 + 5))
    }

    @Test fun captainsAndPin() {
        assertEquals(Vehicle.entries.size, Vehicle.entries.map { RideCatalog.captain(it).vehicleNumber }.toSet().size)
        assertEquals("Ramesh K", RideCatalog.captain(Vehicle.BIKE).name)
        assertTrue(RideCatalog.RIDE_PIN.length == 4 && RideCatalog.RIDE_PIN.all { it.isDigit() })
    }
}
