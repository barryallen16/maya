package app.maya.understand.rules

import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.TierResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tier-level checks for base design §4.2 tier 2 and §11.2 U1–U4.
 *
 * The rule tier never calls a model: K1's Labeller is the only consumer of `LlmPort`, and
 * [RuleTier] depends solely on the rule families, so a zero-model-call check is structural — every
 * item carries `source = LabelSource.RULE` and confidence 1.0, and nothing here holds an `LlmPort`.
 */
class RuleTierTest {
    private fun result(text: String, lang: app.maya.contracts.Lang = app.maya.contracts.Lang.EN): TierResult =
        RuleTestSupport.result(text, lang)

    @Test
    fun tierSourceIsRule() {
        assertEquals(LabelSource.RULE, RuleTier().source)
    }

    @Test
    fun ruleTierHoldsNoPortsSoItCannotCallAModel() {
        // `LlmPort` is the sole model port and lives only in `:core:understand`; the rule tier takes
        // no constructor parameter of any kind, so there is no LlmPort (or any port) to call.
        RuleTier::class.java.constructors.forEach { ctor ->
            assertEquals(0, ctor.parameterCount)
        }
        assertEquals(LabelSource.RULE, RuleTier().source)
    }

    @Test
    fun tierReturnsLabelledWithRuleSourceAndFullConfidence() {
        val items = (result("call Amma") as TierResult.Labelled).items
        assertTrue(items.isNotEmpty())
        items.forEach { label ->
            assertEquals(LabelSource.RULE, label.source)
            assertEquals(1.0f, label.confidence, 0.0f)
        }
    }

    @Test
    fun tierAbstainsWhenNoFamilyOwns() {
        assertEquals(TierResult.Abstain, result("good night"))
        assertEquals(TierResult.Abstain, result(""))
    }

    @Test
    fun everyRuleLabelHasAnAllowedIntent() {
        val samples = listOf(
            "call Amma", "alarm vai", "set an alarm for 6 am", "open battery settings", "help",
            "what's the time?", "pause the music", "awaaz kam karo", "message Meena",
        )
        val allowed = setOf(
            IntentId.CALL, IntentId.MESSAGE_SEND, IntentId.MESSAGE_REPLY, IntentId.MESSAGE_READ,
            IntentId.ALARM_SET, IntentId.TIMER_SET, IntentId.REMINDER_SET, IntentId.ALARM_CANCEL,
            IntentId.ALARM_SNOOZE, IntentId.TIMER_CANCEL, IntentId.VOLUME, IntentId.TORCH,
            IntentId.MEDIA_TRANSPORT, IntentId.TIME, IntentId.DATE, IntentId.BATTERY,
            IntentId.HELP_QUERY, IntentId.OPEN_APP, IntentId.CLOSE_APP, IntentId.SETTINGS_PAGE,
            IntentId.SOS, IntentId.ANSWER_ONLY, IntentId.TEACH, IntentId.FORGET_FACT,
        )
        for (text in samples) {
            RuleTestSupport.labels(text).forEach { label ->
                assertTrue("${label.intent} not in the owned rule families for '$text'", label.intent in allowed)
            }
        }
    }

    @Test
    fun resultIsAlwaysALabelledOrAbstain() {
        for (text in listOf("x", "call", "alarm", "hello world", "podhum")) {
            assertTrue(result(text) is TierResult.Labelled || result(text) == TierResult.Abstain)
        }
    }
}
