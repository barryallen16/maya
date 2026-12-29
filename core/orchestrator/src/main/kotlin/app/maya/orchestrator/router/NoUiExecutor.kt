package app.maya.orchestrator.router

import app.maya.contracts.DenyReason
import app.maya.contracts.Evidence
import app.maya.contracts.Executor
import app.maya.contracts.FailReason
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx

/**
 * Seam for no-UI executor legs: verified execution that never touches the screen. Base design §5.6.
 * `:core:contracts` has no `NoUiExecutor`; this is the orchestrator-side seam the platform's
 * `:platform:noui` implements.
 */
interface NoUiExecutor : Executor {
    /** Runs the leg and returns a typed result; [Executor.run] maps it to [Outcome]. */
    fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult

    override fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome = execute(ri, ctx).toOutcome()
}

/** Typed outcome of one no-UI leg; only [Verified] may speak success. Base design §5.6, SAFE-16. */
sealed interface NoUiResult {
    /** Verified success with [evidence] and the single outcome [line]. */
    data class Verified(
        val evidence: Evidence,
        val line: LineSpec,
        val readValues: List<String> = emptyList(),
    ) : NoUiResult

    /** Honest failure with FR-16 [screenRestored] (a no-UI leg never touches UI). */
    data class Failed(
        val reason: FailReason,
        val line: LineSpec,
        val screenRestored: Boolean = true,
    ) : NoUiResult

    /** Denied by a confirmation or hazard gate. Base design §5.3. */
    data class Denied(val reason: DenyReason, val line: LineSpec) : NoUiResult

    /** Cancelled at a stage before any later side effect. */
    data object Stopped : NoUiResult
}

/** Maps a [NoUiResult] to the contracts [Outcome]. */
fun NoUiResult.toOutcome(): Outcome = when (this) {
    is NoUiResult.Verified -> Outcome.Verified(evidence, line, readValues)
    is NoUiResult.Failed -> Outcome.Failed(reason, line, screenRestored)
    is NoUiResult.Denied -> Outcome.Denied(reason, line)
    NoUiResult.Stopped -> Outcome.Stopped
}
