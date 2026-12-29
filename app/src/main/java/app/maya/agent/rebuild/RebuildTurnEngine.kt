package app.maya.agent.rebuild

import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ContactsPort
import app.maya.contracts.DialogueState
import app.maya.contracts.DeviceEnv
import app.maya.contracts.ExecutorId
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.OverlayPort
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhraseId
import app.maya.contracts.Telemetry
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.Understander
import app.maya.contracts.Utterance
import app.maya.dialogue.DefaultDialogueManager
import app.maya.orchestrator.router.ExecutorRouter
import app.maya.orchestrator.router.NoUiExecutor
import app.maya.orchestrator.turn.LineRenderer
import app.maya.orchestrator.turn.TurnOrchestrator
import app.maya.orchestrator.turn.TurnPorts
import app.maya.orchestrator.turn.TurnResult
import app.maya.policy.engine.DefaultPolicyEngine
import app.maya.policy.grounding.DefaultGroundingGate
import app.maya.policy.registry.CapabilityRegistry
import app.maya.resolve.DefaultEntityResolver
import app.maya.speech.PhraseTable
import app.maya.understand.rules.RuleTier

/**
 * Debug-build turn engine of the rebuild bridge (base design §3.1 pipeline, allowlist slice).
 *
 * It composes the pure-Kotlin pipeline — RuleTier understander → DefaultDialogueManager →
 * DefaultEntityResolver → DefaultGroundingGate → DefaultPolicyEngine → ExecutorRouter (legacy-backed
 * no-UI legs) → TurnOrchestrator — and runs it in front of legacy `MayaService.runTurn` for a small
 * closed allowlist. It is pure Kotlin (no `android.*` imports) so its decisions can be unit-tested
 * with fakes; Android adapters live in [AndroidRebuildLegs].
 *
 * Safeguards:
 *  - [debug] must be true (`BuildConfig.DEBUG`); otherwise `handle` returns null without touching
 *    the pipeline, so release builds can never reach the rebuild path.
 *  - The registry gets debug `shipped=true` overrides ONLY for [allowlist] and ONLY when [debug].
 *  - A fresh utterance that the rule tier abstains on, or whose labelled intent is outside
 *    [allowlist], returns null (legacy fallback) after resetting stale state, with no speech or
 *    side effects. A pending question always sticks to the rebuild path.
 *  - Cancelled/silent turns get a silent stopped result; nothing falls back after a side effect or
 *    confirm card was shown.
 */
class RebuildTurnEngine(
    private val debug: Boolean,
    private val baseRegistry: CapabilityRegistry,
    private val allowlist: Set<IntentId> = REBUILD_ALLOWLIST,
    private val legs: Map<ExecutorId, NoUiExecutor>,
    private val contacts: ContactsPort,
    private val packages: PackagesPort,
    private val prefs: AccountPrefsPort,
    private val confirm: ConfirmPort,
    private val overlay: OverlayPort,
    private val telemetry: Telemetry = NoOpTelemetry,
    private val phraseTable: PhraseTable = PhraseTable.load(),
    private val env: () -> DeviceEnv,
    private val isCancelled: (Long) -> Boolean = { false },
    private val onTrace: (String) -> Unit = {},
    private val speak: (String) -> Boolean = { false },
) {
    private val registry: CapabilityRegistry =
        if (debug) baseRegistry.withShippedOverrides(allowlist) else baseRegistry

    private val engineClock = SystemTurnClock()
    private val dialogue = DefaultDialogueManager(engineClock)
    private val ruleTier = RuleTier()

    private var orchestrator: TurnOrchestrator? = null

    /** Current dialogue state; exposed for tests and for the pending-question gate of the hook. */
    val state: DialogueState
        get() = orchestrator?.state ?: freshState(Lang.EN, 0L)

    /** True when a rebuild question is waiting for an answer; the hook then routes answers here first. */
    fun hasPending(): Boolean = orchestrator?.state?.pending != null

    /**
     * Runs one utterance through the rebuild pipeline. Returns null when legacy must handle the
     * utterance (disabled debug, abstain, or a non-allowlisted intent) and the rebuild must stay
     * silent with no side effect.
     */
    fun handle(req: RebuildRequest): RebuildTurnResult? {
        if (!debug) return null
        val u = RebuildUtterance.build(req.text, req.lang, req.source)
        val cancel = LegacyCancelToken { isCancelled(req.epoch) }
        val ctx = TurnCtx(TurnId(req.epoch), req.epoch, cancel, SystemTurnClock())
        if (cancel.isCancelled) return null

        val orch = orchestrator
        val pending = orch?.state?.pending
        if (pending == null) {
            // Fresh utterance: only the offline rule tier may admit it, and only an allowlisted intent.
            val current = orch?.state ?: freshState(req.lang, req.epoch)
            if (orch == null || current.lang != req.lang) {
                orchestrator = newOrchestrator(freshState(req.lang, req.epoch))
            }
            val active = orchestrator!!
            val tier = ruleTier.label(u, active.state, ctx)
            val items = (tier as? TierResult.Labelled)?.items.orEmpty()
            if (items.isEmpty() || items.any { it.intent !in allowlist }) {
                resetState(req.lang, req.epoch)
                return null
            }
            return runTurn(active, u, ctx, req)
        }
        return runTurn(orch!!, u, ctx, req)
    }

    /** Replaces the orchestrator with a fresh state; used on abstain/non-allowlist and language change. */
    private fun resetState(lang: Lang, epoch: Long) {
        orchestrator = newOrchestrator(freshState(lang, epoch))
    }

    private fun freshState(lang: Lang, epoch: Long): DialogueState = DialogueState(
        turnId = TurnId(epoch),
        epoch = epoch,
        lang = lang,
        queue = emptyList(),
        partial = null,
        flowCursor = null,
        filled = emptyMap(),
        pending = null,
        lastOutcome = null,
        clarifyBudget = CLARIFY_BUDGET,
        lastUtteranceText = null,
    )

    private fun newOrchestrator(initial: DialogueState): TurnOrchestrator {
        val router = ExecutorRouter(registry, noUiLegs = legs, flowLegs = emptyMap())
        val ports = TurnPorts(
            understander = understander,
            dialogue = dialogue,
            resolver = DefaultEntityResolver(contacts, packages, prefs),
            grounding = DefaultGroundingGate(),
            policy = DefaultPolicyEngine(registry),
            router = router,
            confirm = confirm,
            overlay = overlay,
            telemetry = telemetry,
            renderer = renderer,
        )
        return TurnOrchestrator(ports = ports, router = router, env = env, initialState = initial)
    }

    private val understander: Understander = RuleUnderstander()

    private val renderer = LineRenderer { line, lang -> phraseTable.render(line, lang).tts }

    private fun runTurn(orch: TurnOrchestrator, u: Utterance, ctx: TurnCtx, req: RebuildRequest): RebuildTurnResult {
        val result = orch.run(u, ctx)
        val intent = intentOf(orch.state, result)
        val trace = "rebuild: RULE → " + executorIdFor(intent)
        onTrace(trace)
        return when (result) {
            is TurnResult.Completed -> {
                val outcome = result.outcome
                val rendered = phraseTable.render(result.line, u.lang)
                val status = statusOf(outcome)
                val spoke = maybeSpeak(req, rendered.tts)
                RebuildTurnResult(
                    status = status,
                    summary = rendered.display,
                    steps = 1,
                    spoken = spoke,
                    followUp = outcome is Outcome.Verified,
                    logResult = true,
                    trace = trace,
                )
            }
            is TurnResult.Answered -> {
                val rendered = phraseTable.render(result.line, u.lang)
                val status = answeredStatus(result.line)
                val spoke = maybeSpeak(req, rendered.tts)
                RebuildTurnResult(
                    status = status,
                    summary = rendered.display,
                    steps = 1,
                    spoken = spoke,
                    followUp = false,
                    logResult = true,
                    trace = trace,
                )
            }
            is TurnResult.Cancelled -> silentStopped(trace)
            is TurnResult.Silent -> silentStopped(trace)
        }
    }

    private fun maybeSpeak(req: RebuildRequest, tts: String): Boolean =
        req.wantsSpeech && req.canSpeak && speak(tts)

    private fun silentStopped(trace: String): RebuildTurnResult = RebuildTurnResult(
        status = "stopped",
        summary = "",
        steps = 0,
        spoken = false,
        followUp = false,
        logResult = false,
        trace = trace,
    )

    /** Closed status string for a completed outcome, mirroring the legacy turn statuses. */
    private fun statusOf(o: Outcome): String = when (o) {
        is Outcome.Verified -> "done"
        is Outcome.Failed -> "execute_failed"
        is Outcome.Denied -> "denied"
        is Outcome.NeedsInput -> "ask"
        Outcome.Stopped -> "stopped"
    }

    /** Ask/clarify lines are questions (`ask`); exact cancels and policy refusals are `denied`. */
    private fun answeredStatus(line: LineSpec): String = when (line.id) {
        PhraseId("POLICY_ASK_SLOT"),
        PhraseId("POLICY_ASK_HEARD_NOT_FOUND"),
        PhraseId("POLICY_CLARIFY_CHOICE"),
        PhraseId("DIALOGUE_ANSWER_REASK"),
        PhraseId("DIALOGUE_ASK_LIMIT"),
        -> "ask"
        else -> "denied"
    }

    /** The intent that decided the turn: the partial label, or the resumed queue head. */
    private fun intentOf(state: DialogueState, result: TurnResult): IntentId? = when (result) {
        is TurnResult.Completed -> state.queue.firstOrNull()?.intent ?: state.partial?.intent
        is TurnResult.Answered -> state.queue.firstOrNull()?.intent ?: state.partial?.intent
        is TurnResult.Cancelled -> state.partial?.intent
        is TurnResult.Silent -> state.partial?.intent
    }

    /** Executor id for [intent] (closed id) or the intent name when the registry has no rule. */
    private fun executorIdFor(intent: IntentId?): String =
        intent?.let { id ->
            registry.capabilityOrNull(id)?.executors?.firstOrNull()?.id?.v ?: id.name
        } ?: "none"

    private companion object {
        /** Base design §7 clarify budget shared by a dialogue state. */
        const val CLARIFY_BUDGET = 2
    }
}
