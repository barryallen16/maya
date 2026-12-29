package app.maya.orchestrator.router

import app.maya.contracts.Capability
import app.maya.contracts.DeviceEnv
import app.maya.contracts.Executor
import app.maya.contracts.ExecutorId
import app.maya.contracts.ExecutorRule
import app.maya.contracts.Grant
import app.maya.contracts.IntentId
import app.maya.contracts.LineSpec
import app.maya.contracts.RefuseReason
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Slot
import app.maya.contracts.Value
import app.maya.policy.PolicyLines
import app.maya.policy.registry.CapabilityRegistry

/** Result of routing one resolved intent: an executor leg, the ANSWER line path, or a refusal. */
sealed interface RouteResult {
    /** A leg that may run the intent; [Executor.preflight] still gates it before execution. */
    data class Execute(val executor: Executor) : RouteResult

    /** Policy or feasibility refusal with one [LineSpec] naming the reason. */
    data class Refused(val reason: RefuseReason, val line: LineSpec) : RouteResult
}

/**
 * Executor router of base design §3.4, §4.5, §5.1: first matching [ExecutorRule] wins; a leg is
 * either a [NoUiExecutor] or a [FlowExecutor]. Unsigned, unshipped, installed, grant, network and
 * unlock feasibility produce one refusal line each. ANSWER_ONLY carries no answer text at routing
 * time; it runs through its declared `local.info` executor, never another executor or web search.
 */
class ExecutorRouter(
    private val registry: CapabilityRegistry,
    private val noUiLegs: Map<ExecutorId, NoUiExecutor> = emptyMap(),
    private val flowLegs: Map<ExecutorId, FlowExecutor> = emptyMap(),
) : app.maya.contracts.ExecutorRouter {
    override fun executorFor(ri: ResolvedIntent, env: DeviceEnv): Executor? =
        when (val r = route(ri, env)) {
            is RouteResult.Execute -> r.executor
            else -> null
        }

    /** Routes [ri] under [env]; refusal reasons carry exactly one phrase line. */
    fun route(ri: ResolvedIntent, env: DeviceEnv): RouteResult {
        val cap = registry.capabilityOrNull(ri.intent) ?: return refuse(RefuseReason.NOT_A_CAPABILITY)
        if (ri.label.negated) return refuse(RefuseReason.NEGATED)
        feasibility(cap, ri, env)?.let { return it }
        val rule = cap.executors.firstOrNull { matches(it, cap, ri) } ?: return refuse(RefuseReason.NOT_A_CAPABILITY)
        val leg: Executor? = noUiLegs[rule.id] ?: flowLegs[rule.id]
        return leg?.let { RouteResult.Execute(it) } ?: refuse(RefuseReason.NOT_SHIPPED)
    }

    /** §4.5 feasibility in order: shipped → installed → grants → network → unlock → location. */
    private fun feasibility(cap: Capability, ri: ResolvedIntent, env: DeviceEnv): RouteResult.Refused? {
        if (!cap.shipped) return refuse(RefuseReason.NOT_SHIPPED)
        val app = (ri.args[Slot.APP]?.value as? Value.App)?.ref
        if (app != null && env.installed.launchable().none { it.pkg == app.pkg } && !env.installed.isEnabled(app.pkg)) {
            return RouteResult.Refused(RefuseReason.NOT_INSTALLED, PolicyLines.refuse(RefuseReason.NOT_INSTALLED, app.label))
        }
        for (grant in cap.grants) {
            if (grant !in env.grants) return RouteResult.Refused(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(grant))
        }
        if (ri.needsGps) {
            for (grant in cap.gpsGrants) {
                if (grant !in env.grants) return RouteResult.Refused(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(grant))
            }
        }
        if (cap.needsNetwork && !env.online) return refuse(RefuseReason.NO_NETWORK)
        if (cap.needsUnlock && env.locked) return refuse(RefuseReason.LOCKED)
        if (ri.needsGps && !env.locationOn) {
            return RouteResult.Refused(RefuseReason.NEEDS_GRANT, PolicyLines.needsGrant(Grant.LOCATION))
        }
        return null
    }

    /**
     * First matching [ExecutorRule]: null `whenSlot` always matches; otherwise the slot value (or
     * its policy default) must equal the rule's value. Base design §4.5.
     */
    private fun matches(rule: ExecutorRule, cap: Capability, ri: ResolvedIntent): Boolean {
        val slot = rule.whenSlot ?: return true
        val actual = ri.args[slot]?.value ?: cap.policyDefaults[slot] ?: return false
        val expected = rule.equals ?: return true
        return expected == actual
    }

    /** Refusal with the policy line for [reason]; one phrase id per failure. */
    private fun refuse(reason: RefuseReason): RouteResult.Refused =
        RouteResult.Refused(reason, PolicyLines.refuse(reason))
}
