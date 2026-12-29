package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun resolvesAliasesForYoutubeMusicGoogleTasksRapidoAndMorphe() {
        val apps = listOf(
            AppEntry("YouTube Music", DeepLinks.YOUTUBE_MUSIC),
            AppEntry("YouTube Morphe", DeepLinks.YOUTUBE_MORPHE),
            AppEntry("Google Tasks", DeepLinks.GOOGLE_TASKS),
            AppEntry("Rapido - Bike Taxi & Auto", DeepLinks.RAPIDO),
            AppEntry("WhatsApp", "com.whatsapp"),
        )
        val pkgs = apps.map { it.packageName }.toSet()

        assertEquals(DeepLinks.YOUTUBE_MUSIC, DeepLinks.resolvePackageAlias("yt music", pkgs))
        assertEquals(DeepLinks.YOUTUBE_MUSIC, DeepLinks.resolvePackageAlias("YT Music app", pkgs))
        assertEquals(DeepLinks.YOUTUBE_MORPHE, DeepLinks.resolvePackageAlias("youtube", pkgs))
        assertEquals(DeepLinks.GOOGLE_TASKS, DeepLinks.resolvePackageAlias("tasks", pkgs))
        assertEquals(DeepLinks.GOOGLE_TASKS, DeepLinks.resolvePackageAlias("google tasks", pkgs))
        assertEquals(DeepLinks.RAPIDO, DeepLinks.resolvePackageAlias("rapido bike", pkgs))
        assertNull(DeepLinks.resolvePackageAlias("com.evil.app", pkgs))

        assertEquals(DeepLinks.YOUTUBE_MUSIC, DeepLinks.matchInstalledApp("yt music", apps)?.packageName)
        assertEquals(DeepLinks.GOOGLE_TASKS, DeepLinks.matchInstalledApp("gtasks", apps)?.packageName)
        assertEquals(DeepLinks.RAPIDO, DeepLinks.matchInstalledApp("Rapido", apps)?.packageName)
        assertNull(DeepLinks.matchInstalledApp("NonExistentApp", apps))

        val mentioned = DeepLinks.mentionedPackages(listOf("check tasks then open yt music and rapido"), apps)
        assertTrue(DeepLinks.YOUTUBE_MUSIC in mentioned)
        assertTrue(DeepLinks.GOOGLE_TASKS in mentioned)
        assertTrue(DeepLinks.RAPIDO in mentioned)

        assertNull(DeepLinks.build(DeepLinks.RAPIDO, LinkAction.SEARCH, "CMBT Metro"))
        assertNull(DeepLinks.build(DeepLinks.GOOGLE_TASKS, LinkAction.SEARCH, "packing list"))
    }

    @Test
    fun resolvesMorpheYoutubeMusicAliasAndSearchLink() {
        val apps = listOf(
            AppEntry("YT Music", DeepLinks.YOUTUBE_MUSIC_MORPHE),
            AppEntry("YouTube", DeepLinks.YOUTUBE_MORPHE),
        )
        val pkgs = apps.map { it.packageName }.toSet()
        assertEquals(DeepLinks.YOUTUBE_MUSIC_MORPHE, DeepLinks.resolvePackageAlias("youtube music", pkgs))
        assertEquals(DeepLinks.YOUTUBE_MUSIC_MORPHE, DeepLinks.matchInstalledApp("YouTube Music", apps)?.packageName)
        assertTrue(DeepLinks.YOUTUBE_MUSIC_MORPHE in DeepLinks.mentionedPackages(listOf("open youtube music"), apps))
        assertEquals(
            IntentSpec(DeepLinks.ACTION_VIEW, data = "https://music.youtube.com/search?q=anirudh", packageName = DeepLinks.YOUTUBE_MUSIC_MORPHE),
            DeepLinks.build(DeepLinks.YOUTUBE_MUSIC_MORPHE, LinkAction.SEARCH, "anirudh"),
        )
    }

    @Test
    fun mapsStockYoutubePackagesToInstalledMorphePackages() {
        val pkgs = setOf(DeepLinks.YOUTUBE_MUSIC_MORPHE, DeepLinks.YOUTUBE_MORPHE)
        assertEquals(DeepLinks.YOUTUBE_MUSIC_MORPHE, DeepLinks.resolvePackageAlias(DeepLinks.YOUTUBE_MUSIC, pkgs))
        assertEquals(DeepLinks.YOUTUBE_MORPHE, DeepLinks.resolvePackageAlias(DeepLinks.YOUTUBE, pkgs))
        assertEquals(DeepLinks.YOUTUBE_MUSIC, DeepLinks.resolvePackageAlias(DeepLinks.YOUTUBE_MUSIC, setOf(DeepLinks.YOUTUBE_MUSIC)))
        assertNull(DeepLinks.resolvePackageAlias(DeepLinks.YOUTUBE_MUSIC, setOf("com.whatsapp")))
    }

    @Test
    fun resolvesNammaYatriAliasesAndOmitsGeoDeepLink() {
        val apps = listOf(AppEntry("Namma Yatri", DeepLinks.NAMMA_YATRI))
        val pkgs = setOf(DeepLinks.NAMMA_YATRI)

        assertEquals(DeepLinks.NAMMA_YATRI, DeepLinks.resolvePackageAlias("namma yatri", pkgs))
        assertEquals(DeepLinks.NAMMA_YATRI, DeepLinks.resolvePackageAlias("nammayatri", pkgs))
        assertEquals(DeepLinks.NAMMA_YATRI, DeepLinks.resolvePackageAlias("ny", pkgs))
        assertEquals(DeepLinks.NAMMA_YATRI, DeepLinks.matchInstalledApp("Namma Yatri", apps)?.packageName)
        assertTrue(DeepLinks.NAMMA_YATRI in DeepLinks.mentionedPackages(listOf("check fare on namma yatri"), apps))
        assertTrue(DeepLinks.NAMMA_YATRI in DeepLinks.mentionedPackages(listOf("open ny"), apps))
        assertFalse(DeepLinks.supports(DeepLinks.NAMMA_YATRI, LinkAction.ENTITY))
        assertFalse(DeepLinks.supports(DeepLinks.NAMMA_YATRI, LinkAction.SEARCH))
        assertNull(DeepLinks.build(DeepLinks.NAMMA_YATRI, LinkAction.ENTITY, "13.0827,80.2707"))
    }
}
