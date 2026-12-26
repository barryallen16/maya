package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinksTest {
    private fun search(pkg: String, q: String) = DeepLinks.build(pkg, LinkAction.SEARCH, q)
    private fun entity(pkg: String, q: String) = DeepLinks.build(pkg, LinkAction.ENTITY, q)

    @Test
    fun encodesSpacesUnicodeAndReservedCharacters() {
        assertEquals("chicken%20biryani", DeepLinks.encode("chicken biryani"))
        assertEquals("a%26b%3Dc%23d%3Fe%2Ff%2Bg", DeepLinks.encode("a&b=c#d?e/f+g"))
        assertEquals("%E0%AE%AA%E0%AE%BE", DeepLinks.encode("பா"))
        assertEquals("AZaz09-._~", DeepLinks.encode("AZaz09-._~"))
    }

    @Test
    fun foodAndGrocerySearchOpenTheAppOnResults() {
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, "https://www.swiggy.com/search?query=chicken%20biryani", DeepLinks.SWIGGY),
            search(DeepLinks.SWIGGY, "  chicken   biryani "),
        )
        assertEquals("https://www.zomato.com/search?q=dosa", search(DeepLinks.ZOMATO, "dosa")!!.data)
        assertEquals("https://blinkit.com/s/?q=milk%20%26%20bread", search(DeepLinks.BLINKIT, "milk & bread")!!.data)
    }

    @Test
    fun mediaSearches() {
        assertEquals("https://open.spotify.com/search/ilaiyaraaja%20hits", search(DeepLinks.SPOTIFY, "ilaiyaraaja hits")!!.data)
        assertEquals("https://www.youtube.com/results?search_query=anirudh", search(DeepLinks.YOUTUBE, "anirudh")!!.data)
        assertEquals("https://music.youtube.com/search?q=anirudh", search(DeepLinks.YOUTUBE_MUSIC, "anirudh")!!.data)
        assertEquals("https://www.netflix.com/search?q=money%20heist", search(DeepLinks.NETFLIX, "money heist")!!.data)
        assertTrue(listOf(DeepLinks.SPOTIFY, DeepLinks.NETFLIX).all { search(it, "x")!!.packageName == it })
    }

    @Test
    fun googleAppsSearchAndNavigate() {
        assertEquals("geo:0,0?q=Marina%20Beach", search(DeepLinks.MAPS, "Marina Beach")!!.data)
        assertEquals("google.navigation:q=Marina%20Beach", entity(DeepLinks.MAPS, "Marina Beach")!!.data)
        assertEquals("market://search?q=swiggy&c=apps", search(DeepLinks.PLAY_STORE, "swiggy")!!.data)
        assertEquals("market://details?id=in.swiggy.android", entity(DeepLinks.PLAY_STORE, "in.swiggy.android")!!.data)
        assertNull(entity(DeepLinks.PLAY_STORE, "swiggy app"))
        assertEquals("https://www.google.com/search?q=weather%20chennai", search(DeepLinks.CHROME, "weather chennai")!!.data)
        val web = search(DeepLinks.GOOGLE_APP, "weather chennai")!!
        assertEquals(DeepLinks.ACTION_WEB_SEARCH, web.action)
        assertNull(web.data)
        assertEquals(mapOf("query" to "weather chennai"), web.extras)
    }

    @Test
    fun uberRideSetsDestinationFromCurrentLocation() {
        val ride = entity(DeepLinks.UBER, "Chennai Airport")!!
        assertEquals(
            "https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff%5Bformatted_address%5D=Chennai%20Airport",
            ride.data,
        )
        assertEquals(DeepLinks.UBER, ride.packageName)
        assertEquals(ride, search(DeepLinks.UBER, "Chennai Airport"))
    }

    @Test
    fun profilesAndChatsNeedAValidHandle() {
        assertEquals("https://www.instagram.com/natgeo/", entity(DeepLinks.INSTAGRAM, "@natgeo")!!.data)
        assertEquals("https://t.me/durov_bot", entity(DeepLinks.TELEGRAM, "durov_bot")!!.data)
        assertEquals("https://www.youtube.com/@MrBeast", entity(DeepLinks.YOUTUBE, "@Mr Beast")!!.data)
        assertNull(entity(DeepLinks.INSTAGRAM, "nat geo/../x"))
        assertNull(entity(DeepLinks.TELEGRAM, "abc"))
        assertNull(entity(DeepLinks.YOUTUBE, "தமிழ் channel"))
    }

    @Test
    fun emailDialerAndSmsOnlyFillTheFormIn() {
        assertEquals(
            IntentSpec(DeepLinks.ACTION_SENDTO, "mailto:ravi@example.com", DeepLinks.GMAIL),
            entity(DeepLinks.GMAIL, "ravi@example.com"),
        )
        assertNull(entity(DeepLinks.GMAIL, "ravi at example"))
        assertEquals(IntentSpec(DeepLinks.ACTION_DIAL, "tel:+919876543210"), entity(DeepLinks.DIALER, "+91 98765 43210"))
        assertEquals(IntentSpec(DeepLinks.ACTION_SENDTO, "smsto:9876543210"), entity(DeepLinks.SMS, "98765-43210"))
        assertNull(entity(DeepLinks.DIALER, "amma"))
        assertNull(entity(DeepLinks.SMS, "91+98765"))
    }

    @Test
    fun unsupportedAppsActionsAndEmptyQueriesGiveNull() {
        assertNull(search("com.example.unknown", "biryani"))
        assertNull(search(DeepLinks.INSTAGRAM, "chennai food"))
        assertNull(entity(DeepLinks.SWIGGY, "biryani"))
        assertNull(search(DeepLinks.SWIGGY, "   "))
        assertTrue(DeepLinks.supports(DeepLinks.SWIGGY, LinkAction.SEARCH))
        assertTrue(DeepLinks.SWIGGY in DeepLinks.PACKAGES)
    }

    @Test
    fun longQueriesAreCapped() {
        val spec = search(DeepLinks.SWIGGY, "a".repeat(500))!!
        assertEquals("https://www.swiggy.com/search?query=" + "a".repeat(200), spec.data)
    }

    @Test
    fun handoffAndFallbackGoalsCarryTheQuery() {
        val goal = DeepLinks.handoffGoal(LinkAction.SEARCH, "biryani", "open the first restaurant")
        assertTrue(goal.contains("search for \"biryani\" first"))
        assertTrue(goal.endsWith("Then: open the first restaurant"))
        assertEquals("Search for \"biryani\" in this app and show the results", DeepLinks.fallbackGoal(LinkAction.SEARCH, "biryani"))
        assertEquals("Find and open \"natgeo\" in this app", DeepLinks.fallbackGoal(LinkAction.ENTITY, "natgeo"))
    }
}
