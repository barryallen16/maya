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

private const val FLOW_PREFIX = "flow."

private val MODEL_ALIASES: Map<String, String> = mapOf(
    "tasks" to "google_tasks",
)

fun parseFlowRuleId(id: ExecutorId): Pair<String, String>? {
    val rest = id.v.removePrefix(FLOW_PREFIX)
    if (rest == id.v || rest.isEmpty()) return null
    val dot = rest.indexOf('.')
    if (dot <= 0 || dot >= rest.length - 1) return null
    val rawModel = rest.substring(0, dot)
    return (MODEL_ALIASES[rawModel] ?: rawModel) to rest.substring(dot + 1)
}

fun capabilityFlowIds(capabilities: CapabilityRegistry): List<ExecutorId> =
    capabilities.capabilities.asSequence()
        .flatMap { it.executors.asSequence() }
        .map { it.id.v }
        .filter { it.startsWith(FLOW_PREFIX) && parseFlowRuleId(ExecutorId(it)) != null }
        .distinct()
        .map { ExecutorId(it) }
        .toList()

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

data class FlowExecutors(
    val executors: Map<ExecutorId, FlowExecutor>,
    val unresolved: List<ExecutorId>,
)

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

fun flowExecutorFor(id: ExecutorId, deps: FlowExecutorDeps): FlowExecutor? =
    flowExecutors(deps).executors[id]
