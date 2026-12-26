package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpTest {
    @Test
    fun doneAtDepthZeroListens() {
        assertTrue(FollowUp.shouldListen(status = "done", followUpDepth = 0, stopped = false))
    }

    @Test
    fun speechRunsNewTask() {
        assertEquals(FollowUp.Action.RUN, FollowUp.afterListen("open WhatsApp", stopped = false))
    }

    @Test
    fun ackAndDenyPhrasesGoIdle() {
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("cancel", stopped = false))
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("never mind", stopped = false))
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("thank you", stopped = false))
    }

    @Test
    fun silenceAndErrorGoIdle() {
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen(null, stopped = false))
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("", stopped = false))
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("hm", stopped = false))
    }

    @Test
    fun depthOneNeverChainsSecondFollowUp() {
        assertFalse(FollowUp.shouldListen(status = "done", followUpDepth = 1, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "done", followUpDepth = FollowUp.MAX_DEPTH, stopped = false))
    }

    @Test
    fun nonDoneStatusNeverFollowsUp() {
        assertFalse(FollowUp.shouldListen(status = "masked", followUpDepth = 0, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "stopped", followUpDepth = 0, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "max_steps", followUpDepth = 0, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "denied", followUpDepth = 0, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "parse_error", followUpDepth = 0, stopped = false))
        assertFalse(FollowUp.shouldListen(status = "stuck", followUpDepth = 0, stopped = false))
    }

    @Test
    fun stoppedNeverFollowsUp() {
        assertFalse(FollowUp.shouldListen(status = "done", followUpDepth = 0, stopped = true))
        assertEquals(FollowUp.Action.IDLE, FollowUp.afterListen("open WhatsApp", stopped = true))
    }
}
