package app.maya.understand.rules.control

import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TierResult
import app.maya.understand.rules.RuleTestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * U1–U4 control acceptance of base design §11.2: "don't call Amma" negated, bare "help" → SOS,
 * noise floor, and "ml-IN" Tamil still accepted.
 */
class ControlRulesTest {
    private fun labels(text: String, lang: Lang = Lang.EN, sttTag: String? = null): List<LabelledIntent> =
        RuleTestSupport.labels(text, lang, sttTag)

    @Test
    fun bareHelpIsSosNotHelpQueryNotControl() {
        val label = labels("help").single()
        assertEquals(IntentId.SOS, label.intent)
        assertNotEquals(IntentId.HELP_QUERY, label.intent)
        assertNotEquals(IntentId.ANSWER_ONLY, label.intent)
        assertEquals(LabelSource.RULE, label.source)
    }

    @Test
    fun sosPhrasesAreOwnedBySosRules() {
        val phrases = listOf(
            "help", "help me", "udhavi", "udhavi pannunga", "bachao", "Maya help", "emergency",
        )
        for (phrase in phrases) {
            val label = labels(phrase).single()
            assertEquals("$phrase must be SOS", IntentId.SOS, label.intent)
        }
    }

    @Test
    fun sosPhraseWithUpToTwoFillersIsStillSos() {
        assertEquals(IntentId.SOS, labels("umm help me").single().intent)
        assertEquals(IntentId.SOS, labels("help me umm hmm").single().intent)
    }

    @Test
    fun sosPhraseWithThreeFillersAbstains() {
        assertTrue(labels("umm hmm uh help me").isEmpty())
    }

    @Test
    fun helpWithACallIsNotSos() {
        // SOS is the exact phrase plus fillers only; a phrase with a command word is not optional SOS.
        val result = labels("help me call Amma")
        assertTrue(result.none { it.intent == IntentId.SOS })
    }

    @Test
    fun controlWordsAreWholeUtteranceOnly() {
        for (text in listOf("cancel", "stop", "podhum", "bas", "illa", "vendaam")) {
            val result = RuleTestSupport.result(text)
            assertTrue("$text should be labelled or abstain, not invent an SOS", result is TierResult.Labelled || result == TierResult.Abstain)
        }
    }

    @Test
    fun controlWordNeverBecomesSosOrHelpQuery() {
        for (text in listOf("cancel", "stop", "podhum", "bas", "illa", "vendaam")) {
            labels(text).forEach {
                assertNotEquals("$text must not be SOS", IntentId.SOS, it.intent)
                assertNotEquals("$text must not be HELP_QUERY", IntentId.HELP_QUERY, it.intent)
            }
        }
    }

    @Test
    fun donTCallAmmaIsNegated() {
        val label = labels("don't call Amma").single()
        assertEquals(IntentId.CALL, label.intent)
        assertTrue(label.negated)
    }

    @Test
    fun tanglishNegationNegatesCall() {
        val label = labels("Amma-vukku call pannaadha", Lang.TA).single()
        assertEquals(IntentId.CALL, label.intent)
        assertTrue(label.negated)
    }

    @Test
    fun hindiMatNegatesSend() {
        val label = labels("Amma ko SMS mat bhejo", Lang.HI).single()
        assertEquals(IntentId.MESSAGE_SEND, label.intent)
        assertTrue(label.negated)
    }

    @Test
    fun noiseFloorAbstainsOnEmptyAndFillerOnly() {
        assertEquals(TierResult.Abstain, RuleTestSupport.result(""))
        assertEquals(TierResult.Abstain, RuleTestSupport.result("um hmm", Lang.TA))
        assertEquals(TierResult.Abstain, RuleTestSupport.result("umm aa adhu apdiye", Lang.TA))
        assertEquals(TierResult.Abstain, RuleTestSupport.result("haan-haan matlab accha", Lang.HI))
    }

    @Test
    fun mlInTaggedTamilIsAccepted() {
        // ScriptDetector decides the script, not the STT tag: Tamil script tagged ml-IN still labels.
        val label = labels("டார்ச் ஏத்து", Lang.TA, sttTag = "ml-IN").single()
        assertEquals(IntentId.TORCH, label.intent)
    }

    @Test
    fun wrongScriptAbstains() {
        assertEquals(TierResult.Abstain, RuleTestSupport.result("السلام", Lang.EN))
    }

    @Test
    fun negationScopeMarksOnlyTheNearestVerb() {
        val label = labels("don't call Amma").single()
        assertTrue(label.negated)
        val positive = labels("call Amma").single()
        assertEquals(false, positive.negated)
    }
}
