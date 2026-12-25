package app.maya.agent.core

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SafetyGateTest {
    @Test
    fun blocksIrreversibleActionsEvenForTrustedContacts() {
        val pay = TargetInfo(packageName = "com.whatsapp", label = "Pay now", activeContact = "Amma")
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(1), pay, trustedContacts = setOf("Amma")))
    }

    @Test
    fun skipsWhatsAppSendForTrustedContact() {
        val send = TargetInfo(packageName = "com.whatsapp", label = "Send", activeContact = "Amma")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(2), send, trustedContacts = setOf("amma")))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(2), send, trustedContacts = setOf("Boss")))
    }

    @Test
    fun usesPrismRiskScoreForUnlabeledTaps() {
        val unknown = TargetInfo(packageName = "com.example.app", label = "Continue")
        assertNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown, prismRiskScore = 0.2))
        assertNotNull(SafetyGate.reasonToConfirm(Action.Tap(3), unknown, prismRiskScore = 0.8))
    }
}
