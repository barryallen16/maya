package app.maya.testkit

import app.maya.contracts.Evidence
import app.maya.contracts.FailReason
import app.maya.contracts.Grounding
import app.maya.contracts.GroundingRule
import app.maya.contracts.HeaderMatch
import app.maya.contracts.IntentId
import app.maya.contracts.LineSpec
import app.maya.contracts.Outcome
import app.maya.contracts.PhraseId
import app.maya.contracts.RefuseReason
import app.maya.contracts.Resolution
import app.maya.contracts.Slot
import app.maya.contracts.SpanCheck
import app.maya.contracts.SpanRule
import app.maya.contracts.TierResult
import app.maya.contracts.Understanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeComponentsTest {
    @Test
    fun understanderTierVerifierAndResolverRecordCalls() {
        val ctx = TestFixtures.ctx()
        val u = TestFixtures.utterance()
        val d = TestFixtures.dialogueState()
        val li = TestFixtures.labelled()

        val understander = FakeUnderstander(Understanding.Labels(listOf(li)))
        assertEquals(Understanding.Labels(listOf(li)), understander.understand(u, d, ctx))
        assertEquals(1, understander.calls.size)

        val tier = FakeUnderstandTier(result = TierResult.Labelled(listOf(li)))
        assertEquals(TierResult.Labelled(listOf(li)), tier.label(u, d, ctx))
        assertEquals(listOf(u), tier.calls)

        val verifier = FakeSpanVerifier(result = { SpanCheck.Rejected(0, SpanRule.SPAN_1) })
        assertEquals(SpanCheck.Rejected(0, SpanRule.SPAN_1), verifier.verify(u, d, listOf(li)))
        assertEquals(listOf(li), verifier.calls.single().second)

        val resolver = FakeEntityResolver(
            resolution = { Resolution.Missing(it, Slot.CONTENT) },
            headerMatch = HeaderMatch.MATCH,
        )
        assertEquals(Resolution.Missing(li, Slot.CONTENT), resolver.resolve(li, u, d, ctx))
        assertEquals(1, resolver.resolved.size)
        val expected = app.maya.contracts.ContactRef(1L, "Synthetic", null, true)
        assertEquals(HeaderMatch.MATCH, resolver.matchHeader(expected, "Synthetic", null))
        assertEquals(1, resolver.headerChecks.size)
    }

    @Test
    fun groundingPolicyDialogueAndExecutorsRecordCalls() {
        val ctx = TestFixtures.ctx()
        val u = TestFixtures.utterance()
        val d = TestFixtures.dialogueState()
        val ri = TestFixtures.resolved()
        val env = TestFixtures.deviceEnv()

        val gate = FakeGroundingGate(Grounding.Violation(GroundingRule.GR_1, Slot.RECIPIENT))
        assertEquals(Grounding.Violation(GroundingRule.GR_1, Slot.RECIPIENT), gate.check(ri, u, d))
        assertEquals(listOf(ri), gate.calls)

        val engine = FakePolicyEngine(
            app.maya.contracts.Decision.Refuse(RefuseReason.NEGATED, LineSpec(PhraseId("test.refused"))),
        )
        val resolution = Resolution.Resolved(ri)
        assertTrue(engine.decide(resolution, null, u, d, env) is app.maya.contracts.Decision.Refuse)
        assertEquals(listOf(resolution), engine.calls)

        val manager = FakeDialogueManager()
        assertEquals(
            app.maya.contracts.DialogueStep.Continue(d, emptyList()),
            manager.onUnderstanding(d, u, Understanding.Noise),
        )
        assertEquals(d, manager.onDecision(d, engine.result))
        assertEquals(d, manager.onOutcome(d, Outcome.Stopped))
        assertEquals(listOf(Understanding.Noise), manager.understandingCalls)
        assertEquals(listOf(Outcome.Stopped), manager.outcomeCalls)

        val outcome = Outcome.Verified(Evidence.SendResult(true), LineSpec(PhraseId("test.sent")), emptyList())
        val executor = FakeExecutor(
            preflightResult = app.maya.contracts.Preflight.Ok,
            runResult = { outcome },
        )
        assertEquals(app.maya.contracts.Preflight.Ok, executor.preflight(ri, env))
        assertEquals(outcome, executor.run(ri, ctx))
        assertEquals(listOf(ri), executor.preflightCalls)
        assertEquals(listOf(ri), executor.runCalls)

        val router = FakeExecutorRouter(byIntent = mapOf(IntentId.CALL to executor))
        assertSame(executor, router.executorFor(ri, env))
        assertNull(router.executorFor(TestFixtures.resolved(IntentId.TIME), env))
        assertEquals(listOf(IntentId.CALL, IntentId.TIME), router.intents)

        val failing = FakeExecutor()
        assertTrue(failing.runResult(ri) is Outcome.Failed)
        assertEquals(FailReason.TARGET_NOT_FOUND, (failing.runResult(ri) as Outcome.Failed).reason)
    }
}
