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

interface FlowRuntime {
    val screen: ScreenPort
    val confirm: ConfirmPort
    val agent: MilestoneAgent?
    val telemetry: Telemetry
    val prefs: AccountPrefsPort
    val lang: Lang
}

sealed interface FlowOutcome {
    data class Done(val postcondition: PostconditionDef, val reads: Map<String, List<String>>) : FlowOutcome

    data class NeedsInput(
        val slot: Slot?,
        val pref: MemoryKey.Pref?,
        val line: LineSpec,
        val candidates: List<String>,
        val cursor: FlowCursor,
    ) : FlowOutcome

    data class Denied(val reason: String) : FlowOutcome

    data class Failed(val reason: String, val stateId: String?, val milestoneId: String? = null) : FlowOutcome {
        var screenRestored: Boolean = false
            internal set
    }

    data object Stopped : FlowOutcome
}

data class AgentGoal(val intent: IntentId, val milestoneId: String, val slotTokens: Map<String, String>)

sealed interface AgentResult {
    data object Reached : AgentResult
    data class GaveUp(val reason: String) : AgentResult
}

interface MilestoneAgent {
    fun reach(m: MilestoneDef, model: AppModel, goal: AgentGoal, rt: FlowRuntime, ctx: TurnCtx): AgentResult
}

object DenyReasons {
    const val USER_SAID_NO = "USER_SAID_NO"
    const val SILENCE = "SILENCE"
    const val BLOCKED_TARGET = "BLOCKED_TARGET"
}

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

typealias SlotValues = Map<String, String>
