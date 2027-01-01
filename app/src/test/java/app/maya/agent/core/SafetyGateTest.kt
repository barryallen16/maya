package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyGateTest {
    @Test
    fun blocksIrreversibleActionsEvenForTrustedContacts() {
        val pay = TargetInfo(packageName = "com.whatsapp", label = "Pay now", activeContact = "Amma")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), pay, trustedContacts = setOf("Amma")))
    }

    @Test
    fun allowsAutoSendOnlyForWhatsAppWithContactAndBlocksPay() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        val mmsSend = TargetInfo("com.android.mms", "Send message", viewId = "com.android.mms:id/send_btn_disabled")
        val smsSend = TargetInfo("com.google.android.apps.messaging", "Send SMS")
        val tgSend = TargetInfo("org.telegram.messenger", "Send")
        val igReply = TargetInfo("com.instagram.android", "Reply")
        val waNoContact = TargetInfo("com.whatsapp", "Send", viewId = "com.whatsapp:id/send")
        val waPay = TargetInfo("com.whatsapp", "Send payment", activeContact = "Amma")
        val bankSend = TargetInfo("com.example.bank", "Send")
        val trusted = setOf("Amma")

        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), waSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), waSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(2), mmsSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(3), smsSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(4), tgSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(5), igReply))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(7), waPay))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, emptySet()))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(2), mmsSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(3), smsSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(4), tgSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(5), igReply, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(6), waNoContact, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(7), waPay, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(8), bankSend, trusted))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(2), mmsSend))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(5), igReply))
        val payMsg = SafetyGate.reasonToConfirm(Action.Tap(7), waPay).orEmpty()
        assertTrue(payMsg.contains("Send payment"))
        assertTrue(payMsg.contains("Amma"))
    }

    @Test
    fun parsesCancelWordsWithDenyPriority() {
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("aama"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("yes send"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("haan"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("avunu"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("pampinchu"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("no"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("nahi"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("vaddu"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("never send it"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("don\u2019t send"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("illa vendam"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("wait wrong message"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("stop"))
        assertEquals(VoiceReply.UNKNOWN, VoiceConfirm.parse("umm"))
        assertEquals(VoiceReply.UNKNOWN, VoiceConfirm.parse("Han?"))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("Han?"))
        assertEquals(VoiceReply.UNKNOWN, VoiceConfirm.parse("ஹன்?"))
        assertEquals(VoiceReply.UNKNOWN, VoiceConfirm.parse("ok?"))
        assertEquals(VoiceReply.UNKNOWN, VoiceConfirm.parse("yes?"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("no?"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("yes"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("ஆமா"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("சரி"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("anuppu"))
    }

    @Test
    fun usesPrismRiskScoreForUnlabeledTaps() {
        val unknown = TargetInfo(packageName = "com.example.app", label = "Continue")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown, prismRiskScore = 0.2))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown, prismRiskScore = 0.8))
    }

    @Test
    fun failsClosedWhenTargetOrPrismScoreMissing() {
        val unknown = TargetInfo(packageName = "com.example.app", label = "Continue")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Point(500, 500), target = null, prismRiskScore = 0.1))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown, prismRiskScore = Double.NaN))
    }

    @Test
    fun blocksRiskWordAfterMiddleDotSeparator() {
        val pay = TargetInfo(packageName = "com.example.app", label = "UPI · Pay")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(4), pay, prismRiskScore = 0.1))
        assertEquals(false, SafetyGate.needsPrismScore(Action.Tap(4), pay))
        assertEquals(true, SafetyGate.needsPrismScore(Action.Tap(5), TargetInfo("com.example.app", "Next")))
        for (label in listOf("Buy now", "Place your order", "Subscribe", "Remove")) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(6), target, prismRiskScore = 0.1))
            assertFalse(SafetyGate.needsPrismScore(Action.Tap(6), target))
        }
    }

    @Test
    fun matchesMessageSendOnlyInsideWhatsAppChat() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        val waSendNoId = TargetInfo("com.whatsapp", "Send", activeContact = "Amma")
        val waReply = TargetInfo("com.whatsapp", "Reply", activeContact = "Amma")
        val waSendFeedback = TargetInfo("com.whatsapp", "Send feedback", activeContact = "Amma")
        val waNoContact = TargetInfo("com.whatsapp", "Send", viewId = "com.whatsapp:id/send")
        val gmailSend = TargetInfo("com.google.android.gm", "Send", activeContact = "Amma", viewId = "com.google.android.gm:id/send")

        assertTrue(SafetyGate.isMessageSend(waSend))
        assertTrue(SafetyGate.isMessageSend(waSendNoId))
        assertFalse(SafetyGate.isMessageSend(waReply))
        assertFalse(SafetyGate.isMessageSend(waSendFeedback))
        assertFalse(SafetyGate.isMessageSend(waNoContact))
        assertFalse(SafetyGate.isMessageSend(gmailSend))
        assertFalse(SafetyGate.isMessageSend(null))
    }

    @Test
    fun rejectsAutoSendConfirmOutsideWhatsApp() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Vikram", viewId = "com.whatsapp:id/send")
        val igSend = TargetInfo("com.instagram.android", "Send", viewId = "com.instagram.android:id/row_thread_composer_button_send")
        val gmailSend = TargetInfo("com.google.android.gm", "Send", activeContact = "Vikram")
        val trusted = setOf("Vikram")

        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, trusted))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("vikram")))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), igSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), gmailSend, trusted))
    }

    @Test
    fun confirmsExpandedEnglishAndIndicRiskWordsWithoutPrism() {
        val labels = listOf(
            "Install", "Voice call", "Accept", "Allow", "Grant", "Block", "Report",
            "Share", "Forward", "Unsubscribe", "Recharge", "Add money",
            "भुगतान", "खरीदें", "हटाएं", "मिटाएं", "पुष्टि", "बुक", "ऑर्डर",
            "अनइंस्टॉल", "लॉग आउट", "साइन आउट",
            "செலுத்து", "பணம் செலுத்து", "வாங்கு", "நீக்கு", "அழி",
            "உறுதிப்படுத்து", "முன்பதிவு",
            "చెల్లించు", "చెల్లింపు", "కొనండి", "తొలగించు", "నిర్ధారించు", "బుక్",
        )
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun detectsIndicSendWordsAndViewIdRiskOrSend() {
        for (label in listOf("भेजें", "जवाब", "அனுப்பு", "பதில்", "పంపు", "పంపండి", "ప్రత్యుత్తరం")) {
            val target = TargetInfo("com.whatsapp", label, activeContact = "Amma")
            assertTrue(label, SafetyGate.isMessagingSend(Action.Tap(1), target))
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }

        val riskyId = TargetInfo("com.example.app", "Continue", viewId = "com.x:id/checkout_button")
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), riskyId))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), riskyId, prismRiskScore = 0.0))

        val sendId = TargetInfo("com.whatsapp", "Next", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), sendId))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), sendId, setOf("Amma")))

        val sendAndDelete = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send_and_delete")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), sendAndDelete))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), sendAndDelete, setOf("Amma")))
    }

    @Test
    fun blankLabelSkipsPrismAndAlwaysConfirms() {
        val target = TargetInfo("com.whatsapp", "", activeContact = "Amma")
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
    }

    @Test
    fun skipsPrismOnlyForExactSafeLabelsUnlessViewIdIsRisky() {
        for (label in listOf("Search", "  search  ", "Search YouTube", "Navigate Up", "BACK", "More Options", " close ")) {
            val target = TargetInfo("com.example.app", label)
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.9))
        }
        for (label in listOf("Cancel", "OK", "Continue", "Next", "Done", "Search settings", "Back up", "Close all")) {
            val target = TargetInfo("com.example.app", label)
            assertTrue(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target))
        }
        val riskySafe = TargetInfo("com.example.app", "Search", viewId = "com.x:id/checkout_button")
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), riskySafe))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), riskySafe))

        val waSendSafe = TargetInfo("com.whatsapp", "Search", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), waSendSafe))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSendSafe, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), waSendSafe))
    }

    @Test
    fun parsesThreeWayConfirmAndBlocksReviseWhenDisallowed() {
        assertEquals(ConfirmOutcome.Approve, VoiceConfirm.parseConfirm("yes send", allowRevise = true))
        assertEquals(ConfirmOutcome.Approve, VoiceConfirm.parseConfirm("aama", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("umm", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("no cancel", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("never send it", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("don't send that", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("wait wrong message", allowRevise = true))
        assertEquals(
            ConfirmOutcome.Revise("no, say I will reach in 15 minutes"),
            VoiceConfirm.parseConfirm("no, say I will reach in 15 minutes", allowRevise = true),
        )
        assertEquals(
            ConfirmOutcome.Revise("send to Ravi instead"),
            VoiceConfirm.parseConfirm("send to Ravi instead", allowRevise = true),
        )
        assertEquals(
            ConfirmOutcome.Revise("change to reached home"),
            VoiceConfirm.parseConfirm("change to reached home", allowRevise = true),
        )
        assertEquals(
            ConfirmOutcome.Deny,
            VoiceConfirm.parseConfirm("change to reached home", allowRevise = false),
        )
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("dont change it", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("no never tell him", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("two minutes", allowRevise = true))
        assertEquals(ConfirmOutcome.Revise("sorry"), VoiceConfirm.parseExplicitReply("sorry"))
        assertEquals(ConfirmOutcome.Revise("yes"), VoiceConfirm.parseExplicitReply("yes"))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseExplicitReply("cancel"))

        val sendMoney = TargetInfo("com.whatsapp", "Send money", activeContact = "Amma")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), sendMoney))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), sendMoney, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), sendMoney, prismRiskScore = 0.0))
    }

    @Test
    fun confirmsAllCallScreenPackagesEvenWithSafeLabelAndLowPrismScore() {
        val packages = listOf(
            "com.android.incallui",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.samsung.android.incallui",
            "com.oplus.incallui",
        )
        for (pkg in packages) {
            val target = TargetInfo(packageName = pkg, label = "Back", activeContact = "Vikram")
            assertFalse(pkg, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(
                pkg,
                SafetyGate.reasonToConfirm(
                    Action.Tap(1),
                    target,
                    trustedContacts = setOf("Vikram"),
                    prismRiskScore = 0.0,
                ),
            )
        }
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("அனுப்பு"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("ஆமா"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("Pannu."))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("பண்ணு"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("no pannu"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("வேண்டாம் பண்ணு"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("வேண்டாம்"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("நிறுத்து"))
    }

    @Test
    fun matchesWhatsAppSelfChatHeaderWithYouSuffix() {
        assertTrue(SafetyGate.matchesExpectedRecipient("Adhi Na(Self) (You)", "Adhi Na(Self)"))
        assertEquals("Adhi Na(Self)", SafetyGate.extractWhatsAppHeaderTitle("Adhi Na(Self) (You)"))
    }

    @Test
    fun callScreenSendIsNeverAnAutoConfirmedMessage() {
        val inCallSend = TargetInfo(packageName = "com.android.incallui", label = "Send", activeContact = "Amma")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), inCallSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), inCallSend, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), inCallSend, trustedContacts = setOf("Amma"), prismRiskScore = 0.0))
    }

    @Test
    fun doesNotAutoSendOnPartialContactMatch() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma Work", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("Amma")))
        val waSendShort = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSendShort, setOf("Amm")))
    }

    @Test
    fun neverAutoSendsNonWhatsAppMessagingApps() {
        val mmsSend = TargetInfo("com.android.mms", "Send message", activeContact = "Amma", viewId = "com.android.mms:id/send_btn_disabled")
        val igSend = TargetInfo("com.instagram.android", "Send", activeContact = "Amma", viewId = "com.instagram.android:id/row_thread_composer_button_send")

        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), mmsSend, setOf("Amma")))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(2), igSend, setOf("Amma")))
    }

    @Test
    fun blocksAutoSendWhenLabelHasAlwaysConfirmWord() {
        val waPay = TargetInfo("com.whatsapp", "Send payment", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waPay, setOf("Amma")))
    }

    @Test
    fun matchesTrustedContactAfterTrimmingWhitespace() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = " Amma ", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("  amma  ")))
        val waSendUpper = TargetInfo("com.whatsapp", "Send", activeContact = "AMMA", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSendUpper, setOf("Amma")))
    }

    @Test
    fun doesNotAutoSendWhenTrustedContactEntryIsBlank() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("", "  ")))
    }

    @Test
    fun doesNotAutoSendWhatsAppReplyEvenForTrustedContact() {
        val waReply = TargetInfo("com.whatsapp", "Reply", activeContact = "Amma")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waReply, setOf("Amma")))
    }

    @Test
    fun doesNotAutoSendNonTapActions() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Type(1, "hi"), waSend, setOf("Amma")))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), null, setOf("Amma")))
    }

    @Test
    fun isMessagingSendCoversPreviewPathForAllSends() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = null, viewId = "com.whatsapp:id/send")
        val waReply = TargetInfo("com.whatsapp", "Reply", activeContact = "Amma")
        val igSend = TargetInfo("com.instagram.android", "Send", activeContact = "Amma")
        val gmailSend = TargetInfo("com.google.android.gm", "Send", activeContact = "Amma")
        val waPay = TargetInfo("com.whatsapp", "Send payment", activeContact = "Amma")

        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), waSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), waReply))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), igSend))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), gmailSend))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), waPay))
        assertFalse(SafetyGate.isMessagingSend(Action.Type(1, "hi"), waSend))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), null))
    }

    @Test
    fun doesNotConfirmCommonNavigationLabels() {
        val labels = listOf("Calls", "Installed apps", "Search", "Chats")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun doesNotConfirmNavigationOrPartialWordForms() {
        val labels = listOf("Back", "Settings", "Calling", "Callback", "Allowlist", "Installed")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun blocksIndicPaymentWords() {
        val labels = listOf("भुगतान करें", "பணம் செலுத்து", "చెల్లించు")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun doesNotConfirmIndicNavigationLabels() {
        val labels = listOf("खोजें", "सेटिंग्स", "அமைப்புகள்", "సెట్టింగ్స్")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun autoSendsIndicSendLabelOnWhatsAppSendIdButNotIndicSettingsLabel() {
        val waSendId = TargetInfo("com.whatsapp", "भेजें", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSendId, setOf("Amma")))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), TargetInfo("com.whatsapp", "सेटिंग्स", activeContact = "Amma")))
    }

    @Test
    fun confirmsBlankLabelWithUnlabeledPrompt() {
        val target = TargetInfo("com.example.app", "", role = "ImageButton")
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
    }

    @Test
    fun confirmsBlankLabelWithRiskWordInViewId() {
        val target = TargetInfo("com.example.app", "", viewId = "com.x:id/btn_delete")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
    }

    @Test
    fun skipsPrismForBlankLabel() {
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), TargetInfo("com.example.app", "")))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), TargetInfo("com.example.app", "   ")))
    }

    @Test
    fun allowsSafeLabelAndSafeViewIdWithLowPrismScore() {
        val target = TargetInfo("com.example.app", "OK", viewId = "com.x:id/search_button")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun confirmsWhitespaceOnlyLabelWithoutPrism() {
        val target = TargetInfo("com.example.app", "   ", role = "Button")
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun ignoresPackageNameTokensInViewIdRiskCheck() {
        val target = TargetInfo("com.example.app", "Next", viewId = "com.pay.app:id/next_button")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun replacesDashInViewIdShortName() {
        val target = TargetInfo("com.example.app", "Account", viewId = "com.x:id/delete-account")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun sendWordInViewIdRoutesToMessagingSend() {
        val target = TargetInfo("com.whatsapp", "Next", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), target))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
    }

    @Test
    fun riskWordInViewIdBlocksAutoSend() {
        val target = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send_and_delete")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), target))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
    }

    @Test
    fun safeLabelsNeedNoConfirmWithoutPrismScore() {
        for (label in listOf("Search", "search", "SEARCH YOUTUBE", "navigate up", "back", "More Options", " close ")) {
            val target = TargetInfo("com.example.app", label)
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target))
        }
        val nearMiss = TargetInfo("com.example.app", "Search youtube music")
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), nearMiss))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), nearMiss))
    }

    @Test
    fun cancelSubscriptionStillGoesThroughPrism() {
        val target = TargetInfo("com.example.app", "Cancel subscription")
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.9))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
    }

    @Test
    fun matchesExpectedRecipientWithSafeNormalization() {
        assertTrue(SafetyGate.matchesExpectedRecipient("Vikram", "vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("  Vikram!! ", "Vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("~Vikram ❤️", "Vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("Vikram \u00b7 online", "Vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("Vikram\ntyping...", "Vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("R. K. Sharma", "RK Sharma"))
        assertTrue(SafetyGate.matchesExpectedRecipient("Aakash", "Akash"))
        assertTrue(SafetyGate.matchesExpectedRecipient("Vickram", "Vikram"))
        assertTrue(SafetyGate.matchesExpectedRecipient("அம்மா", "அம்மா"))
    }

    @Test
    fun rejectsMismatchedOrMissingWhatsAppRecipientHeader() {
        assertFalse(SafetyGate.matchesExpectedRecipient("Amma", "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("Amma Work", "Amma"))
        assertFalse(SafetyGate.matchesExpectedRecipient("Amma", "Amma Work"))
        assertFalse(SafetyGate.matchesExpectedRecipient("Vikramaditya", "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("Room 101", "Room 102"))
        assertFalse(SafetyGate.matchesExpectedRecipient("விக்ரம்", "அம்மா"))
        assertFalse(SafetyGate.matchesExpectedRecipient(null, "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("", "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("   ", "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("❤️", "Vikram"))
        assertFalse(SafetyGate.matchesExpectedRecipient("Vikram", null))

        val matchingSend = TargetInfo("com.whatsapp", "Send", activeContact = "Vikram", viewId = "com.whatsapp:id/send")
        val wrongSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        val missingSend = TargetInfo("com.whatsapp", "Send", activeContact = null, viewId = "com.whatsapp:id/send")
        val wrongEntry = TargetInfo("com.whatsapp", "", role = "EditText", activeContact = "Amma", viewId = "com.whatsapp:id/entry")
        val missingEntry = TargetInfo("com.whatsapp", "", role = "EditText", activeContact = null, viewId = "com.whatsapp:id/entry")
        val chatListRow = TargetInfo("com.whatsapp", "Vikram \u00b7 Send me the file", role = "LinearLayout", activeContact = null, viewId = "com.whatsapp:id/contact_row_container")

        assertNull(SafetyGate.verifyWhatsAppRecipient(matchingSend, "Vikram"))
        assertEquals("WRONG_OPEN_CHAT", SafetyGate.verifyWhatsAppRecipient(wrongSend, "Vikram"))
        assertEquals("MISSING_CHAT_HEADER", SafetyGate.verifyWhatsAppRecipient(missingSend, "Vikram"))
        assertEquals("WRONG_OPEN_CHAT", SafetyGate.verifyWhatsAppRecipient(wrongEntry, "Vikram"))
        assertEquals("MISSING_CHAT_HEADER", SafetyGate.verifyWhatsAppRecipient(missingEntry, "Vikram"))
        assertNull(SafetyGate.verifyWhatsAppRecipient(chatListRow, "Vikram"))
        assertFalse(SafetyGate.isWhatsAppSendTarget(chatListRow))

        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), matchingSend, setOf("Vikram"), expectedContact = "Vikram"))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), wrongSend, setOf("Amma", "Vikram"), expectedContact = "Vikram"))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), missingSend, setOf("Vikram"), expectedContact = "Vikram"))

        val wrongPrompt = SafetyGate.reasonToConfirm(Action.Tap(1), wrongSend, setOf("Amma"), expectedContact = "Vikram")
        assertTrue(wrongPrompt.orEmpty().contains("does not match"))
        val missingPrompt = SafetyGate.reasonToConfirm(Action.Tap(1), missingSend, setOf("Vikram"), expectedContact = "Vikram")
        assertTrue(missingPrompt.orEmpty().contains("missing"))
        assertFalse(SafetyGate.isMessageSend(TargetInfo("com.whatsapp", "Send", activeContact = "❤️", viewId = "com.whatsapp:id/send")))
    }

    @Test
    fun enforcesCallHandoffAndPaymentSafetyRules() {
        val validPrompt = "[whatsapp] Allow tap on \"Voice call\" for Vikram?\nTask: Call Vikram"
        val wrongContactPrompt = "[whatsapp] Allow tap on \"Voice call\" for Amma?\nTask: Call Vikram"
        val wrongAppPrompt = "[incallui] Allow tap on \"Call\" for Vikram?\nTask: Call Vikram"
        val payCallPrompt = "[whatsapp] Allow tap on \"Call & Pay\" for Vikram?\nTask: Call Vikram"
        val sendPrompt = "[whatsapp] Allow tap on \"Send\" for Vikram?\nTask: Call Vikram"
        val noContactPrompt = "[whatsapp] Allow tap on \"Call\"?\nTask: Call Vikram"

        assertTrue(SafetyGate.allowsPreApprovedWhatsAppCall(validPrompt, "Vikram"))
        assertFalse(SafetyGate.allowsPreApprovedWhatsAppCall(wrongContactPrompt, "Vikram"))
        assertFalse(SafetyGate.allowsPreApprovedWhatsAppCall(wrongAppPrompt, "Vikram"))
        assertFalse(SafetyGate.allowsPreApprovedWhatsAppCall(payCallPrompt, "Vikram"))
        assertFalse(SafetyGate.allowsPreApprovedWhatsAppCall(sendPrompt, "Vikram"))
        assertFalse(SafetyGate.allowsPreApprovedWhatsAppCall(noContactPrompt, "Vikram"))

        for (pkg in listOf("com.xiaomi.incallui", "com.oneplus.dialer")) {
            val target = TargetInfo(pkg, "End", activeContact = "Vikram")
            assertFalse(pkg, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(pkg, SafetyGate.reasonToConfirm(Action.Tap(1), target, setOf("Vikram"), prismRiskScore = 0.0))
        }

        for (label in listOf("Pay via GPay", "PhonePe", "Paytm", "BHIM UPI", "Netbanking", "INR 250")) {
            val target = TargetInfo("com.rapido.passenger", label)
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun allowsOnePlusCameraShutterAndSwitchWithoutPrompt() {
        val shutter = TargetInfo(packageName = "com.oneplus.camera", label = "", viewId = "com.oneplus.camera:id/primary_button_touch_receiver", role = "View")
        val flip = TargetInfo(packageName = "com.oneplus.camera", label = "", viewId = "com.oneplus.camera:id/switch_camera_button", role = "ImageButton")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(22), shutter))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(21), flip))
    }

    @Test
    fun formatsConfirmSpeechWithoutPackagePrefixUrlsOrTaskLine() {
        val raw = "[googlequicksearchbox] Allow tap on \"Google Help https://support.google.com View, delete, or turn off\"?\nTask: Open the user's watch history on Google and find the video\n(risk check unavailable)"
        val spoken = VoiceConfirm.formatSpeech(raw)
        assertFalse(spoken, spoken.contains("googlequicksearchbox"))
        assertFalse(spoken, spoken.contains("https://"))
        assertFalse(spoken, spoken.contains("Task:"))
        assertTrue(spoken, spoken.startsWith("Allow tap on Google Help"))
        assertTrue(spoken, spoken.length <= 112)
    }

    @Test
    fun alwaysConfirmsPlaceOrderAndPayOnSwiggyBlinkitZomato() {
        val packages = listOf("in.swiggy.android", "com.grofers.customerapp", "com.application.zomato")
        val labels = listOf("Place Order", "Pay", "Slide to pay", "Proceed to Pay")
        for (pkg in packages) {
            for (label in labels) {
                val target = TargetInfo(packageName = pkg, label = label, activeContact = "Amma")
                assertTrue("$pkg/$label", SafetyGate.isCartPreviewConfirm(target))
                assertFalse("$pkg/$label", SafetyGate.needsPrismScore(Action.Tap(1), target))
                assertFalse("$pkg/$label", SafetyGate.isMessagingSend(Action.Tap(1), target))
                assertFalse("$pkg/$label", SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
                assertNotNull(
                    "$pkg/$label",
                    SafetyGate.reasonToConfirm(
                        Action.Tap(1),
                        target,
                        trustedContacts = setOf("Amma"),
                        prismRiskScore = 0.0,
                    ),
                )
            }
        }
    }

    @Test
    fun alwaysConfirmsWhatsAppPollSendButtonsAcrossWhatsAppPackages() {
        val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
        val trusted = setOf("Trip Group", "Amma")
        for (pkg in packages) {
            val pollTargets = listOf(
                TargetInfo(pkg, "Send poll", activeContact = "Trip Group", viewId = "$pkg:id/poll_send"),
                TargetInfo(pkg, "Send", activeContact = "Trip Group", viewId = "$pkg:id/poll_send"),
                TargetInfo(pkg, "Send poll", activeContact = null, viewId = null),
                TargetInfo(pkg, "Submit", activeContact = "Amma", viewId = "$pkg:id/poll_send"),
                TargetInfo(pkg, "Tap to send poll", activeContact = "Trip Group", viewId = "$pkg:id/btn"),
            )
            for (target in pollTargets) {
                assertTrue("$pkg/${target.label}/${target.viewId}", SafetyGate.isWhatsAppPollSend(target))
                assertFalse("$pkg/${target.label}/${target.viewId}", SafetyGate.needsPrismScore(Action.Tap(1), target, trusted))
                assertFalse("$pkg/${target.label}/${target.viewId}", SafetyGate.isMessagingSend(Action.Tap(1), target))
                assertFalse("$pkg/${target.label}/${target.viewId}", SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, trusted))
                assertNotNull(
                    "$pkg/${target.label}/${target.viewId}",
                    SafetyGate.reasonToConfirm(Action.Tap(1), target, trustedContacts = trusted, prismRiskScore = 0.0),
                )
            }

            val sendById = TargetInfo(pkg, "Send", activeContact = "Trip Group", viewId = "$pkg:id/send")
            assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), sendById, trusted))
            assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), sendById, trustedContacts = trusted, prismRiskScore = 0.0))

            val sendNoHeader = TargetInfo(pkg, "Send", activeContact = null, viewId = "$pkg:id/send")
            assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), sendNoHeader, trustedContacts = trusted, prismRiskScore = 0.0))

            val wrongChatPoll = TargetInfo(pkg, "Send poll", activeContact = "Amma", viewId = "$pkg:id/poll_send")
            assertTrue(
                SafetyGate.reasonToConfirm(
                    Action.Tap(1),
                    wrongChatPoll,
                    trustedContacts = trusted,
                    prismRiskScore = 0.0,
                    expectedContact = "Trip Group",
                ).orEmpty().contains("does not match"),
            )

            val chatRow = TargetInfo(pkg, "Trip Group · Send me the poll", activeContact = null, viewId = "$pkg:id/contact_row_container")
            assertFalse(SafetyGate.isWhatsAppPollSend(chatRow))
        }

        val w4bSend = TargetInfo("com.whatsapp.w4b", "Send", activeContact = "Trip Group", viewId = "com.whatsapp.w4b:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), w4bSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), w4bSend, trusted))
    }

    @Test
    fun doesNotFlagPostalAddressPostRowsAsRisky() {
        val postalRows = listOf(
            TargetInfo("com.rapido.passenger", "Item 3 of 9 \u00b7 Wonderla Chennai Quarters \u00b7 Post, Illalur, Tamil Nadu, India"),
            TargetInfo("com.ubercab", "Illalur Post, Tamil Nadu 603103"),
            TargetInfo("com.example.maps", "Main Road, Post Office Road, Chennai"),
            TargetInfo("com.rapido.passenger", "Wonderla Quarters, Post, Illalur, Tamil Nadu"),
            TargetInfo("com.example.maps", "PO Box 123, Anna Nagar"),
        )
        for (target in postalRows) {
            assertTrue(target.label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNull(target.label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun stillConfirmsSocialPostActionsAndPostViewIds() {
        val socialActions = listOf(
            TargetInfo("com.example.social", "Post"),
            TargetInfo("com.example.social", "Post comment"),
            TargetInfo("com.example.social", "Post now"),
            TargetInfo("com.example.social", "Post to Chennai group"),
            TargetInfo("com.example.social", "Create post"),
            TargetInfo("com.example.social", "Post, comment"),
            TargetInfo("com.example.social", "Share, Post, Repost"),
            TargetInfo("com.example.social", "Post update #123456"),
            TargetInfo("com.example.social", "Wonderla Post, Tamil Nadu, India", viewId = "com.example.social:id/post_button"),
        )
        for (target in socialActions) {
            assertFalse(target.label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(target.label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun truncatesConfirmPromptOnWordBoundaryAndStripsTrailingPunctuation() {
        val address = TargetInfo(
            "com.rapido.passenger",
            "Item 3 of 9 \u00b7 Wonderla Chennai Quarters \u00b7 Post, Illalur, Tamil Nadu, India",
        )
        val prompt1 = SafetyGate.reasonToConfirm(Action.Tap(1), address).orEmpty()
        assertFalse(prompt1, prompt1.contains("Post, \""))
        assertFalse(prompt1, prompt1.contains(", \"?"))
        assertTrue(prompt1, prompt1.endsWith("Post\"?"))

        val contains = TargetInfo(
            "com.android.vending",
            "Yatri Local Train Bus and Metro Info Contains ads",
        )
        val prompt2 = SafetyGate.reasonToConfirm(Action.Tap(1), contains).orEmpty()
        assertFalse(prompt2, prompt2.contains("Contain\""))
        assertTrue(prompt2, prompt2.contains("Info\"?") || prompt2.contains("Contains\"?"))

        val dashEnd = TargetInfo(
            "com.example.app",
            "Long label ending right before the cutoff word - extra text",
        )
        val prompt3 = SafetyGate.reasonToConfirm(Action.Tap(1), dashEnd).orEmpty()
        assertFalse(prompt3, prompt3.contains("-\"?"))
        assertFalse(prompt3, prompt3.contains("\u00b7\"?"))
    }
}
