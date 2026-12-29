package app.maya.orchestrator.router

import app.maya.appmodels.AppModel
import app.maya.appmodels.AppModelRegistry
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.AnswerType
import app.maya.contracts.ConfirmPort
import app.maya.contracts.DenyReason
import app.maya.contracts.DeviceEnv
import app.maya.contracts.Evidence
import app.maya.contracts.Executor
import app.maya.contracts.ExecutorId
import app.maya.contracts.FailReason
import app.maya.contracts.FlowId
import app.maya.contracts.Lang
import app.maya.contracts.LineArg
import app.maya.contracts.LineSpec
import app.maya.contracts.ModelId
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.ScreenPort
import app.maya.contracts.Slot
import app.maya.contracts.StateId
import app.maya.contracts.Telemetry
import app.maya.contracts.TurnCtx
import app.maya.flow.DefaultFlowRunner
import app.maya.flow.DenyReasons
import app.maya.flow.FailReasons
import app.maya.flow.FlowLabels
import app.maya.screen.state.VariantEnvironment
import app.maya.flow.FlowOutcome
import app.maya.flow.FlowRuntime
import app.maya.flow.FlowRunner
import app.maya.flow.MilestoneAgent
import app.maya.flow.agent.DefaultMilestoneAgent

/**
 * Seam for UI-flow executor legs. A leg is an [Executor] that runs one `AppModel` flow with
 * [FlowRunner] and the optional [MilestoneAgent]; `:platform:flowexec` provides the real legs.
 * Base design §3.1, §5.3, §5.6.
 */
interface FlowExecutor : Executor

/** Phrase ids for flow outcomes; injected so `:core:speech` stays the single literal owner. */
interface FlowLines {
    fun done(flowId: FlowId): LineSpec
    fun failed(reason: FailReason): LineSpec
    fun denied(reason: DenyReason): LineSpec
}

/** Default flow phrase ids owned by the flow legs; override at composition when speech registers them. */
object FlowPhraseIds : FlowLines {
    override fun done(flowId: FlowId): LineSpec =
        LineSpec(PhraseId("FLOW_DONE"), mapOf("Flow" to LineArg.Name(FlowLabels.humanize(flowId.v))))
    override fun failed(reason: FailReason): LineSpec =
        LineSpec(PhraseId("FLOW_FAILED"), mapOf("Reason" to LineArg.Name(FlowLabels.failReason(reason))))
    override fun denied(reason: DenyReason): LineSpec =
        LineSpec(PhraseId("FLOW_DENIED"), mapOf("Reason" to LineArg.Name(FlowLabels.denyReason(reason))))
}

/**
 * Default [FlowExecutor]: splits its rule id `flow.<modelId>.<flowId>`, resolves the [AppModel]
 * and runs the flow with [DefaultFlowRunner] and [DefaultMilestoneAgent]. [variantEnv] is the
 * device's OEM/app version, shared by the runner and the agent built when no agent is injected.
 */
class DefaultFlowExecutor(
    override val id: ExecutorId,
    private val registry: AppModelRegistry,
    private val screen: ScreenPort,
    private val confirm: ConfirmPort,
    private val telemetry: Telemetry,
    private val prefs: AccountPrefsPort,
    private val lines: FlowLines = FlowPhraseIds,
    private val runner: FlowRunner,
    private val variantEnv: VariantEnvironment,
    private val agent: MilestoneAgent? = null,
    private val lang: Lang = Lang.EN,
) : FlowExecutor {
    private val agentOrDefault: MilestoneAgent = agent ?: DefaultMilestoneAgent(variantEnv = variantEnv)

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight = Preflight.Ok

    override fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome {
        val target = splitId(id)
            ?: return Outcome.Failed(FailReason.UNKNOWN_STATE, lines.failed(FailReason.UNKNOWN_STATE), true)
        val model = registry.byId(target.first)
            ?: return Outcome.Failed(FailReason.TARGET_NOT_FOUND, lines.failed(FailReason.TARGET_NOT_FOUND), true)
        val flowId = FlowId(target.second)
        if (model.flows.none { it.id == flowId.v }) {
            return Outcome.Failed(FailReason.TARGET_NOT_FOUND, lines.failed(FailReason.TARGET_NOT_FOUND), true)
        }
        val rt = FlowRuntimeImpl(screen, confirm, agentOrDefault, telemetry, prefs, lang)
        val slots = ri.args.mapValues { it.value.value }
        return runner.run(model, flowId, slots, null, rt, ctx).toOutcome(model, flowId, lines)
    }

    /** Rule ids are `flow.<modelId>.<flowId>`; null when the id does not have that shape. */
    private fun splitId(id: ExecutorId): Pair<String, String>? {
        val rest = id.v.removePrefix("flow.")
        if (rest == id.v || rest.isEmpty()) return null
        val dot = rest.indexOf('.')
        if (dot <= 0 || dot >= rest.length - 1) return null
        return rest.substring(0, dot) to rest.substring(dot + 1)
    }
}

/** [FlowRuntime] wired from the injected ports. Base design §5.3. */
private class FlowRuntimeImpl(
    override val screen: ScreenPort,
    override val confirm: ConfirmPort,
    override val agent: MilestoneAgent?,
    override val telemetry: Telemetry,
    override val prefs: AccountPrefsPort,
    override val lang: Lang,
) : FlowRuntime

/** Maps a [FlowOutcome] to the contracts [Outcome]; only [FlowOutcome.Done] is verified. */
fun FlowOutcome.toOutcome(model: AppModel, flowId: FlowId, lines: FlowLines): Outcome = when (this) {
    is FlowOutcome.Done -> Outcome.Verified(
        Evidence.ScreenPredicate(ModelId(model.id), StateId(postcondition.id), postcondition.id),
        lines.done(flowId),
        reads.values.flatten(),
    )
    is FlowOutcome.NeedsInput -> Outcome.NeedsInput(slot, line, expectedFor(slot, candidates))
    is FlowOutcome.Denied -> Outcome.Denied(denyReasonOf(reason), lines.denied(denyReasonOf(reason)))
    is FlowOutcome.Failed -> Outcome.Failed(failReasonOf(reason), lines.failed(failReasonOf(reason)), screenRestored)
    FlowOutcome.Stopped -> Outcome.Stopped
}

private fun expectedFor(slot: Slot?, candidates: List<String>): AnswerType = when {
    candidates.isNotEmpty() -> AnswerType.ChoiceAns(candidates.size)
    slot != null -> AnswerType.SlotAns(slot)
    else -> AnswerType.TextAns
}

private fun denyReasonOf(reason: String): DenyReason = when (reason) {
    DenyReasons.USER_SAID_NO -> DenyReason.USER_SAID_NO
    DenyReasons.SILENCE -> DenyReason.SILENCE
    DenyReasons.BLOCKED_TARGET -> DenyReason.BLOCKED_TARGET
    else -> DenyReason.POLICY
}

private fun failReasonOf(reason: String): FailReason = when (reason) {
    FailReasons.MASKED -> FailReason.MASKED
    FailReasons.UNKNOWN_STATE -> FailReason.UNKNOWN_STATE
    FailReasons.POSTCONDITION -> FailReason.POSTCONDITION_FAILED
    FailReasons.TARGET -> FailReason.TARGET_NOT_FOUND
    FailReasons.STATE, FailReasons.HAZARD -> FailReason.PRECONDITION
    FailReasons.INPUT -> FailReason.INPUT_FAILED
    else -> FailReason.EXCEPTION
}
