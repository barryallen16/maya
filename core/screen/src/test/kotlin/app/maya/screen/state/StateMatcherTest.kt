package app.maya.screen.state

import app.maya.contracts.WindowType
import app.maya.screen.state.StateTestFixtures.node
import app.maya.screen.state.StateTestFixtures.snapshot
import app.maya.screen.state.StateTestFixtures.window
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StateMatcherTest {
    private val selectors = mapOf(
        "home" to "id:home_pickup_bar",
        "drop" to "id:drop_text",
        "mini" to "id:miniplayer",
    )

    private val home = StateSpec(id = "home", allOf = listOf("@home"))
    private val ride = StateSpec(id = "ride", allOf = listOf("@home", "@drop"))

    @Test
    fun allOfRequiresEverySelector() {
        val snap = snapshot(listOf(node(1, viewId = "com.example.app:id/home_pickup_bar")))
        assertTrue(StateMatcher.matches(snap, home, selectors::get))
        assertFalse(StateMatcher.matches(snap, ride, selectors::get))
    }

    @Test
    fun anyOfMatchesAnyAlternativeSet() {
        val spec = StateSpec(
            id = "dialog",
            anyOf = listOf(listOf("id:button1", "text:\"Location Accuracy\""), listOf("id:button2")),
        )
        val fullsnap = snapshot(listOf(node(1, viewId = "com.example.app:id/button1"), node(2, text = "Location Accuracy")))
        assertTrue(StateMatcher.matches(fullsnap, spec, selectors::get))
        val halfsnap = snapshot(listOf(node(1, viewId = "com.example.app:id/button1")))
        assertFalse(StateMatcher.matches(halfsnap, spec, selectors::get))
        val second = snapshot(listOf(node(1, viewId = "com.example.app:id/button2")))
        assertTrue(StateMatcher.matches(second, spec, selectors::get))
    }

    @Test
    fun noneOfBlocksAMatch() {
        val spec = StateSpec(id = "shade", allOf = listOf("id:notification_panel"), noneOf = listOf("id:lock_icon"))
        val shade = snapshot(listOf(node(1, viewId = "com.example.app:id/notification_panel")))
        assertTrue(StateMatcher.matches(shade, spec, selectors::get))
        val locked = snapshot(
            listOf(
                node(1, viewId = "com.example.app:id/notification_panel"),
                node(2, viewId = "com.example.app:id/lock_icon"),
            ),
        )
        assertFalse(StateMatcher.matches(locked, spec, selectors::get))
    }

    @Test
    fun firstMatchingStateWins() {
        val snap = snapshot(listOf(node(1, viewId = "com.example.app:id/home_pickup_bar"), node(2, viewId = "com.example.app:id/drop_text")))
        val match = StateMatcher.match(snap, listOf(home, ride), selectors::get)
        assertEquals("home", match?.stateId)
    }

    @Test
    fun aSpecWithoutMarkersNeverMatches() {
        val snap = snapshot(listOf(node(1, viewId = "com.example.app:id/home_pickup_bar")))
        assertFalse(StateMatcher.matches(snap, StateSpec(id = "empty"), selectors::get))
        assertNull(StateMatcher.match(snap, listOf(StateSpec(id = "empty")), selectors::get))
    }

    @Test
    fun overlaysAreReportedNextToTheExclusiveState() {
        val snap = snapshot(listOf(node(1, viewId = "com.example.app:id/home_pickup_bar"), node(2, viewId = "com.example.app:id/miniplayer")))
        val match = StateMatcher.match(
            snap,
            listOf(home),
            selectors::get,
            overlays = mapOf("miniplayer" to "@mini", "sheet_open" to "id:sheet"),
        )
        assertEquals("home", match?.stateId)
        assertEquals(setOf("miniplayer"), match?.overlays)
    }

    @Test
    fun markerVariantsChooseTheFirstMatchingOverride() {
        val legacy = MarkerVariant(key = "legacy", markers = listOf("id:old_send"), selectorsOverride = mapOf("send" to "id:old_send"))
        val modern = MarkerVariant(key = "modern", markers = listOf("id:send_button"), selectorsOverride = mapOf("send" to "id:send_button"))
        val oldSnap = snapshot(listOf(node(1, viewId = "com.example.app:id/old_send")))
        val newSnap = snapshot(listOf(node(1, viewId = "com.example.app:id/send_button")))

        val chosen = MarkerVariants.choose(oldSnap, listOf(legacy, modern))
        assertEquals("legacy", chosen?.key)
        assertEquals("id:old_send", MarkerVariants.applySelectors(selectors, chosen)["send"])
        assertEquals("modern", MarkerVariants.choose(newSnap, listOf(legacy, modern))?.key)
        assertNull(MarkerVariants.choose(snapshot(listOf(node(1))), listOf(legacy, modern)))
    }

    @Test
    fun mostSpecificOemVariantWins() {
        val unspecific = MarkerVariant(key = "base_oem", markers = emptyList(), oem = null, appVersionRange = null)
        val oemOnly = MarkerVariant(key = "oneplus", markers = emptyList(), oem = "OnePlus")
        val oemAndRange = MarkerVariant(
            key = "oneplus_range",
            markers = emptyList(),
            oem = "OnePlus",
            appVersionRange = "1.0..2.0",
        )
        val snap = snapshot(listOf(node(1)))
        assertEquals(
            "oneplus_range",
            MarkerVariants.choose(snap, listOf(unspecific, oemOnly, oemAndRange), VariantEnvironment("OnePlus", "1.5"))?.key,
        )
        assertEquals(
            "oneplus",
            MarkerVariants.choose(snap, listOf(unspecific, oemOnly), VariantEnvironment("OnePlus", "1.5"))?.key,
        )
    }

    @Test
    fun versionRangeVariantWinsWhenTheRangeMatchesAndBaseWhenItDoesNot() {
        val ranged = MarkerVariant(key = "range", markers = emptyList(), appVersionRange = "2.0..3.0")
        val snap = snapshot(listOf(node(1)))
        assertEquals("range", MarkerVariants.choose(snap, listOf(ranged), VariantEnvironment(appVersion = "2.5"))?.key)
        assertNull(MarkerVariants.choose(snap, listOf(ranged), VariantEnvironment(appVersion = "3.5")))
    }

    @Test
    fun fingerprintIsStableUnderTextChangesAndVariesByPackageAndMarkers() {
        val a = snapshot(
            listOf(node(1, viewId = "com.example.app:id/home_pickup_bar", text = "Pickup")),
            windows = listOf(window(type = WindowType.APPLICATION)),
        )
        val b = snapshot(
            listOf(node(1, viewId = "com.example.app:id/home_pickup_bar", text = "A different title")),
            windows = listOf(window(type = WindowType.APPLICATION)),
        )
        val fa = FingerprintHasher.fingerprint(a, activityHint = ".HomeActivity")
        val fb = FingerprintHasher.fingerprint(b, activityHint = ".HomeActivity")
        assertEquals(fa.hash, fb.hash)
        assertEquals(fa.markers, fb.markers)

        val otherPackage = fingerprint(listOf(node(1, pkg = "com.other.app", viewId = "com.other.app:id/home_pickup_bar")), "com.other.app")
        assertTrue(fa.hash != otherPackage)
        val otherMarker = fingerprint(listOf(node(1, viewId = "com.example.app:id/other_marker")), "com.example.app")
        assertTrue(fa.hash != otherMarker)
    }

    private fun fingerprint(nodes: List<app.maya.contracts.Node>, pkg: String): Long {
        val snap = snapshot(nodes, windows = listOf(window(pkg = pkg)), pkg = pkg)
        return FingerprintHasher.fingerprint(snap).hash
    }
}
