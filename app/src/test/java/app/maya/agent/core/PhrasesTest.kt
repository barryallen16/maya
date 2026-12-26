package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhrasesTest {
    @Test
    fun c1T1TamilPhrasesMatchLegacyToTanglishStrings() {
        val cases = listOf(
            "Message sent" to "Message அனுப்பியாச்சு.",
            "Cancelled" to "Cancel பண்ணிட்டேன்.",
            "Stopped" to "நிறுத்தியாச்சு.",
            "Paused on sensitive app" to "Sensitive app, pause பண்ணிட்டேன்.",
            "Paused on password field" to "Password field, pause பண்ணிட்டேன்.",
            "Screen did not change" to "Screen மாறல.",
            "Action failed" to "முடியல, error வந்துச்சு.",
            "No internet connection" to "Internet இல்ல.",
            "Unrecognized action" to "புரியல, திரும்ப சொல்லுங்க.",
            "Screen unreadable" to "Screen படிக்க முடியல.",
            "Vision unavailable" to "Screen பார்க்க முடியல.",
            "Sarvam API 500" to "API error, திரும்ப try பண்ணுங்க.",
            "Stopped after 5 steps" to "Steps முடிஞ்சிடுச்சு, நிறுத்தியாச்சு.",
            "Timer set for 2 min" to "2 min-க்கு timer வச்சிட்டேன்.",
            "Alarm set for 07:30" to "07:30-க்கு alarm வச்சிட்டேன்.",
            "Opened WhatsApp" to "WhatsApp open பண்ணிட்டேன்.",
            "Done" to "முடிஞ்சிடுச்சு.",
            "ஏதோ ஒன்னு" to "ஏதோ ஒன்னு",
            "Wi-Fi turned on" to "Wi-Fi turned on, முடிஞ்சிடுச்சு.",
        )
        for ((input, expected) in cases) {
            assertEquals("ta-IN phrase mismatch for \"$input\"", expected, Phrases.spoken(input, Phrases.TAMIL))
        }
        assertEquals("முடிஞ்சிடுச்சு.", Phrases.spoken("  Done  ", Phrases.TAMIL))
        assertTrue(Phrases.spoken("message SENT", Phrases.TAMIL).contains("அனுப்பியாச்சு"))
    }

    @Test
    fun c1T2EveryLanguageEverySummaryKeyIsNonBlank() {
        val summaries = listOf(
            "Message sent",
            "Cancelled",
            "Stopped",
            "Paused on sensitive app",
            "Paused on password field",
            "Screen did not change",
            "Action failed",
            "No internet connection",
            "Unrecognized action",
            "Screen unreadable",
            "Vision unavailable",
            "Sarvam API 500",
            "Stopped after 5 steps",
            "Timer set for 2 min",
            "Alarm set for 07:30",
            "Reminder set for 21:00",
            "Opened WhatsApp",
            "Done",
            "Something unexpected",
        )
        for (lang in Phrases.supportedCodes) {
            for (summary in summaries) {
                assertTrue(
                    "blank phrase for $lang / \"$summary\"",
                    Phrases.spoken(summary, lang).isNotBlank(),
                )
            }
        }
    }

    @Test
    fun c1T3HindiSystemPromptUsesHinglishNotTanglish() {
        val hindi = AgentLoop.systemPrompt(Phrases.HINDI)
        assertTrue(hindi.contains("Hinglish"))
        assertFalse(hindi.contains("Tanglish"))
        assertTrue(AgentLoop.systemPrompt().contains("Tanglish"))
        assertTrue(AgentLoop.systemPrompt(Phrases.TELUGU).contains("Tenglish"))
        assertFalse(AgentLoop.systemPrompt(Phrases.TELUGU).contains("Tanglish"))
    }

    @Test
    fun c1T4ProfilesHaveExpectedTtsCodeAndSpeaker() {
        assertEquals(listOf("ta-IN", "hi-IN", "te-IN", "en-IN"), Phrases.supportedCodes)
        val expectedTts = mapOf(
            "ta-IN" to "ta-IN",
            "hi-IN" to "hi-IN",
            "te-IN" to "te-IN",
            "en-IN" to "en-IN",
        )
        for (code in Phrases.supportedCodes) {
            val profile = Phrases.profile(code)
            assertEquals(code, profile.code)
            assertEquals(expectedTts.getValue(code), profile.ttsLanguageCode)
            assertTrue("blank speaker for $code", profile.speaker.isNotBlank())
            assertTrue("blank message style for $code", profile.messageStyle.isNotBlank())
        }
        assertEquals(Phrases.TAMIL, Phrases.profile("unknown").code)
    }

    @Test
    fun c1T5UnsetPrefResolvesToAutoWithTamilFallback() {
        assertEquals("ta-IN", Phrases.resolve(null, null))
        assertEquals("ta-IN", Phrases.resolve("", null))
        assertEquals("ta-IN", Phrases.resolve(Phrases.AUTO, null))
        assertEquals("ta-IN", Phrases.resolve(Phrases.AUTO, ""))
        assertEquals("ta-IN", Phrases.resolve(Phrases.AUTO, "fr-FR"))
        assertEquals("hi-IN", Phrases.resolve(Phrases.AUTO, "hi-IN"))
        assertEquals("te-IN", Phrases.resolve(Phrases.AUTO, "te"))
        assertEquals("hi-IN", Phrases.resolve("hi-IN", "ta-IN"))
        assertEquals("en-IN", Phrases.resolve("en-IN", null))
        assertEquals("ta-IN", Phrases.resolve(null, "ta-IN"))
    }

    @Test
    fun cuesAreNonBlankInEveryLanguage() {
        val cues = listOf(
            Phrases.CUE_ON_IT,
            Phrases.CUE_MISSING_KEY,
            Phrases.CUE_NO_AUDIO,
            Phrases.CUE_STT_ERROR,
            Phrases.CUE_OFFLINE_MIC,
            Phrases.CUE_NO_HEAR,
        )
        for (lang in Phrases.supportedCodes) {
            for (cue in cues) {
                assertTrue("blank cue $cue for $lang", Phrases.cue(cue, lang).isNotBlank())
            }
            assertTrue(Phrases.confirmSuffix(lang).isNotBlank())
            assertTrue(Phrases.messagePreview("Ravi", "Hi", lang).isNotBlank())
            assertTrue(Phrases.messagePreview(null, null, lang).isNotBlank())
        }
    }
}
