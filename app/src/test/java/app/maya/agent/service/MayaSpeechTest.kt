package app.maya.agent.service

import app.maya.agent.core.ReplyLanguages
import app.maya.agent.core.SpokenPart
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MayaSpeechTest {
    @Test
    fun skipsTranslationWhenSourceMatchesTurnLanguage() {
        val part = SpokenPart.Translate("Hello", source = ReplyLanguages.ENGLISH.code)
        assertTrue(shouldSkipTranslation(part, ReplyLanguages.ENGLISH))
        assertFalse(shouldSkipTranslation(part, ReplyLanguages.HINDI))
    }

    @Test
    fun skipsTranslationForDynamicQuestionsWithProperNouns() {
        val withName = SpokenPart.Translate("Ashita-க்கு call பண்ணட்டுமா?", source = ReplyLanguages.TAMIL.code)
        assertTrue(shouldSkipTranslation(withName, ReplyLanguages.ENGLISH))

        val midName = SpokenPart.Translate("எந்த Ashita-க்கு message அனுப்பணும்?", source = ReplyLanguages.TAMIL.code)
        assertTrue(shouldSkipTranslation(midName, ReplyLanguages.ENGLISH))

        val plainDynamic = SpokenPart.Translate("என்ன time-க்கு alarm வைக்கணும்?", source = ReplyLanguages.TAMIL.code)
        assertFalse(shouldSkipTranslation(plainDynamic, ReplyLanguages.ENGLISH))

        val fixedLine = SpokenPart.Translate("Message sent.", source = ReplyLanguages.ENGLISH.code, fixed = true)
        assertFalse(shouldSkipTranslation(fixedLine, ReplyLanguages.HINDI))

        val enWithName = SpokenPart.Translate("Call Ashita now?", source = ReplyLanguages.ENGLISH.code)
        assertTrue(shouldSkipTranslation(enWithName, ReplyLanguages.HINDI))
    }

    @Test
    fun skipsTranslationWhenTamilSourceHasNoTamilScript() {
        val latinOnly = SpokenPart.Translate("Send message to Ashita?", source = ReplyLanguages.TAMIL.code)
        assertTrue(shouldSkipTranslation(latinOnly, ReplyLanguages.ENGLISH))
    }
}
