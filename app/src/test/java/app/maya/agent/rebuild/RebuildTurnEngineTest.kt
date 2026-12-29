package app.maya.agent.rebuild

import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.AppRef
import app.maya.contracts.CallPhase
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContactsPort
import app.maya.contracts.ContactRef
import app.maya.contracts.DeviceEnv
import app.maya.contracts.Evidence
import app.maya.contracts.ExecutorId
import app.maya.contracts.Grant
import app.maya.contracts.IntentId
import app.maya.contracts.IntentSpec
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhraseId
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Preflight
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.SettingsPage
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.TurnCtx
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult
import app.maya.policy.registry.CapabilityRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RebuildTurnEngineTest {
    private val phraseTable = PhraseTableHolder.table

    private class FakeContacts(private val contacts: List<ContactRef> = emptyList()) : ContactsPort {
        override fun all(): List<ContactRef> = contacts
        override fun byId(id: Long): ContactRef? = contacts.firstOrNull { it.contactId == id }
    }

    private class FakePackages(
        private val apps: List<AppRef> = emptyList(),
        private val enabled: Set<String> = apps.map { it.pkg }.toSet(),
    ) : PackagesPort {
        override fun launchable(): List<AppRef> = apps
        override fun isEnabled(pkg: String): Boolean = pkg in enabled
        override fun resolves(i: IntentSpec): List<String> = emptyList()
    }

    private class FakeActions : RebuildLegacyActions {
        val openedApps = mutableListOf<String>()
        val alarms = mutableListOf<Pair<Int, Int>>()
        val alarmsIn = mutableListOf<Int>()
        val timers = mutableListOf<Int>()
        val settings = mutableListOf<SettingsPage>()
        val torches = mutableListOf<Boolean>()
        var outcome: Boolean = true

        override fun openApp(pkg: String): Boolean {
            openedApps += pkg
            return outcome
        }

        override fun setAlarm(hour: Int, minute: Int): Boolean {
            alarms += hour to minute
            return outcome
        }

        override fun setAlarmIn(seconds: Int): Boolean {
            alarmsIn += seconds
            return outcome
        }

        override fun setTimer(seconds: Int): Boolean {
            timers += seconds
            return outcome
        }

        override fun openSettings(page: SettingsPage): Boolean {
            settings += page
            return outcome
        }

        override fun setTorch(on: Boolean): Boolean {
            torches += on
            return outcome
        }
    }

    private class ScriptedConfirmPort(private val results: MutableList<ConfirmResult>) : ConfirmPort {
        val calls = mutableListOf<ConfirmSpec>()

        override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
            calls += spec
            return results.removeAt(0)
        }
    }

    private class RecordingTelemetry : Telemetry {
        val events = mutableListOf<TelemetryEvent>()
        override fun emit(e: TelemetryEvent) {
            events += e
        }
    }

    private class RecordingLeg(
        override val id: ExecutorId,
        private val line: LineSpec = LineSpec(PhraseId("NOUI_APP_OPENED"), mapOf("Name" to LineArg.Name("Amma"))),
    ) : NoUiExecutor {
        val runs = mutableListOf<ResolvedIntent>()

        override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight = Preflight.Ok

        override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
            runs += ri
            return NoUiResult.Verified(Evidence.ApiReadback("test"), line, emptyList())
        }
    }

    private fun env(packages: PackagesPort = launcherPackages()): DeviceEnv = DeviceEnv(
        online = true,
        locked = false,
        locationOn = true,
        grants = Grant.entries.toSet(),
        callState = CallPhase.NONE,
        speakerOn = false,
        installed = packages,
    )

    private fun launcherPackages(): PackagesPort = FakePackages(
        apps = listOf(AppRef("com.google.android.youtube", "YouTube", null)),
    )

    private fun engine(
        debug: Boolean = true,
        actions: FakeActions = FakeActions(),
        packages: PackagesPort = launcherPackages(),
        allowlist: Set<IntentId> = REBUILD_ALLOWLIST,
        legs: Map<ExecutorId, NoUiExecutor> = LegacyNoUiExecutors.legs(actions),
        confirm: ConfirmPort = ScriptedConfirmPort(mutableListOf(ConfirmResult.Yes)),
        telemetry: Telemetry = NoOpTelemetry,
        onTrace: (String) -> Unit = {},
        speak: (String) -> Boolean = { true },
        isCancelled: (Long) -> Boolean = { false },
        contacts: ContactsPort = FakeContacts(),
        prefs: AccountPrefsPort = InMemoryAccountPrefs(),
        registry: CapabilityRegistry = CapabilityRegistry.loadFromClasspath(),
    ): RebuildTurnEngine = RebuildTurnEngine(
        debug = debug,
        baseRegistry = registry,
        allowlist = allowlist,
        legs = legs,
        contacts = contacts,
        packages = packages,
        prefs = prefs,
        confirm = confirm,
        overlay = NoOpOverlayPort,
        telemetry = telemetry,
        phraseTable = phraseTable,
        env = { env(packages) },
        isCancelled = isCancelled,
        onTrace = onTrace,
        speak = speak,
    )

    private fun request(
        text: String,
        lang: Lang = Lang.EN,
        wantsSpeech: Boolean = true,
        canSpeak: Boolean = true,
    ): RebuildRequest = RebuildRequest(text, lang, epoch = 1L, wantsSpeech = wantsSpeech, canSpeak = canSpeak)

    private fun assertNoSpeechOrSideEffects(actions: FakeActions, spoken: List<String>) {
        assertTrue(actions.openedApps.isEmpty())
        assertTrue(actions.alarms.isEmpty())
        assertTrue(actions.alarmsIn.isEmpty())
        assertTrue(actions.timers.isEmpty())
        assertTrue(actions.settings.isEmpty())
        assertTrue(actions.torches.isEmpty())
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun debugFlagOffReturnsNullWithNoSpeechOrExecutorCall() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val traces = mutableListOf<String>()
        val engine = engine(debug = false, actions = actions, speak = { spoken += it; true }, onTrace = { traces += it })

        assertNull(engine.handle(request("open youtube")))
        assertNull(engine.handle(request("set alarm for 7 am")))
        assertNull(engine.handle(request("turn on torch")))
        assertNoSpeechOrSideEffects(actions, spoken)
        assertTrue(traces.isEmpty())
        assertFalse(engine.hasPending())
    }

    @Test
    fun ruleAbstainReturnsNullWithoutSpeechOrSideEffects() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val traces = mutableListOf<String>()
        val engine = engine(actions = actions, speak = { spoken += it; true }, onTrace = { traces += it })

        assertNull(engine.handle(request("asdfghjkl")))
        assertNoSpeechOrSideEffects(actions, spoken)
        assertTrue(traces.isEmpty())
        assertNull(engine.state.pending)
        assertNull(engine.state.partial)
        assertTrue(engine.state.queue.isEmpty())
    }

    @Test
    fun nonAllowlistedIntentReturnsNullAndResetsStaleState() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val traces = mutableListOf<String>()
        val engine = engine(
            actions = actions,
            packages = FakePackages(apps = emptyList()),
            speak = { spoken += it; true },
            onTrace = { traces += it },
        )
        val refused = engine.handle(request("open youtube"))
        assertNotNull(refused)
        assertEquals("denied", refused!!.status)
        assertNotNull(engine.state.partial)

        traces.clear()
        spoken.clear()
        assertNull(engine.handle(request("call amma")))
        assertNoSpeechOrSideEffects(actions, spoken)
        assertTrue(traces.isEmpty())
        assertNull(engine.state.partial)
        assertNull(engine.state.pending)
        assertTrue(engine.state.queue.isEmpty())
    }

    @Test
    fun mixedAllowlistedAndNonAllowlistedUtteranceFallsBackToLegacy() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val engine = engine(actions = actions, speak = { spoken += it; true })
        val result = engine.handle(request("set alarm for 7 am and call amma"))
        assertNull(result)
        assertNoSpeechOrSideEffects(actions, spoken)
    }

    @Test
    fun allowlistedOpenAppRoutesToLegAndEmitsTrace() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val traces = mutableListOf<String>()
        val telemetry = RecordingTelemetry()
        val engine = engine(
            actions = actions,
            telemetry = telemetry,
            speak = { spoken += it; true },
            onTrace = { traces += it },
        )

        val result = engine.handle(request("open youtube"))
        assertNotNull(result)
        assertEquals("done", result!!.status)
        assertEquals(listOf("com.google.android.youtube"), actions.openedApps)
        assertEquals(listOf("rebuild: RULE → noui.apps"), traces)
        assertEquals(1, spoken.size)
        assertTrue(spoken.single().contains("YouTube"))
        assertFalse(spoken.single().contains("native review pending", ignoreCase = true))
        assertFalse(result.summary.contains("native review pending", ignoreCase = true))
        assertTrue(result.spoken)
        assertTrue(result.followUp)
    }

    @Test
    fun stripReviewMarkerRemovesEnglishHindiAndTamilPlaceholders() {
        assertEquals("Opened YouTube.", stripReviewMarker("Opened YouTube. (native review pending)"))
        assertEquals("YouTube खुल गया।", stripReviewMarker("YouTube खुल गया। (अनुवाद समीक्षा बाकी)"))
        assertEquals("YouTube திறந்தது.", stripReviewMarker("YouTube திறந்தது. (மொழிபெயர்ப்பு மதிப்பாய்வு நிலுவையில்)"))
    }

    @Test
    fun allowlistedAlarmSetRoutesToClockLeg() {
        val actions = FakeActions()
        val traces = mutableListOf<String>()
        val engine = engine(actions = actions, onTrace = { traces += it })

        val result = engine.handle(request("set alarm for 7 am"))
        assertNotNull(result)
        assertEquals("done", result!!.status)
        assertEquals(listOf(7 to 0), actions.alarms)
        assertEquals(listOf("rebuild: RULE → noui.clock"), traces)
    }

    @Test
    fun pendingQuestionSticksToRebuildForFollowUpAnswer() {
        val actions = FakeActions()
        val traces = mutableListOf<String>()
        val engine = engine(actions = actions, onTrace = { traces += it })

        val asked = engine.handle(request("set alarm"))
        assertNotNull(asked)
        assertEquals("ask", asked!!.status)
        assertTrue(engine.hasPending())

        traces.clear()
        val answered = engine.handle(request("7 am"))
        assertNotNull(answered)
        assertEquals("done", answered!!.status)
        assertEquals(listOf(7 to 0), actions.alarms)
        assertEquals(listOf("rebuild: RULE → noui.clock"), traces)
        assertFalse(engine.hasPending())
    }

    @Test
    fun confirmYesExecutesAndConfirmNoDoesNotFallBack() {
        val callAllowlist = setOf(IntentId.CALL)
        val contacts = FakeContacts(
            listOf(ContactRef(1L, "Amma", PhoneNumber("+919000000004"), false)),
        )

        val yesLeg = RecordingLeg(ExecutorId("noui.call"))
        val yesConfirm = ScriptedConfirmPort(mutableListOf(ConfirmResult.Yes))
        val yesEngine = engine(
            actions = FakeActions(),
            allowlist = callAllowlist,
            legs = mapOf(ExecutorId("noui.call") to yesLeg),
            confirm = yesConfirm,
            contacts = contacts,
        )
        val yesResult = yesEngine.handle(request("call amma"))
        assertNotNull(yesResult)
        assertEquals("done", yesResult!!.status)
        assertEquals(1, yesConfirm.calls.size)
        assertEquals(1, yesLeg.runs.size)
        assertEquals(IntentId.CALL, yesLeg.runs.single().intent)

        val noLeg = RecordingLeg(ExecutorId("noui.call"))
        val noConfirm = ScriptedConfirmPort(mutableListOf(ConfirmResult.No))
        val noEngine = engine(
            actions = FakeActions(),
            allowlist = callAllowlist,
            legs = mapOf(ExecutorId("noui.call") to noLeg),
            confirm = noConfirm,
            contacts = contacts,
        )
        val noResult = noEngine.handle(request("call amma"))
        assertNotNull(noResult)
        assertEquals("denied", noResult!!.status)
        assertEquals(1, noConfirm.calls.size)
        assertTrue(noLeg.runs.isEmpty())
    }

    @Test
    fun noUtteranceContentLeaksIntoTelemetryOrTrace() {
        val actions = FakeActions()
        val spoken = mutableListOf<String>()
        val traces = mutableListOf<String>()
        val telemetry = RecordingTelemetry()
        val engine = engine(
            actions = actions,
            telemetry = telemetry,
            speak = { spoken += it; true },
            onTrace = { traces += it },
        )
        val utterance = "open youtube"
        val result = engine.handle(request(utterance, wantsSpeech = false, canSpeak = false))
        assertNotNull(result)

        val utteranceLower = utterance.lowercase()
        assertTrue(traces.none { it.lowercase().contains(utteranceLower) })
        assertTrue(telemetry.events.none { it.toString().lowercase().contains(utteranceLower) })
        assertTrue(spoken.isEmpty())
    }

    private object PhraseTableHolder {
        val table = app.maya.speech.PhraseTable.load()
    }
}
