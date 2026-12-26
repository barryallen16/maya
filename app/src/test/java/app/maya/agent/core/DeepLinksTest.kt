package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinksTest {
    @Test
    fun buildsYoutubeAndMorpheSearchAndEntityLinks() {
        for (pkg in listOf(DeepLinks.YOUTUBE, DeepLinks.YOUTUBE_MORPHE)) {
            assertTrue(DeepLinks.supports(pkg, LinkAction.SEARCH))
            assertTrue(DeepLinks.supports(pkg, LinkAction.ENTITY))
            assertEquals(
                IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.youtube.com/results?search_query=lofi%20beats", packageName = pkg),
                DeepLinks.build(pkg, LinkAction.SEARCH, "lofi beats"),
            )
            assertEquals(
                IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.youtube.com/@veritasium", packageName = pkg),
                DeepLinks.build(pkg, LinkAction.ENTITY, "@veritasium"),
            )
            assertEquals(
                IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.youtube.com/@veritasium", packageName = pkg),
                DeepLinks.build(pkg, LinkAction.ENTITY, "veritasium"),
            )
            assertEquals(
                IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.youtube.com/@VJSiddhu", packageName = pkg),
                DeepLinks.build(pkg, LinkAction.ENTITY, "@VJ Siddhu"),
            )
            assertNull(DeepLinks.build(pkg, LinkAction.ENTITY, "ab"))
            assertNull(DeepLinks.build(pkg, LinkAction.ENTITY, "@"))
            assertNull(DeepLinks.build(pkg, LinkAction.ENTITY, "bad!handle"))
            assertNull(DeepLinks.build(pkg, LinkAction.ENTITY, "a".repeat(31)))
        }
    }

    @Test
    fun buildsSearchAndEntityLinksForShoppingMediaMapsStoreAndBrowsers() {
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.swiggy.com/search?query=masala%20dosa", packageName = DeepLinks.SWIGGY),
            DeepLinks.build(DeepLinks.SWIGGY, LinkAction.SEARCH, "  masala   dosa  "),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.zomato.com/search?q=biryani", packageName = DeepLinks.ZOMATO),
            DeepLinks.build(DeepLinks.ZOMATO, LinkAction.SEARCH, "biryani"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://blinkit.com/s/?q=milk", packageName = DeepLinks.BLINKIT),
            DeepLinks.build(DeepLinks.BLINKIT, LinkAction.SEARCH, "milk"),
        )
        val uberSpec = IntentSpec(
            DeepLinks.ACTION_VIEW,
            data = "https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff%5Bformatted_address%5D=Airport%20Road",
            packageName = DeepLinks.UBER,
        )
        assertEquals(uberSpec, DeepLinks.build(DeepLinks.UBER, LinkAction.SEARCH, "Airport Road"))
        assertEquals(uberSpec, DeepLinks.build(DeepLinks.UBER, LinkAction.ENTITY, "Airport Road"))
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://open.spotify.com/search/ar%20rahman", packageName = DeepLinks.SPOTIFY),
            DeepLinks.build(DeepLinks.SPOTIFY, LinkAction.SEARCH, "ar rahman"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://music.youtube.com/search?q=ar%20rahman", packageName = DeepLinks.YOUTUBE_MUSIC),
            DeepLinks.build(DeepLinks.YOUTUBE_MUSIC, LinkAction.SEARCH, "ar rahman"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.netflix.com/search?q=dark", packageName = DeepLinks.NETFLIX),
            DeepLinks.build(DeepLinks.NETFLIX, LinkAction.SEARCH, "dark"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "geo:0,0?q=Chennai%20Central", packageName = DeepLinks.MAPS),
            DeepLinks.build(DeepLinks.MAPS, LinkAction.SEARCH, "Chennai Central"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "google.navigation:q=Chennai%20Central", packageName = DeepLinks.MAPS),
            DeepLinks.build(DeepLinks.MAPS, LinkAction.ENTITY, "Chennai Central"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "market://search?q=whatsapp&c=apps", packageName = DeepLinks.PLAY_STORE),
            DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.SEARCH, "whatsapp"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "market://details?id=com.whatsapp", packageName = DeepLinks.PLAY_STORE),
            DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.ENTITY, "com.whatsapp"),
        )
        assertNull(DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.ENTITY, "whatsapp"))
        assertNull(DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.ENTITY, "123.app"))
        assertNull(DeepLinks.build(DeepLinks.PLAY_STORE, LinkAction.ENTITY, "com.bad-pkg"))
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.google.com/search?q=weather%20today", packageName = DeepLinks.CHROME),
            DeepLinks.build(DeepLinks.CHROME, LinkAction.SEARCH, "weather today"),
        )
        assertEquals(
            IntentSpec(
                DeepLinks.ACTION_WEB_SEARCH,
                packageName = DeepLinks.GOOGLE_APP,
                extras = mapOf(DeepLinks.EXTRA_QUERY to "weather today"),
            ),
            DeepLinks.build(DeepLinks.GOOGLE_APP, LinkAction.SEARCH, "weather today"),
        )
    }

    @Test
    fun buildsSocialEmailDialerAndSmsEntityLinksAndValidatesInputs() {
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.instagram.com/maya.dev/", packageName = DeepLinks.INSTAGRAM),
            DeepLinks.build(DeepLinks.INSTAGRAM, LinkAction.ENTITY, "@maya.dev"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://www.instagram.com/maya_dev/", packageName = DeepLinks.INSTAGRAM),
            DeepLinks.build(DeepLinks.INSTAGRAM, LinkAction.ENTITY, "maya_dev"),
        )
        assertNull(DeepLinks.build(DeepLinks.INSTAGRAM, LinkAction.ENTITY, "bad-handle"))
        assertNull(DeepLinks.build(DeepLinks.INSTAGRAM, LinkAction.ENTITY, "a".repeat(31)))

        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://t.me/maya_bot", packageName = DeepLinks.TELEGRAM),
            DeepLinks.build(DeepLinks.TELEGRAM, LinkAction.ENTITY, "@maya_bot"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://t.me/maya_bot", packageName = DeepLinks.TELEGRAM),
            DeepLinks.build(DeepLinks.TELEGRAM, LinkAction.ENTITY, "maya_bot"),
        )
        assertNull(DeepLinks.build(DeepLinks.TELEGRAM, LinkAction.ENTITY, "abcd"))
        assertNull(DeepLinks.build(DeepLinks.TELEGRAM, LinkAction.ENTITY, "maya.bot"))
        assertNull(DeepLinks.build(DeepLinks.TELEGRAM, LinkAction.ENTITY, "a".repeat(33)))

        assertEquals(
            IntentSpec(DeepLinks.ACTION_SENDTO, data = "mailto:user.name+1@example.com", packageName = DeepLinks.GMAIL),
            DeepLinks.build(DeepLinks.GMAIL, LinkAction.ENTITY, "user.name+1@example.com"),
        )
        assertNull(DeepLinks.build(DeepLinks.GMAIL, LinkAction.ENTITY, "not-an-email"))
        assertNull(DeepLinks.build(DeepLinks.GMAIL, LinkAction.ENTITY, "user@domain"))
        assertNull(DeepLinks.build(DeepLinks.GMAIL, LinkAction.ENTITY, "@example.com"))
        assertNull(DeepLinks.build(DeepLinks.GMAIL, LinkAction.ENTITY, "user@domain.a"))

        assertEquals(
            IntentSpec(DeepLinks.ACTION_DIAL, data = "tel:+919876543210"),
            DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "+91 98765-43210"),
        )
        assertEquals(
            IntentSpec(DeepLinks.ACTION_DIAL, data = "tel:100"),
            DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "100"),
        )
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "12"))
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "98765abc"))
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "123+456"))
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "++919876543210"))
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, "1234567890123456"))

        assertEquals(
            IntentSpec(DeepLinks.ACTION_SENDTO, data = "smsto:+919876543210"),
            DeepLinks.build(DeepLinks.SMS, LinkAction.ENTITY, "+91 98765 43210"),
        )
        assertNull(DeepLinks.build(DeepLinks.SMS, LinkAction.ENTITY, "12"))
        assertNull(DeepLinks.build(DeepLinks.SMS, LinkAction.ENTITY, "abc"))
    }

    @Test
    fun encodesRfc3986SpacesReservedCharsAndTamilUtf8() {
        assertEquals("AZaz09-._~", DeepLinks.encode("AZaz09-._~"))
        assertEquals("hello%20world", DeepLinks.encode("hello world"))
        assertEquals("a%2Bb%2Fc%26d%3De", DeepLinks.encode("a+b/c&d=e"))
        assertEquals("%E0%AE%A4%E0%AE%AE%E0%AE%BF%E0%AE%B4%E0%AF%8D", DeepLinks.encode("தமிழ்"))
    }

    @Test
    fun returnsNullForBlankQueryOrUnsupportedPackageAndAction() {
        assertNull(DeepLinks.build(DeepLinks.SWIGGY, LinkAction.SEARCH, ""))
        assertNull(DeepLinks.build(DeepLinks.SWIGGY, LinkAction.SEARCH, "   \t\n  "))
        assertNull(DeepLinks.build("com.unknown.app", LinkAction.SEARCH, "coffee"))
        assertNull(DeepLinks.build("com.unknown.app", LinkAction.ENTITY, "coffee"))
        assertNull(DeepLinks.build(DeepLinks.SWIGGY, LinkAction.ENTITY, "dosa"))
        assertNull(DeepLinks.build(DeepLinks.DIALER, LinkAction.SEARCH, "9876543210"))
        assertNull(DeepLinks.build(DeepLinks.INSTAGRAM, LinkAction.SEARCH, "maya"))
        assertFalse(DeepLinks.supports(DeepLinks.SWIGGY, LinkAction.ENTITY))
        assertFalse(DeepLinks.supports(DeepLinks.DIALER, LinkAction.SEARCH))
        assertFalse(DeepLinks.supports("com.unknown.app", LinkAction.SEARCH))
    }

    @Test
    fun formatsHandoffAndFallbackGoalsForSearchAndEntity() {
        assertEquals(
            "The app was opened on its search for \"biryani\". If those results are not showing, search for \"biryani\" first. Then: pick the top rated place",
            DeepLinks.handoffGoal(LinkAction.SEARCH, "  biryani  ", "pick the top rated place"),
        )
        assertEquals(
            "The app was opened on \"@veritasium\". If it is not showing, search for \"@veritasium\" and open it first. Then: play the latest video",
            DeepLinks.handoffGoal(LinkAction.ENTITY, "  @veritasium  ", "play the latest video"),
        )
        assertEquals(
            "Search for \"biryani\" in this app and show the results",
            DeepLinks.fallbackGoal(LinkAction.SEARCH, "  biryani  "),
        )
        assertEquals(
            "Find and open \"@veritasium\" in this app",
            DeepLinks.fallbackGoal(LinkAction.ENTITY, "  @veritasium  "),
        )
    }
}
