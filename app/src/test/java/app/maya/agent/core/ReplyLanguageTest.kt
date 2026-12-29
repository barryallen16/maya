package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyLanguageTest {
    private fun detect(text: String, stt: String? = null, previous: ReplyLanguage? = null) =
        ReplyLanguages.detect(text, stt, previous)

    @Test
    fun codesNormalise() {
        assertEquals(ReplyLanguages.HINDI, ReplyLanguages.byCode("hi"))
        assertEquals(ReplyLanguages.HINDI, ReplyLanguages.byCode("HI_in"))
        assertEquals(ReplyLanguages.ODIA, ReplyLanguages.byCode("or-IN"))
        assertEquals(ReplyLanguages.ODIA, ReplyLanguages.byCode("od-IN"))
        assertNull(ReplyLanguages.byCode("as-IN"))
        assertNull(ReplyLanguages.byCode(""))
        assertNull(ReplyLanguages.pinned("auto"))
        assertEquals(ReplyLanguages.TELUGU, ReplyLanguages.pinned("te-IN"))
    }

    @Test
    fun everyBulbulLanguageIsListedOnceWithAVoice() {
        assertEquals(11, ReplyLanguages.ALL.size)
        assertEquals(ReplyLanguages.ALL.size, ReplyLanguages.ALL.map { it.code }.toSet().size)
        assertTrue(ReplyLanguages.ALL.all { it.speaker.matches(Regex("[a-z]+_[a-z]+_[a-z_]+")) })
        // Tamil keeps Maya's original voice and code.
        assertEquals("ta-IN", ReplyLanguages.TAMIL.code)
        assertEquals("gokul_ta_narration", ReplyLanguages.TAMIL.speaker)
        assertEquals(ReplyLanguages.DEFAULT, ReplyLanguages.TAMIL)
    }

    @Test
    fun nativeScriptDecides() {
        assertEquals(ReplyLanguages.TAMIL, detect("Jaya-க்கு message பண்ணு, நான் late-ஆ வரேன்.", "ta-IN"))
        assertEquals(ReplyLanguages.HINDI, detect("जया को call करो", "hi-IN"))
        assertEquals(ReplyLanguages.MARATHI, detect("जयाला फोन लाव", "mr-IN"))
        assertEquals(ReplyLanguages.HINDI, detect("जया को call करो", null))
        assertEquals(ReplyLanguages.TELUGU, detect("జయకి కాల్ చేయి"))
        assertEquals(ReplyLanguages.KANNADA, detect("ಜಯಗೆ ಕರೆ ಮಾಡು"))
        assertEquals(ReplyLanguages.MALAYALAM, detect("ജയയെ വിളിക്കൂ"))
        assertEquals(ReplyLanguages.BENGALI, detect("জয়াকে ফোন করো"))
        assertEquals(ReplyLanguages.GUJARATI, detect("જયાને ફોન કરો"))
        assertEquals(ReplyLanguages.PUNJABI, detect("ਜਯਾ ਨੂੰ ਫ਼ੋਨ ਕਰੋ"))
        assertEquals(ReplyLanguages.ODIA, detect("ଜୟାକୁ ଫୋନ କର"))
    }

    @Test
    fun romanizedTanglishStaysTamilEvenWhenSaarasSaysEnglish() {
        // Saaras labels these clips en-IN (recorded cassettes); Tamil speakers must still hear Tamil.
        assertEquals(ReplyLanguages.TAMIL, detect("Jayavukku call pannu.", "en-IN"))
        assertEquals(ReplyLanguages.TAMIL, detect("Jayakku call pannu.", "en-IN"))
        assertEquals(ReplyLanguages.TAMIL, detect("Vendam.", "en-IN", ReplyLanguages.HINDI))
        assertEquals(ReplyLanguages.TAMIL, detect("Amma-kku message pannu naan late-aa varen"))
        assertEquals(ReplyLanguages.TAMIL, detect("YouTube-la Ilaiyaraaja songs podu"))
    }

    @Test
    fun romanizedHinglishAndTenglish() {
        assertEquals(ReplyLanguages.HINDI, detect("Appa ko call karo", "en-IN"))
        assertEquals(ReplyLanguages.HINDI, detect("calendar kholo"))
        assertEquals(ReplyLanguages.HINDI, detect("kitne baje hai"))
        assertEquals(ReplyLanguages.TELUGU, detect("Amma ki message pampu"))
    }

    @Test
    fun plainEnglishAnswersInEnglish() {
        assertEquals(ReplyLanguages.ENGLISH, detect("Set a timer for 2 minutes.", "en-IN"))
        assertEquals(ReplyLanguages.ENGLISH, detect("What time is it?", "en-IN", ReplyLanguages.TAMIL))
        assertEquals(ReplyLanguages.ENGLISH, detect("Send a message to Vikram saying, I will be late.", "en-IN"))
        assertEquals(ReplyLanguages.ENGLISH, detect("call Jaya"))
        assertTrue(ReplyLanguages.isEnglishSentence("open YouTube"))
        assertFalse(ReplyLanguages.isEnglishSentence("Jaya Akka"))
        assertFalse(ReplyLanguages.isEnglishSentence("Yes"))
    }

    @Test
    fun shortAnswersKeepTheConversationLanguage() {
        assertEquals(ReplyLanguages.HINDI, detect("Yes.", "en-IN", ReplyLanguages.HINDI))
        assertEquals(ReplyLanguages.HINDI, detect("Jaya Akka", "en-IN", ReplyLanguages.HINDI))
        assertEquals(ReplyLanguages.TAMIL, detect("No.", "en-IN", null))
        assertEquals(ReplyLanguages.TAMIL, detect("cancel", null, null))
        assertEquals(ReplyLanguages.BENGALI, detect("Jaya", "bn-IN", null))
    }

    @Test
    fun aPinnedLanguageAlwaysWins() {
        assertEquals(ReplyLanguages.TAMIL, ReplyLanguages.resolve("ta-IN", "Set a timer for 2 minutes.", "en-IN", null))
        assertEquals(ReplyLanguages.HINDI, ReplyLanguages.resolve("hi-IN", "Jaya-க்கு call பண்ணு", "ta-IN", null))
        assertEquals(ReplyLanguages.ENGLISH, ReplyLanguages.resolve("auto", "Set a timer for 2 minutes.", "en-IN", null))
        assertEquals(ReplyLanguages.TAMIL, ReplyLanguages.resolve(null, "Jayakku call pannu", "en-IN", null))
    }

    @Test
    fun thePlannerGetsALanguageRuleOnlyBeyondTamil() {
        assertNull(Planner.replyLanguageRule(ReplyLanguages.TAMIL))
        assertNull(Planner.replyLanguageRule(null))
        val englishRule = Planner.replyLanguageRule(ReplyLanguages.ENGLISH)!!
        assertEquals("Reply language: English. Write \"say\", \"ask\" and spoken answers in English.", englishRule)
        val rule = Planner.replyLanguageRule(ReplyLanguages.HINDI)!!
        assertTrue(rule.startsWith("Reply language: Hindi."))
        val tamilPrompt = Planner.buildUserPrompt("Jaya-kku message pannu", null, "", emptyList(), emptyList())
        assertEquals(tamilPrompt, Planner.buildUserPrompt("Jaya-kku message pannu", null, "", emptyList(), emptyList(), replyLanguage = ReplyLanguages.TAMIL))
        val englishPrompt = Planner.buildUserPrompt("Set a timer for 2 minutes.", null, "", emptyList(), emptyList(), replyLanguage = ReplyLanguages.ENGLISH)
        assertTrue(englishPrompt.contains(englishRule))
        val hindiPrompt = Planner.buildUserPrompt("जया को message करो", null, "", emptyList(), emptyList(), replyLanguage = ReplyLanguages.HINDI)
        assertTrue(hindiPrompt.contains(rule))
    }

    @Test
    fun allowsAllSupportedLanguagesInAutoMode() {
        val odiaText = "ଆଣିଦେବି ନା notification"
        assertFalse(ReplyLanguages.isUnexpectedAutoLanguage(odiaText, "or-IN"))
        assertEquals(ReplyLanguages.ODIA, ReplyLanguages.resolve(ReplyLanguages.AUTO, odiaText, "or-IN", ReplyLanguages.TAMIL, ReplyLanguages.DEFAULT_AUTO_LANGUAGES))
        assertFalse(ReplyLanguages.isUnexpectedAutoLanguage("ನಾನು ಡ್ರಾಪ್ ಮಾಡ್ತೀನಿ", "kn-IN"))
        assertFalse(ReplyLanguages.isUnexpectedAutoLanguage("మెట్రో టికెట్ బుక్ చేయి", "te-IN"))
        assertFalse(ReplyLanguages.isUnexpectedAutoLanguage("YouTube music open pannu", "en-IN"))
        assertFalse(ReplyLanguages.isUnexpectedAutoLanguage("வணக்கம்", "ta-IN"))
        val subset = setOf(ReplyLanguages.TAMIL, ReplyLanguages.ENGLISH, ReplyLanguages.HINDI)
        assertTrue(ReplyLanguages.isUnexpectedAutoLanguage(odiaText, "or-IN", subset))
    }
}
