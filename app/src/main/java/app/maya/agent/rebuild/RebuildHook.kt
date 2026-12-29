package app.maya.agent.rebuild

import app.maya.agent.core.LoopResult
import app.maya.agent.service.Turn

/**
 * Pure seam between a rebuild result and the legacy turn loop. `MayaService` calls it only inside
 * its `BuildConfig.DEBUG` hook; the mapper has no Android dependency so it can be unit-tested.
 */
internal object RebuildHook {
    /** Maps one rebuild result to the legacy [Turn] the turn loop expects. */
    internal fun toLegacyTurn(result: RebuildTurnResult): Turn = Turn(
        result = LoopResult(result.status, result.steps, result.summary),
        path = "rebuild",
        spoken = result.spoken,
        followUp = result.followUp,
        logResult = result.logResult,
    )
}
