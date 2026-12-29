package app.maya.understand.cascade

import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.TierResult
import app.maya.contracts.Understanding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Combine: dialogue tier-1 pre-check ownership (base design §4.2 step 1). SOS and tier-1 control
 * labels are fixed by rules and never second-guessed by a later tier.
 */
class CombineTest {
    private val ctx = CascadeTestSupport.ctx

    @Test
    fun pinnedIsSosAndControlOnly() {
        assertEquals(setOf(IntentId.SOS, IntentId.ANSWER_ONLY), Combine.PINNED)
        assertFalse(IntentId.HELP_QUERY in Combine.PINNED)
    }

    @Test
    fun ownsTierOneIsTrueForSosRuleLabel() {
        val sos = CascadeTestSupport.label(intent = IntentId.SOS, source = LabelSource.RULE)
        assertTrue(Combine.ownsTierOne(listOf(sos)))
        assertEquals(listOf(sos), Combine.pinned(listOf(sos)))
    }

    @Test
    fun ownsTierOneIsFalseForUnpinnedLabel() {
        val call = CascadeTestSupport.label(intent = IntentId.CALL, source = LabelSource.RULE)
        assertFalse(Combine.ownsTierOne(listOf(call)))
    }

    @Test
    fun mergeKeepsPinnedLabelsAtFrontAndNeverOverwrites() {
        val sos = CascadeTestSupport.label(intent = IntentId.SOS, source = LabelSource.RULE)
        val call = CascadeTestSupport.label(intent = IntentId.CALL, source = LabelSource.ROUTER)
        val merged = Combine.merge(listOf(sos), listOf(call))
        assertEquals(listOf(sos, call), merged)
    }

    @Test
    fun mergeDropsLaterDuplicateOfPinnedIntent() {
        val sos = CascadeTestSupport.label(intent = IntentId.SOS, source = LabelSource.RULE)
        val laterSos = CascadeTestSupport.label(intent = IntentId.SOS, source = LabelSource.LABELLER)
        assertEquals(listOf(sos), Combine.merge(listOf(sos), listOf(laterSos)))
    }

    @Test
    fun mergeFallsBackToLaterWhenRulesHaveNoPinnedLabel() {
        val call = CascadeTestSupport.label(intent = IntentId.CALL, source = LabelSource.ROUTER)
        assertEquals(listOf(call), Combine.merge(emptyList(), listOf(call)))
    }

    @Test
    fun isTierOnePhraseRecognisesSosAndControlPhrases() {
        for (phrase in listOf("help", "help me", "udhavi", "cancel", "stop", "podhum", "bas")) {
            assertTrue("$phrase must be a tier-1 phrase", Combine.isTierOnePhrase(CascadeTestSupport.utterance(phrase)))
        }
        assertFalse(Combine.isTierOnePhrase(CascadeTestSupport.utterance("call Amma")))
        assertFalse(Combine.isTierOnePhrase(CascadeTestSupport.utterance("")))
    }

    @Test
    fun tierOnePhraseIgnoresFillers() {
        assertTrue(Combine.isTierOnePhrase(CascadeTestSupport.utterance("umm help me")))
    }

    @Test
    fun cascadeKeepsRuleSosLabelOverLabeller() {
        val sos = CascadeTestSupport.label(intent = IntentId.SOS, source = LabelSource.RULE)
        val rules = CascadeTestSupport.FakeTier(LabelSource.RULE) { TierResult.Labelled(listOf(sos)) }
        val labeller = CascadeTestSupport.deciding(LabelSource.LABELLER, IntentId.CALL)
        val cascade = UnderstandCascade(rules, null, labeller)
        val items = (cascade.understand(CascadeTestSupport.utterance("help"), CascadeTestSupport.state(), ctx) as Understanding.Labels).items
        assertEquals(listOf(sos), items)
        assertEquals(0, labeller.calls)
    }
}
