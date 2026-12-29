package app.maya.platform.flowexec

import app.maya.appmodels.AppModelRegistry
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ExecutorId
import app.maya.contracts.Lang
import app.maya.contracts.ModelId
import app.maya.contracts.ScreenPort
import app.maya.contracts.FlowId
import app.maya.contracts.Telemetry
import app.maya.contracts.TurnCtx
import app.maya.flow.DefaultFlowRunner
import app.maya.flow.FlowRunner
import app.maya.flow.MilestoneAgent
import app.maya.orchestrator.router.DefaultFlowExecutor
import app.maya.orchestrator.router.FlowExecutor
import app.maya.orchestrator.router.FlowLines
import app.maya.orchestrator.router.FlowPhraseIds
import app.maya.policy.registry.CapabilityRegistry
import app.maya.screen.state.VariantEnvironment

/** Root rule-id prefix for UI flow executors (`flow.<modelId>.<flowId>`). */
private const val FLOW_PREFIX = "flow."

/**
 * Parses a `flow.<modelId>.<flowId>` rule id into its model/flow pair; null when the id is not a
 * flow id, has an empty side or carries a trailing `.` (the flow leg, not the capability row).
 */
fun parseFlowRuleId(id: ExecutorId): Pair<String, String>? {
    val rest = id.v.removePrefix(FLOW_PREFIX)
    if (rest == id.v || rest.isEmpty()) return null
    val dot = rest.indexOf('.')
    if (dot <= 0 || dot >= rest.length - 1) return null
    return rest.substring(0, dot) to rest.substring(dot + 1)
}

/** Every `flow.*` executor id named by [capabilities], in capability order and deduplicated. */
fun capabilityFlowIds(capabilities: CapabilityRegistry): List<ExecutorId> =
    capabilities.capabilities.asSequence()
        .flatMap { it.executors.asSequence() }
        .map { it.id.v }
        .filter { it.startsWith(FLOW_PREFIX) && parseFlowRuleId(ExecutorId(it)) != null }
        .distinct()
        .map { ExecutorId(it) }
        .toList()

/** Ports the flow executor legs are wired with; [agent] is optional so the default agent is built. */
data class FlowExecutorDeps(
    val registry: AppModelRegistry,
    val capabilities: CapabilityRegistry,
    val screen: ScreenPort,
    val confirm: ConfirmPort,
    val telemetry: Telemetry,
    val prefs: AccountPrefsPort,
    val variantEnv: VariantEnvironment,
    val lang: Lang = Lang.EN,
    val agent: MilestoneAgent? = null,
    val lines: FlowLines = FlowPhraseIds,
    val currentEpoch: (TurnCtx) -> Long,
)

/**
 * Result of wiring capability `flow.*` ids to flow legs. [executors] holds only ids whose model and
 * flow exist in [FlowExecutorDeps.registry]; [unresolved] lists capability ids with no matching
 * draft model/flow and is never turned into an invented leg.
 */
data class FlowExecutors(
    val executors: Map<ExecutorId, FlowExecutor>,
    val unresolved: List<ExecutorId>,
)

/**
 * Builds the `flow.<model>.<flow>` legs named by [FlowExecutorDeps.capabilities]. Each leg is a
 * [DefaultFlowExecutor] over a shared [DefaultFlowRunner]; no outcome is claimed here.
 */
fun flowExecutors(deps: FlowExecutorDeps): FlowExecutors {
    val runner = DefaultFlowRunner(deps.currentEpoch, deps.variantEnv)
    val mapped = LinkedHashMap<ExecutorId, FlowExecutor>()
    val unresolved = ArrayList<ExecutorId>()
    for (id in capabilityFlowIds(deps.capabilities)) {
        val target = parseFlowRuleId(id)
        val resolved = target != null && deps.registry.hasFlow(ModelId(target.first), FlowId(target.second))
        if (!resolved) {
            unresolved += id
            continue
        }
        mapped[id] = DefaultFlowExecutor(
            id = id,
            registry = deps.registry,
            screen = deps.screen,
            confirm = deps.confirm,
            telemetry = deps.telemetry,
            prefs = deps.prefs,
            lines = deps.lines,
            runner = runner,
            variantEnv = deps.variantEnv,
            agent = deps.agent,
            lang = deps.lang,
        )
    }
    return FlowExecutors(mapped, unresolved)
}

/** Convenience lookup over [flowExecutors]; null when [id] has no draft model/flow. */
fun flowExecutorFor(id: ExecutorId, deps: FlowExecutorDeps): FlowExecutor? =
    flowExecutors(deps).executors[id]
