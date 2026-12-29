package app.maya.orchestrator

import app.maya.contracts.AppRef
import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContactRef
import app.maya.contracts.ContactsPort
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueState
import app.maya.contracts.Evidence
import app.maya.contracts.ExecutorId
import app.maya.contracts.Grant
import app.maya.contracts.IntentSpec
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.OverlayPort
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Script
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.contracts.Word
import app.maya.contracts.Route
import app.maya.contracts.Telemetry
import app.maya.contracts.TelemetryEvent
import app.maya.contracts.DialogueManager
import app.maya.contracts.DialogueStep
import app.maya.contracts.Decision
import app.maya.contracts.EntityResolver
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingGate
import app.maya.contracts.PolicyEngine
import app.maya.contracts.HeaderMatch
import app.maya.contracts.LabelledIntent
import app.maya.contracts.AudioState
import app.maya.contracts.CallPhase
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.router.NoUiResult
import app.maya.orchestrator.turn.LineRenderer
import app.maya.orchestrator.turn.TurnPorts
import java.io.File
import java.util.concurrent.CancellationException

/** Deterministic clock; [advance] moves both readings. */
class FakeClock(startMs: Long = 0L) : Clock {
    private val start = startMs
    var currentMs: Long = startMs
        private set

    override fun nowMs(): Long = currentMs

    override fun elapsedMs(): Long = currentMs - start

    fun advance(ms: Long) {
        require(ms >= 0) { "advance must be non-negative" }
        currentMs += ms
    }
}

/** Scripted cancellation token; [cancel] flips the flag and [throwIfCancelled] throws. */
class FakeCancelToken(cancelled: Boolean = false) : CancelToken {
    override var isCancelled: Boolean = cancelled
        private set

    fun cancel() {
        isCancelled = true
    }

    override fun throwIfCancelled() {
        if (isCancelled) throw CancellationException("turn cancelled")
    }
}

/** Recording telemetry sink; PRIV-1-safe because the events carry no content. */
class RecordingTelemetry : Telemetry {
    val events = mutableListOf<TelemetryEvent>()

    override fun emit(e: TelemetryEvent) {
        events += e
    }
}

/** Shared call log so tests can assert cross-port ordering (card before prompt before listen). */
class CallLog {
    val entries = mutableListOf<String>()

    fun add(name: String) {
        entries += name
    }
}

/** Recording overlay; drops the card into [log] so ordering with [ScriptedConfirm] is observable. */
class RecordingOverlay(private val log: CallLog = CallLog()) : OverlayPort {
    val shown = mutableListOf<ConfirmCard>()
    val pills = mutableListOf<AudioState>()
    var hideCount = 0
        private set
    val logs: MutableList<String> get() = log.entries

    override fun showCard(c: ConfirmCard) {
        shown += c
        log.add("showCard")
    }

    override fun hideCard() {
        hideCount++
        log.add("hideCard")
    }

    override fun pill(state: AudioState) {
        pills += state
        log.add("pill")
    }

    override fun hideForAction(ms: Int) {
        log.add("hideForAction")
    }
}

/** Scripted confirm port; logs prompt, handOff and listen inside the one confirm call. */
class ScriptedConfirm(val results: MutableList<ConfirmResult> = mutableListOf(), private val log: CallLog = CallLog()) : ConfirmPort {
    val specs = mutableListOf<ConfirmSpec>()
    val calls: Int get() = specs.size
    var fallback: ConfirmResult = ConfirmResult.Yes

    override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
        specs += spec
        log.add("prompt")
        log.add("handOff")
        log.add("listen")
        return if (results.isNotEmpty()) results.removeAt(0) else fallback
    }
}

/** Scripted understander that can cancel the token mid-call to model a `Resumed` epoch bump. */
class ScriptedUnderstander(
    var result: Understanding = Understanding.Labels(emptyList()),
    private val cancelOnCall: FakeCancelToken? = null,
) : app.maya.contracts.Understander {
    val calls = mutableListOf<Utterance>()

    override fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding {
        calls += u
        cancelOnCall?.cancel()
        return result
    }
}

/** Fixed resolver; records each label and returns the configured [Resolution]. */
class ScriptedResolver(private var resolution: Resolution? = null) : EntityResolver {
    val resolved = mutableListOf<LabelledIntent>()
    var fallback: (LabelledIntent, Utterance, DialogueState, TurnCtx) -> Resolution = { li, _, _, _ ->
        Resolution.Resolved(ResolvedIntent(li.intent, emptyMap(), li, false))
    }

    override fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution {
        resolved += li
        return resolution ?: fallback(li, u, d, ctx)
    }

    override fun matchHeader(expected: ContactRef, headerText: String, resolvedNumber: PhoneNumber?): HeaderMatch =
        HeaderMatch.MATCH
}

/** Fixed grounding gate. */
class ScriptedGrounding(var result: Grounding = Grounding.Ok) : GroundingGate {
    override fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding = result
}

/** Scripted policy engine over the real [app.maya.policy.engine.DefaultPolicyEngine] or a fixed decision. */
class ScriptedPolicy(var decision: Decision? = null) : PolicyEngine {
    var delegate: PolicyEngine? = null
    val calls = mutableListOf<Pair<Resolution, Grounding?>>()

    override fun decide(
        r: Resolution,
        g: Grounding?,
        u: Utterance,
        d: DialogueState,
        env: DeviceEnv,
    ): Decision {
        calls += r to g
        return decision ?: delegate!!.decide(r, g, u, d, env)
    }
}

/** In-memory contact list. */
class TestContacts(var contacts: List<ContactRef> = emptyList()) : ContactsPort {
    override fun all(): List<ContactRef> = contacts

    override fun byId(id: Long): ContactRef? = contacts.firstOrNull { it.contactId == id }
}

/** In-memory package inventory. */
class TestPackages(var launchableApps: List<AppRef> = emptyList(), var enabled: Set<String> = emptySet()) : PackagesPort {
    override fun launchable(): List<AppRef> = launchableApps

    override fun isEnabled(pkg: String): Boolean = pkg in enabled

    override fun resolves(i: IntentSpec): List<String> = emptyList()
}

/** Recording no-UI leg; the single place a turn may cause a side effect. */
class RecordingNoUi(
    override val id: ExecutorId,
    var runResult: (ResolvedIntent) -> NoUiResult = {
        NoUiResult.Verified(Evidence.ApiReadback("test"), LineSpec(PhraseId("test.done")), emptyList())
    },
    var preflightResult: Preflight = Preflight.Ok,
) : NoUiExecutor {
    val preflights = mutableListOf<ResolvedIntent>()
    val runs = mutableListOf<ResolvedIntent>()

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight {
        preflights += ri
        return preflightResult
    }

    override fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult {
        runs += ri
        return runResult(ri)
    }
}

/** Renderer that records the rendered lines without a phrase table. */
class RecordingRenderer : LineRenderer {
    val lines = mutableListOf<LineSpec>()

    override fun render(line: LineSpec, lang: Lang): String {
        lines += line
        return line.id.v
    }
}

/** Account preferences fixture for the resolver and flow legs. */
class TestPrefs(initial: app.maya.contracts.AccountPrefsData = app.maya.contracts.AccountPrefsData()) :
    app.maya.contracts.AccountPrefsPort {
    var current: app.maya.contracts.AccountPrefsData = initial
        private set

    override fun get(): app.maya.contracts.AccountPrefsData = current

    override fun update(f: (app.maya.contracts.AccountPrefsData) -> app.maya.contracts.AccountPrefsData) {
        current = f(current)
    }
}

/** Test support shared by the orchestrator tests. */
object TestSupport {
    fun utterance(text: String, lang: Lang = Lang.EN, script: Script = Script.LATIN): Utterance {
        val words = text.split(" ").mapIndexed { index, w ->
            val start = text.indexOf(w)
            Word(w, index * 100, index * 100 + 100, start, start + w.length)
        }
        return Utterance(
            text = text,
            words = words,
            script = script,
            lang = lang,
            sttLangTag = lang.name.lowercase(),
            quality = AudioQuality(-40f, 500, false, Route.PHONE_MIC),
            source = UttSource.TYPED_DEBUG,
        )
    }

    fun dialogueState(lang: Lang = Lang.EN): DialogueState = DialogueState(
        turnId = TurnId(1),
        epoch = 1,
        lang = lang,
        queue = emptyList(),
        partial = null,
        flowCursor = null,
        filled = emptyMap(),
        pending = null,
        lastOutcome = null,
        clarifyBudget = 2,
        lastUtteranceText = null,
    )

    fun env(online: Boolean = true, locked: Boolean = false, locationOn: Boolean = true, speakerOn: Boolean = false):
        DeviceEnv = DeviceEnv(
            online = online,
            locked = locked,
            locationOn = locationOn,
            grants = Grant.entries.toSet(),
            callState = CallPhase.NONE,
            speakerOn = speakerOn,
            installed = TestPackages(
                launchableApps = listOf(
                    AppRef("com.whatsapp", "WhatsApp", "whatsapp"),
                    AppRef("com.google.android.youtube", "YouTube", "youtube"),
                    AppRef("com.spotify.music", "YT Music", "ytmusic"),
                ),
                enabled = setOf("com.whatsapp", "com.google.android.youtube", "com.spotify.music"),
            ),
        )

    fun ports(
        understander: app.maya.contracts.Understander = ScriptedUnderstander(),
        dialogue: DialogueManager = app.maya.dialogue.DefaultDialogueManager(FakeClock()),
        resolver: EntityResolver = ScriptedResolver(),
        grounding: GroundingGate = ScriptedGrounding(),
        policy: PolicyEngine = ScriptedPolicy(),
        router: app.maya.contracts.ExecutorRouter = app.maya.orchestrator.router.ExecutorRouter(
            app.maya.policy.registry.CapabilityRegistry.loadFromClasspath(),
        ),
        confirm: ConfirmPort = ScriptedConfirm(),
        overlay: OverlayPort = RecordingOverlay(),
        telemetry: Telemetry = RecordingTelemetry(),
        renderer: LineRenderer = RecordingRenderer(),
    ): TurnPorts = TurnPorts(understander, dialogue, resolver, grounding, policy, router, confirm, overlay, telemetry, renderer)

    fun ctx(
        clock: Clock = FakeClock(),
        cancel: CancelToken = FakeCancelToken(),
        turnId: Long = 1,
        epoch: Long = 1,
    ): TurnCtx = TurnCtx(TurnId(turnId), epoch, cancel, clock)

    /** Locates the repository root from the test working directory. */
    fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("cannot locate Maya repository root from ${File("").absolutePath}")
    }

    /** A capability registry copy where every row is shipped, so §3.5 rows 4–8 are reachable. */
    fun shippedRegistry(): app.maya.policy.registry.CapabilityRegistry {
        val root = repoRoot()
        val shipped = File(root, "policy/capabilities.json").readText()
            .replace("\"shipped\": false", "\"shipped\": true")
        return app.maya.policy.registry.CapabilityRegistry.parse(
            shipped,
            File(root, "policy/settings_pages.json").readText(),
        )
    }
}
