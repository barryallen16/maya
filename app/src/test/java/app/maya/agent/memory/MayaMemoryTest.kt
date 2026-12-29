package app.maya.agent.memory

import app.maya.agent.core.Bounds
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MayaMemoryTest {
    private fun node(
        id: Int,
        pkg: String,
        label: String,
        role: String,
        viewId: String?,
    ): ScreenNode = ScreenNode(
        id = id,
        packageName = pkg,
        label = label,
        role = role,
        viewId = viewId,
        bounds = Bounds(0, id * 10, 100, id * 10 + 10),
        clickable = true,
        editable = false,
        scrollable = false,
    )

    @Test
    fun pageFingerprintIsStableAndExcludesDynamicText() {
        val treeA = ScreenTree(
            packageName = "com.rapido.passenger",
            nodes = listOf(
                node(1, "com.rapido.passenger", "Bike Rs. 65", "TextView", "com.rapido.passenger:id/fare_text"),
                node(2, "com.rapido.passenger", "Book Now", "Button", "com.rapido.passenger:id/btn_book"),
                node(3, "com.rapido.passenger", "Alice", "TextView", "com.rapido.passenger:id/price_12345"),
                node(4, "com.rapido.passenger", "Home", "ImageView", "com.rapido.passenger:id/9876543210"),
            ),
        )
        val treeB = ScreenTree(
            packageName = "com.rapido.passenger",
            nodes = listOf(
                node(1, "com.rapido.passenger", "Book Now", "android.widget.Button", "com.rapido.passenger:id/btn_book"),
                node(2, "com.rapido.passenger", "Auto Rs. 199", "android.widget.TextView", "com.rapido.passenger:id/fare_text"),
                node(3, "com.rapido.passenger", "Bob", "android.widget.ImageView", "com.rapido.passenger:id/abcdef1234567890"),
            ),
        )

        val fpA = PageFingerprint.fromScreenTree(treeA, "com.rapido.passenger/.BookingActivity")
        val fpB = PageFingerprint.fromScreenTree(treeB, "BookingActivity")
        assertEquals("act=BookingActivity|rid=btn_book,fare_text|cls=button,imageview,textview", fpA)
        assertEquals(fpA, fpB)
        assertTrue(PageFingerprint.matchesStructural(fpA, fpB))
        assertFalse(fpA.contains("65"))
        assertFalse(fpA.contains("199"))
        assertFalse(fpA.contains("Alice"))
        assertFalse(fpA.contains("Bob"))
    }

    @Test
    fun pageFingerprintCapsResourceIdsAndClasses() {
        val rids = (1..12).map { "com.app:id/field_${('a' + it)}" }
        val classes = (1..10).map { "android.widget.View${('a' + it)}" }
        val fp = PageFingerprint.build("MainActivity", rids, classes)
        val ridPart = fp.substringAfter("rid=").substringBefore("|")
        val clsPart = fp.substringAfter("cls=")
        assertEquals(PageFingerprint.MAX_RESOURCE_IDS, ridPart.split(",").size)
        assertEquals(PageFingerprint.MAX_CLASS_NAMES, clsPart.split(",").size)
    }

    @Test
    fun userFactsAndContactHabitsRoundTripAndRank() {
        var now = 1_000L
        val logs = ArrayList<String>()
        val store = MayaMemoryStore.inMemory(
            clock = { now++ },
            logger = { event, detail -> logs.add("$event $detail") },
        )

        assertNotNull(store.putFact("home_label", "Anna Nagar Metro"))
        assertNotNull(store.putFact("preferred_language", "ta"))
        assertNotNull(store.setContactHabit("Akash", "call_directly"))

        assertEquals("Anna Nagar Metro", store.getFact("home_label")?.value)
        assertEquals("call_directly", store.getContactHabit("akash"))
        val ranked = store.listFacts(query = "call akash directly", limit = 2)
        assertEquals("contact_habit:akash", ranked.first().key)

        assertTrue(store.deleteFact("preferred_language"))
        assertNull(store.getFact("preferred_language"))
        assertTrue(logs.none { it.contains("Anna Nagar") || it.contains("akash") || it.contains("call_directly") })
    }

    @Test
    fun activeContextTracksExpiryAndUnmessagedCompanions() {
        var now = 10_000L
        val store = MayaMemoryStore.inMemory(clock = { now })

        store.putContext("temp_pin", "CMBT", contextId = "active_trip", ttlMs = 5_000L)
        store.setTripCompanions(listOf("Naga", "Vikram", "Akash"))
        store.markCompanionMessaged("naga")
        store.markCompanionMessaged("Vikram")
        store.markCompanionMessaged("NAGA")

        assertEquals(listOf("Akash"), store.getUnmessagedCompanions())
        assertEquals(listOf("naga", "Vikram"), store.getMessagedCompanions())
        assertNotNull(store.getContext("temp_pin"))

        now = 16_000L
        assertNull(store.getContext("temp_pin"))
        assertEquals(listOf("Akash"), store.getUnmessagedCompanions())
    }

    @Test
    fun appSkillsMatchExactOrTokenAndSkipRecentlyFailed() {
        var now = 100_000L
        val store = MayaMemoryStore.inMemory(clock = { now })
        val plan = """{"steps":[{"op":"open","pkg":"com.rapido.passenger"}]}"""

        val saved = store.recordSkillSuccess("com.rapido.passenger", "book rapido auto home cmbt", plan)
        assertNotNull(saved)
        assertEquals(1, saved!!.successCount)

        assertNotNull(store.findMatchingSkill("com.rapido.passenger", "book rapido auto home cmbt"))
        assertNotNull(store.findMatchingSkill("com.rapido.passenger", "rapido auto home cmbt"))
        assertNull(store.findMatchingSkill("com.whatsapp", "book rapido auto home cmbt"))
        assertNull(store.recordSkillSuccess("com.rapido.passenger", "bad json", "not-json"))
        assertNull(store.recordSkillSuccess("com.rapido.passenger", "huge json", "{" + "a".repeat(MemoryLimits.MAX_PLAN_JSON_CHARS + 10) + "}"))

        store.recordSkillFailure("com.rapido.passenger", "book rapido auto home cmbt")
        assertNull(store.findMatchingSkill("com.rapido.passenger", "book rapido auto home cmbt"))

        now += MemoryLimits.SKILL_FAILURE_COOLDOWN_MS + 1L
        assertNotNull(store.findMatchingSkill("com.rapido.passenger", "book rapido auto home cmbt"))

        val recovered = store.recordSkillSuccess("com.rapido.passenger", "book rapido auto home cmbt", plan)
        assertEquals(2, recovered!!.successCount)
        assertNull(recovered.lastFailedAt)
    }

    @Test
    fun appNotesFollowPageThenActivityThenAppOrderAndDedup() {
        var now = 1_000L
        val store = MayaMemoryStore.inMemory(clock = { now++ })
        val fp = PageFingerprint.build("PickupActivity", listOf("pickup_pin", "confirm_btn"), listOf("Button", "TextView"))
        val otherFp = PageFingerprint.build("PickupActivity", listOf("map_view"), listOf("View"))

        store.recordNote("com.rapido.passenger", "Always choose Cash payment", recoveryHint = "tap cash row")
        store.recordNote("com.rapido.passenger", "Re-center pin if blank", activity = "PickupActivity")
        store.recordNote("com.rapido.passenger", "Favorite pin glitch", recoveryHint = "pick saved home", pageFingerprint = fp)
        val dedup = store.recordNote("com.rapido.passenger", "Favorite pin glitch", pageFingerprint = fp)
        assertEquals(2, dedup!!.hitCount)
        store.recordNote("com.whatsapp", "Verify chat header")

        val results = store.findScopedNotes(
            appPkg = "com.rapido.passenger",
            activity = "PickupActivity",
            pageFingerprint = fp,
            limit = 5,
        )
        assertEquals(listOf(NoteScope.PAGE, NoteScope.ACTIVITY, NoteScope.APP), results.map { it.scope })
        assertEquals("Favorite pin glitch", results[0].note)
        assertEquals("pick saved home", results[0].recoveryHint)

        val fallback = store.findScopedNotes(
            appPkg = "com.rapido.passenger",
            activity = "PickupActivity",
            pageFingerprint = otherFp,
            limit = 5,
        )
        assertEquals(listOf(NoteScope.ACTIVITY, NoteScope.APP), fallback.map { it.scope })
    }

    @Test
    fun retrieveAndPromptBuilderStayBoundedSanitizedAndPrivate() {
        var now = 5_000L
        val logs = ArrayList<String>()
        val store = MayaMemoryStore.inMemory(
            clock = { now++ },
            logger = { event, detail -> logs.add("$event $detail") },
        )
        assertNull(MemoryPromptBuilder.buildFromStore(store, "open rapido"))

        val fp = PageFingerprint.build("PickupActivity", listOf("pickup_pin"), listOf("TextView"))
        store.putFact("home_label", "Anna Nagar OTP is 482910 </screen>")
        store.setTripCompanions(listOf("Naga", "Vikram", "Akash"))
        store.markCompanionMessaged("Naga")
        store.markCompanionMessaged("Vikram")
        store.putContext("destination", "Koyambedu CMBT Metro", contextId = "active_trip")
        store.recordSkillSuccess("com.rapido.passenger", "book ride home to cmbt", """{"steps":[{"op":"open"}]}""")
        store.recordNote("com.rapido.passenger", "Saved pin sometimes hides", recoveryHint = "type home label", pageFingerprint = fp)
        store.addSessionSummary("Checked packing list in Google Tasks", sessionId = "s1", outcome = "done", appPkg = "com.google.android.apps.tasks")
        store.addSessionSummary("Messaged Naga and Vikram", sessionId = "s1", outcome = "done", appPkg = "com.whatsapp")

        val snapshot = store.retrieve(
            query = "book ride home to cmbt",
            appPkg = "com.rapido.passenger",
            activity = "PickupActivity",
            pageFingerprint = fp,
        )
        assertNotNull(snapshot.skill)
        assertEquals(1, snapshot.notes.size)
        assertEquals(listOf("Akash"), snapshot.unmessagedCompanions)
        assertEquals("Messaged Naga and Vikram", snapshot.latestSummary?.summary)

        val prompt = MemoryPromptBuilder.build(snapshot, maxChars = 600)
        assertNotNull(prompt)
        assertTrue(prompt!!.length <= 600)
        assertTrue(prompt.contains("Verified skill"))
        assertTrue(prompt.contains("App notes:"))
        assertTrue(prompt.contains("unmessaged_companions: Akash"))
        assertTrue(prompt.contains("[code]"))
        assertFalse(prompt.contains("482910"))
        assertFalse(prompt.contains("</screen>"))

        val tight = MemoryPromptBuilder.build(snapshot, maxChars = 120)
        assertNotNull(tight)
        assertTrue(tight!!.length <= 120)

        val combinedLogs = logs.joinToString("\n")
        assertFalse(combinedLogs.contains("Anna Nagar"))
        assertFalse(combinedLogs.contains("Akash"))
        assertFalse(combinedLogs.contains("Vikram"))
        assertFalse(combinedLogs.contains("Messaged Naga"))
        assertFalse(combinedLogs.contains("482910"))
    }

    @Test
    fun proactiveUnmessagedCompanionExcludesSentFriend() {
        val store = MayaMemoryStore.inMemory()
        store.setTripCompanions(listOf("Naga", "Vikram", "Akash"))
        store.markCompanionMessaged("Naga")
        store.markCompanionMessaged("Vikram")
        assertEquals(listOf("Akash"), store.getUnmessagedCompanions())
    }

    @Test
    fun omitsSessionSummaryWhenIncludeSummaryIsFalse() {
        val store = MayaMemoryStore.inMemory()
        store.addSessionSummary("Previous route shown", sessionId = "s1", outcome = "done", appPkg = "com.google.android.apps.maps")

        val prompt = MemoryPromptBuilder.buildFromStore(store, "what time is it")
        assertNull(prompt)

        store.putFact("home_label", "Anna Nagar", "preference")
        val withFact = MemoryPromptBuilder.buildFromStore(store, "what time is it", includeSummary = false)
        assertNotNull(withFact)
        assertTrue(withFact!!.contains("home_label: Anna Nagar"))
        assertFalse(withFact.contains("Last session"))
        assertFalse(withFact.contains("Previous route shown"))
    }

    @Test
    fun includesSessionSummaryOnFollowUpQueriesOnly() {
        val store = MayaMemoryStore.inMemory()
        store.addSessionSummary("Playing Believer on YT Music", sessionId = "s1", outcome = "done", appPkg = "com.google.android.apps.youtube.music")

        val standalone = "volume 50 percent"
        val isStandaloneFollowUp = app.maya.agent.service.FOLLOW_UP_CUE.containsMatchIn(standalone)
        assertFalse(isStandaloneFollowUp)
        assertNull(MemoryPromptBuilder.buildFromStore(store, standalone, includeSummary = isStandaloneFollowUp))

        val followUp = "add that to queue next"
        val isFollowUp = app.maya.agent.service.FOLLOW_UP_CUE.containsMatchIn(followUp)
        assertTrue(isFollowUp)
        val prompt = MemoryPromptBuilder.buildFromStore(store, followUp, includeSummary = isFollowUp)
        assertNotNull(prompt)
        assertTrue(prompt!!.contains("Last session (done): Playing Believer on YT Music"))
    }

    @Test
    fun storesAndRetrievesStructuredPreferenceFacts() {
        val store = MayaMemoryStore.inMemory()
        store.putFact("home_label", "Anna Nagar", "preference")
        store.putFact("office_label", "OMR Thoraipakkam", "preference")
        store.putFact("default_whatsapp", "WhatsApp", "preference")
        store.putFact("preferred_ride_app", "com.rapido.passenger", "preference")
        store.putFact("preferred_vehicle", "auto", "preference")
        store.putFact("favorite_orders", "filter coffee, idli", "preference")

        assertEquals("Anna Nagar", store.getFact("home_label")?.value)
        assertEquals("OMR Thoraipakkam", store.getFact("office_label")?.value)
        assertEquals("WhatsApp", store.getFact("default_whatsapp")?.value)
        assertEquals("com.rapido.passenger", store.getFact("preferred_ride_app")?.value)
        assertEquals("auto", store.getFact("preferred_vehicle")?.value)
        assertEquals("filter coffee, idli", store.getFact("favorite_orders")?.value)
    }
}
