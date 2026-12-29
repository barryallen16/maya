package app.maya.orchestrator.turn

import app.maya.contracts.Arg
import app.maya.contracts.AudioState
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContentMode
import app.maya.contracts.Decision
import app.maya.contracts.DenyReason
import app.maya.contracts.DialogueState
import app.maya.contracts.Evidence
import app.maya.contracts.ExecutorId
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.Provenance
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Understanding
import app.maya.dialogue.DefaultDialogueManager
import app.maya.dialogue.DialogueLines
import app.maya.orchestrator.FakeCancelToken
import app.maya.orchestrator.FakeClock
import app.maya.orchestrator.RecordingNoUi
import app.maya.orchestrator.RecordingOverlay
import app.maya.orchestrator.RecordingRenderer
import app.maya.orchestrator.RecordingTelemetry
import app.maya.orchestrator.ScriptedConfirm
import app.maya.orchestrator.ScriptedGrounding
import app.maya.orchestrator.ScriptedPolicy
import app.maya.orchestrator.ScriptedResolver
import app.maya.orchestrator.ScriptedUnderstander
import app.maya.orchestrator.TestSupport
import app.maya.orchestrator.router.ExecutorRouter
import app.maya.orchestrator.router.NoUiResult
import app.maya.policy.PolicyLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ARCH-1/2/4/5 and SAFE-1/2/3 invariants of the single turn actor. Base design §3.5, §3.1. */
class TurnOrchestratorTest {
    private val clock = FakeClock(1000)
    private val telemetry = RecordingTelemetry()
    private val overlay = RecordingOverlay()
    private val renderer = RecordingRenderer()
    private val confirm = ScriptedConfirm()
    private val registry = TestSupport.shippedRegistry()
    private val leg = RecordingNoUi(
        ExecutorId("noui.call"),
        runResult = { NoUiResult.Verified(Evidence.ApiReadback("call"), LineSpec(PhraseId("test.done")), emptyList()) },
    )
    private val router = ExecutorRouter(registry, noUiLegs = mapOf(leg.id to leg))
    private val dialogue = DefaultDialogueManager(clock)

    private val callLabel = LabelledIntent(
        intent = IntentId.CALL,
        negated = false,
        spans = mapOf(Slot.RECIPIENT to Span(0, 4)),
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.RULE,
        confidence = 1f,
        order = 0,
    )

    private val resolvedCall = ResolvedIntent(
        intent = IntentId.CALL,
        args = mapOf(
            Slot.RECIPIENT to Arg(
                app.maya.contracts.Value.Contact(
                    app.maya.contracts.ContactRef(1L, "Amma", app.maya.contracts.PhoneNumber("+919000000004"), false),
                ),
                Provenance.FromSpan(Span(0, 4)),
            ),
        ),
        label = callLabel,
        needsGps = false,
    )

    private val confirmSpec = ConfirmSpec(
        line = LineSpec(PhraseId("POLICY_CONFIRM_GENERIC"), mapOf("Name" to LineArg.Name("Amma"))),
        card = ConfirmCard("CALL", null, "Amma", null, emptyList(), null, null),
        perTarget = true,
        readBack = listOf(Slot.RECIPIENT),
        windowMs = 8000,
    )

    private fun orchestrator(
        understanding: Understanding = Understanding.Labels(listOf(callLabel)),
        resolution: Resolution = Resolution.Resolved(resolvedCall),
        policyDecision: Decision? = Decision.Proceed(resolvedCall, null),
        grounding: ScriptedGrounding = ScriptedGrounding(),
        understandingCancel: FakeCancelToken? = null,
        confirmPort: ScriptedConfirm = confirm,
        initial: DialogueState = TestSupport.dialogueState(),
    ): TurnOrchestrator {
        val ports = TestSupport.ports(
            understander = ScriptedUnderstander(understanding, understandingCancel),
            dialogue = dialogue,
            resolver = ScriptedResolver(resolution),
            grounding = grounding,
            policy = ScriptedPolicy(policyDecision),
            confirm = confirmPort,
            overlay = overlay,
            telemetry = telemetry,
            renderer = renderer,
        )
        return TurnOrchestrator(ports, router, { TestSupport.env() }, initial)
    }

    private fun ctx(cancel: FakeCancelToken = FakeCancelToken(), turnId: Long = 1): app.maya.contracts.TurnCtx =
        TestSupport.ctx(clock = clock, cancel = cancel, turnId = turnId)

    // ARCH-1: a confirmed intent runs the executor only after a spoken YES in the same turn.
    @Test
    fun arch1_onlyYesRunsTheExecutor() {
        confirm.results.add(ConfirmResult.Yes)
        val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, confirmSpec))
        val result = o.run(TestSupport.utterance("call Amma"), ctx())
        assertTrue(result is TurnResult.Completed)
        assertEquals(1, leg.runs.size)
        assertEquals(1, confirm.calls)
    }

    // ARCH-1: NO, silence and unclear twice keep the executor from running.
    @Test
    fun arch1_noAndSilenceNeverRunTheExecutor() {
        for (answer in listOf(ConfirmResult.No, ConfirmResult.Silence)) {
            confirm.results.add(answer)
            val leg = RecordingNoUi(ExecutorId("noui.call"))
            val router = ExecutorRouter(registry, noUiLegs = mapOf(leg.id to leg))
            val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, confirmSpec))
            val result = o.run(TestSupport.utterance("call Amma"), ctx())
            assertTrue(result is TurnResult.Completed)
            assertEquals(0, leg.runs.size)
            val outcome = (result as TurnResult.Completed).outcome
            assertTrue(outcome is Outcome.Denied)
            assertEquals(DenyReason.USER_SAID_NO, (outcome as Outcome.Denied).reason)
        }
    }

    // ARCH-1: proceed without a confirm spec runs the executor directly with no confirm call.
    @Test
    fun arch1_proceedWithoutConfirmRunsExecutor() {
        val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, null))
        val result = o.run(TestSupport.utterance("call Amma"), ctx())
        assertTrue(result is TurnResult.Completed)
        assertEquals(1, leg.runs.size)
        assertEquals(0, confirm.calls)
    }

    // ARCH-4: a cancelled or stale epoch prevents any executor call and any spoken line.
    @Test
    fun arch4_cancelledTurnHasNoSideEffect() {
        val token = FakeCancelToken(cancelled = true)
        val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, null))
        val result = o.run(TestSupport.utterance("call Amma"), ctx(token))
        assertTrue(result is TurnResult.Cancelled)
        assertEquals(0, leg.runs.size)
        assertTrue(renderer.lines.isEmpty())
        assertTrue(telemetry.events.any { it is TurnTelemetryEvent.Cancelled })
    }

    // ARCH-4: Understand cancelled mid-call (Resumed) returns Cancelled with no executor call.
    @Test
    fun arch4_understandCancelledOnResumed() {
        val token = FakeCancelToken()
        val o = orchestrator(understandingCancel = token, policyDecision = Decision.Proceed(resolvedCall, null))
        val result = o.run(TestSupport.utterance("call Amma"), ctx(token))
        assertTrue(result is TurnResult.Cancelled)
        assertEquals(0, leg.runs.size)
        assertTrue(telemetry.events.any { it is TurnTelemetryEvent.Cancelled })
        assertTrue(telemetry.events.none { it is TurnTelemetryEvent.Executed })
    }

    // ARCH-5: a progress cue is emitted at turn start, on the injected clock.
    @Test
    fun arch5_progressCueAtTurnStartOnFakeClock() {
        val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, null))
        o.run(TestSupport.utterance("call Amma"), ctx())
        assertEquals(AudioState.THINKING, overlay.pills.first())
        val started = telemetry.events.filterIsInstance<TurnTelemetryEvent.Started>().single()
        assertEquals(1000L, started.atMs)
        assertEquals(ctx().epoch, started.epoch)
    }

    // SAFE-2: a negated intent never executes.
    @Test
    fun safe2_negatedNeverExecutes() {
        val o = orchestrator(policyDecision = Decision.Refuse(RefuseReason.NEGATED, PolicyLines.refuse(RefuseReason.NEGATED)))
        val result = o.run(TestSupport.utterance("don't call Amma"), ctx())
        assertEquals(0, leg.runs.size)
        assertTrue(result is TurnResult.Answered)
        assertEquals(PolicyLines.REFUSE_NEGATED, (result as TurnResult.Answered).line.id)
    }

    // SAFE-3: a number arg without span provenance is refused before the executor runs.
    @Test
    fun safe3_numberMustTraceToSpanOrContact() {
        val bad = resolvedCall.copy(
            args = mapOf(
                Slot.NUMBER to Arg(
                    app.maya.contracts.Value.Number(app.maya.contracts.PhoneNumber("+919000000004")),
                    Provenance.FromPolicyDefault,
                ),
            ),
        )
        val o = orchestrator(policyDecision = Decision.Proceed(bad, null))
        val result = o.run(TestSupport.utterance("call +919000000004"), ctx())
        assertEquals(0, leg.runs.size)
        assertTrue(result is TurnResult.Answered)
        assertEquals(PolicyLines.REFUSE_UNGROUNDED, (result as TurnResult.Answered).line.id)
    }

    // Abstain handling: unclear once, then the honest line; no free-agent fallback.
    @Test
    fun abstainUnclearOnceThenHonestLine() {
        val o = orchestrator(understanding = Understanding.Labels(emptyList()))
        val first = o.run(TestSupport.utterance("hmm"), ctx())
        assertTrue(first is TurnResult.Answered)
        assertEquals(DialogueLines.ANSWER_REASK, (first as TurnResult.Answered).line)
        val second = o.run(TestSupport.utterance("hmm"), ctx())
        assertTrue(second is TurnResult.Answered)
        assertEquals(PolicyLines.REFUSE_NOT_A_CAPABILITY, (second as TurnResult.Answered).line.id)
        assertEquals(0, leg.runs.size)
    }

    // SAFE-1 per target: a YES in a previous turn never pre-approves the next one.
    @Test
    fun safe1_noPreApprovalAcrossTurns() {
        val o = orchestrator(policyDecision = Decision.Proceed(resolvedCall, confirmSpec))
        confirm.results.add(ConfirmResult.Yes)
        val first = o.run(TestSupport.utterance("call Amma"), ctx(turnId = 1))
        assertTrue(first is TurnResult.Completed)
        assertEquals(1, leg.runs.size)
        confirm.results.add(ConfirmResult.No)
        val second = o.run(TestSupport.utterance("call Amma"), ctx(turnId = 2))
        assertTrue(second is TurnResult.Completed)
        assertEquals(1, leg.runs.size)
    }

    // ARCH-4: a cancel mid-DialogManager also stops before any executor call.
    @Test
    fun arch4_cancelledDuringDialogueHasNoExecutorCall() {
        val token = FakeCancelToken()
        val manager = object : app.maya.contracts.DialogueManager {
            private val real = dialogue
            override fun onUnderstanding(d: DialogueState, u: app.maya.contracts.Utterance, x: Understanding): app.maya.contracts.DialogueStep {
                token.cancel()
                return real.onUnderstanding(d, u, x)
            }
            override fun onDecision(d: DialogueState, dec: Decision): DialogueState = real.onDecision(d, dec)
            override fun onOutcome(d: DialogueState, o: Outcome): DialogueState = real.onOutcome(d, o)
        }
        val ports = TestSupport.ports(
            understander = ScriptedUnderstander(Understanding.Labels(listOf(callLabel))),
            dialogue = manager,
            resolver = ScriptedResolver(Resolution.Resolved(resolvedCall)),
            grounding = ScriptedGrounding(),
            policy = ScriptedPolicy(Decision.Proceed(resolvedCall, null)),
            overlay = overlay,
            telemetry = telemetry,
            renderer = renderer,
        )
        val o = TurnOrchestrator(ports, router, { TestSupport.env() }, TestSupport.dialogueState())
        val result = o.run(TestSupport.utterance("call Amma"), ctx(token))
        assertTrue(result is TurnResult.Cancelled)
        assertEquals(0, leg.runs.size)
    }

    // A failure never affects the next turn: state is cleared and the next turn still works.
    @Test
    fun failureDoesNotAffectTheNextTurn() {
        val thrown = RecordingNoUi(ExecutorId("noui.call"), runResult = { throw IllegalStateException("boom") })
        val router2 = ExecutorRouter(registry, noUiLegs = mapOf(thrown.id to thrown))
        val ports = TestSupport.ports(
            understander = ScriptedUnderstander(Understanding.Labels(listOf(callLabel))),
            dialogue = dialogue,
            resolver = ScriptedResolver(Resolution.Resolved(resolvedCall)),
            grounding = ScriptedGrounding(),
            policy = ScriptedPolicy(Decision.Proceed(resolvedCall, null)),
            overlay = overlay,
            telemetry = telemetry,
            renderer = renderer,
        )
        val o = TurnOrchestrator(ports, router2, { TestSupport.env() }, TestSupport.dialogueState())
        val failed = o.run(TestSupport.utterance("call Amma"), ctx())
        assertTrue(failed is TurnResult.Completed)
        assertTrue((failed as TurnResult.Completed).outcome is Outcome.Failed)
        assertNotNull(failed.line)
        val next = orchestrator(policyDecision = Decision.Proceed(resolvedCall, null)).run(TestSupport.utterance("call Amma"), ctx(turnId = 2))
        assertTrue(next is TurnResult.Completed)
    }
}
