package app.maya.orchestrator.turn

import app.maya.contracts.DialogueState
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome

sealed interface TurnResult {
    data class Completed(val outcome: Outcome, val line: LineSpec, val state: DialogueState) : TurnResult

    data class Answered(val line: LineSpec, val state: DialogueState) : TurnResult

    data class Cancelled(val state: DialogueState) : TurnResult

    data class Silent(val state: DialogueState) : TurnResult
}
