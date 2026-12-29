package app.maya.dialogue

import app.maya.contracts.Slot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EditGrammarTest {
    @Test
    fun recipientEditFromNegatedFrameKeepsName() {
        assertEquals(EditResult(Slot.RECIPIENT, "Ravi"), EditGrammar.detect("illa, Ravi-kku"))
        assertEquals(EditResult(Slot.RECIPIENT, "Meena"), EditGrammar.detect("illa Meena-kku anuppu"))
    }

    @Test
    fun channelEditFromSmsFrame() {
        assertEquals(EditResult(Slot.CHANNEL, "SMS"), EditGrammar.detect("SMS-la anuppu"))
        assertEquals(EditResult(Slot.CHANNEL, "WHATSAPP"), EditGrammar.detect("whatsapp-la"))
    }

    @Test
    fun contentEditFromMessageVerb() {
        assertEquals(
            EditResult(Slot.CONTENT, "I'll be there"),
            EditGrammar.detect("message-a maathu I'll be there"),
        )
        assertEquals(EditResult(Slot.CONTENT, ""), EditGrammar.detect("enna maathu"))
    }

    @Test
    fun ordinaryAnswerIsNotAnEdit() {
        listOf("yes", "send", "haan", "I'm on the way", "ok").forEach {
            assertNull(it, EditGrammar.detect(it))
        }
    }
}
