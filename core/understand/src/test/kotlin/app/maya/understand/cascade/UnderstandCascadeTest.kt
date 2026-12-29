package app.maya.understand.cascade

import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TierResult
import app.maya.contracts.Understanding
import app.maya.understand.cascade.CascadeTestSupport.FakeTier
import app.maya.understand.cascade.CascadeTestSupport.abstaining
import app.maya.understand.cascade.CascadeTestSupport.deciding
import app.maya.understand.cascade.CascadeTestSupport.state
import app.maya.understand.cascade.CascadeTestSupport.throwing
import app.maya.understand.cascade.CascadeTestSupport.utterance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * U8 cascade acceptance of base design §4.2 and §11.2: fixed tier order, first confident tier
 * wins, abstain passes control, a throw counts as abstain, no overwrite, no fallback, content-free
 * trace.
 */
class UnderstandCascadeTest {
    private val ctx = CascadeTestSupport.ctx

    private fun run(
        rules: FakeTier,
        router: FakeTier? = null,
        labeller: FakeTier? = null,
        cfg: CascadeConfig = CascadeConfig(),
        text: String = "call Amma",
        planCache: FakeTier? = null,
    ): Understanding = UnderstandCascade(rules, router, labeller, cfg, planCache).understand(utterance(text), state(), ctx)

    @Test
    fun ruleDecidesAndLaterTiersAreSkipped() {
        val rules = deciding(LabelSource.RULE)
        val router = deciding(LabelSource.ROUTER)
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(rules, router, labeller)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        val labels = (result as Understanding.Labels).items
        assertEquals(LabelSource.RULE, labels.single().source)
        assertEquals(0, router.calls)
        assertEquals(0, labeller.calls)
        assertEquals(TierOutcome.DECIDED, cascade.trace.steps.first().outcome)
        assertEquals(TierOutcome.SKIPPED, cascade.trace.steps[1].outcome)
        assertEquals(TierOutcome.SKIPPED, cascade.trace.steps[2].outcome)
        assertEquals(TierOutcome.SKIPPED, cascade.trace.steps[3].outcome)
        assertEquals(SkipReason.HIGHER_TIER_WON, cascade.trace.steps[1].reason)
        assertEquals("rules", cascade.trace.winner)
    }

    @Test
    fun ruleAbstainsThenRouterDecides() {
        val rules = abstaining(LabelSource.RULE)
        val router = deciding(LabelSource.ROUTER)
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(rules, router, labeller)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(LabelSource.ROUTER, (result as Understanding.Labels).items.single().source)
        assertEquals(0, labeller.calls)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[0].outcome)
        assertEquals(TierOutcome.SKIPPED, cascade.trace.steps[1].outcome)
        assertEquals(TierOutcome.DECIDED, cascade.trace.steps[2].outcome)
        assertEquals("router", cascade.trace.winner)
    }

    @Test
    fun routerAbstainsThenLabellerDecides() {
        val rules = abstaining(LabelSource.RULE)
        val router = abstaining(LabelSource.ROUTER)
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(rules, router, labeller)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(LabelSource.LABELLER, (result as Understanding.Labels).items.single().source)
        assertEquals("labeller", cascade.trace.winner)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[0].outcome)
        assertEquals(TierOutcome.SKIPPED, cascade.trace.steps[1].outcome)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[2].outcome)
        assertEquals(TierOutcome.DECIDED, cascade.trace.steps[3].outcome)
    }

    @Test
    fun allTiersAbstainReturnsEmptyLabels() {
        val cascade = UnderstandCascade(
            abstaining(LabelSource.RULE),
            abstaining(LabelSource.ROUTER),
            abstaining(LabelSource.LABELLER),
        )
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(Understanding.Labels(emptyList()), result)
        assertFalse(cascade.trace.decided)
        assertEquals(null, cascade.trace.winner)
    }

    @Test
    fun aThrowingTierCountsAsAbstainAndContinues() {
        val cascade = UnderstandCascade(
            throwing(LabelSource.RULE),
            abstaining(LabelSource.ROUTER),
            deciding(LabelSource.LABELLER),
        )
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(LabelSource.LABELLER, (result as Understanding.Labels).items.single().source)
        assertEquals(SkipReason.THREW, cascade.trace.steps[0].reason)
        assertEquals("labeller", cascade.trace.winner)
    }

    @Test
    fun labelledByRuleIsNotOverwritten() {
        val ruleLabel = CascadeTestSupport.label(source = LabelSource.RULE)
        val rules = FakeTier(LabelSource.RULE) { TierResult.Labelled(listOf(ruleLabel)) }
        val router = deciding(LabelSource.ROUTER)
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(rules, router, labeller)
        val items = (cascade.understand(utterance("call Amma"), state(), ctx) as Understanding.Labels).items
        assertEquals(listOf(ruleLabel), items)
        assertEquals(0, router.calls + labeller.calls)
    }

    @Test
    fun absentRouterIsSkippedAndLabellerRuns() {
        val cascade = UnderstandCascade(
            abstaining(LabelSource.RULE),
            null,
            deciding(LabelSource.LABELLER),
        )
        val items = (cascade.understand(utterance("call Amma"), state(), ctx) as Understanding.Labels).items
        assertEquals(LabelSource.LABELLER, items.single().source)
        assertEquals(SkipReason.DISABLED, cascade.trace.steps[2].reason)
    }

    @Test
    fun absentLabellerIsSkipped() {
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), abstaining(LabelSource.ROUTER), null)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(Understanding.Labels(emptyList()), result)
        assertEquals(SkipReason.DISABLED, cascade.trace.steps.last().reason)
    }

    @Test
    fun planCacheTierRunsBeforeRouterAndLabeller() {
        // §4.2: tier order is rules → PlanCache → router → labeller; a PlanCache hit wins.
        val rules = abstaining(LabelSource.RULE)
        val planCache = deciding(LabelSource.LABELLER)
        val router = deciding(LabelSource.ROUTER)
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(rules, router, labeller, CascadeConfig(), planCache)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(LabelSource.LABELLER, (result as Understanding.Labels).items.single().source)
        assertEquals(1, planCache.calls)
        assertEquals(0, router.calls + labeller.calls)
        assertEquals("planCache", cascade.trace.winner)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[0].outcome)
        assertEquals(TierOutcome.DECIDED, cascade.trace.steps[1].outcome)
    }

    @Test
    fun routerBelowThresholdAbstainsAndLabellerDecides() {
        // §4.2: router is confident at ≥ 0.8; a lower-confidence router label does not win.
        val lowRouter = FakeTier(LabelSource.ROUTER) {
            TierResult.Labelled(listOf(CascadeTestSupport.label(source = LabelSource.ROUTER).copy(confidence = 0.5f)))
        }
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), lowRouter, labeller)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(LabelSource.LABELLER, (result as Understanding.Labels).items.single().source)
        assertEquals(1, lowRouter.calls)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[2].outcome)
        assertEquals(TierOutcome.DECIDED, cascade.trace.steps[3].outcome)
    }

    @Test
    fun labellerBelowThresholdAbstains() {
        // §4.2: labeller is confident at ≥ 0.6 per intent; below that the intent is not labelled.
        val lowLabeller = FakeTier(LabelSource.LABELLER) {
            TierResult.Labelled(listOf(CascadeTestSupport.label(source = LabelSource.LABELLER).copy(confidence = 0.5f)))
        }
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), abstaining(LabelSource.ROUTER), lowLabeller)
        val result = cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(Understanding.Labels(emptyList()), result)
        assertFalse(cascade.trace.decided)
        assertEquals(TierOutcome.ABSTAINED, cascade.trace.steps[3].outcome)
    }

    @Test
    fun cascadeConfigDefaultsCarrySpecThresholds() {
        val cfg = CascadeConfig()
        assertEquals(0.8f, cfg.routerConfidence)
        assertEquals(0.6f, cfg.labellerConfidence)
    }

    @Test
    fun traceCarriesNoContentStrings() {
        val secret = "Amma secret message"
        val cascade = UnderstandCascade(
            abstaining(LabelSource.RULE),
            abstaining(LabelSource.ROUTER),
            deciding(LabelSource.LABELLER),
        )
        cascade.understand(utterance(secret), state(), ctx)
        val trace = cascade.trace.toString()
        assertFalse(trace.contains("Amma"))
        assertFalse(trace.contains("secret"))
        assertFalse(trace.contains("message"))
        cascade.trace.steps.forEach { step ->
            assertTrue(step.tier in setOf("rules", "planCache", "router", "labeller"))
        }
    }

    @Test
    fun eotDefaultIsOffAndConfigFlagHasNoBehaviouralBranchYet() {
        assertEquals(false, CascadeConfig().eotEnabled)
        assertTrue(CascadeConfig().eotEnabled.not())
        // blocked:K0.8: EOT hold is not implemented; the cascade behaves the same whichever way the flag is set.
        val off = UnderstandCascade(abstaining(LabelSource.RULE), null, deciding(LabelSource.LABELLER))
        val on = UnderstandCascade(
            abstaining(LabelSource.RULE), null, deciding(LabelSource.LABELLER),
            CascadeConfig(eotEnabled = true),
        )
        assertEquals(off.understand(utterance("call Amma"), state(), ctx), on.understand(utterance("call Amma"), state(), ctx))
    }

    @Test
    fun traceRecordsEotFlagAndDefaultsOff() {
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), null, null)
        cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(false, cascade.trace.eotEnabled)
    }

    @Test
    fun capsLabellerAtOneAttempt() {
        val labeller = deciding(LabelSource.LABELLER)
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), abstaining(LabelSource.ROUTER), labeller)
        cascade.understand(utterance("call Amma"), state(), ctx)
        assertEquals(1, labeller.calls)
        assertTrue(CascadeConfig().maxLabellerAttempts == 1)
    }

    @Test
    fun convenienceOverloadUsesEmptyState() {
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), null, deciding(LabelSource.LABELLER))
        val result = cascade.understand(utterance("call Amma"), ctx)
        assertEquals(LabelSource.LABELLER, (result as Understanding.Labels).items.single().source)
    }

    @Test
    fun cascadeNeverCallsAnythingElseWhenAllAbstain() {
        // With no tiers left, the understanding is empty labels — no Answer, Unsupported or Noise fallback.
        val cascade = UnderstandCascade(abstaining(LabelSource.RULE), abstaining(LabelSource.ROUTER), abstaining(LabelSource.LABELLER))
        val result = cascade.understand(utterance("blah blah"), state(), ctx)
        assertTrue(result is Understanding.Labels)
        assertTrue((result as Understanding.Labels).items.isEmpty())
    }
}
