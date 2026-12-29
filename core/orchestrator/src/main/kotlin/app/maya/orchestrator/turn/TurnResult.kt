package app.maya.orchestrator.turn

import app.maya.contracts.DialogueState
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome

/** How a turn ended; every path speaks at most one outcome line. Base design §3.1, §3.5 ARCH-1. */
sealed interface TurnResult {
    /** A verified or failed executor outcome; [line] is the single outcome line spoken this turn. */
    data class Completed(val outcome: Outcome, val line: LineSpec, val state: DialogueState) : TurnResult

    /** The turn asked a question, clarified or refused; [line] is the single line spoken. */
    data class Answered(val line: LineSpec, val state: DialogueState) : TurnResult

    /** Cancelled (stale epoch, barge-in, control word) with no line and no side effect. */
    data class Cancelled(val state: DialogueState) : TurnResult

    /** Nothing to say (noise) and no state change; the turn ends silently. */
    data class Silent(val state: DialogueState) : TurnResult
}
