package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhrasesTest {
    private val tamil = ReplyLanguages.TAMIL
    private val english = ReplyLanguages.ENGLISH
    private val hindi = ReplyLanguages.HINDI
    private val bengali = ReplyLanguages.BENGALI

    private fun hasTamilScript(text: String) = text.any { it in '\u0B80'..'\u0BFF' }

    @Test
    fun tamilOutcomesAreTheSameAsBefore() {
        val cases = listOf(
            "Message sent" to "Message அனுப்பியாச்சு.",
            "Cancelled" to "Cancel பண்ணிட்டேன்.",
            "Stopped" to "நிறுத்தியாச்சு.",
            "Paused on sensitive app" to "Sensitive app, pause பண்ணிட்டேன்.",
            "Paused on password field" to "Password field, pause பண்ணிட்டேன்.",
            "Unlock your phone first" to "Phone lock-ல இருக்கு, unlock பண்ணுங்க.",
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
            "Timer requested for 5 min" to "5 min-க்கு timer open பண்ணிட்டேன்.",
            "Alarm requested for 06:30" to "06:30-க்கு alarm open பண்ணிட்டேன்.",
            "Choose a clock app to finish alarm" to "Choose a clock app to finish alarm",
            "Opened WhatsApp" to "WhatsApp open பண்ணிட்டேன்.",
            "Done" to "முடிஞ்சிடுச்சு.",
            "Playback did not start" to "Play ஆகல, திரும்ப சொல்லுங்க.",
            "ஏதோ ஒன்னு" to "ஏதோ ஒன்னு",
            "Chennai One-ൽ ഇത് പൂർത്തിയാക്കാൻ കഴിഞ്ഞില്ല." to "Chennai One-ൽ ഇത് പൂർത്തിയാക്കാൻ കഴിഞ്ഞില്ല.",
            "रापिडो में यह पूरा नहीं हो पाया।" to "रापिडो में यह पूरा नहीं हो पाया।",
            "చెన్నై వన్ లో ఇది పూర్తి కాలేదు." to "చెన్నై వన్ లో ఇది పూర్తి కాలేదు.",
            "ಚೆನ್ನೈ ಒನ್ ನಲ್ಲಿ ಇದು ಪೂರ್ಣವಾಗಲಿಲ್ಲ." to "ಚೆನ್ನೈ ಒನ್ ನಲ್ಲಿ ಇದು ಪೂರ್ಣವಾಗಲಿಲ್ಲ.",
            "Wi-Fi turned on" to "Wi-Fi turned on, முடிஞ்சிடுச்சு.",
        )
        for ((summary, expected) in cases) {
            assertEquals(summary, expected, Phrases.tamilOutcome(summary))
            // Tamil speakers hear the line exactly as written.
            assertEquals(Spoken(expected), Phrases.say(expected, tamil))
        }
        assertEquals("முடிஞ்சிடுச்சு.", Phrases.tamilOutcome("  Done  "))
    }

    @Test
    fun everyFixedTamilLineHasWrittenEnglishAndHindi() {
        for (line in Phrases.fixedTamilLines) {
            for (lang in listOf(english, hindi)) {
                val spoken = Phrases.say(line, lang)
                assertFalse("$line in ${lang.code}", spoken.needsTranslation)
                val text = spoken.plain()
                assertTrue("$line in ${lang.code}", text.isNotBlank())
                assertFalse("$line in ${lang.code} kept Tamil script: $text", hasTamilScript(text))
            }
            val other = Phrases.say(line, bengali)
            assertTrue("$line is translated for Bengali", other.needsTranslation)
            assertTrue(other.parts.all { it is SpokenPart.Translate && it.fixed && it.source == "en-IN" })
        }
    }

    @Test
    fun outcomesAndQuestionsSpeakEnglishAndHindi() {
        assertEquals("Message sent.", Phrases.say(Phrases.tamilOutcome("Message sent"), english).plain())
        assertEquals("Message भेज दिया।", Phrases.say(Phrases.tamilOutcome("Message sent"), hindi).plain())
        assertEquals("Timer set for 2 min.", Phrases.say(Phrases.tamilOutcome("Timer set for 2 min"), english).plain())
        assertEquals("2 min का timer लगा दिया।", Phrases.say(Phrases.tamilOutcome("Timer set for 2 min"), hindi).plain())
        assertEquals("Opened YouTube.", Phrases.say(Phrases.tamilOutcome("Opened YouTube"), english).plain())
        assertEquals("Wi-Fi turned on.", Phrases.say(Phrases.tamilOutcome("Wi-Fi turned on"), english).plain())
        assertEquals("Today is Sunday, 27 December.", Phrases.say("இன்னைக்கு Sunday, 27 December.", english).plain())
        assertEquals("अभी समय 6:30 PM है।", Phrases.say("இப்போ மணி 6:30 PM.", hindi).plain())
        assertEquals("2 plus 3 is 5.", Phrases.say("2 plus 3, விடை 5.", english).plain())
        assertEquals("Showing the way to Anna Nagar.", Phrases.say("Anna Nagar-க்கு வழி காட்டுறேன்.", english).plain())
        assertEquals("Who should I send it to?", Phrases.say("யாருக்கு அனுப்பணும்?", english).plain())
        assertEquals("क्या message भेजना है?", Phrases.say("Enna message anuppanum?", hindi).plain())
        assertEquals("Which contact? (Jaya / Jaya Akka)", Phrases.say("Endha contact? (Jaya / Jaya Akka)", english).plain())
        assertEquals("You have 3 messages.", Phrases.say("3 messages இருக்கு.", english).plain())
        assertEquals("Yes or no?", Phrases.say(Phrases.YES_OR_NO, english).plain())
    }

    @Test
    fun confirmationsKeepTheNameAndMessageExactlyAsSaid() {
        val body = "நான் late-ஆ வரேன்"
        val ta = "Jaya-க்கு, $body, அனுப்பட்டுமா?"
        assertEquals("Jaya: $body. Shall I send it?", Phrases.say(ta, english).plain())
        assertEquals("Jaya को, $body, भेजूँ?", Phrases.say(ta, hindi).plain())
        val other = Phrases.say(ta, bengali)
        // Only Maya's own question is translated; the name and the message are never sent to Mayura.
        val translated = other.parts.filterIsInstance<SpokenPart.Translate>()
        assertEquals(listOf("Shall I send it?"), translated.map { it.text })
        assertTrue(other.parts.filterIsInstance<SpokenPart.Text>().joinToString("") { it.text }.contains(body))
        assertEquals("Jaya: $body. আমি পাঠাব?", other.render { "আমি পাঠাব?" })

        assertEquals("Amma: saapadu ready. Shall I send this reply?", Phrases.say("Amma-க்கு reply, saapadu ready, அனுப்பட்டுமா?", english).plain())
        assertEquals("Shall I call Jaya?", Phrases.say("Jaya-க்கு call பண்ணட்டுமா?", english).plain())
        assertEquals("Jaya को WhatsApp call करूँ?", Phrases.say("Jaya-க்கு WhatsApp call பண்ணட்டுமா?", hindi).plain())
        assertEquals("Shall I call 1 0 8?", Phrases.say("1 0 8-க்கு call பண்ணட்டுமா?", english).plain())
    }

    @Test
    fun sendCardPreviewKeepsTheBody() {
        assertEquals("To Vikram: I will be late. Send or cancel?", Phrases.say("Vikram-க்கு: I will be late. Send இல்ல cancel?", english).plain())
        assertEquals("To Vikram: on the way! Send, cancel, or change?", Phrases.say("Vikram-க்கு: on the way! Send, cancel, change?", english).plain())
        assertEquals("Vikram को: I will be late. Send या cancel?", Phrases.say("Vikram-க்கு: I will be late. Send இல்ல cancel?", hindi).plain())
        assertEquals("Send to Vikram?", Phrases.say("Vikram-க்கு send?", english).plain())
        assertEquals("hello. Send or cancel?", Phrases.say("hello. Send இல்ல cancel?", english).plain())
        assertEquals("Send or cancel?", Phrases.say("Send இல்ல cancel?", english).plain())
        val other = Phrases.say("Vikram-க்கு: I will be late. Send இல்ல cancel?", bengali)
        assertEquals(listOf("Send or cancel?"), other.parts.filterIsInstance<SpokenPart.Translate>().map { it.text })
        assertEquals("Tap 'Pay'. Allow or cancel?", Phrases.say("Tap 'Pay'. Allow இல்ல cancel?", english).plain())
    }

    @Test
    fun unknownTamilTextIsTranslatedWholeAndOtherTextIsKept() {
        val model = Phrases.say("India-வோட capital New Delhi.", hindi)
        assertEquals(listOf(SpokenPart.Translate("India-வோட capital New Delhi.", source = "ta-IN")), model.parts)
        assertEquals(Spoken("भारत की राजधानी नई दिल्ली है।"), Phrases.say("भारत की राजधानी नई दिल्ली है।", hindi))
        assertEquals(Spoken("Opened the first video"), Phrases.say("Opened the first video", hindi))
        assertEquals(Spoken(""), Phrases.say("  ", hindi))
    }

    @Test
    fun aFailedTranslationFallsBackToTheWrittenText() {
        val line = Phrases.say("Message அனுப்பியாச்சு.", bengali)
        assertEquals("Message sent.", line.render { null })
        assertEquals("Message sent.", line.plain())
    }

    @Test
    fun everyTamilLineTheServiceSpeaksIsKnown() {
        // Literal Tamil lines in the service and core replies must have written English and Hindi.
        val sources = listOf(
            "src/main/java/app/maya/agent/service/MayaService.kt",
            "src/main/java/app/maya/agent/core/CallControl.kt",
            "src/main/java/app/maya/agent/core/PlanCache.kt",
            "src/main/java/app/maya/agent/core/PersonalFacts.kt",
        )
        // Built from parts whose shapes sendCardPreviewKeepsTheBody covers.
        val composed = setOf("\$recipient-க்கு: \$body\$sep\$choices")
        val literal = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"")
        val unknown = mutableListOf<String>()
        for (path in sources) {
            val file = File(path).takeIf { it.exists() } ?: File("app/$path")
            for (raw in file.readLines()) {
                val line = raw.trim()
                if (line.startsWith("//") || line.startsWith("*") || line.contains("Regex(")) continue
                for (m in literal.findAll(line)) {
                    val text = m.groupValues[1]
                    if (!hasTamilScript(text) || text.contains("|")) continue
                    if (text == "அக்கா" || text in composed) continue
                    // Fill string templates with a sample value.
                    val sample = text.replace(Regex("\\$\\{[^}]*\\}|\\$[A-Za-z]+"), "Jaya")
                    val spoken = Phrases.say(sample, hindi)
                    if (spoken.needsTranslation || hasTamilScript(spoken.plain())) unknown += "$path: $text"
                }
            }
        }
        assertTrue("Tamil lines without a written translation:\n" + unknown.joinToString("\n"), unknown.isEmpty())
    }

    @Test
    fun translationsOfFixedPhrasesAreKeptOnDiskAndOthersOnlyInMemory() {
        val dir = createTempDir()
        try {
            val file = File(dir, "phrase_translations.json")
            val cache = PhraseTranslations(file)
            val fixed = SpokenPart.Translate("Message sent.", fixed = true)
            val withName = SpokenPart.Translate("Shall I call Jaya?")
            cache.put(fixed, bengali, "মেসেজ পাঠানো হয়েছে।", persist = true)
            cache.put(withName, bengali, "জয়াকে কল করব?", persist = false)
            assertEquals("জয়াকে কল করব?", cache.get(withName, bengali))
            val reloaded = PhraseTranslations.load(file)
            assertEquals("মেসেজ পাঠানো হয়েছে।", reloaded.get(fixed, bengali))
            assertNull(reloaded.get(withName, bengali))
            assertNull(reloaded.get(fixed, ReplyLanguages.TELUGU))
            assertFalse(file.readText().contains("Jaya"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun spokenTamilNormalizesTanglishPromptsAndSupportsNextStepAsk() {
        assertEquals("What should I do now?", Phrases.say("என்ன பண்ணணும்?", english).plain())
        assertEquals("अब क्या करना है?", Phrases.say("என்ன பண்ணணும்?", hindi).plain())
        assertEquals("Opened YouTube. What should I do now?", Phrases.say("YouTube open பண்ணிட்டேன். என்ன பண்ணணும்?", english).plain())
        assertEquals("YouTube खोल दिया। अब क्या करना है?", Phrases.say("YouTube open பண்ணிட்டேன். என்ன பண்ணணும்?", hindi).plain())
        assertTrue(Phrases.say("என்ன பண்ணணும்?", bengali).needsTranslation)

        assertEquals("என்ன மாத்தணும்?", Phrases.say("Enna maathanum?", tamil).plain())
        assertEquals("புரியல, message-அ திரும்ப சொல்லுங்க.", Phrases.say("Puriyala, message-ah thirumba sollunga.", tamil).plain())
        assertEquals("யாருக்கு அனுப்பணும்?", Phrases.say("Yaarukku anuppanum?", tamil).plain())
        assertEquals("என்ன message அனுப்பணும்?", Phrases.say("Enna message anuppanum?", tamil).plain())
        assertEquals("புரியல, என்ன message அனுப்பணும்?", Phrases.say("Puriyala, enna message anuppanum?", tamil).plain())
        assertEquals("எந்த contact? (Jaya / Jaya Akka)", Phrases.say("Endha contact? (Jaya / Jaya Akka)", tamil).plain())
        assertEquals("Internet இல்ல, இல்லனா mic error.", Phrases.say("Internet இல்ல, இல்ல mic error.", tamil).plain())
    }
}
