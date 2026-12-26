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
    fun flagsMessagingSendWithAutoSendGraceAndBlocksPay() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        val mmsSend = TargetInfo("com.android.mms", "Send message", viewId = "com.android.mms:id/send_btn_disabled")
        val smsSend = TargetInfo("com.google.android.apps.messaging", "Send SMS")
        val waPay = TargetInfo("com.whatsapp", "Send payment", activeContact = "Amma")
        val bankSend = TargetInfo("com.example.bank", "Send")
        val trusted = setOf("Amma")

        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), waSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), waSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(2), mmsSend))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(3), smsSend))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(4), waPay))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, emptySet()))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(2), mmsSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(3), smsSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(4), waPay, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(5), bankSend, trusted))
        val payMsg = SafetyGate.reasonToConfirm(Action.Tap(4), waPay).orEmpty()
        assertTrue(payMsg.contains("Send payment"))
        assertTrue(payMsg.contains("Amma"))
    }

    @Test
    fun parsesCancelWordsWithDenyPriority() {
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("aama"))
        assertEquals(VoiceReply.ALLOW, VoiceConfirm.parse("yes send"))
        assertEquals(VoiceReply.DENY, VoiceConfirm.parse("no"))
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
    fun graceDecisionWaitsForTapOnMicFailure() {
        assertEquals(GraceDecision.WAIT_FOR_TAP, VoiceConfirm.graceDecision(GraceCapture.FAILED, null))
    }

    @Test
    fun graceDecisionSendsOnNoSpeech() {
        assertEquals(GraceDecision.SEND, VoiceConfirm.graceDecision(GraceCapture.NO_SPEECH, null))
    }

    @Test
    fun graceDecisionSendsOnSpeechAllow() {
        assertEquals(GraceDecision.SEND, VoiceConfirm.graceDecision(GraceCapture.SPEECH, VoiceReply.ALLOW))
    }

    @Test
    fun graceDecisionCancelsOnSpeechDeny() {
        assertEquals(GraceDecision.CANCEL, VoiceConfirm.graceDecision(GraceCapture.SPEECH, VoiceReply.DENY))
    }

    @Test
    fun graceDecisionCancelsOnSpeechUnknown() {
        assertEquals(GraceDecision.CANCEL, VoiceConfirm.graceDecision(GraceCapture.SPEECH, VoiceReply.UNKNOWN))
    }

    @Test
    fun graceDecisionCancelsOnCancelledForEveryReply() {
        for (reply in listOf(null, VoiceReply.ALLOW, VoiceReply.DENY, VoiceReply.UNKNOWN)) {
            assertEquals(GraceDecision.CANCEL, VoiceConfirm.graceDecision(GraceCapture.CANCELLED, reply))
        }
    }

    @Test
    fun graceDecisionCancelsOnSpeechWithNullReplyWhenSttThrows() {
        assertEquals(GraceDecision.CANCEL, VoiceConfirm.graceDecision(GraceCapture.SPEECH, null))
    }

    @Test
    fun graceDecisionNeverTreatsMicFailureAsConsentEvenWithAllowReply() {
        assertEquals(GraceDecision.WAIT_FOR_TAP, VoiceConfirm.graceDecision(GraceCapture.FAILED, VoiceReply.ALLOW))
        assertEquals(GraceDecision.WAIT_FOR_TAP, VoiceConfirm.graceDecision(GraceCapture.FAILED, VoiceReply.DENY))
    }

    @Test
    fun autoSendsOnlyTrustedWhatsAppNotInstagramOrGmail() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Vikram", viewId = "com.whatsapp:id/send")
        val igSend = TargetInfo("com.instagram.android", "Send", viewId = "com.instagram.android:id/row_thread_composer_button_send")
        val gmailSend = TargetInfo("com.google.android.gm", "Send", activeContact = "Vikram")
        val trusted = setOf("Vikram")

        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), igSend, trusted))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), gmailSend, trusted))
    }

    @Test
    fun autoSendsTrustedWhatsAppContactCaseInsensitive() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("amma")))
    }

    @Test
    fun doesNotAutoSendUntrustedWhatsAppContact() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, emptySet()))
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
    fun doesNotAutoSendWhatsAppSendWithoutContact() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = null, viewId = "com.whatsapp:id/send")
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend, setOf("Amma")))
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
    fun blocksNewEnglishRiskWords() {
        // A3-T1
        val labels = listOf(
            "Buy now", "Install", "Voice call", "Video call", "Subscribe",
            "Accept", "Remove", "Block", "Forward", "Share",
        )
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun blocksRemainingNewEnglishRiskWords() {
        // A3-X1
        val labels = listOf("Recharge", "Unsubscribe", "Grant access", "Report", "Add money", "Allow")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun confirmsAllowInPermissionController() {
        // A3-T2
        val allow = TargetInfo("com.google.android.permissioncontroller", "Allow")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), allow, prismRiskScore = 0.0))
    }

    @Test
    fun doesNotConfirmCommonNavigationLabels() {
        // A3-T3
        val labels = listOf("Calls", "Installed apps", "Search", "Chats")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun doesNotConfirmNavigationOrPartialWordForms() {
        // A3-X2
        val labels = listOf("Back", "Settings", "Calling", "Callback", "Allowlist", "Installed")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun blocksIndicPaymentWords() {
        // A3-T4
        val labels = listOf("भुगतान करें", "பணம் செலுத்து", "చెల్లించు")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun blocksAllStarterIndicAlwaysConfirmWords() {
        // A3-X3
        val labels = listOf(
            "खरीदें", "हटाएं", "मिटाएं", "पुष्टि", "बुक", "ऑर्डर", "अनइंस्टॉल", "लॉग आउट", "साइन आउट",
            "செலுத்து", "வாங்கு", "நீக்கு", "அழி", "உறுதிப்படுத்து", "முன்பதிவு",
            "చెల్లింపు", "కొనండి", "తొలగించు", "నిర్ధారించు", "బుక్",
        )
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        }
    }

    @Test
    fun blocksInflectedHindiPaymentWord() {
        // A3-T5
        val target = TargetInfo("com.example.app", "भुगतानों")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
    }

    @Test
    fun doesNotConfirmHindiSearchLabel() {
        // A3-T6
        val target = TargetInfo("com.example.app", "खोजें")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
    }

    @Test
    fun doesNotConfirmIndicNavigationLabels() {
        // A3-X4
        val labels = listOf("खोजें", "सेटिंग्स", "அமைப்புகள்", "సెట్టింగ్స్")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        }
    }

    @Test
    fun routesHindiSendWordToMessagingSendPath() {
        // A3-T7
        val target = TargetInfo("com.whatsapp", "भेजें", activeContact = "Amma")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), target))
    }

    @Test
    fun routesIndicSendAndReplyWordsToMessagingSendPath() {
        // A3-X5
        val labels = listOf("भेजें", "जवाब", "அனுப்பு", "பதில்", "పంపు", "పంపండి", "ప్రత్యుత్తరం")
        for (label in labels) {
            val wa = TargetInfo("com.whatsapp", label, activeContact = "Amma")
            assertTrue(label, SafetyGate.isMessagingSend(Action.Tap(1), wa))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), wa, prismRiskScore = 0.0))
        }
        val waSendId = TargetInfo("com.whatsapp", "भेजें", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSendId, setOf("Amma")))
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), TargetInfo("com.whatsapp", "सेटिंग्स", activeContact = "Amma")))
    }

    @Test
    fun confirmsBlankLabelWithUnlabeledPrompt() {
        // A4-T1
        val target = TargetInfo("com.example.app", "", role = "ImageButton")
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
    }

    @Test
    fun confirmsBlankLabelWithRiskWordInViewId() {
        // A4-T2
        val target = TargetInfo("com.example.app", "", viewId = "com.x:id/btn_delete")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
    }

    @Test
    fun confirmsRiskWordInViewIdShortName() {
        // A4-T3
        val target = TargetInfo("com.example.app", "Continue", viewId = "com.x:id/checkout_button")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun skipsPrismForBlankLabel() {
        // A4-T4
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), TargetInfo("com.example.app", "")))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), TargetInfo("com.example.app", "   ")))
    }

    @Test
    fun allowsSafeLabelAndSafeViewIdWithLowPrismScore() {
        // A4-T5
        val target = TargetInfo("com.example.app", "OK", viewId = "com.x:id/search_button")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun confirmsWhitespaceOnlyLabelWithoutPrism() {
        // A4-X1
        val target = TargetInfo("com.example.app", "   ", role = "Button")
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun ignoresPackageNameTokensInViewIdRiskCheck() {
        // A4-X2
        val target = TargetInfo("com.example.app", "Next", viewId = "com.pay.app:id/next_button")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun replacesDashInViewIdShortName() {
        // A4-X3
        val target = TargetInfo("com.example.app", "Account", viewId = "com.x:id/delete-account")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
    }

    @Test
    fun sendWordInViewIdRoutesToMessagingSend() {
        // A4-X4
        val target = TargetInfo("com.whatsapp", "Next", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), target))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
    }

    @Test
    fun riskWordInViewIdBlocksAutoSend() {
        // A4-X5
        val target = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send_and_delete")
        assertFalse(SafetyGate.isMessagingSend(Action.Tap(1), target))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
    }

    @Test
    fun blankLabelWithContactStillSaysUnlabeled() {
        // A4-X6
        val target = TargetInfo("com.whatsapp", "", activeContact = "Amma")
        val prompt = SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0)
        assertNotNull(prompt)
        assertTrue(prompt.orEmpty().contains("unlabeled"))
    }

    @Test
    fun skipsPrismAndConfirmForSearchLabel() {
        // D2-T1
        val target = TargetInfo("com.example.app", "Search")
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.9))
    }

    @Test
    fun voiceCallStillConfirmsPerA3() {
        // D2-T2
        val target = TargetInfo("com.example.app", "Voice call")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.0))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
    }

    @Test
    fun cancelSubscriptionStillRequiresPrism() {
        // D2-T3
        val target = TargetInfo("com.example.app", "Cancel subscription")
        assertTrue(SafetyGate.needsPrismScore(Action.Tap(1), target))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.9))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.1))
    }

    @Test
    fun skipsPrismForAllSafeLabelsRegardlessOfCaseAndWhitespace() {
        // D2-X1
        val labels = listOf(
            "Search", "  search  ", "SEARCH YOUTUBE", "Search YouTube",
            "Navigate Up", "navigate up", "BACK", "back", "More Options", " close ",
        )
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertFalse(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target))
            assertNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target, prismRiskScore = 0.9))
        }
    }

    @Test
    fun contextDependentLabelsStillRequirePrism() {
        // D2-X2
        val labels = listOf("Cancel", "OK", "Continue", "Next", "Done")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertTrue(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target))
        }
    }

    @Test
    fun onlyExactSafeLabelsSkipPrism() {
        // D2-X3
        val labels = listOf("Search settings", "Back up", "Close all", "Search youtube music")
        for (label in labels) {
            val target = TargetInfo("com.example.app", label)
            assertTrue(label, SafetyGate.needsPrismScore(Action.Tap(1), target))
            assertNotNull(label, SafetyGate.reasonToConfirm(Action.Tap(1), target))
        }
    }

    @Test
    fun riskViewIdStillConfirmsEvenForSafeLabel() {
        // D2-X4
        val target = TargetInfo("com.example.app", "Search", viewId = "com.x:id/checkout_button")
        assertFalse(SafetyGate.needsPrismScore(Action.Tap(1), target))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
    }

    @Test
    fun safeLabelWithSendViewIdStillUsesSendGate() {
        // D2-X5
        val target = TargetInfo("com.whatsapp", "Search", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        assertTrue(SafetyGate.isMessagingSend(Action.Tap(1), target))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), target, setOf("Amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), target))
    }
}
