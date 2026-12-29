package app.maya.dialogue

import app.maya.contracts.Lang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class YesNoGrammarTest {
    private val grammar = YesNoGrammar()

    @Test
    fun yesWordsAndFillersMapToYes() {
        listOf("yes", "ok", "okay", "sure", "send", "haan", "seri", "aamaa", "anuppu", "pannunga",
            "theek hai", "bhejo", "kar do", "allow", "umm aamaa", "haan ji")
            .forEach { assertEquals("$it", YesNoResult.Yes, grammar.classify(it, Lang.EN)) }
    }

    @Test
    fun noWordsMapToNo() {
        listOf("no", "cancel", "stop", "wait", "don't", "dont", "vendaam", "vendam", "illa", "illai",
            "nahi", "mat", "ruko", "rehne do")
            .forEach { assertEquals("$it", YesNoResult.No, grammar.classify(it, Lang.EN)) }
    }

    @Test
    fun mixedAnswersAreNeverYesInAnyLanguage() {
        val mixed = listOf("haan vendaam", "yes no", "ok cancel", "seri illa", "haan mat", "ok, vendaam",
            "sure nahi", "aamaa illa", "anuppu vendaam", "haan ruko")
        for (lang in Lang.entries) {
            mixed.forEach { assertNotEquals("$it in $lang", YesNoResult.Yes, grammar.classify(it, lang)) }
        }
    }

    @Test
    fun risingQuestionsAreUnclear() {
        listOf("haan?", "enna?", "what?", "enna maathu?").forEach {
            assertEquals("$it", YesNoResult.Unclear, grammar.classify(it, Lang.EN))
        }
    }

    @Test
    fun editFrameIsAnEdit() {
        val text = "illa, Ravi-kku"
        assertEquals(YesNoResult.Edit(text), grammar.classify(text, Lang.EN))
    }

    @Test
    fun sendAloneIsYes() {
        assertEquals(YesNoResult.Yes, grammar.classify("Send", Lang.EN))
        assertEquals(YesNoResult.Yes, grammar.classify("send", Lang.EN))
    }

    @Test
    fun unknownAnswerIsUnclear() {
        listOf("maybe", "what is the weather", "theek").forEach {
            assertEquals("$it", YesNoResult.Unclear, grammar.classify(it, Lang.EN))
        }
    }
}
