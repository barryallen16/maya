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
    fun allowsMessagingSendWithoutConfirmWhileKeepingSafetyStops() {
        val waSend = TargetInfo("com.whatsapp", "Send", activeContact = "Amma", viewId = "com.whatsapp:id/send")
        val mmsSend = TargetInfo("com.android.mms", "Send message", viewId = "com.android.mms:id/send_btn_disabled")
        val smsSend = TargetInfo("com.google.android.apps.messaging", "Send SMS")
        val gmailSend = TargetInfo("com.google.android.gm", "Send", activeContact = "Amma")
        val waPay = TargetInfo("com.whatsapp", "Send payment", activeContact = "Amma")

        assertNull(SafetyGate.reasonToConfirm(Action.Tap(1), waSend))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(2), mmsSend))
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(3), smsSend))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(4), gmailSend))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(5), waPay))
        val payMsg = SafetyGate.reasonToConfirm(Action.Tap(5), waPay).orEmpty()
        assertTrue(payMsg.contains("Send payment"))
        assertTrue(payMsg.contains("Amma"))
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
}
