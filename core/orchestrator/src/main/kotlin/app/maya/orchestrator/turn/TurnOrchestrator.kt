package app.maya.orchestrator.turn

import app.maya.contracts.AudioState
import app.maya.contracts.Decision
import app.maya.contracts.DenyReason
import app.maya.contracts.DeviceEnv
import app.maya.contracts.DialogueState
import app.maya.contracts.DialogueStep
import app.maya.contracts.Grounding
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.Preflight
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance
import app.maya.contracts.Value
import app.maya.dialogue.DialogueLines
import app.maya.orchestrator.confirm.ConfirmFlow
import app.maya.orchestrator.confirm.ConfirmOutcome
import app.maya.orchestrator.router.ExecutorRouter
import app.maya.orchestrator.router.RouteResult
import app.maya.policy.PolicyLines
import java.util.concurrent.CancellationException

/**
 * Single turn actor of base design §3.1. Sequences the pipeline in fixed order and never lets one
 * component call another: Understand → DialogueManager → EntityResolver → GroundingGate →
 * PolicyEngine → (ConfirmFlow) → ExecutorRouter → Executor → Outcome → one line + typed telemetry.
 *
 * Cancelled or stale-epoch turns stop before any side effect: no executor call, no spoken line,
 * no state change. A failure never leaks into the next turn: every path clears `pending` through
 * `DialogueManager.onOutcome`/`onDecision`. No free-agent fallback exists.
 */
class TurnOrchestrator(
    private val ports: TurnPorts,
    private val router: ExecutorRouter,
    private val env: () -> DeviceEnv,
    initialState: DialogueState,
) {
    /** Conversation state carried across turns; owned by the single turn actor. */
    var state: DialogueState = initialState
        private set

    private var unclearCount: Int = 0
    private var noiseCount: Int = 0

    private val confirmFlow = ConfirmFlow(
        overlay = ports.overlay,
        confirm = ports.confirm,
        sos = { ri -> ri.intent == IntentId.SOS },
        redecide = { u, d, ctx -> redecode(u, d, ctx) },
    )

    /** Runs one turn; the turn ends with at most one spoken outcome line. */
    fun run(u: Utterance, ctx: TurnCtx): TurnResult {
        val startedAt = ctx.clock.nowMs()
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.UNDERSTAND)
        ports.overlay.pill(AudioState.THINKING)
        ports.telemetry.emit(TurnTelemetryEvent.Started(ctx.turnId, ctx.epoch, startedAt))
        try {
            return turn(u, ctx)
        } catch (e: CancellationException) {
            return cancelled(ctx, TurnStage.UNDERSTAND)
        } catch (t: Throwable) {
            return failureLine(u, ctx)
        } finally {
            ports.overlay.hideCard()
            ports.overlay.pill(AudioState.IDLE)
        }
    }

    private fun turn(u: Utterance, ctx: TurnCtx): TurnResult {
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.UNDERSTAND)
        val x = ports.understander.understand(u, state, ctx)
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.UNDERSTAND))
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.UNDERSTAND)
        val step = ports.dialogue.onUnderstanding(state, u, x)
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.DIALOGUE))
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.DIALOGUE)
        state = stepState(step)
        return when (step) {
            is DialogueStep.Cancelled -> answered(step.line, u, ctx, TurnDecisionKind.CANCELLED)
            is DialogueStep.AnswerApplied -> resumeAnswer(step, u, ctx)
            is DialogueStep.Continue -> onContinue(step, x, u, ctx)
        }
    }

    private fun stepState(step: DialogueStep): DialogueState = when (step) {
        is DialogueStep.Cancelled -> step.state
        is DialogueStep.AnswerApplied -> step.state
        is DialogueStep.Continue -> step.state
    }

    private fun onContinue(
        step: DialogueStep.Continue,
        x: app.maya.contracts.Understanding,
        u: Utterance,
        ctx: TurnCtx,
    ): TurnResult {
        val label = step.labels.firstOrNull() ?: return noLabels(x, u, ctx)
        return runFromLabel(label, u, step.state, ctx)
    }

    /** Resume after a pending question was answered: re-resolve the partial or the queued item. */
    private fun resumeAnswer(step: DialogueStep.AnswerApplied, u: Utterance, ctx: TurnCtx): TurnResult {
        val base = step.state
        base.partial?.let { return runFromLabel(it, u, base, ctx) }
        val head = base.queue.firstOrNull() ?: return answered(DialogueLines.ANSWER_REASK, u, ctx, TurnDecisionKind.UNCLEAR)
        return runFromRi(head, u, base, ctx)
    }

    /** No label: answer, unsupported, noise, labeller failure or abstain. Base design §4.2, §4.3. */
    private fun noLabels(x: app.maya.contracts.Understanding, u: Utterance, ctx: TurnCtx): TurnResult =
        when (x) {
            is app.maya.contracts.Understanding.Answer ->
                answered(OrchestratorLines.answer(x.text), u, ctx, TurnDecisionKind.ANSWER)
            is app.maya.contracts.Understanding.Unsupported ->
                answered(PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY), u, ctx, TurnDecisionKind.REFUSE, RefuseReason.NOT_A_CAPABILITY)
            is app.maya.contracts.Understanding.Noise -> noiseReprompt(u, ctx)
            is app.maya.contracts.Understanding.LabellerUnavailable ->
                answered(PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY), u, ctx, TurnDecisionKind.REFUSE, RefuseReason.NOT_A_CAPABILITY)
            is app.maya.contracts.Understanding.Labels -> abstain(u, ctx)
        }

    /** Noise re-prompts once, then ends silently. Base design §6.3. */
    private fun noiseReprompt(u: Utterance, ctx: TurnCtx): TurnResult {
        noiseCount += 1
        if (noiseCount > 1) return TurnResult.Silent(state)
        return answered(DialogueLines.ANSWER_REASK, u, ctx, TurnDecisionKind.UNCLEAR)
    }

    /** Understander abstain: unclear handling once, then the honest line. */
    private fun abstain(u: Utterance, ctx: TurnCtx): TurnResult {
        unclearCount += 1
        if (unclearCount > 1) {
            unclearCount = 0
            return answered(
                PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY),
                u,
                ctx,
                TurnDecisionKind.REFUSE,
                RefuseReason.NOT_A_CAPABILITY,
            )
        }
        return answered(DialogueLines.ANSWER_REASK, u, ctx, TurnDecisionKind.UNCLEAR)
    }

    private fun runFromLabel(li: LabelledIntent, u: Utterance, base: DialogueState, ctx: TurnCtx): TurnResult {
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.RESOLVE)
        val r = ports.resolver.resolve(li, u, base, ctx)
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.RESOLVE))
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.RESOLVE)
        val s = base.copy(partial = li)
        val g: Grounding? = (r as? Resolution.Resolved)?.let {
            if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.GROUNDING)
            val checked = ports.grounding.check(it.ri, u, s)
            ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.GROUNDING))
            if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.GROUNDING)
            checked
        }
        val dec = ports.policy.decide(r, g, u, s, env())
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.DECIDE))
        return act(dec, u, s, ctx)
    }

    /** Runs grounding and policy for a resumed queue item (already resolved). */
    private fun runFromRi(ri: ResolvedIntent, u: Utterance, base: DialogueState, ctx: TurnCtx): TurnResult {
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.GROUNDING)
        val g = ports.grounding.check(ri, u, base)
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.GROUNDING))
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.GROUNDING)
        val dec = ports.policy.decide(Resolution.Resolved(ri), g, u, base, env())
        ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.DECIDE))
        return act(dec, u, base, ctx)
    }

    private fun act(dec: Decision, u: Utterance, base: DialogueState, ctx: TurnCtx): TurnResult {
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.DECIDE)
        state = ports.dialogue.onDecision(base, dec)
        return when (dec) {
            is Decision.Refuse -> answered(dec.line, u, ctx, TurnDecisionKind.REFUSE, dec.reason)
            is Decision.Ask -> answered(dec.line, u, ctx, TurnDecisionKind.ASK)
            is Decision.Clarify -> answered(dec.line, u, ctx, TurnDecisionKind.CLARIFY)
            is Decision.Proceed -> proceed(dec, u, ctx)
        }
    }

    private fun proceed(dec: Decision.Proceed, u: Utterance, ctx: TurnCtx): TurnResult {
        var ri = dec.ri
        val spec = dec.confirm
        if (spec != null) {
            if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.CONFIRM)
            ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.CONFIRM))
            when (val out = confirmFlow.confirm(ri, spec, state, ctx)) {
                is ConfirmOutcome.Approved -> ri = out.ri
                is ConfirmOutcome.Cancelled -> return denied(DenyReason.USER_SAID_NO, out.line, u, ctx)
                is ConfirmOutcome.Redecided -> return act(out.decision, u, state, ctx)
            }
        }
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.EXECUTE)
        return execute(ri, u, ctx)
    }

    private fun execute(ri: ResolvedIntent, u: Utterance, ctx: TurnCtx): TurnResult {
        if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.EXECUTE)
        val e = env()
        when (val route = router.route(ri, e)) {
            is RouteResult.Refused -> return refused(route.reason, route.line, u, ctx)
            is RouteResult.Execute -> {
                val leg = route.executor
                val preflight = leg.preflight(ri, e)
                if (preflight is Preflight.Blocked) return refused(preflight.reason, preflightLine(preflight), u, ctx)
                if (!numberTraced(ri)) return refused(RefuseReason.UNGROUNDED, PolicyLines.refuse(RefuseReason.UNGROUNDED), u, ctx)
                ports.telemetry.emit(TurnTelemetryEvent.Stage(ctx.turnId, ctx.epoch, TurnStage.EXECUTE))
                if (ctx.cancel.isCancelled) return cancelled(ctx, TurnStage.EXECUTE)
                val outcome = leg.run(ri, ctx)
                ports.telemetry.emit(TurnTelemetryEvent.Executed(ctx.turnId, ctx.epoch, leg.id, outcomeKind(outcome)))
                return onOutcome(outcome, u, ctx)
            }
        }
    }

    /** SAFE-3: every dialled or messaged number traces to a span digit or a resolved contact. */
    private fun numberTraced(ri: ResolvedIntent): Boolean {
        val number = ri.args[Slot.NUMBER]
        val value = number?.value as? Value.Number ?: return true
        return number.prov is app.maya.contracts.Provenance.FromSpan
    }

    private fun onOutcome(o: Outcome, u: Utterance, ctx: TurnCtx): TurnResult {
        state = ports.dialogue.onOutcome(state, o)
        return when (o) {
            is Outcome.Stopped -> cancelled(ctx, TurnStage.EXECUTE)
            is Outcome.NeedsInput -> {
                state = ports.dialogue.onDecision(state, Decision.Ask(o.slot, o.line, o.expected))
                finished(o.line, u, ctx)
                TurnResult.Completed(o, o.line, state)
            }
            is Outcome.Verified, is Outcome.Failed, is Outcome.Denied -> {
                val line = outcomeLine(o)
                finished(line, u, ctx)
                TurnResult.Completed(o, line, state)
            }
        }
    }

    private fun refused(reason: RefuseReason, line: LineSpec, u: Utterance, ctx: TurnCtx): TurnResult {
        state = ports.dialogue.onDecision(state, Decision.Refuse(reason, line))
        return answered(line, u, ctx, TurnDecisionKind.REFUSE, reason)
    }

    private fun denied(reason: DenyReason, line: LineSpec, u: Utterance, ctx: TurnCtx): TurnResult {
        val o = Outcome.Denied(reason, line)
        state = ports.dialogue.onOutcome(state, o)
        finished(line, u, ctx)
        return TurnResult.Completed(o, line, state)
    }

    /** A failure never changes how the next utterance is read: pending is cleared, line is honest. */
    private fun failureLine(u: Utterance, ctx: TurnCtx): TurnResult {
        val line = PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY)
        state = ports.dialogue.onOutcome(state, Outcome.Failed(app.maya.contracts.FailReason.EXCEPTION, line, true))
        finished(line, u, ctx)
        return TurnResult.Completed(Outcome.Failed(app.maya.contracts.FailReason.EXCEPTION, line, true), line, state)
    }

    private fun preflightLine(blocked: Preflight.Blocked): LineSpec =
        blocked.grant?.let { PolicyLines.needsGrant(it) } ?: PolicyLines.refuse(blocked.reason)

    private fun outcomeLine(o: Outcome): LineSpec = when (o) {
        is Outcome.Verified -> o.line
        is Outcome.Failed -> o.line
        is Outcome.NeedsInput -> o.line
        is Outcome.Denied -> o.line
        Outcome.Stopped -> OrchestratorLines.LISTEN_CAP
    }

    private fun outcomeKind(o: Outcome): TurnOutcomeKind = when (o) {
        is Outcome.Verified -> TurnOutcomeKind.VERIFIED
        is Outcome.Failed -> TurnOutcomeKind.FAILED
        is Outcome.NeedsInput -> TurnOutcomeKind.NEEDS_INPUT
        is Outcome.Denied -> TurnOutcomeKind.DENIED
        Outcome.Stopped -> TurnOutcomeKind.STOPPED
    }

    private fun answered(line: LineSpec, u: Utterance, ctx: TurnCtx, kind: TurnDecisionKind, reason: RefuseReason? = null): TurnResult {
        ports.renderer.render(line, u.lang)
        emitDecided(ctx, kind, null, reason)
        ports.telemetry.emit(TurnTelemetryEvent.Finished(ctx.turnId, ctx.epoch, ctx.clock.elapsedMs(), kind))
        return TurnResult.Answered(line, state)
    }

    private fun finished(line: LineSpec, u: Utterance, ctx: TurnCtx) {
        ports.renderer.render(line, u.lang)
        ports.telemetry.emit(TurnTelemetryEvent.Finished(ctx.turnId, ctx.epoch, ctx.clock.elapsedMs(), TurnDecisionKind.PROCEED))
    }

    private fun cancelled(ctx: TurnCtx, stage: TurnStage): TurnResult {
        ports.telemetry.emit(TurnTelemetryEvent.Cancelled(ctx.turnId, ctx.epoch, stage))
        ports.telemetry.emit(TurnTelemetryEvent.Finished(ctx.turnId, ctx.epoch, ctx.clock.elapsedMs(), TurnDecisionKind.CANCELLED))
        return TurnResult.Cancelled(state)
    }

    private fun emitDecided(ctx: TurnCtx, kind: TurnDecisionKind, intent: IntentId?, reason: RefuseReason?) {
        ports.telemetry.emit(TurnTelemetryEvent.Decided(ctx.turnId, ctx.epoch, kind, intent, reason))
    }

    /** Re-runs Decide for an edit frame inside a confirm; returns the new [Decision]. */
    private fun redecode(u: Utterance, d: DialogueState, ctx: TurnCtx): Decision {
        val x = ports.understander.understand(u, d, ctx)
        val step = ports.dialogue.onUnderstanding(d, u, x)
        val labels = when (step) {
            is DialogueStep.Continue -> step.labels
            is DialogueStep.AnswerApplied -> step.state.queue.map { it.label }
            is DialogueStep.Cancelled -> return Decision.Refuse(RefuseReason.NEGATED, step.line)
        }
        val li = labels.firstOrNull()
            ?: return Decision.Refuse(RefuseReason.NOT_A_CAPABILITY, PolicyLines.refuse(RefuseReason.NOT_A_CAPABILITY))
        val r = ports.resolver.resolve(li, u, d, ctx)
        val g: Grounding? = (r as? Resolution.Resolved)?.let { ports.grounding.check(it.ri, u, d) }
        return ports.policy.decide(r, g, u, d, env())
    }
}
