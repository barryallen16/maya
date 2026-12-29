package app.maya.flow

import app.maya.appmodels.AppModel
import app.maya.appmodels.MilestoneDef
import app.maya.appmodels.PostconditionDef
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.ConfirmPort
import app.maya.contracts.FlowCursor
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.MemoryKey
import app.maya.contracts.ScreenPort
import app.maya.contracts.Slot
import app.maya.contracts.Telemetry
import app.maya.contracts.TurnCtx
import app.maya.contracts.Value

/** Ports injected into a flow run. Base design §5.3 (FlowRuntime). */
interface FlowRuntime {
    val screen: ScreenPort
    val confirm: ConfirmPort
    val agent: MilestoneAgent?
    val telemetry: Telemetry
    val prefs: AccountPrefsPort
    val lang: Lang
}

/** Outcome of one flow run. Base design §5.3 (FlowOutcome). */
sealed interface FlowOutcome {
    /** Postcondition verified on fresh state; [reads] are the values collected by `read_rows`/`pick_row`. */
    data class Done(val postcondition: PostconditionDef, val reads: Map<String, List<String>>) : FlowOutcome

    /** Mid-flow ask; UI left as is. [line] is a phrase id plus typed args, never literal content. */
    data class NeedsInput(
        val slot: Slot?,
        val pref: MemoryKey.Pref?,
        val line: LineSpec,
        val candidates: List<String>,
        val cursor: FlowCursor,
    ) : FlowOutcome

    /** Denied at a confirmation or hazard gate; [reason] is a closed deny reason name. */
    data class Denied(val reason: String) : FlowOutcome

    /** Honest failure with the observed state and the milestone that failed, when known. */
    data class Failed(val reason: String, val stateId: String?, val milestoneId: String? = null) : FlowOutcome {
        /** True when FR-16 restored the screen after touching UI. */
        var screenRestored: Boolean = false
            internal set
    }

    /** Cancelled at a stage before any later side effect. */
    data object Stopped : FlowOutcome
}

/** What a milestone agent is asked to reach. Base design §5.3. */
data class AgentGoal(val intent: IntentId, val milestoneId: String, val slotTokens: Map<String, String>)

/** Result of one milestone agent invocation; never self-reported success. */
sealed interface AgentResult {
    data object Reached : AgentResult
    data class GaveUp(val reason: String) : AgentResult
}

/** Agent invoked inside a flow only, for one `agentAllowed` milestone. Base design §5.3. */
interface MilestoneAgent {
    fun reach(m: MilestoneDef, model: AppModel, goal: AgentGoal, rt: FlowRuntime, ctx: TurnCtx): AgentResult
}

/** Closed deny reason names used in [FlowOutcome.Denied]. */
object DenyReasons {
    const val USER_SAID_NO = "USER_SAID_NO"
    const val SILENCE = "SILENCE"
    const val BLOCKED_TARGET = "BLOCKED_TARGET"
}

/** Closed failure reason names used in [FlowOutcome.Failed]. */
object FailReasons {
    const val MASKED = "masked"
    const val UNKNOWN_STATE = "UNKNOWN_STATE"
    const val POSTCONDITION = "postcondition_failed"
    const val HAZARD = "hazard_blocked"
    const val TARGET = "target_not_found"
    const val STATE = "state_mismatch"
    const val INPUT = "input_failed"
    const val AGENT = "agent_failed"
    const val CONFIRM = "confirm_failed"
    const val RESTORE = "restore_failed"
}

/** Value of one slot as text; never used for matching or typing outside string retrieval. */
fun Value.asSlotText(): String = when (this) {
    is Value.Text -> s
    is Value.Query -> s
    is Value.Number -> n.e164
    is Value.Contact -> ref.displayName
    is Value.Choice -> index.toString()
    is Value.Level -> n.toString()
    is Value.Flag -> if (b) "true" else "false"
    is Value.Channel -> c.name.lowercase()
    is Value.App -> ref.label
    is Value.Page -> p.name.lowercase()
    is Value.Place -> when (val place = ref) {
        is app.maya.contracts.PlaceRef.SavedHome -> "home"
        is app.maya.contracts.PlaceRef.SavedWork -> "work"
        is app.maya.contracts.PlaceRef.Named -> place.text
        is app.maya.contracts.PlaceRef.CurrentLocation -> "current"
    }
    is Value.Time -> t.toString()
}

/** String-keyed slot values supplied by the orchestrator. */
typealias SlotValues = Map<String, String>
