package app.maya.testkit

import app.maya.contracts.ActResult
import app.maya.contracts.GlobalAction
import app.maya.contracts.NodeKey
import app.maya.contracts.UiAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SequenceReplayTest {
    private fun tapSequence(): List<SequenceStep> = listOf(
        SequenceStep(
            snapshot = TestFixtures.snapshot(seq = 1),
            on = ScriptedAction(UiAction.Tap(NodeKey(1)), ActResult.Done),
            next = 1,
        ),
        SequenceStep(
            snapshot = TestFixtures.snapshot(seq = 2),
            on = ScriptedAction(UiAction.Global(GlobalAction.BACK), ActResult.Done),
        ),
    )

    @Test
    fun replaysListedActionAndAdvancesToNextStep() {
        val screen = FakeScreenPort(tapSequence())
        val ctx = TestFixtures.ctx()
        val first = screen.snapshot(ctx)
        assertEquals(1L, first.seq)
        assertEquals(ActResult.Done, screen.act(UiAction.Tap(NodeKey(1)), first, ctx))
        val second = screen.snapshot(ctx)
        assertEquals(2L, second.seq)
        assertEquals(ActResult.Done, screen.act(UiAction.Global(GlobalAction.BACK), second, ctx))
        assertEquals(listOf(UiAction.Tap(NodeKey(1)), UiAction.Global(GlobalAction.BACK)), screen.actions)
    }

    @Test
    fun unlistedActionFailsTheReplay() {
        val screen = FakeScreenPort(tapSequence())
        val ctx = TestFixtures.ctx()
        val snap = screen.snapshot(ctx)
        assertThrows(AssertionError::class.java) {
            screen.act(UiAction.Global(GlobalAction.HOME), snap, ctx)
        }
        assertEquals(listOf(UiAction.Global(GlobalAction.HOME)), screen.actions)
    }

    @Test
    fun actionOnStepWithoutScriptedActionFails() {
        val screen = FakeScreenPort(listOf(SequenceStep(snapshot = TestFixtures.snapshot())))
        val ctx = TestFixtures.ctx()
        assertThrows(AssertionError::class.java) {
            screen.act(UiAction.Tap(NodeKey(1)), screen.snapshot(ctx), ctx)
        }
    }

    @Test
    fun awaitSettleAndTypeFollowTheCurrentStep() {
        val screen = FakeScreenPort(tapSequence())
        val ctx = TestFixtures.ctx()
        assertNotNull(screen.await({ it.seq == 1L }, 100, ctx))
        assertNull(screen.await({ it.seq == 99L }, 100, ctx))
        assertEquals(1L, screen.settle(100, 500, ctx).seq)
        screen.typeResult = app.maya.contracts.TypeResult.Typed(app.maya.contracts.InputStrategy.SET_TEXT)
        assertEquals(
            app.maya.contracts.TypeResult.Typed(app.maya.contracts.InputStrategy.SET_TEXT),
            screen.type(NodeKey(1), "hello", emptyList(), TestFixtures.snapshot(), ctx),
        )
        assertEquals(listOf("hello"), screen.typeCalls)
        assertNull(screen.screenshot(ctx))
    }
}
