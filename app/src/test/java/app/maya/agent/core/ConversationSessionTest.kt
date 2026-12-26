package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSessionTest {
    @Test
    fun expiresContextAfterIdleTimeoutButKeepsEpochMonotonic() {
        var now = 1_000L
        val session = ConversationSession(idleTimeoutMs = 5_000L, clockMs = { now })
        val e1 = session.bumpEpoch()
        session.recordUser("Message Vikram hi")
        session.updateContext(app = "com.whatsapp", contact = "Vikram", draft = "hi", outcome = "drafted")
        session.setPendingTasks(listOf(PlannedTask("Set timer 10 min")))

        now = 6_001L
        assertTrue(session.expireIfIdle())
        assertTrue(session.recentTurns().isEmpty())
        assertNull(session.activeContact)
        assertNull(session.activeDraft)
        assertNull(session.popNextTask())
        assertEquals(e1, session.turnEpoch)
        val e2 = session.bumpEpoch()
        assertTrue(e2 > e1)
        assertFalse(session.isCurrentEpoch(e1))
        assertTrue(session.isCurrentEpoch(e2))
    }

    @Test
    fun capsTurnsAndClarifyCount() {
        var now = 100L
        val session = ConversationSession(maxTurns = 2, clockMs = { now })
        session.recordUser("one")
        now += 10
        session.recordMaya("two")
        now += 10
        session.recordUser("three")

        val turns = session.recentTurns()
        assertEquals(2, turns.size)
        assertEquals("two", turns[0].text)
        assertEquals("three", turns[1].text)

        assertTrue(session.nextClarify(maxTurns = 2))
        assertTrue(session.nextClarify(maxTurns = 2))
        assertFalse(session.nextClarify(maxTurns = 2))
        session.resetClarify()
        assertTrue(session.nextClarify(maxTurns = 2))
    }

    @Test
    fun queuesTasksFifoAndFormatsContext() {
        val session = ConversationSession(clockMs = { 50L })
        session.recordUser("message Vikram and set timer")
        session.updateContext(app = "com.whatsapp", contact = "Vikram", draft = "reached")
        session.setPendingTasks(
            listOf(
                PlannedTask("first", app = "whatsapp", contact = "Vikram"),
                PlannedTask("second", quick = QuickCommand.SetTimer(600)),
            ),
        )
        assertEquals(2, session.pendingTaskCount())
        assertEquals("first", session.popNextTask()?.goal)
        assertEquals(QuickCommand.SetTimer(600), session.popNextTask()?.quick)
        assertNull(session.popNextTask())

        val summary = session.formatForPrompt()
        assertTrue(summary.contains("activeContact: Vikram"))
        assertTrue(summary.contains("activeDraft: reached"))
        assertTrue(summary.contains("user: message Vikram and set timer"))

        session.recordMaya("Same question?")
        session.recordMaya("Same question?")
        assertEquals(1, session.recentTurns().count { it.text == "Same question?" })

        session.clearTaskContext()
        assertNull(session.activeApp)
        assertNull(session.activeContact)
        assertNull(session.activeDraft)
        assertEquals(0, session.pendingTaskCount())
        assertEquals(0, session.clarifyCount)
    }
}
