package app.maya.testkit

import app.maya.contracts.AppRef
import app.maya.contracts.AudioState
import app.maya.contracts.CallPhase
import app.maya.contracts.CapturePurpose
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ContactRef
import app.maya.contracts.EotEvent
import app.maya.contracts.IntentSpec
import app.maya.contracts.Lang
import app.maya.contracts.ListenMode
import app.maya.contracts.ListenResult
import app.maya.contracts.MessageChannel
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakePortsTest {
    @Test
    fun confirmPortScriptsResultsInOrderAndRecordsCalls() {
        val fake = FakeConfirmPort(ConfirmResult.No, ConfirmResult.Silence)
        val ctx = TestFixtures.ctx()
        val spec = TestFixtures.confirmationSpec()
        assertEquals(ConfirmResult.No, fake.confirm(spec, Lang.TA, ctx))
        assertEquals(ConfirmResult.Silence, fake.confirm(spec, Lang.EN, ctx))
        assertEquals(ConfirmResult.Yes, fake.confirm(spec, Lang.HI, ctx))
        assertEquals(3, fake.calls.size)
        assertEquals(listOf(Lang.TA, Lang.EN, Lang.HI), fake.calls.map { it.lang })
    }

    @Test
    fun overlayPortRecordsCardsPillsAndHide() {
        val fake = FakeOverlayPort()
        val card = TestFixtures.confirmationSpec().card
        fake.showCard(card)
        assertTrue(fake.cardVisible)
        fake.pill(AudioState.THINKING)
        fake.hideForAction(120)
        fake.hideCard()
        assertFalse(fake.cardVisible)
        assertEquals(listOf(card), fake.shownCards)
        assertEquals(listOf(AudioState.THINKING), fake.pillStates)
        assertEquals(listOf(120), fake.hideForActionMs)
        assertEquals(1, fake.hideCardCount)
    }

    @Test
    fun llmPortReturnsQueuedThenDefaultResults() {
        val fake = FakeLlmPort()
        val ctx = TestFixtures.ctx()
        val request = app.maya.contracts.LlmRequest("prefix", "turn", "{}", 100, app.maya.contracts.LlmPurpose.LABEL)
        fake.enqueueChat(app.maya.contracts.LlmResult.Err(app.maya.contracts.LlmErrorKind.TIMEOUT))
        assertEquals(
            app.maya.contracts.LlmResult.Err(app.maya.contracts.LlmErrorKind.TIMEOUT),
            fake.chatJson(request, ctx),
        )
        assertEquals(app.maya.contracts.LlmResult.Ok("{}", 0), fake.chatJson(request, ctx))
        assertEquals(2, fake.chatRequests.size)
        val vision = app.maya.contracts.VisionRequest("prefix", "turn", ByteArray(0), "{}", 50)
        assertEquals(app.maya.contracts.LlmResult.Ok("{}", 0), fake.vision(vision, ctx))
        assertEquals(1, fake.visionRequests.size)
    }

    @Test
    fun contactsKeyValueAndPackagesFakesRecordAndReturnScriptedValues() {
        val contact = ContactRef(1L, "Synthetic Contact", PhoneNumber("+919000000001"), true)
        val contacts = FakeContactsPort(listOf(contact))
        assertEquals(listOf(contact), contacts.all())
        assertEquals(contact, contacts.byId(1L))
        assertNull(contacts.byId(2L))
        assertEquals(listOf(1L, 2L), contacts.idLookups)

        val store = FakeKeyValueStore()
        assertNull(store.get("missing"))
        store.put("k", "v")
        assertEquals("v", store.get("k"))
        store.put("k", null)
        assertNull(store.get("k"))
        assertEquals(listOf("missing", "k", "k"), store.gets)
        assertEquals(listOf("k" to "v", "k" to null), store.puts)

        val spec = IntentSpec("android.intent.action.VIEW", null, null, emptySet())
        val app = AppRef("app.test", "Test App", "test.model")
        val packages = FakePackagesPort(
            launchableApps = listOf(app),
            enabledPackages = setOf("app.test"),
            resolutions = mapOf(spec to listOf("app.test")),
        )
        assertEquals(listOf(app), packages.launchable())
        assertTrue(packages.isEnabled("app.test"))
        assertFalse(packages.isEnabled("app.other"))
        assertEquals(listOf("app.test"), packages.resolves(spec))
        assertEquals(emptyList<String>(), packages.resolves(IntentSpec("x", null, null, emptySet())))
        assertEquals(listOf("app.test", "app.other"), packages.enabledQueries)
    }

    @Test
    fun listenerEmitsScriptedEotEventsAndReturnsResult() {
        val lease = FakeCaptureLease(CapturePurpose.COMMAND)
        val heard = ListenResult.Heard(TestFixtures.utterance())
        val fake = FakeListener(result = heard, eotEvents = listOf(EotEvent.Complete(false)))
        val events = mutableListOf<EotEvent>()
        assertEquals(heard, fake.listen(lease, ListenMode.COMMAND, TestFixtures.ctx()) { events += it })
        assertEquals(listOf(EotEvent.Complete(false)), events)
        assertEquals(ListenMode.COMMAND, fake.calls.single().mode)
    }

    @Test
    fun accountPrefsPlanCacheAndMemoryFakesBehave() {
        val prefs = FakeAccountPrefsPort()
        assertEquals(MessageChannel.WHATSAPP, prefs.get().messageChannelByContact[1L] ?: MessageChannel.WHATSAPP)
        prefs.get()
        prefs.update { it.copy(ridePayment = "UPI") }
        assertEquals("UPI", prefs.current.ridePayment)
        assertEquals(1, prefs.updates.size)
        assertEquals(2, prefs.getCalls)

        val cache = FakePlanCachePort()
        val u = TestFixtures.utterance("call synthetic contact")
        val li = TestFixtures.labelled()
        assertNull(cache.lookup(u))
        cache.seed(u, li)
        assertEquals(li, cache.lookup(u))
        val verified = app.maya.contracts.Outcome.Verified(
            app.maya.contracts.Evidence.SendResult(true),
            app.maya.contracts.LineSpec(app.maya.contracts.PhraseId("test.sent")),
            emptyList(),
        )
        cache.onVerified(u, li, verified)
        cache.onReplayFailed(app.maya.contracts.MemoryKey.PlanTemplate(7L))
        assertEquals(listOf(u to li), cache.verified)
        assertEquals(listOf(app.maya.contracts.MemoryKey.PlanTemplate(7L)), cache.replayFailedKeys)

        val memory = FakeMemoryPort(planCache = cache, prefs = prefs, personalFacts = listOf("fact"))
        assertEquals(listOf("fact"), memory.facts())
        assertEquals(1, memory.factsCalls)
        assertNotNull(memory.planCache)
    }

    @Test
    fun audioSessionScriptsLeasesHandOffCallPhaseAndListeners() {
        val session = FakeAudioSession(currentState = AudioState.IDLE)
        val ctx = TestFixtures.ctx()
        val states = mutableListOf<AudioState>()
        session.addListener { states += it }
        session.transition(AudioState.LISTENING)
        assertEquals(AudioState.LISTENING, session.state())
        assertEquals(listOf(AudioState.LISTENING), states)
        val capture = session.acquireCapture(CapturePurpose.COMMAND, ctx)
        assertNotNull(capture)
        assertEquals(Route.PHONE_MIC, capture!!.route)
        assertNotNull(session.handOff(FakePlaybackLease(), CapturePurpose.YES_NO, ctx))
        session.transition(AudioState.IDLE)
        session.captureAvailable = false
        assertNull(session.acquireCapture(CapturePurpose.WAKE, ctx))
        assertEquals(CallPhase.NONE, session.callPhase())
        assertEquals(
            listOf(CapturePurpose.COMMAND, CapturePurpose.YES_NO, CapturePurpose.WAKE),
            session.capturePurposes,
        )
    }
}
