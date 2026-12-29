package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.appmodels.FlowDef
import app.maya.appmodels.FlowStepDef
import app.maya.appmodels.MilestoneDef
import app.maya.appmodels.PostconditionDef
import app.maya.appmodels.TrapDef
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.ActResult
import app.maya.contracts.A11yAction
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.FlowCursor
import app.maya.contracts.FlowId
import app.maya.contracts.GlobalAction
import app.maya.contracts.IntentId
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.MemoryKey
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.Node
import app.maya.contracts.PhraseId
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.Slot
import app.maya.contracts.StateId
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction
import app.maya.contracts.Value
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.FingerprintHasher
import app.maya.screen.state.SystemStates
import app.maya.screen.state.TrapDecision
import app.maya.screen.state.TrapGuard
import app.maya.screen.state.TrapSpec
import app.maya.screen.state.VariantEnvironment
import app.maya.telemetry.FlowTelemetryEvent

/** Flow execution: schema §4 rules plus FR-1..FR-16 of base design §5.3. */
interface FlowRunner {
    fun run(
        model: AppModel,
        flowId: FlowId,
        slots: Map<Slot, Value>,
        resume: FlowCursor?,
        rt: FlowRuntime,
        ctx: TurnCtx,
    ): FlowOutcome
}

/**
 * Default [FlowRunner]; the per-run state lives in a fresh [FlowRun].
 *
 * [currentEpoch] reports the epoch live on the device now. FR-1 stops the run when it differs from
 * the epoch the run started with; `ctx.epoch` is the epoch the turn started with. [variantEnv] is the
 * device's OEM/app version, used to pick the most specific variant for every snapshot in the run.
 * Both are required: wiring must supply real values, never a silent no-op default.
 */
class DefaultFlowRunner(
    private val currentEpoch: (TurnCtx) -> Long,
    private val variantEnv: VariantEnvironment,
) : FlowRunner {
    override fun run(
        model: AppModel,
        flowId: FlowId,
        slots: Map<Slot, Value>,
        resume: FlowCursor?,
        rt: FlowRuntime,
        ctx: TurnCtx,
    ): FlowOutcome = FlowRun(model, flowId, slots, resume, rt, ctx, currentEpoch, variantEnv).execute()
}

internal data class TrapMatch(val def: TrapDef, val spec: TrapSpec)

/** One run of one flow. Holds only the state that lives across steps of this invocation. */
internal class FlowRun(
    private val model: AppModel,
    private val flowId: FlowId,
    private val slots: Map<Slot, Value>,
    private val resume: FlowCursor?,
    private val rt: FlowRuntime,
    private val ctx: TurnCtx,
    private val currentEpoch: (TurnCtx) -> Long,
    private val variantEnv: VariantEnvironment,
) {
    private val flow: FlowDef? = model.flows.firstOrNull { it.id == flowId.v }
    private val slotTexts: Map<String, String> =
        slots.entries.associate { (slot, value) -> slot.name.lowercase() to value.asSlotText() }
    private val reads: MutableMap<String, List<String>> = LinkedHashMap()

    private var last: ScreenSnapshot? = null
    private var trapFires = 0
    private var escapeCount = 0
    private var agentUsed = false
    private var currentState: String? = null
    private var activeMilestone: MilestoneDef? = null
    private var touched = false

    fun execute(): FlowOutcome {
        val def = flow ?: return FlowOutcome.Failed(FailReasons.STATE, null)
        if (cancelled()) return FlowOutcome.Stopped
        val entry = rt.screen.snapshot(ctx)
        last = entry
        emitState(entry)
        val start = resumeIndex(def, entry)
        for (index in start until def.steps.size) {
            if (cancelled()) return FlowOutcome.Stopped
            val outcome = runStep(def, def.steps[index])
            if (outcome != null) return outcome
        }
        return finish(def)
    }

    // ---- FR-1 cancel / epoch -------------------------------------------------------------------

    /** FR-1: cancelled token, or a live epoch that moved past the epoch this turn started with. */
    private fun cancelled(): Boolean = ctx.cancel.isCancelled || currentEpoch(ctx) != ctx.epoch

    // ---- FR-2 snapshot, FR-4 states, FR-5 traps -------------------------------------------------

    private fun runStep(def: FlowDef, step: FlowStepDef): FlowOutcome? {
        val snap = dismissTraps(rt.screen.snapshot(ctx))
        last = snap
        if (snap.masked) return failWithRestore(FailReasons.MASKED, null)
        val screen = FlowScreen(snap, model, variantEnv)
        currentState = screen.stateId()
        if (step.skipIfState != null && currentState == step.skipIfState) return null
        if (step.skipIfMissingSlot != null && slotTexts[step.skipIfMissingSlot].isNullOrBlank()) return null
        if (step.preState != null && currentState != step.preState) {
            return handleFailure(def, step, FailReasons.STATE)
        }
        val result = executeOp(def, step, snap, screen)
        return when (result) {
            StepOutcome.Ok -> null
            is StepOutcome.Stop -> result.outcome
            is StepOutcome.Fail -> handleFailure(def, step, result.reason)
        }
    }

    /** FR-5: dismiss model traps at most [TrapGuard.MAX_FIRES] times, never a payment sheet or forbidding one. */
    private fun dismissTraps(initial: ScreenSnapshot): ScreenSnapshot {
        var snap = initial
        repeat(TrapGuard.MAX_FIRES + 1) {
            if (snap.masked) return snap
            val trap = trapMatch(snap) ?: return snap
            if (cancelled()) return snap
            trapFires += 1
            emitTrap(snap)
            applyTrap(trap.spec, snap)
            snap = rt.screen.snapshot(ctx)
        }
        return snap
    }

    private fun trapMatch(snap: ScreenSnapshot): TrapMatch? {
        val screen = FlowScreen(snap, model, variantEnv)
        val state = screen.stateId()
        for (def in model.traps) {
            if (def.whenState != null && def.whenState != state) continue
            val spec = TrapSpec(
                id = def.id, match = def.match.selector, whenState = def.whenState, action = def.action,
                target = def.target, forbidWhen = def.forbidWhen, onlyWhenSlot = def.onlyWhenSlot,
            )
            val decision = TrapGuard.evaluate(snap, spec, slotTexts, trapFires, { model.selectors[it] }, state)
            if (decision is TrapDecision.Fire) return TrapMatch(def, spec)
        }
        return null
    }

    private fun applyTrap(spec: TrapSpec, basis: ScreenSnapshot) {
        touched = true
        if (spec.action == "back") {
            rt.screen.act(UiAction.Global(GlobalAction.BACK), basis, ctx)
            return
        }
        val target = spec.target ?: return
        val screen = FlowScreen(basis, model, variantEnv)
        val node = screen.findFirst(target) ?: return
        val hazards = FlowHazards(basis, model, screen)
        if (hazards.verdictFor(node) != HazardVerdict.SAFE) return
        val action = tapAction(node, screen, "auto", hazards) ?: return
        rt.screen.act(action, basis, ctx)
    }

    // ---- step ops ------------------------------------------------------------------------------

    private fun executeOp(def: FlowDef, step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome =
        when (step.op) {
            "open_app" -> openApp(step)
            "launch_link" -> launchLink(step, snap)
            "tap", "pick_row" -> tapStep(step, snap, screen)
            "type" -> typeStep(step, snap, screen)
            "enter_digits" -> enterDigits(step, snap, screen)
            "read_rows" -> readRows(step, snap, screen)
            "read_text" -> readText(step, snap, screen)
            "scroll_until" -> scrollUntil(step, snap)
            "settle" -> settle(step)
            "escape" -> escape(step, snap)
            "verify" -> verifyStep(step, snap)
            "confirm" -> confirmStep(step, snap)
            "stop" -> StepOutcome.Stop(FlowOutcome.Stopped)
            "back" -> actAndAwait(step, snap, UiAction.Global(GlobalAction.BACK), screen)
            "wait_state", "assert_state" -> awaitState(step)
            "ask_user" -> StepOutcome.Stop(
                asks(step)
            )
            else -> StepOutcome.Fail(FailReasons.STATE)
        }

    private fun openApp(step: FlowStepDef): StepOutcome {
        val pkg = model.packages.firstOrNull() ?: return StepOutcome.Fail(FailReasons.STATE)
        touched = true
        rt.screen.act(UiAction.Global(GlobalAction.HOME), last ?: rt.screen.snapshot(ctx), ctx)
        val awaited = rt.screen.await({ it.fingerprint.pkg == pkg }, timeoutOf(step), ctx) ?: return StepOutcome.Fail(FailReasons.TARGET)
        last = awaited
        return awaitState(step)
    }

    private fun launchLink(step: FlowStepDef, snap: ScreenSnapshot): StepOutcome {
        // shortcut: launch URI is discarded, ScreenPort has no open-uri action; add when the screen contract gains one
        encodeSlots(step.uriTemplate ?: step.value ?: return StepOutcome.Fail(FailReasons.TARGET))
        touched = true
        if (rt.screen.act(UiAction.Global(GlobalAction.HOME), snap, ctx) is ActResult.NotPerformed) return StepOutcome.Fail(FailReasons.TARGET)
        val awaited = rt.screen.await({ it.fingerprint.pkg in model.packages }, timeoutOf(step), ctx) ?: return StepOutcome.Fail(FailReasons.TARGET)
        last = awaited
        return awaitState(step)
    }

    private fun tapStep(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        if (step.op == "pick_row") return pickRow(step, snap, screen)
        val raw = render(step.target ?: return StepOutcome.Fail(FailReasons.TARGET))
        val node = screen.findFirst(raw) ?: return StepOutcome.Fail(FailReasons.TARGET)
        gate(step, node, snap, screen)?.let { return it }
        val action = tapAction(node, screen, step.tapMode, FlowHazards(snap, model, screen))
            ?: return StepOutcome.Fail(FailReasons.TARGET)
        return actAndAwait(step, snap, action, screen)
    }

    /** FR-10/11 gate on the resolved node plus its subtree; null when safe. */
    private fun gate(step: FlowStepDef, node: Node, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome? {
        val verdict = FlowHazards(snap, model, screen).verdictFor(node)
        if (verdict == HazardVerdict.BLOCKED) return StepOutcome.Stop(denied(DenyReasons.BLOCKED_TARGET, snap))
        val irreversible = screen.matchesAny(node, model.hazards.irreversible)
        if (verdict == HazardVerdict.CONFIRM || verdict == HazardVerdict.CONFIRM_YES || irreversible) {
            return confirmGate(step, node, snap, screen)
        }
        return null
    }

    private fun confirmGate(step: FlowStepDef, target: Node, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome? {
        val needsConfirm = screen.matchesAny(target, model.hazards.irreversible) ||
            FlowHazards(snap, model, screen).verdictFor(target) in setOf(HazardVerdict.CONFIRM, HazardVerdict.CONFIRM_YES)
        if (!needsConfirm) return null
        val spec = ConfirmSpec(
            line = LineSpec(PhraseId(CONFIRM_FLOW), mapOf("Step" to LineArg.Name(step.id))),
            card = ConfirmCard(model.displayName, null, null, null, emptyList(), null, null),
            perTarget = false, readBack = emptyList(), windowMs = CONFIRM_WINDOW_MS,
        )
        return when (rt.confirm.confirm(spec, rt.lang, ctx)) {
            ConfirmResult.Yes -> null
            ConfirmResult.No, ConfirmResult.Unclear, is ConfirmResult.Edit -> StepOutcome.Stop(denied(DenyReasons.USER_SAID_NO, snap))
            ConfirmResult.Silence -> StepOutcome.Stop(denied(DenyReasons.SILENCE, snap))
        }
    }

    private fun denied(reason: String, snap: ScreenSnapshot): FlowOutcome {
        touched = true
        emitHazard(snap)
        restoreAfterFailure()
        return FlowOutcome.Denied(reason)
    }

    /** FR-12a tap chain: ACTION_CLICK -> clickable ancestor within 3 hops -> single clickable descendant -> gesture. */
    private fun tapAction(node: Node, screen: FlowScreen, tapMode: String, hazards: FlowHazards): UiAction? {
        val gestureTarget = tapMode == "gesture" || screen.matchesAny(node, model.gestureOnly)
        if (tapMode != "gesture" && !gestureTarget) {
            if (clickableNow(node)) return UiAction.Tap(node.key)
            val ancestor = screen.clickableAncestors(node, 3).firstOrNull()
            if (ancestor != null && hazards.verdictFor(ancestor) == HazardVerdict.SAFE) return UiAction.Tap(ancestor.key)
            val descendants = screen.clickableDescendants(node)
            if (descendants.size == 1 && hazards.verdictFor(descendants[0]) == HazardVerdict.SAFE) {
                return UiAction.Tap(descendants[0].key)
            }
        }
        if (tapMode == "click") return null
        val point = gesturePoint(node) ?: return null
        if (hazards.pointBlocked(point.first, point.second)) return null
        return UiAction.GestureTap(point.first, point.second)
    }

    private fun clickableNow(node: Node): Boolean =
        node.flags.clickable && (node.actions.isEmpty() || A11yAction.CLICK in node.actions)

    private fun gesturePoint(node: Node): Pair<Int, Int>? {
        val bounds = node.bounds
        if (!bounds.isVisible) return null
        return ((bounds.l + bounds.r) / 2) to ((bounds.t + bounds.b) / 2)
    }

    private fun typeStep(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        val node = screen.findFirst(render(step.target ?: return StepOutcome.Fail(FailReasons.TARGET)))
            ?: return StepOutcome.Fail(FailReasons.TARGET)
        gate(step, node, snap, screen)?.let { return it }
        val text = step.value?.let(::render) ?: slotTexts[step.value.orEmpty()].orEmpty()
        touched = true
        val typed = rt.screen.type(node.key, text, inputPlan(step), snap, ctx)
        if (typed is TypeResult.Failed) return StepOutcome.Fail(FailReasons.INPUT)
        val fresh = rt.screen.snapshot(ctx)
        last = fresh
        val readback = FlowScreen(fresh, model, variantEnv).findByKey(node.key)
        val normal = SnapshotNormaliser.normalise(text)
        if (readback == null || readback.flags.showingHintText || SnapshotNormaliser.normalise(readback.text) != normal) {
            return StepOutcome.Fail(FailReasons.INPUT)
        }
        return awaitState(step)
    }

    private fun inputPlan(step: FlowStepDef): List<app.maya.contracts.InputStrategy> {
        val named = step.strategy?.takeIf { it.isNotBlank() }?.let { name ->
            app.maya.contracts.InputStrategy.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
        }
        return listOfNotNull(named, app.maya.contracts.InputStrategy.A11Y_IME, app.maya.contracts.InputStrategy.SET_TEXT)
    }

    private fun enterDigits(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        val keypad = screen.findNodes(render(step.keypad ?: step.target ?: return StepOutcome.Fail(FailReasons.TARGET)))
        if (keypad.isEmpty()) return StepOutcome.Fail(FailReasons.TARGET)
        val value = step.value?.let(::render) ?: slotTexts[step.value.orEmpty()].orEmpty()
        for (ch in value) {
            val digit = keypad.firstOrNull { it.label.contains(ch) || it.viewId?.endsWith(ch) == true }
                ?: return StepOutcome.Fail(FailReasons.TARGET)
            val basis = rt.screen.snapshot(ctx)
            if (rt.screen.act(UiAction.Tap(digit.key), basis, ctx) !is ActResult.Done) return StepOutcome.Fail(FailReasons.TARGET)
            touched = true
            if (cancelled()) return StepOutcome.Stop(FlowOutcome.Stopped)
        }
        return awaitState(step)
    }

    private fun pickRow(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        val rows = screen.findNodes(render(step.row ?: step.target ?: return StepOutcome.Fail(FailReasons.TARGET)))
        if (rows.isEmpty()) return StepOutcome.Fail(FailReasons.TARGET)
        val wanted = step.by?.equals?.takeIf { it.isNotBlank() }?.let(::render).orEmpty()
        val matched = rows.filter { row -> rowFields(step, row).any { it == wanted || tokenOf(it) == tokenOf(wanted) } }
        val node = when {
            matched.size == 1 -> matched[0]
            matched.size > 1 -> {
                last = rt.screen.snapshot(ctx)
                return StepOutcome.Stop(
                    FlowOutcome.NeedsInput(
                        slotOf(step.skipIfMissingSlot), MemoryKey.Pref("flow." + step.id),
                        LineSpec(PhraseId(FLOW_PICK), mapOf("Step" to LineArg.Name(step.id))), matched.map { it.label }, cursorFor(step.id),
                    )
                )
            }
            else -> return StepOutcome.Fail(FailReasons.TARGET)
        }
        gate(step, node, snap, screen)?.let { return it }
        val action = tapAction(node, screen, step.tapMode, FlowHazards(snap, model, screen))
            ?: return StepOutcome.Fail(FailReasons.TARGET)
        return actAndAwait(step, snap, action, screen)
    }

    private fun rowFields(step: FlowStepDef, row: Node): List<String> =
        if (step.fields.isEmpty()) listOf(row.label)
        else step.fields.firstOrNull()?.takeIf { it.isNotBlank() }?.let(::render)?.let { field ->
            row.label.split('\n').filter { it.isNotBlank() }.map { field }
        } ?: listOf(row.label)

    private fun tokenOf(text: String): String = text.trim().lowercase()

    private fun readRows(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        val rows = screen.findNodes(render(step.target ?: step.row ?: return StepOutcome.Fail(FailReasons.TARGET)))
        val bounded = step.max?.let { max -> rows.take(max) } ?: rows
        val parser = step.parser
        val values = bounded.mapNotNull { row ->
            if (parser != null) parseRow(parser, row)?.raw?.values?.firstOrNull() ?: row.label.takeIf { it.isNotBlank() } else row.label.takeIf { it.isNotBlank() }
        }
        reads[step.into ?: step.target ?: step.id] = values
        return StepOutcome.Ok
    }

    private fun readText(step: FlowStepDef, snap: ScreenSnapshot, screen: FlowScreen): StepOutcome {
        val node = screen.findFirst(render(step.target ?: return StepOutcome.Fail(FailReasons.TARGET)))
            ?: return StepOutcome.Fail(FailReasons.TARGET)
        reads[step.into ?: step.target ?: step.id] = listOf(node.label)
        return StepOutcome.Ok
    }

    private fun scrollUntil(step: FlowStepDef, snap: ScreenSnapshot): StepOutcome {
        val limit = (step.max ?: 4).coerceAtMost(8)
        val targetRaw = render(step.target ?: return StepOutcome.Fail(FailReasons.TARGET))
        var basis = snap
        var previous = rowKeys(basis)
        for (round in 0 until limit) {
            if (cancelled()) return StepOutcome.Stop(FlowOutcome.Stopped)
            if (FlowScreen(basis, model, variantEnv).exists(targetRaw)) return StepOutcome.Ok
            val container = step.container?.takeIf { it.isNotBlank() }?.let(::render)
                ?.let { FlowScreen(basis, model, variantEnv).findFirst(it) }
                ?: FlowScreen(basis, model, variantEnv).findNodes("*").firstOrNull()
            touched = true
            if (rt.screen.act(UiAction.Scroll(container?.key, true), basis, ctx) !is ActResult.Done) break
            basis = rt.screen.snapshot(ctx)
            last = basis
            val keys = rowKeys(basis)
            if (keys == previous) break
            previous = keys
        }
        return if (FlowScreen(basis, model, variantEnv).exists(targetRaw)) StepOutcome.Ok else StepOutcome.Fail(FailReasons.TARGET)
    }

    private fun rowKeys(snap: ScreenSnapshot): Set<String> =
        snap.nodes.map { "${it.viewId}:${it.label}" }.toSet()

    private fun settle(step: FlowStepDef): StepOutcome {
        val quiet = (step.quietMs ?: 300).coerceIn(150, 1500)
        val max = (step.maxMs ?: 1500).coerceAtLeast(quiet)
        val out = rt.screen.settle(quiet, max, ctx)
        last = out
        return awaitState(step)
    }

    private fun escape(step: FlowStepDef, snap: ScreenSnapshot): StepOutcome {
        val cap = (step.max ?: SystemStates.DEFAULT_ESCAPE_MAX).coerceAtMost(3)
        if (escapeCount >= cap) return StepOutcome.Fail(FailReasons.UNKNOWN_STATE)
        escapeCount += 1
        emitEscape(snap)
        return actAndAwait(step, snap, UiAction.Global(GlobalAction.BACK), FlowScreen(snap, model, variantEnv))
    }

    private fun verifyStep(step: FlowStepDef, snap: ScreenSnapshot): StepOutcome {
        val flowDef = flow ?: return StepOutcome.Fail(FailReasons.STATE)
        val named = flowDef.postconditions.firstOrNull { it.id == step.postcondition }
        val holds = (named?.let { postconditionHolds(snap, it) } == true) ||
            flowDef.postconditions.any { postconditionHolds(snap, it) }
        return if (holds) StepOutcome.Ok else StepOutcome.Fail(FailReasons.POSTCONDITION)
    }

    private fun confirmStep(step: FlowStepDef, snap: ScreenSnapshot): StepOutcome {
        val spec = ConfirmSpec(
            line = LineSpec(
                PhraseId(step.line ?: CONFIRM_FLOW),
                if (step.line == null) mapOf("Step" to LineArg.Name(step.id)) else emptyMap(),
            ),
            card = ConfirmCard(model.displayName, null, null, null, emptyList(), null, slotTexts["payment"]),
            perTarget = false, readBack = emptyList(), windowMs = CONFIRM_WINDOW_MS,
        )
        return when (rt.confirm.confirm(spec, rt.lang, ctx)) {
            ConfirmResult.Yes -> StepOutcome.Ok
            ConfirmResult.No, ConfirmResult.Unclear, is ConfirmResult.Edit -> StepOutcome.Stop(denied(DenyReasons.USER_SAID_NO, snap))
            ConfirmResult.Silence -> StepOutcome.Stop(denied(DenyReasons.SILENCE, snap))
        }
    }

    private fun actAndAwait(step: FlowStepDef, basis: ScreenSnapshot, action: UiAction, screen: FlowScreen): StepOutcome {
        touched = true
        val result = rt.screen.act(action, basis, ctx)
        if (result !is ActResult.Done) return StepOutcome.Fail(FailReasons.TARGET)
        if (cancelled()) return StepOutcome.Stop(FlowOutcome.Stopped)
        return awaitState(step)
    }

    private fun awaitState(step: FlowStepDef): StepOutcome {
        val expected = step.expectState ?: return StepOutcome.Ok
        val awaited = rt.screen.await(
            { FlowScreen(it, model, variantEnv).stateId() == expected },
            timeoutOf(step),
            ctx,
        ) ?: return StepOutcome.Fail(FailReasons.STATE)
        last = awaited
        return StepOutcome.Ok
    }

    private fun timeoutOf(step: FlowStepDef): Int =
        step.timeoutMs.takeIf { it in 300L..15000L }?.toInt() ?: DEFAULT_TIMEOUT_MS

    // ---- FR-14 failure mapping -----------------------------------------------------------------

    private fun handleFailure(def: FlowDef, step: FlowStepDef, reason: String): FlowOutcome? {
        val milestone = activeMilestone ?: def.milestones.firstOrNull { step.id in it.steps }
        if (milestone != null && milestone.agentAllowed && !agentUsed && rt.agent != null) {
            val outcome = runAgent(milestone, reason)
            if (outcome != null) return outcome
        }
        return when (step.onFail) {
            "ask_user" -> {
                last = rt.screen.snapshot(ctx)
                asks(step)
            }
            "fallback_agent" -> fallbackAgent(milestone, reason)
            "retry_once" -> {
                val snap = rt.screen.snapshot(ctx)
                val retry = executeOp(def, step, snap, FlowScreen(snap, model, variantEnv))
                if (retry is StepOutcome.Ok) null else failWithRestore(reason, currentState)
            }
            else -> failWithRestore(reason, currentState)
        }
    }

    private fun runAgent(milestone: MilestoneDef, reason: String): FlowOutcome? {
        val agent = rt.agent ?: return null
        agentUsed = true
        activeMilestone = milestone
        emitAgentCall()
        val goal = AgentGoal(IntentId.OPEN_APP, milestone.id, slotTexts)
        val result = agent.reach(milestone, model, goal, rt, ctx)
        if (result !is AgentResult.Reached) {
            emitAgentFail()
            emitMilestone(milestone.id, false)
            return failWithRestore(FailReasons.AGENT, currentState)
        }
        emitAgentSuccess()
        val fresh = rt.screen.snapshot(ctx)
        last = fresh
        if (fresh.masked) return failWithRestore(FailReasons.MASKED, currentState)
        if (!milestone.reached.all { FlowScreen(fresh, model, variantEnv).matches(it) }) {
            emitMilestone(milestone.id, false)
            return failWithRestore(FailReasons.POSTCONDITION, currentState)
        }
        emitMilestone(milestone.id, true)
        return null
    }

    private fun fallbackAgent(milestone: MilestoneDef?, reason: String): FlowOutcome {
        val target = milestone ?: return failWithRestore(reason, currentState)
        if (!target.agentAllowed || agentUsed) return failWithRestore(reason, currentState)
        return runAgent(target, reason) ?: failWithRestore(reason, currentState)
    }

    private fun failWithRestore(reason: String, stateId: String?): FlowOutcome {
        val outcome = FlowOutcome.Failed(reason, stateId, activeMilestone?.id)
        outcome.screenRestored = restoreAfterFailure()
        return outcome
    }

    // ---- FR-16 restore -------------------------------------------------------------------------

    /** Clears a prefilled send-capable field, BACKs out of known states, HOMEs when lost. */
    private fun restoreAfterFailure(): Boolean {
        if (!touched) return false
        var fresh = rt.screen.snapshot(ctx)
        val screen = FlowScreen(fresh, model, variantEnv)
        var clearedOk = true
        val sendCapable = screen.findNodes("editable").firstOrNull { it.text.isNotBlank() }
        if (sendCapable != null) {
            rt.screen.type(sendCapable.key, "", emptyList(), fresh, ctx)
            fresh = rt.screen.snapshot(ctx)
            val cleared = FlowScreen(fresh, model, variantEnv).findByKey(sendCapable.key)
            clearedOk = cleared == null || cleared.text.isBlank()
        }
        var current = fresh
        for (attempt in 0 until RESTORE_MAX_BACK) {
            val state = FlowScreen(current, model, variantEnv).stateId()
            if (state == null || state == "home") break
            rt.screen.act(UiAction.Global(GlobalAction.BACK), current, ctx)
            current = rt.screen.snapshot(ctx)
        }
        if (FlowScreen(current, model, variantEnv).stateId() == null) {
            rt.screen.act(UiAction.Global(GlobalAction.HOME), current, ctx)
            current = rt.screen.snapshot(ctx)
        }
        return clearedOk && FlowScreen(current, model, variantEnv).stateId() != null
    }

    // ---- FR-15 postcondition on fresh state ----------------------------------------------------

    private fun finish(def: FlowDef): FlowOutcome {
        if (cancelled()) return FlowOutcome.Stopped
        val fresh = rt.screen.snapshot(ctx)
        last = fresh
        if (fresh.masked) return failWithRestore(FailReasons.MASKED, currentState)
        val matched = def.postconditions.firstOrNull { postconditionHolds(fresh, it) }
        if (matched != null) {
            emitPostcondition(true)
            def.milestones.filter { m -> m.reached.all { FlowScreen(fresh, model, variantEnv).matches(it) } }
                .forEach { emitMilestone(it.id, true) }
            return FlowOutcome.Done(matched, reads.toMap())
        }
        emitPostcondition(false)
        return failWithRestore(FailReasons.POSTCONDITION, currentState)
    }

    private fun postconditionHolds(snap: ScreenSnapshot, postcondition: PostconditionDef): Boolean {
        val screen = FlowScreen(snap, model, variantEnv)
        if (!postcondition.allOf.all { screen.matches(it) }) return false
        val parser = postcondition.parser ?: return true
        return screen.findNodes(postcondition.allOf.first().selector).any { parseRow(parser, it) != null }
    }

    private fun parseRow(parserId: String, node: Node): app.maya.screen.parse.ParserResult? =
        app.maya.screen.parse.Parsers.parse(parserId, node.desc.ifBlank { node.text })
            ?: app.maya.screen.parse.Parsers.parse(parserId, node.label)

    // ---- mid-flow ask (resume / restart) -------------------------------------------------------

    private fun resumeIndex(def: FlowDef, entry: ScreenSnapshot): Int {
        val cursor = resume ?: return 0
        if (cursor.modelId.v != model.id || cursor.flowId.v != flowId.v) return 0
        if (!matchesFingerprint(cursor, entry)) return 0
        val index = def.steps.indexOfFirst { it.id == cursor.stepId }
        return if (index < 0) 0 else index
    }

    private fun matchesFingerprint(cursor: FlowCursor, snap: ScreenSnapshot): Boolean =
        cursor.fingerprintHash == FingerprintHasher.fingerprint(snap).hash

    private fun cursorFor(stepId: String): FlowCursor {
        val snap = last ?: rt.screen.snapshot(ctx)
        return FlowCursor(ModelId(model.id), flowId, stepId, snap.seq, FingerprintHasher.fingerprint(snap).hash)
    }

    private fun slotOf(name: String?): Slot? = name?.uppercase()?.let { Slot.fromNameOrNull(it) }

    private fun asks(step: FlowStepDef): FlowOutcome.NeedsInput =
        FlowOutcome.NeedsInput(
            slotOf(step.skipIfMissingSlot),
            MemoryKey.Pref("flow." + step.id),
            LineSpec(PhraseId(FLOW_ASK), mapOf("Step" to LineArg.Name(step.id))),
            emptyList(),
            cursorFor(step.id),
        )

    // ---- rendering -----------------------------------------------------------------------------

    private fun render(raw: String): String {
        var out = raw
        for ((name, value) in slotTexts) out = out.replace("{$name}", quoteSlot(value))
        return out
    }

    private fun quoteSlot(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun encodeSlots(template: String): String {
        var out = template
        for ((name, value) in slotTexts) {
            out = out.replace("{$name}", java.net.URLEncoder.encode(value, Charsets.UTF_8.name()))
        }
        return out
    }

    // ---- telemetry (metadata only, PRIV-1) ------------------------------------------------------

    private fun modelId(): ModelId = ModelId(model.id)

    private fun modelHash(): Long = model.modelHash.hashCode().toLong()

    private fun stateOf(snap: ScreenSnapshot?): StateId =
        StateId(snap?.let { FlowScreen(it, model, variantEnv).stateId() } ?: UNKNOWN_STATE)

    private fun milestoneOf(): MilestoneId = MilestoneId(activeMilestone?.id ?: NO_MILESTONE)

    private fun emit(kind: String, state: StateId, milestone: MilestoneId) =
        rt.telemetry.emit(FlowTelemetryEvent.forName(kind, modelId(), modelHash(), flowId, state, milestone))

    private fun emitState(snap: ScreenSnapshot) {
        val state = stateOf(snap)
        emit(if (state.v == UNKNOWN_STATE) STATE_UNKNOWN else STATE_HIT, state, milestoneOf())
    }

    private fun emitTrap(snap: ScreenSnapshot) = emit(TRAP_FIRED, stateOf(snap), milestoneOf())

    private fun emitHazard(snap: ScreenSnapshot) = emit(HAZARD_BLOCK, stateOf(snap), milestoneOf())

    private fun emitAgentCall() = emit(AGENT_CALL, stateOf(last), milestoneOf())

    private fun emitAgentSuccess() = emit(AGENT_SUCCESS, stateOf(last), milestoneOf())

    private fun emitAgentFail() = emit(AGENT_FAIL, stateOf(last), milestoneOf())

    private fun emitMilestone(id: String, ok: Boolean) =
        emit(if (ok) MILESTONE_OK else MILESTONE_FAIL, stateOf(last), MilestoneId(id))

    private fun emitPostcondition(ok: Boolean) =
        emit(if (ok) POSTCOND_OK else POSTCOND_FAIL, stateOf(last), milestoneOf())

    private fun emitEscape(snap: ScreenSnapshot) = emit(ESCAPE, stateOf(snap), milestoneOf())

    private companion object {
        const val UNKNOWN_STATE = "UNKNOWN"
        const val NO_MILESTONE = "none"
        const val CONFIRM_FLOW = "CONFIRM_FLOW"
        const val FLOW_ASK = "FLOW_ASK"
        const val FLOW_PICK = "FLOW_PICK"
        const val DEFAULT_TIMEOUT_MS = 5000
        const val CONFIRM_WINDOW_MS = 4000
        const val RESTORE_MAX_BACK = 2
        const val STATE_HIT = "STATE_HIT"
        const val STATE_UNKNOWN = "STATE_UNKNOWN"
        const val TRAP_FIRED = "TRAP_FIRED"
        const val HAZARD_BLOCK = "HAZARD_BLOCK"
        const val AGENT_CALL = "AGENT_CALL"
        const val AGENT_SUCCESS = "AGENT_SUCCESS"
        const val AGENT_FAIL = "AGENT_FAIL"
        const val MILESTONE_OK = "MILESTONE_OK"
        const val MILESTONE_FAIL = "MILESTONE_FAIL"
        const val POSTCOND_OK = "POSTCOND_OK"
        const val POSTCOND_FAIL = "POSTCOND_FAIL"
        const val ESCAPE = "ESCAPE"
    }
}

/** Internal step result; `Stop` ends the flow with a terminal outcome. */
internal sealed interface StepOutcome {
    data object Ok : StepOutcome
    data class Fail(val reason: String) : StepOutcome
    data class Stop(val outcome: FlowOutcome) : StepOutcome
}
