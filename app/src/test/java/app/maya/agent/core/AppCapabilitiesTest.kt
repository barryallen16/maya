package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppCapabilitiesTest {
    @Test
    fun morpheBuildsSatisfyStockYouTubeAndMusic() {
        val installed = setOf(DeepLinks.YOUTUBE_MORPHE, DeepLinks.YOUTUBE_MUSIC_MORPHE)
        val snap = AppCapabilities.snapshot(installed)
        val readyIds = snap.ready.map { it.id }.toSet()
        val unlockIds = snap.unlock.map { it.id }.toSet()
        assertTrue("youtube" in readyIds)
        assertTrue("youtube_music" in readyIds)
        assertFalse("youtube" in unlockIds)
        assertFalse("youtube_music" in unlockIds)
    }

    @Test
    fun rideAlternativesMoveOutOfUnlockWhenOneRideAppIsInstalled() {
        val snap = AppCapabilities.snapshot(setOf(DeepLinks.RAPIDO))
        assertTrue(snap.ready.any { it.id == "rapido" })
        assertFalse(snap.unlock.any { it.category == CapabilityCategory.RIDES })
        assertEquals(setOf("uber", "ola", "namma_yatri"), snap.otherRideApps.map { it.id }.toSet())
    }

    @Test
    fun rideAppsAppearInUnlockWhenNoRideAppIsInstalled() {
        val snap = AppCapabilities.snapshot(emptySet())
        assertTrue(snap.otherRideApps.isEmpty())
        assertEquals(setOf("rapido", "uber", "ola", "namma_yatri"), snap.unlock.filter { it.category == CapabilityCategory.RIDES }.map { it.id }.toSet())
    }

    @Test
    fun storeIntentBuildsMarketDetailsLinkAndBlocksPayments() {
        val spec = AppCapabilities.storeIntent(DeepLinks.SWIGGY)
        assertNotNull(spec)
        assertEquals("market://details?id=${DeepLinks.SWIGGY}", spec!!.data)
        assertEquals(DeepLinks.PLAY_STORE, spec.packageName)
        assertNull(AppCapabilities.storeIntent("com.google.android.apps.nbu.paisa.user"))
        assertNull(AppCapabilities.storeIntent("com.phonepe.app"))
        assertNull(AppCapabilities.findByPackage("com.google.android.apps.nbu.paisa.user"))
    }

    @Test
    fun paymentAppsNeverAppearInCatalog() {
        val ids = AppCapabilities.ALL.map { it.id }.toSet()
        assertFalse(ids.any { it.contains("pay") || it.contains("upi") })
    }

    @Test
    fun capabilityQueriesMatchEnglishTamilAndHindi() {
        assertTrue(AppCapabilities.isCapabilityQuery("What can you do?"))
        assertTrue(AppCapabilities.isCapabilityQuery("Hey Maya, which apps work"))
        assertTrue(AppCapabilities.isCapabilityQuery("enna panna mudiyum"))
        assertTrue(AppCapabilities.isCapabilityQuery("என்ன பண்ண முடியும்"))
        assertTrue(AppCapabilities.isCapabilityQuery("kya kar sakti ho"))
        assertFalse(AppCapabilities.isCapabilityQuery("order biryani on Swiggy"))
    }

    @Test
    fun spokenSummaryCapsCategoriesAndPointsToSettings() {
        val allInstalled = AppCapabilities.ALL.map { it.storePackage }.toSet()
        val snap = AppCapabilities.snapshot(allInstalled)
        val en = AppCapabilities.spokenSummary(snap, ReplyLanguages.ENGLISH)
        assertTrue(en.contains("Settings"))
        val mentioned = CapabilityCategory.entries.count { en.contains(it.label, ignoreCase = true) }
        assertTrue("expected at most ${AppCapabilities.MAX_SPOKEN_CATEGORIES} categories, got $mentioned", mentioned <= AppCapabilities.MAX_SPOKEN_CATEGORIES)
    }

    @Test
    fun missingPromptLinesAndLookupRespectInstalledApps() {
        val missing = AppCapabilities.missingPromptLines(setOf(DeepLinks.SWIGGY, DeepLinks.RAPIDO))
        assertFalse(missing.contains(DeepLinks.SWIGGY))
        assertFalse(missing.contains(DeepLinks.UBER))
        assertTrue(missing.contains(DeepLinks.GOOGLE_TASKS))
        val found = AppCapabilities.findMissingMention("add milk to google tasks", setOf(DeepLinks.SWIGGY))
        assertEquals("google_tasks", found?.id)
        assertNull(AppCapabilities.findMissingMention("order biryani on swiggy", setOf(DeepLinks.SWIGGY)))
    }

    @Test
    fun plannerParsesMissingAppAndBlocksPaymentOrAlreadyInstalled() {
        val installed = setOf("com.whatsapp", DeepLinks.YOUTUBE_MORPHE)
        val raw = """{"say":"","steps":[{"tool":"missing_app","app":"${DeepLinks.SWIGGY}","action":"order food"}]}"""
        val plan = Planner.parse(raw, contactCount = 0, appPackages = installed)!!
        assertEquals(listOf(PlanStep.MissingApp(DeepLinks.SWIGGY, "order food")), plan.steps)

        val alreadyMorphe = """{"say":"","steps":[{"tool":"missing_app","app":"${DeepLinks.YOUTUBE}","action":"watch videos"}]}"""
        assertNull(Planner.parse(alreadyMorphe, contactCount = 0, appPackages = installed))

        val payment = """{"say":"","steps":[{"tool":"missing_app","app":"com.phonepe.app","action":"pay bill"}]}"""
        assertNull(Planner.parse(payment, contactCount = 0, appPackages = installed))
    }
}
