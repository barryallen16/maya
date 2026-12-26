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

        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), waSend))
        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(2), mmsSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(3), smsSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(4), tgSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(5), igReply))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(6), waNoContact))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(7), waPay))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(8), bankSend))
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

        assertTrue(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), waSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), igSend))
        assertFalse(SafetyGate.allowsAutoSendConfirm(Action.Tap(1), gmailSend))
    }
}
