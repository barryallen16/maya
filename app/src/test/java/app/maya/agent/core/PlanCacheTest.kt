package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanCacheTest {
    private val contacts = listOf(
        ContactEntry("Vikram", "9000000001"),
        ContactEntry("Naga \u2764\uFE0F", "9000000002"),
        ContactEntry("Amma", "9000000003"),
    )
    private var now = 0L
    private fun cache(max: Int = 64) = PlanCache(max) { now }

    private fun messagePlan(text: String) = Plan("", listOf(PlanStep.WhatsAppMessage(0, text)))

    @Test
    fun messageReplaysForANewTextAndAnotherContact() {
        val c = cache()
        assertTrue(c.learn("Vikram-kku message pannu naan late-aa varen", messagePlan("naan late-aa varen"), listOf("Vikram"), "done"))
        val same = c.lookup("Vikram-kku message pannu saapadu ready", contacts)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "saapadu ready")), same.plan.steps)
        assertEquals("Vikram", same.candidates.single().contact.name)
        val other = c.lookup("Naga-kku message pannu Office-la irukken", contacts)!!
        assertEquals(listOf(PlanStep.WhatsAppMessage(0, "Office-la irukken")), other.plan.steps)
        assertEquals("Naga \u2764\uFE0F", other.candidates.single().contact.name)
        assertTrue(other.plan.needsConfirmation)
    }

    @Test
    fun gluedAndSpacedCaseEndingsMatchTheSameTemplate() {
        val c = cache()
        c.learn("Vikram-kku message pannu naan late-aa varen", messagePlan("naan late-aa varen"), listOf("Vikram"), "done")
        assertNotNull(c.lookup("Nagakku message pannu hi", contacts))
        assertNotNull(c.lookup("Amma ku message pannu hi", contacts))
    }

    @Test
    fun neverCachesFailedCancelledOrQuestionPlans() {
        val c = cache()
        val cmd = "Vikram-kku message pannu hi da"
        assertFalse(c.learn(cmd, messagePlan("hi da"), listOf("Vikram"), "denied"))
        assertFalse(c.learn(cmd, messagePlan("hi da"), listOf("Vikram"), "execute_failed"))
        assertFalse(c.learn("Vikram-kku message pannu", Plan("", listOf(PlanStep.Ask("என்ன message?"))), listOf("Vikram"), "ask"))
        assertFalse(c.learn("Vikram-kku message pannu", Plan("", listOf(PlanStep.Ask("என்ன message?"))), listOf("Vikram"), "done"))
        assertFalse(c.learn("India capital enna", Plan("", listOf(PlanStep.Say("New Delhi."))), emptyList(), "done"))
        assertEquals(0, c.size)
    }

    @Test
    fun textThePlannerRewroteIsNotCached() {
        val c = cache()
        assertFalse(c.learn("Vikram-kku sollu naan varala", messagePlan("I am not coming"), listOf("Vikram"), "done"))
        assertFalse(c.learn("veetukku vazhi kaattu", Plan("", listOf(PlanStep.Navigate("Anna Nagar"))), emptyList(), "done"))
        assertFalse(c.toJson().contains("coming"))
    }

    @Test
    fun storedTemplatesHoldNoMessageBodiesOrNames() {
        val c = cache()
        c.learn("Vikram-kku message pannu naan late-aa varen", messagePlan("naan late-aa varen"), listOf("Vikram"), "done")
        val json = c.toJson()
        assertFalse(json.contains("late"))
        assertFalse(json.contains("vikram", ignoreCase = true))
    }

    @Test
    fun numbersAndDurationsAreSlots() {
        val c = cache()
        assertTrue(c.learn("5 minute timer vai", Plan("சரி, 5 நிமிஷம்.", listOf(PlanStep.SetTimer(300))), emptyList(), "done"))
        val replay = c.lookup("12 minute timer vai", contacts)!!
        assertEquals(listOf(PlanStep.SetTimer(720)), replay.plan.steps)
        assertEquals(PlanCache.GENERIC_SAY, replay.plan.say)
        assertNull(c.lookup("timer vai", contacts))

        assertTrue(c.learn("2 hour la alarm vai", Plan("", listOf(PlanStep.AlarmIn(120))), emptyList(), "done"))
        assertEquals(listOf(PlanStep.AlarmIn(180)), c.lookup("3 hour la alarm vai", contacts)!!.plan.steps)

        assertTrue(c.learn("saayankaalam 6 manikku alarm vai", Plan("", listOf(PlanStep.SetAlarm(18, 0))), emptyList(), "done"))
        assertEquals(listOf(PlanStep.SetAlarm(19, 0)), c.lookup("saayankaalam 7 manikku alarm vai", contacts)!!.plan.steps)
        assertNull(c.lookup("saayankaalam 12 manikku alarm vai", contacts))
    }

    @Test
    fun searchQueriesAreSlots() {
        val c = cache()
        val plan = Plan(
            "",
            listOf(PlanStep.YouTubeSearch("anirudh songs"), PlanStep.UiTask("play the first matching video", null, "tap the first video")),
        )
        assertTrue(c.learn("youtube la anirudh songs podu", plan, emptyList(), "done"))
        val r = c.lookup("youtube la vijay antony songs podu", contacts)!!
        assertEquals(PlanStep.YouTubeSearch("vijay antony songs"), r.plan.steps[0])
        assertEquals(plan.steps[1], r.plan.steps[1])
    }

    @Test
    fun screenGoalsThatNameASlotValueAreNotCached() {
        val c = cache()
        val plan = Plan("", listOf(PlanStep.YouTubeSearch("anirudh"), PlanStep.UiTask("play the newest anirudh video", null, null)))
        assertFalse(c.learn("youtube la anirudh podu", plan, emptyList(), "done"))
    }

    @Test
    fun unknownOrAmbiguousContactsFallBackToThePlanner() {
        val c = cache()
        c.learn("Vikram-kku message pannu hi da", messagePlan("hi da"), listOf("Vikram"), "done")
        assertNull(c.lookup("Karthik-kku message pannu hi", contacts))
        val twins = listOf(ContactEntry("Ravi Kumar", "1"), ContactEntry("Ravi Shankar", "2"))
        assertNull(c.lookup("Ravi-kku message pannu hi", twins))
    }

    @Test
    fun callsKeepTheConfirmationFlag() {
        val c = cache()
        assertTrue(c.learn("Amma-kku whatsapp call pannu", Plan("", listOf(PlanStep.WhatsAppCall(0))), listOf("Amma"), "done"))
        val r = c.lookup("Vikram-kku whatsapp call pannu", contacts)!!
        assertEquals(listOf(PlanStep.WhatsAppCall(0)), r.plan.steps)
        assertTrue(r.plan.needsConfirmation)
    }

    @Test
    fun tooFewCommandWordsIsNeverATemplate() {
        val c = cache()
        assertFalse(c.learn("Vikram hi da", messagePlan("hi da"), listOf("Vikram"), "done"))
    }

    @Test
    fun evictsLeastRecentlyUsedAndInvalidates() {
        val c = cache(max = 2)
        now = 1; c.learn("torch on pannu", Plan("", listOf(PlanStep.Torch(true))), emptyList(), "done")
        now = 2; c.learn("torch off pannu", Plan("", listOf(PlanStep.Torch(false))), emptyList(), "done")
        now = 3; assertNotNull(c.lookup("torch on pannu", contacts))
        now = 4; c.learn("wifi settings open pannu", Plan("", listOf(PlanStep.SettingsPanel("wifi"))), emptyList(), "done")
        assertEquals(2, c.size)
        assertNull(c.lookup("torch off pannu", contacts))
        val hit = c.lookup("torch on pannu", contacts)!!
        c.invalidate(hit.key)
        assertNull(c.lookup("torch on pannu", contacts))
    }

    @Test
    fun contextChangeHidesOldTemplatesAndJsonRoundTrips() {
        val c = cache()
        c.learn("office-ku cab book pannu", Plan("", listOf(PlanStep.OpenApp("com.rapido.passenger"))), emptyList(), "done", context = "a")
        assertNull(c.lookup("office-ku cab book pannu", contacts, context = "b"))
        val restored = PlanCache.fromJson(c.toJson())
        assertEquals(listOf(PlanStep.OpenApp("com.rapido.passenger")), restored.lookup("office-ku cab book pannu", contacts, "a")!!.plan.steps)
        assertEquals(0, PlanCache.fromJson("not json").size)
    }

    @Test
    fun refusesToCacheReadScreenPlansAndDropsOldVersion() {
        val c = cache()
        assertFalse(c.learn("read my notifications", Plan("", listOf(PlanStep.Global("notifications"), PlanStep.ReadScreen)), emptyList(), "done"))
        assertEquals(0, c.size)
        val legacy = """{"entries":[{"p":["read","screen"],"say":"","steps":[{"tool":"read_screen"}],"ctx":"","used":1,"hits":1}]}"""
        assertEquals(0, PlanCache.fromJson(legacy).size)
    }

    @Test
    fun refusesToCacheNavigateWithNonNavTaskWords() {
        val c = cache()
        assertFalse(
            c.learn(
                "Koyambedu la poyittu ennenna dress list eduthuttu poganum",
                Plan("", listOf(PlanStep.Navigate("Koyambedu"))),
                emptyList(),
                "done",
            ),
        )
        assertEquals(0, c.size)
        assertTrue(
            c.learn(
                "CMBT Metro ku vazhi kaattu",
                Plan("", listOf(PlanStep.Navigate("CMBT Metro"))),
                emptyList(),
                "done",
            ),
        )
        assertEquals(1, c.size)
    }

    @Test
    fun refusesToCacheTimeQueryOpenAppAndCrossScriptSay() {
        val c = cache()
        assertFalse(
            c.learn(
                "ఇప్పుడు సమయం ఎంత అయింది?",
                Plan("", listOf(PlanStep.OpenApp("com.google.android.deskclock"))),
                emptyList(),
                "done",
            ),
        )
        assertFalse(
            c.learn(
                "ಇಂದು ದಿನಾಂಕ ಏನು?",
                Plan("ಸರಿ.", listOf(PlanStep.OpenApp("com.google.android.deskclock"))),
                emptyList(),
                "done",
            ),
        )
        assertFalse(
            c.learn(
                "ನನ್ನ ಆಪ್ ಓಪನ್ ಮಾಡು",
                Plan("சரி.", listOf(PlanStep.OpenApp("com.example.app"))),
                emptyList(),
                "done",
            ),
        )
        assertEquals(0, c.size)
    }

    @Test
    fun refusesToCacheTimerCancelPlansWithOnlySetTimerSteps() {
        val c = cache()
        assertFalse(
            c.learn(
                "3 நிமிஷத்துக்கு வச்ச timer-அ off பண்ணிட்டு, 15 நிமிஷத்துக்கு வச்ச ஒரு timer.",
                Plan("சரி, timer-அ மாத்திட்டேன்.", listOf(PlanStep.SetTimer(180), PlanStep.SetTimer(900))),
                emptyList(),
                "done",
            ),
        )
        assertFalse(
            c.learn(
                "stop the 3 minute timer",
                Plan("", listOf(PlanStep.SetTimer(180))),
                emptyList(),
                "done",
            ),
        )
        assertEquals(0, c.size)
        assertTrue(
            c.learn(
                "5 minute timer vai",
                Plan("", listOf(PlanStep.SetTimer(300))),
                emptyList(),
                "done",
            ),
        )
        assertEquals(1, c.size)
    }
}
