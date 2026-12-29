package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageStoreTest {
    private var now = 1_000_000L
    private fun store(capacity: Int = 50) = MessageStore(capacity = capacity, ttlMs = 60_000L, clock = { now })
    private fun msg(sender: String, text: String, at: Long = now, key: String = "k-$sender", app: String = "com.whatsapp") =
        IncomingMessage(key, app, sender, text, at)

    @Test
    fun keepsNewestFirstAndDropsRepostsOfTheSameMessage() {
        val s = store()
        assertTrue(s.add(msg("Vikram", "naan late-aa varen", now - 10)))
        assertTrue(s.add(msg("Amma", "saapadu ready", now)))
        assertFalse(s.add(msg("Vikram", "naan late-aa varen", now - 10)))
        assertEquals(listOf("Amma", "Vikram"), s.recent().map { it.sender })
    }

    @Test
    fun capsAndExpiresSoNothingPilesUp() {
        val s = store(capacity = 2)
        s.add(msg("A", "one", now - 3))
        s.add(msg("B", "two", now - 2))
        s.add(msg("C", "three", now - 1))
        assertEquals(listOf("C", "B"), s.recent().map { it.sender })
        now += 61_000L
        assertEquals(0, s.size())
    }

    @Test
    fun filtersBySpokenNameAndIgnoresBlankMessages() {
        val s = store()
        s.add(msg("Vikram Kumar", "meeting at 5"))
        s.add(msg("Jaya \u2764\uFE0F", "ok"))
        assertFalse(s.add(msg("Amma", "  ")))
        assertEquals(listOf("meeting at 5"), s.recent("Vikram").map { it.text })
        assertEquals(listOf("ok"), s.recent("jaya").map { it.text })
        assertTrue(s.recent("Karthik").isEmpty())
    }

    @Test
    fun replyGoesToTheNewestConversationThatCanStillReply() {
        val s = store()
        s.add(msg("Vikram", "old", now - 5, key = "a"))
        s.add(msg("Vikram", "new", now, key = "b"))
        assertEquals("b", s.latestFrom("Vikram")!!.key)
        assertEquals("a", s.latestFrom("Vikram") { it == "a" }!!.key)
        s.removeKey("a")
        assertNull(s.latestFrom("Vikram") { it == "a" })
    }

    @Test
    fun picksTheInlineReplyActionOnly() {
        val markRead = ReplyActionInfo("Mark as read", isReplySemantic = false, hasFreeFormInput = false)
        val reply = ReplyActionInfo("Reply", isReplySemantic = true, hasFreeFormInput = true)
        val typed = ReplyActionInfo("Answer", isReplySemantic = false, hasFreeFormInput = true)
        assertEquals(1, MessageStore.pickReplyAction(listOf(markRead, reply)))
        assertEquals(1, MessageStore.pickReplyAction(listOf(markRead, typed)))
        assertNull(MessageStore.pickReplyAction(listOf(markRead)))
    }

    @Test
    fun speaksOldestFirstWithAppAndGroupName() {
        val lines = MessageStore.spokenLines(
            listOf(
                IncomingMessage("k2", "com.google.android.apps.messaging", "Amma", "saapadu ready", now),
                IncomingMessage("k1", "com.whatsapp", "Vikram", "late-aa varen", now - 1, conversation = "Office"),
            ),
        )
        assertEquals("2 messages இருக்கு.", lines[0])
        assertEquals("Vikram, Office group-ல WhatsApp-ல: late-aa varen", lines[1])
        assertEquals("Amma, SMS-ல: saapadu ready", lines[2])
        assertEquals(listOf(MessageStore.NO_MESSAGES), MessageStore.spokenLines(emptyList()))
        assertTrue(MessageStore.spokenLines(listOf(msg("A", "x".repeat(600)))).all { it.length <= 250 })
    }

    @Test
    fun compactsUuidsAndLongSmsForSpeech() {
        val lines = MessageStore.spokenLines(
            listOf(
                IncomingMessage("k2", "com.android.mms", "Bank", "Your statement for December is ready! View your summary online or call support for questions about your recent account transactions anytime.", now),
                IncomingMessage("k1", "com.whatsapp", "Adhi", "svc-637d2c68-9752-428e-b2ee-efdaa8ece2f3", now - 1),
            ),
        )
        assertEquals("Adhi, WhatsApp-ல: code", lines[1])
        assertEquals("Bank, SMS-ல: Your statement for December is ready!", lines[2])
    }

    @Test
    fun skipsPromoSmsAndPromptsForVoiceNoteOrPhoto() {
        val lines = MessageStore.spokenLines(
            listOf(
                IncomingMessage("k3", "com.whatsapp", "Amma", "📷 Photo", now),
                IncomingMessage("k2", "com.whatsapp", "Vikram", "Voice message (0:14)", now - 1),
                IncomingMessage("k1", "com.android.mms", "Jio", "Mega annual plan Rs.3999 unlimited 5G recharge offer!", now - 2),
            ),
            lang = ReplyLanguages.ENGLISH,
        )
        assertEquals("Promotional SMS from Jio.", lines[1])
        assertTrue(lines[2].contains("voice message"))
        assertTrue(lines[3].contains("photo"))
    }

    @Test
    fun classifiesPromoSmsInTamilHindiTeluguAndEnglish() {
        val en = IncomingMessage("k1", "com.android.mms", "Jio", "Mega annual plan Rs.3999 unlimited 5G recharge offer!", now)
        val ta = IncomingMessage("k2", "com.google.android.apps.messaging", "Airtel", "உங்கள் வருடாந்திர பிளான் அன்லிமிடெட் ஆஃபர் ரீசார்ஜ்", now)
        val hi = IncomingMessage("k3", "com.android.mms", "Vi", "अनलिमिटेड कॉल और रिचार्ज ऑफर आज ही", now)
        val te = IncomingMessage("k4", "com.samsung.android.messaging", "Jio", "అన్లిమిటెడ్ డేటా రీఛార్జ్ ఆఫర్ అందుబాటులో ఉంది", now)
        val normalSms = IncomingMessage("k5", "com.android.mms", "Amma", "Reach home by 8 pm", now)
        val waPromo = IncomingMessage("k6", "com.whatsapp", "Vikram", "Good recharge offer on Jio today", now)
        assertEquals(MessageKind.PROMO_SMS, MessageStore.classify(en))
        assertEquals(MessageKind.PROMO_SMS, MessageStore.classify(ta))
        assertEquals(MessageKind.PROMO_SMS, MessageStore.classify(hi))
        assertEquals(MessageKind.PROMO_SMS, MessageStore.classify(te))
        assertEquals(MessageKind.TEXT, MessageStore.classify(normalSms))
        assertEquals(MessageKind.TEXT, MessageStore.classify(waPromo))
    }

    @Test
    fun classifiesVoiceNotesAndPhotosAccurately() {
        assertEquals(MessageKind.VOICE_NOTE, MessageStore.classify(msg("Vikram", "Voice message (0:14)")))
        assertEquals(MessageKind.VOICE_NOTE, MessageStore.classify(msg("Vikram", "🎤 Voice note")))
        assertEquals(MessageKind.VOICE_NOTE, MessageStore.classify(msg("Vikram", "Audio message (1:02)")))
        assertEquals(MessageKind.PHOTO, MessageStore.classify(msg("Amma", "📷 Photo")))
        assertEquals(MessageKind.PHOTO, MessageStore.classify(msg("Amma", "Image")))
        assertEquals(MessageKind.PHOTO, MessageStore.classify(msg("Amma", "Picture (2)")))
        assertEquals(MessageKind.PHOTO, MessageStore.classify(msg("Amma", "Sticker")))
        assertEquals(MessageKind.PHOTO, MessageStore.classify(msg("Amma", "GIF")))
        assertEquals(MessageKind.TEXT, MessageStore.classify(msg("Amma", "Look at this photo from yesterday")))
        assertEquals(MessageKind.TEXT, MessageStore.classify(msg("Vikram", "Will send a voice message later")))
    }

    @Test
    fun stripsInvisibleCharsAndSkipsPromoGmail() {
        val promoMail = IncomingMessage(
            "g1",
            "com.google.android.gm",
            "Team Unstop",
            "Extended on Popular Demand! Apply Now! \uFEFF\u034F\uFEFF\u034F\u200B",
            now,
        )
        assertEquals(MessageKind.PROMO_SMS, MessageStore.classify(promoMail))
        val cleanMail = IncomingMessage(
            "g2",
            "com.google.android.gm",
            "Amma",
            "Train leaves at 7 PM \uFEFF\u034F\u200Bsharp",
            now,
        )
        val lines = MessageStore.spokenLines(listOf(cleanMail), lang = ReplyLanguages.ENGLISH)
        assertEquals(listOf("Amma, Gmail: Train leaves at 7 PM sharp"), lines)
    }
}
