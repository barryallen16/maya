package app.maya.agent.service

import app.maya.agent.core.PlanStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MayaPlannerRunnerTest {
    @Test
    fun formatsMessageAndReplyConfirmPromptsForSpeech() {
        val rupeePrompt = formatMessageConfirmPrompt("Shrikha", "உங்க mummy கேக்குறாங்க. ₹1000", isReply = false)
        assertEquals("Shrikha-க்கு இந்த message அனுப்பட்டுமா: உங்க mummy கேக்குறாங்க. 1000 ரூபாய்?", rupeePrompt)
        assertFalse(rupeePrompt.contains(".,"))

        val trailingDotPrompt = formatMessageConfirmPrompt("Son", "எனக்கு அனுப்ப சொல்லு.", isReply = false)
        assertEquals("Son-க்கு இந்த message அனுப்பட்டுமா: எனக்கு அனுப்ப சொல்லு?", trailingDotPrompt)
        assertFalse(trailingDotPrompt.contains(".,"))

        val replyPrompt = formatMessageConfirmPrompt("Shrikha", "சரி வரேன்!", isReply = true)
        assertEquals("Shrikha-க்கு இந்த reply அனுப்பட்டுமா: சரி வரேன்?", replyPrompt)
    }

    @Test
    fun picksSpecificFailureSpeechForWhatsAppMessage() {
        assertEquals("Message அனுப்ப முடியல." to null, planStepFailureSpeech(PlanStep.WhatsAppMessage(0, "hi")))
        assertEquals("அது முடியல." to "step_failed", planStepFailureSpeech(PlanStep.Torch(true)))
        assertEquals("அது முடியல." to "step_failed", planStepFailureSpeech(PlanStep.OpenApp("com.whatsapp")))
    }
}
