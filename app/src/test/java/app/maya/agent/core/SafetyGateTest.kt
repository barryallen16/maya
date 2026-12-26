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
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("வேண்டாம்"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("நிறுத்து"))
    }

    @Test
    fun callScreenSendIsNeverAnAutoConfirmedMessage() {
        // "Send message" on an in-call screen rejects the call; a trusted caller must not skip the yes.
        val inCallSend = TargetInfo(packageName = "com.android.incallui", label = "Send", activeContact = "Amma")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), inCallSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), inCallSend, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), inCallSend, trustedContacts = setOf("Amma"), prismRiskScore = 0.0))
    }
}
