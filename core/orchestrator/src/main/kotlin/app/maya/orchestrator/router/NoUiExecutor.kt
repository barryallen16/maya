package app.maya.orchestrator.router

import app.maya.contracts.DenyReason
import app.maya.contracts.Evidence
import app.maya.contracts.Executor
import app.maya.contracts.FailReason
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx

interface NoUiExecutor : Executor {
    fun execute(ri: ResolvedIntent, ctx: TurnCtx): NoUiResult

    override fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome = execute(ri, ctx).toOutcome()
}

sealed interface NoUiResult {
    data class Verified(
        val evidence: Evidence,
        val line: LineSpec,
        val readValues: List<String> = emptyList(),
    ) : NoUiResult

    data class Failed(
        val reason: FailReason,
        val line: LineSpec,
        val screenRestored: Boolean = true,
    ) : NoUiResult

    data class Denied(val reason: DenyReason, val line: LineSpec) : NoUiResult

    data object Stopped : NoUiResult
}

fun NoUiResult.toOutcome(): Outcome = when (this) {
    is NoUiResult.Verified -> Outcome.Verified(evidence, line, readValues)
    is NoUiResult.Failed -> Outcome.Failed(reason, line, screenRestored)
    is NoUiResult.Denied -> Outcome.Denied(reason, line)
    NoUiResult.Stopped -> Outcome.Stopped
}
