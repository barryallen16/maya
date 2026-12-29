package app.maya.agent.rebuild

import app.maya.agent.core.LoopResult
import app.maya.agent.service.Turn

internal object RebuildHook {
    internal fun toLegacyTurn(result: RebuildTurnResult): Turn = Turn(
        result = LoopResult(result.status, result.steps, result.summary),
        path = "rebuild",
        spoken = result.spoken,
        followUp = result.followUp,
        logResult = result.logResult,
    )
}
