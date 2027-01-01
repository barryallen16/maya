package app.maya.agent.service

import app.maya.agent.core.ReplyLanguages
import app.maya.agent.core.SpokenPart
import app.maya.agent.sarvam.SarvamException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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

    @Test
    fun sttKeytermsExcludeHardcodedThirdPartyAppsAndMergeGroupsFirst() {
        assertFalse(STT_KEYTERMS.any { it.equals("Blinkit", ignoreCase = true) })
        assertFalse(STT_KEYTERMS.any { it.equals("Koyambedu", ignoreCase = true) })
        assertFalse(STT_KEYTERMS.any { it.equals("Rapido", ignoreCase = true) })
        assertFalse(STT_KEYTERMS.any { it.equals("WhatsApp", ignoreCase = true) })

        val chatTerms = extractChatKeyterms(listOf("munnar porom", "family group"), listOf("Ravi"))
        assertTrue(chatTerms.contains("munnar porom"))
        assertTrue(chatTerms.contains("munnar"))
        assertTrue(chatTerms.contains("Ravi"))
        assertFalse(chatTerms.contains("group"))

        val manyApps = (1..60).map { "App$it" }
        val merged = mergeSttKeyterms(base = STT_KEYTERMS, peopleAndGroups = chatTerms, installedApps = manyApps, limit = 50)
        assertEquals(50, merged.size)
        assertTrue(merged.contains("munnar porom"))
        assertTrue(merged.contains("munnar"))
        assertTrue(merged.contains("App1"))
        assertFalse(merged.contains("App60"))
    }

    @Test
    fun followupSttHandlesSarvamExceptionWithoutThrowing() {
        val logs = ArrayList<String>()
        val result = transcribeSafe(logPrefix = "followup", onLog = { logs.add(it) }) {
            throw SarvamException(502, "bad gateway")
        }
        assertNull(result)
        assertEquals(1, logs.size)
        assertTrue(logs[0], logs[0].contains("status=502"))
        assertTrue(logs[0], logs[0].contains("SarvamException"))
    }

    @Test
    fun clearCueCacheDeletesOnlyMayaCueWavs() {
        val dir = Files.createTempDirectory("maya-cue-test").toFile()
        try {
            val cue1 = File(dir, "maya_cue_wake_abc123.wav").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val cue2 = File(dir, "maya_cue_ok_def456.wav").apply { writeBytes(byteArrayOf(4, 5, 6)) }
            val otherWav = File(dir, "other_audio.wav").apply { writeBytes(byteArrayOf(7, 8, 9)) }
            val otherCue = File(dir, "maya_cue_notes.txt").apply { writeText("keep") }

            val deleted = clearCueCache(dir)
            assertEquals(2, deleted)
            assertFalse(cue1.exists())
            assertFalse(cue2.exists())
            assertTrue(otherWav.exists())
            assertTrue(otherCue.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun voiceIdFormatValidationAcceptsEmptyAndValidIdsAndRejectsInvalid() {
        assertTrue(SecretStore.isValidVoiceIdFormat(""))
        assertTrue(SecretStore.isValidVoiceIdFormat("   "))
        assertTrue(SecretStore.isValidVoiceIdFormat("svc-abc123_XYZ"))
        assertFalse(SecretStore.isValidVoiceIdFormat("ab"))
        assertFalse(SecretStore.isValidVoiceIdFormat("svc bad id"))
        assertFalse(SecretStore.isValidVoiceIdFormat("svc\nnewline"))
        assertFalse(SecretStore.isValidVoiceIdFormat("a".repeat(129)))
    }

    @Test
    fun stripForeignIndicScriptRemovesDevanagariDriftFromTamilReply() {
        val mixed = "சமீபத்திய செய்திகள்: மदेशी 3 மணி முன்பு"
        val cleaned = stripForeignIndicScript(mixed, "ta-IN")
        assertFalse(cleaned.any { it in '\u0900'..'\u097F' })
        assertTrue(cleaned.contains("சமீபத்திய செய்திகள்"))
        assertTrue(cleaned.contains("3"))
    }

    @Test
    fun mergeSttKeytermsExcludesSensitivePaymentLabels() {
        val merged = mergeSttKeyterms(
            base = listOf("Maya", "Timer"),
            peopleAndGroups = listOf("Amma"),
            installedApps = listOf("Chrome", "GPay", "PhonePe", "Paytm", "Maps"),
        )
        assertTrue(merged.contains("Chrome"))
        assertTrue(merged.contains("Maps"))
        assertFalse(merged.any { it.equals("GPay", ignoreCase = true) })
        assertFalse(merged.any { it.equals("PhonePe", ignoreCase = true) })
        assertFalse(merged.any { it.equals("Paytm", ignoreCase = true) })
    }

    @Test
    fun looksLikeKeytermDumpDetectsVerbatimListAndIgnoresNormalSpeech() {
        val keyterms = listOf(
            "Maya", "Timer", "Alarm", "Settings", "Chrome", "Maps",
            "GPay", "Google", "Cloud Service", "Theme Store",
        )
        val dump = "Maya, Timer, Alarm, Settings, Chrome, Maps, GPay, Google, Cloud Service, Theme Store."
        assertTrue(looksLikeKeytermDump(dump, keyterms))
        assertFalse(looksLikeKeytermDump("pay 500 on GPay", keyterms))
        assertFalse(looksLikeKeytermDump("open Chrome and Maps", keyterms))
        assertFalse(looksLikeKeytermDump("3 minute timer stop pannitu 15 minute timer vai", keyterms))
        assertFalse(looksLikeKeytermDump("Maya, Timer, Alarm", keyterms))
    }

    @Test
    fun stripTranslationNotesRemovesMayuraParentheticalMeta() {
        assertEquals(
            "Settings திறந்தது.",
            stripTranslationNotes("Settings திறந்தது. (மொழிபெயர்ப்பு மதிப்பாய்வு நிலுவையில் உள்ளது)"),
        )
        assertEquals(
            "Opened Settings.",
            stripTranslationNotes("Opened Settings. (translation review pending)"),
        )
        assertEquals(
            "Call Mom (mobile)",
            stripTranslationNotes("Call Mom (mobile)"),
        )
    }

    @Test
    fun sanitizeForTtsNormalizesStylizedUnicodeAndStripsEmojis() {
        assertEquals("Sanjai", sanitizeForTts("\uD835\uDD16\uD835\uDD1E\uD835\uDD2B\uD835\uDD27\uD835\uDD1E\uD835\uDD26"))
        assertEquals("pullingo", sanitizeForTts("\uD835\uDD95\uD835\uDD9A\uD835\uDD91\uD835\uDD91\uD835\uDD8E\uD835\uDD93\uD835\uDD8C\uD835\uDD94 \uD83D\uDD96"))
        assertEquals("hello world", sanitizeForTts("hello \uD83D\uDC68\u200D\uD83D\uDCBB\uFE0F world"))
        assertEquals("வணக்கம்", sanitizeForTts("வணக்கம் \u2764\uFE0F\uD83D\uDE4F"))
    }

    @Test
    fun sanitizeForTtsCleansHandlesWithoutBreakingDecimalsOrUrls() {
        assertEquals("mr official 444", sanitizeForTts("mr__official__444"))
        assertEquals("barry alen16", sanitizeForTts("barry.alen16"))
        assertEquals("பாரி alen16", sanitizeForTts("பாரி.alen16"))
        assertEquals("madesh", sanitizeForTts("madesh_._"))
        assertEquals("மதேசம்", sanitizeForTts("மதேசம்._"))
        assertEquals("Set alarm for 10.30 and 3.5 minutes.", sanitizeForTts("Set alarm for 10.30 and 3.5 minutes."))
        assertEquals("Open https://example.com/a_b/c.d now.", sanitizeForTts("Open https://example.com/a_b/c.d now."))
        assertEquals("Meet at 10 a.m. or 6 p.m., e.g. at example.com.", sanitizeForTts("Meet at 10 a.m. or 6 p.m., e.g. at example.com."))
        assertEquals("Temp is 32\u00b0C today.", sanitizeForTts("Temp is 32\u00b0C today."))
        assertEquals("\u0915\u094d\u200c\u0937", sanitizeForTts("\u0915\u094d\u200c\u0937"))
    }

    @Test
    fun sanitizeForTtsPreservesDevanagariTamilAndFixedPhrases() {
        assertEquals("नमस्ते दुनिया!", sanitizeForTts("नमस्ते दुनिया!"))
        assertEquals("ரெடி: 1, 2, 3 - Go; 'yes' \"ok\"?", sanitizeForTts("ரெடி: 1, 2, 3 - Go; 'yes' \"ok\"?"))
        for ((key, phrase) in FIXED_PHRASES) {
            assertEquals("fixed phrase $key changed", phrase, sanitizeForTts(phrase))
        }
    }
}
