package app.maya.testkit

import app.maya.contracts.A11yAction
import app.maya.contracts.ActResult
import app.maya.contracts.InputStrategy
import app.maya.contracts.NodeKey
import app.maya.contracts.ScreenPort
import app.maya.contracts.ScreenPredicate
import app.maya.contracts.ScreenSnapshot
import app.maya.contracts.TurnCtx
import app.maya.contracts.TypeResult
import app.maya.contracts.UiAction

/** One scripted action and its result in a sequence step (`on: {act, result}`). */
data class ScriptedAction(val act: UiAction, val result: ActResult = ActResult.Done)

/** One step of the §9 T0-fix sequence format (`{snapshot, on, next, events}`). */
data class SequenceStep(
    val snapshot: ScreenSnapshot,
    val on: ScriptedAction? = null,
    val next: Int? = null,
    val events: List<String> = emptyList(),
)

/** Replays scripted [sequence] steps; an action not listed in the current step fails the replay. */
class FakeScreenPort(
    private val sequence: List<SequenceStep>,
    startAt: Int = 0,
) : ScreenPort {
    var index: Int = startAt
        private set
    val snapshots = mutableListOf<ScreenSnapshot>()
    val actions = mutableListOf<UiAction>()
    val typeCalls = mutableListOf<String>()
    var typeResult: TypeResult = TypeResult.Typed(InputStrategy.SET_TEXT)

    private fun current(): SequenceStep {
        check(index in sequence.indices) { "sequence has no step $index" }
        return sequence[index]
    }

    override fun snapshot(ctx: TurnCtx): ScreenSnapshot = current().snapshot.also { snapshots += it }

    override fun act(a: UiAction, basis: ScreenSnapshot, ctx: TurnCtx): ActResult {
        actions += a
        val step = current()
        val scripted = step.on ?: throw AssertionError("step $index lists no action, got $a")
        if (scripted.act != a) throw AssertionError("step $index expects ${scripted.act}, got $a")
        step.next?.let { index = it }
        return scripted.result
    }

    override fun await(p: ScreenPredicate, timeoutMs: Int, ctx: TurnCtx): ScreenSnapshot? =
        current().snapshot.takeIf(p::test)

    override fun settle(quietMs: Int, maxMs: Int, ctx: TurnCtx): ScreenSnapshot = current().snapshot

    override fun type(
        field: NodeKey?,
        text: String,
        plan: List<InputStrategy>,
        basis: ScreenSnapshot,
        ctx: TurnCtx,
    ): TypeResult {
        typeCalls += text
        return typeResult
    }

    override fun screenshot(ctx: TurnCtx): ByteArray? = null
}
