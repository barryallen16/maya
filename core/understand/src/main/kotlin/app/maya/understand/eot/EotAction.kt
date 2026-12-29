package app.maya.understand.eot

import app.maya.contracts.LineSpec
import app.maya.contracts.PhraseId

/**
 * One step of the pure end-of-turn policy. Base design §6.2 line 461.
 *
 * [EotAction] is what [EotPolicy] returns to the caller after an event or a tick; it carries no
 * audio, no timers and no wall-clock reads. Callers join [EotAction.Complete.forcedFinal] with the
 * transcript and speak [EotAction.Cap.line] on a hard cap (never a silent cut).
 */
sealed interface EotAction {
    /** Nothing decided yet: sleep for [waitMs] before the next [EotPolicy.tick]. */
    data class Wait(val waitMs: Int) : EotAction

    /**
     * End of turn detected; [forcedFinal] is the joined text of all speech segments.
     * The caller starts understanding now and stops capture after the COMPLETE silence guard.
     */
    data class Complete(val forcedFinal: String) : EotAction

    /** Speech resumed while waiting for a decision; joined text is kept, never cut back to idle. */
    data object Resumed : EotAction

    /** Hard cap reached (15 s default); say [line] (`LISTEN_CAP`), never cut silently. */
    data class Cap(val line: LineSpec) : EotAction

    /** Still listening: a speech segment was closed by VAD silence, no EOT decision yet. */
    data object KeepListening : EotAction

    companion object {
        /** `LISTEN_CAP` phrase line spoken when the hard cap is reached. Base design §6.2 line 461. */
        val LISTEN_CAP: LineSpec = LineSpec(PhraseId("LISTEN_CAP"))
    }
}
