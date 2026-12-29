package app.maya.flow.agent

import app.maya.appmodels.AppModel
import app.maya.appmodels.MilestoneDef
import app.maya.contracts.ActResult
import app.maya.contracts.ConfirmCard
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.FlowId
import app.maya.contracts.LineSpec
import app.maya.contracts.MilestoneId
import app.maya.contracts.ModelId
import app.maya.contracts.Node
import app.maya.contracts.PhraseId
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.StateId
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.flow.AgentGoal
import app.maya.flow.AgentResult
import app.maya.flow.FlowHazards
import app.maya.flow.FlowRuntime
import app.maya.flow.FlowScreen
import app.maya.flow.HazardVerdict
import app.maya.flow.MilestoneAgent
import app.maya.flow.stateSpecs
import app.maya.screen.state.VariantEnvironment
import app.maya.telemetry.FlowTelemetryEvent

/** Result of one gated action: performed, refused by the hazard gate, or refused by the device. */
private enum class StepResult { DONE, HAZARD, DEVICE }

/**
 * SCR6 milestone agent. Base design §5.3: callable only inside a declared `agentAllowed` milestone,
 * for at most [MilestoneDef.agentBudget] tool calls from the closed set tap/type/read/launch. The
 * FR-10/11 hazard gate applies exactly as in FlowRunner. The milestone is accepted only when its
 * `reached` predicate holds on a fresh snapshot captured after the last action. [variantEnv] selects
 * the OEM/version variant for every screen this agent evaluates.
 */
class DefaultMilestoneAgent(
    private val tools: AgentTools? = null,
    private val variantEnv: VariantEnvironment,
) : MilestoneAgent {
    override fun reach(
        m: MilestoneDef,
        model: AppModel,
        goal: AgentGoal,
        rt: FlowRuntime,
        ctx: TurnCtx,
    ): AgentResult {
        val flowId = FlowId(model.flows.firstOrNull { f -> f.milestones.any { it.id == m.id } }?.id ?: NO_FLOW)
        if (!m.agentAllowed) return giveUp(rt, model, m, flowId, ctx, REASON_NOT_ALLOWED)
        emit(rt, model, m, flowId, ctx, KIND_CALL)

        val port = tools ?: RuntimeAgentTools(rt)
        val plan = AgentPlan(model, m, goal, variantEnv)
        val budget = m.agentBudget.coerceIn(MIN_BUDGET, MAX_BUDGET)
        var fresh = port.snapshot(ctx)
        var baseline = fresh.seq - 1L
        if (AgentEvidence.reachedForMilestone(m, fresh, model, baseline, variantEnv)) {
            return succeed(rt, model, m, flowId, ctx)
        }
        var remaining = budget
        while (remaining > 0) {
            remaining--
            val action = plan.next(fresh) ?: break
            val outcome = perform(port, action, fresh, model, rt, ctx)
            plan.remember(action)
            if (outcome == StepResult.HAZARD) return giveUp(rt, model, m, flowId, ctx, REASON_HAZARD)
            if (outcome == StepResult.DEVICE) continue
            baseline = fresh.seq
            fresh = port.snapshot(ctx)
            if (AgentEvidence.reachedForMilestone(m, fresh, model, baseline, variantEnv)) {
                return succeed(rt, model, m, flowId, ctx)
            }
        }
        return giveUp(rt, model, m, flowId, ctx, if (plan.isEmpty()) REASON_NOTHING else REASON_BUDGET)
    }

    /** Performs [action] through the hazard gate. */
    private fun perform(
        port: AgentTools,
        action: AgentAction,
        basis: ScreenSnapshot,
        model: AppModel,
        rt: FlowRuntime,
        ctx: TurnCtx,
    ): StepResult = when (action) {
        is AgentAction.Launch -> if (port.launch(action.uri, basis, ctx) is ActResult.Done) StepResult.DONE else StepResult.DEVICE
        is AgentAction.Tap -> gateThen(action.node, basis, model, rt, ctx) {
            if (port.tap(it, basis, ctx) is ActResult.Done) StepResult.DONE else StepResult.DEVICE
        }
        is AgentAction.Type -> gateThen(action.node, basis, model, rt, ctx) {
            if (port.type(it, action.text, basis, ctx) is TypeResult.Typed) StepResult.DONE else StepResult.DEVICE
        }
        is AgentAction.Read -> gateThen(action.node, basis, model, rt, ctx) {
            if (port.read(it, basis).isNotEmpty()) StepResult.DONE else StepResult.DEVICE
        }
    }

    /** Runs [block] on the node only when the FR-10/11 gate admits it; else HAZARD. */
    private fun gateThen(
        node: Node,
        basis: ScreenSnapshot,
        model: AppModel,
        rt: FlowRuntime,
        ctx: TurnCtx,
        block: (Node) -> StepResult,
    ): StepResult {
        val admitted = admit(node, basis, model, rt, ctx) ?: return StepResult.HAZARD
        return block(admitted)
    }

    /** FR-10/11 gate: blocked never proceeds; confirmBefore requires a spoken yes. */
    private fun admit(
        node: Node,
        basis: ScreenSnapshot,
        model: AppModel,
        rt: FlowRuntime,
        ctx: TurnCtx,
    ): Node? = when (FlowHazards(basis, model, FlowScreen(basis, model, variantEnv)).verdictFor(node)) {
        HazardVerdict.BLOCKED -> null
        HazardVerdict.CONFIRM, HazardVerdict.CONFIRM_YES -> if (confirm(basis, model, rt, ctx)) node else null
        HazardVerdict.SAFE -> node
    }

    private fun confirm(basis: ScreenSnapshot, model: AppModel, rt: FlowRuntime, ctx: TurnCtx): Boolean {
        val state = FlowScreen(basis, model, variantEnv).stateId()
        val spec = ConfirmSpec(
            line = LineSpec(PhraseId(CONFIRM_AGENT), mapOf("State" to app.maya.contracts.LineArg.Name(app.maya.flow.FlowLabels.humanize(state ?: UNKNOWN_STATE)))),
            card = ConfirmCard(model.displayName, null, null, null, emptyList(), null, null),
            perTarget = false, readBack = emptyList(), windowMs = CONFIRM_WINDOW_MS,
        )
        return rt.confirm.confirm(spec, rt.lang, ctx) == ConfirmResult.Yes
    }

    // ---- telemetry (metadata only, PRIV-1) ------------------------------------------------------

    private fun succeed(rt: FlowRuntime, model: AppModel, m: MilestoneDef, flowId: FlowId, ctx: TurnCtx): AgentResult {
        emit(rt, model, m, flowId, ctx, KIND_SUCCESS)
        return AgentResult.Reached
    }

    private fun giveUp(
        rt: FlowRuntime,
        model: AppModel,
        m: MilestoneDef,
        flowId: FlowId,
        ctx: TurnCtx,
        reason: String,
    ): AgentResult {
        emit(rt, model, m, flowId, ctx, KIND_FAIL)
        return AgentResult.GaveUp(reason)
    }

    private fun emit(rt: FlowRuntime, model: AppModel, m: MilestoneDef, flowId: FlowId, ctx: TurnCtx, kind: String) {
        val state = FlowScreen(rt.screen.snapshot(ctx), model, variantEnv).stateId() ?: UNKNOWN_STATE
        rt.telemetry.emit(
            FlowTelemetryEvent.forName(
                kind,
                ModelId(model.id),
                model.modelHash.hashCode().toLong(),
                flowId,
                StateId(state),
                MilestoneId(m.id),
            ),
        )
    }

    private companion object {
        const val UNKNOWN_STATE = "unknown"
        const val NO_FLOW = "none"
        const val CONFIRM_AGENT = "CONFIRM_AGENT"
        const val MIN_BUDGET = 1
        const val MAX_BUDGET = 4
        const val CONFIRM_WINDOW_MS = 4000
        const val KIND_CALL = "AGENT_CALL"
        const val KIND_SUCCESS = "AGENT_SUCCESS"
        const val KIND_FAIL = "AGENT_FAIL"
        const val REASON_NOT_ALLOWED = "agent_not_allowed"
        const val REASON_BUDGET = "budget"
        const val REASON_NOTHING = "nothing_to_do"
        const val REASON_HAZARD = "hazard"
    }
}
