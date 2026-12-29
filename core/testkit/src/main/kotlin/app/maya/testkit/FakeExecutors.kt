package app.maya.testkit

import app.maya.contracts.DeviceEnv
import app.maya.contracts.Executor
import app.maya.contracts.ExecutorId
import app.maya.contracts.ExecutorRouter
import app.maya.contracts.FailReason
import app.maya.contracts.IntentId
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.Preflight
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.TurnCtx

/** Scripted executor with fixed [id], [preflightResult] and [runResult]; records calls. */
class FakeExecutor(
    override val id: ExecutorId = ExecutorId("test.executor"),
    var preflightResult: Preflight = Preflight.Ok,
    var runResult: (ResolvedIntent) -> Outcome = { _ ->
        Outcome.Failed(FailReason.TARGET_NOT_FOUND, LineSpec(PhraseId("test.failed")), true)
    },
) : Executor {
    val preflightCalls = mutableListOf<ResolvedIntent>()
    val runCalls = mutableListOf<ResolvedIntent>()

    override fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight {
        preflightCalls += ri
        return preflightResult
    }

    override fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome {
        runCalls += ri
        return runResult(ri)
    }
}

/** Scripted router mapping intents to executors, falling back to [defaultExecutor]. */
class FakeExecutorRouter(
    var byIntent: Map<IntentId, Executor> = emptyMap(),
    var defaultExecutor: Executor? = null,
) : ExecutorRouter {
    val intents = mutableListOf<IntentId>()

    override fun executorFor(ri: ResolvedIntent, env: DeviceEnv): Executor? {
        intents += ri.intent
        return byIntent[ri.intent] ?: defaultExecutor
    }
}
