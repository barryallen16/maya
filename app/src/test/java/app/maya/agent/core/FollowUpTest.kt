package app.maya.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpTest {
    @Test
    fun aSpokenFinishedCommandOpensOneWindow() {
        assertTrue(FollowUp.mayOpenWindow(status = "done", spoken = true, depth = 0))
    }

    @Test
    fun aCommandHeardInTheWindowNeverOpensAnother() {
        assertFalse(FollowUp.mayOpenWindow(status = "done", spoken = true, depth = 1))
        assertFalse(FollowUp.mayOpenWindow(status = "done", spoken = true, depth = FollowUp.MAX_CHAINED))
    }

    @Test
    fun typedCommandsAndUnfinishedTasksOpenNoWindow() {
        assertFalse(FollowUp.mayOpenWindow(status = "done", spoken = false, depth = 0))
        for (status in listOf("masked", "stopped", "max_steps", "denied", "parse_error", "stuck", "ask", "needs_input")) {
            assertFalse(status, FollowUp.mayOpenWindow(status = status, spoken = true, depth = 0))
        }
    }

    @Test
    fun realCommandsRun() {
        assertTrue(FollowUp.isCommand("open WhatsApp"))
        assertTrue(FollowUp.isCommand("set a timer for 5 minutes"))
        assertTrue(FollowUp.isCommand("Amma-kku call pannu"))
    }

    @Test
    fun closingWordsCancelWordsAndStrayAnswersEndTheWindow() {
        for (text in listOf("cancel", "never mind", "thank you", "Thanks.", "okay", "got it", "nandri", "shukriya", "yes", "no", "Aama.", "hm", "", "  ")) {
            assertFalse(text, FollowUp.isCommand(text))
        }
    }
}
