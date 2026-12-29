package app.maya.flow.agent

import app.maya.appmodels.AppModel
import app.maya.appmodels.FlowStepDef
import app.maya.appmodels.MilestoneDef
import app.maya.contracts.Node
import app.maya.contracts.ScreenSnapshot
import app.maya.flow.AgentGoal
import app.maya.flow.FlowScreen
import app.maya.flow.FlowHazards
import app.maya.flow.HazardVerdict
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.VariantEnvironment

/** One allowed action from the agent's closed set: tap, type, read or launch. */
internal sealed interface AgentAction {
    data class Tap(val node: Node, val selector: String) : AgentAction
    data class Type(val node: Node, val selector: String, val text: String) : AgentAction
    data class Read(val node: Node, val selector: String) : AgentAction
    data class Launch(val uri: String) : AgentAction
}

/**
 * Picks the next allowed action for one milestone from a fresh snapshot only (never a cached node).
 * Base design §5.3: the closed set is tap/type/read/launch; optional steps are skipped; a blocked
 * target or a confirmBefore target without a spoken yes is never chosen; repeats and ping-pong
 * stops end the plan.
 */
internal class AgentPlan(
    private val model: AppModel,
    private val milestone: MilestoneDef,
    private val goal: AgentGoal,
    private val variantEnv: VariantEnvironment,
) {
    private val history: MutableList<String> = mutableListOf()
    private var exhausted: Boolean = false

    /** True when no more action is available. */
    fun isEmpty(): Boolean = exhausted

    /** Next allowed action against [snapshot], or null when the plan is exhausted. */
    fun next(snapshot: ScreenSnapshot): AgentAction? {
        val screen = FlowScreen(snapshot, model, variantEnv)
        val hazards = FlowHazards(snapshot, model, screen)
        for (step in steps()) {
            val raw = render(step.target ?: step.row ?: "")
            if (raw.isBlank()) continue
            val action = actionFor(step, screen, hazards, snapshot, raw) ?: continue
            if (canAct(action)) return action
        }
        exhausted = true
        return null
    }

    /** Remembers an action so a repeat or a ping-pong ends the plan. */
    fun remember(action: AgentAction) {
        history += action.key()
    }

    private fun steps(): List<FlowStepDef> =
        model.flows.flatMap { it.steps }.filter { step ->
            milestone.steps.isEmpty() || step.id in milestone.steps
        }.filter { step ->
            // An optional step (skipped when its slot is absent) is never proof, so never planned.
            step.skipIfMissingSlot.isNullOrBlank()
        }

    private fun actionFor(
        step: FlowStepDef,
        screen: FlowScreen,
        hazards: FlowHazards,
        snapshot: ScreenSnapshot,
        raw: String,
    ): AgentAction? {
        val node = screen.findNodes(raw).firstOrNull { screen.isVisible(it) } ?: return null
        if (hazards.verdictFor(node) == HazardVerdict.BLOCKED) return null
        return when (step.op) {
            "tap", "pick_row" -> AgentAction.Tap(node, raw)
            "type" -> AgentAction.Type(node, raw, slotOrRender(step.value.orEmpty()))
            "read_text", "read_rows" -> AgentAction.Read(node, raw)
            "launch_link", "open_link" -> AgentAction.Launch(render(step.uriTemplate ?: step.value.orEmpty()))
            else -> null
        }
    }

    private fun canAct(action: AgentAction): Boolean {
        val key = action.key()
        if (key in history) return false
        val last = history.lastOrNull()
        val before = history.getOrNull(history.size - 2)
        return !(last != null && before != null && before == last && history.count { it == before } >= 2)
    }

    private fun render(raw: String): String {
        var out = raw
        for ((name, value) in goal.slotTokens) {
            out = out.replace("{$name}", SnapshotNormaliser.normalise(value))
        }
        return out
    }

    /** A bare slot name resolves through the slot tokens; otherwise the value is rendered. */
    private fun slotOrRender(raw: String): String {
        val slot = goal.slotTokens[raw.lowercase()]
        return if (slot != null) SnapshotNormaliser.normalise(slot) else render(raw)
    }

    private fun AgentAction.key(): String = when (this) {
        is AgentAction.Tap -> "tap:$selector"
        is AgentAction.Type -> "type:$selector:$text"
        is AgentAction.Read -> "read:$selector"
        is AgentAction.Launch -> "launch:$uri"
    }
}
