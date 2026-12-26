package app.maya.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageGoalTest {
    @Test
    fun detectsMessageGoals() {
        assertTrue(MessageGoal.isMessageGoal("message Amma hi"))
        assertTrue(MessageGoal.isMessageGoal("send a WhatsApp message to Ravi"))
        assertTrue(MessageGoal.isMessageGoal("send hi to Ravi"))
        assertTrue(MessageGoal.isMessageGoal("tell Ravi I am late"))
        assertTrue(MessageGoal.isMessageGoal("reply to Vikram that I am coming"))
        assertTrue(MessageGoal.isMessageGoal("Amma, I reached office", setOf("Amma")))
    }

    @Test
    fun ignoresNonMessageGoals() {
        assertFalse(MessageGoal.isMessageGoal("open whatsapp"))
        assertFalse(MessageGoal.isMessageGoal("open messages"))
        assertFalse(MessageGoal.isMessageGoal("tell me a joke"))
        assertFalse(MessageGoal.isMessageGoal("open settings"))
        assertFalse(MessageGoal.isMessageGoal("set timer for 5 minutes"))
        assertFalse(MessageGoal.isMessageGoal("play vj siddhu vlogs"))
        assertFalse(MessageGoal.isMessageGoal("open display"))
        assertFalse(MessageGoal.isMessageGoal("call Amma", setOf("Amma")))
        assertFalse(MessageGoal.isMessageGoal(""))
    }
}
