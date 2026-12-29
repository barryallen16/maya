package app.maya.understand.labeller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The labeller prompt: byte-stable prefix, caps and env markers. Base design §4.3. */
class LabellerPromptTest {
    private val ctx = LabellerContext(
        installedApps = listOf("WhatsApp", "Maps", "Clock"),
        contactCandidates = (1..10).map { "Contact$it" },
        personalFacts = (1..25).map { "fact $it " + "x".repeat(80) },
        foregroundApp = "com.whatsapp",
    )

    @Test
    fun `prefix is byte-identical across two calls with the same inputs`() {
        val u1 = LabellerTestSupport.utterance("call Ravi")
        val u2 = LabellerTestSupport.utterance("message Amma hello")
        val first = LabellerPrompt.build(u1, LabellerTestSupport.state(), ctx)
        val second = LabellerPrompt.build(u2, LabellerTestSupport.state(), ctx)
        assertEquals(first.prefix, second.prefix)
        assertNotEquals(first.turn, second.turn)
    }

    @Test
    fun `personal facts capped at 20 by 60 characters`() {
        val prefix = LabellerPrompt.prefix(ctx)
        val facts = prefix.lines().dropWhile { it != "Facts:" }.drop(1).filter { it.startsWith("- ") }
        assertEquals(20, facts.size)
        assertTrue(facts.all { it.length <= 60 + 2 })
        assertTrue(facts.none { it.contains("fact 21") })
    }

    @Test
    fun `contact candidates capped at 6`() {
        val turn = LabellerPrompt.turn(LabellerTestSupport.utterance("call Ravi"), LabellerTestSupport.state(), ctx)
        val contacts = turn.lines().dropWhile { it != "Contacts:" }.drop(1).takeWhile { it.startsWith("- ") }
        assertEquals(6, contacts.size)
        assertTrue(contacts.none { it.contains("Contact7") })
    }

    @Test
    fun `env markers and indexed utterance present in the turn part`() {
        val turn = LabellerPrompt.turn(LabellerTestSupport.utterance("call Ravi"), LabellerTestSupport.state(), ctx)
        assertTrue(turn.contains("Installed apps:"))
        assertTrue(turn.contains("Foreground app: com.whatsapp"))
        assertTrue(turn.contains("0:c 1:a 2:l 3:l"))
        assertTrue(turn.contains("- WhatsApp"))
    }

    @Test
    fun `installed apps and closed intent list are in the prefix`() {
        val prefix = LabellerPrompt.prefix(ctx)
        assertTrue(prefix.contains("Installed apps:"))
        assertTrue(prefix.contains("- Maps"))
        assertTrue(prefix.contains("MESSAGE_SEND"))
        assertTrue(prefix.contains("UNSUPPORTED"))
        assertEquals(54, LabellerPrompt.intentList().split(", ").size)
    }

    @Test
    fun `pending question carries the enum and slot`() {
        val state = LabellerTestSupport.state().copy(
            pending = app.maya.contracts.PendingQuestion(
                forIntent = app.maya.contracts.IntentId.MESSAGE_SEND,
                slot = app.maya.contracts.Slot.CONTENT,
                expected = app.maya.contracts.AnswerType.TextAns,
                askedTurn = app.maya.contracts.TurnId(1),
                askCount = 1,
                lineId = app.maya.contracts.PhraseId("ASK_CONTENT"),
            ),
        )
        val turn = LabellerPrompt.turn(LabellerTestSupport.utterance("hello"), state, ctx)
        assertTrue(turn.contains("Pending question: MESSAGE_SEND/CONTENT/TextAns"))
    }

    @Test
    fun `promptHash is deterministic and changes with the turn`() {
        val parts = LabellerPrompt.build(LabellerTestSupport.utterance("call Ravi"), LabellerTestSupport.state(), ctx)
        val again = LabellerPrompt.build(LabellerTestSupport.utterance("call Ravi"), LabellerTestSupport.state(), ctx)
        val other = LabellerPrompt.build(LabellerTestSupport.utterance("call Amma"), LabellerTestSupport.state(), ctx)
        assertEquals(64, LabellerPrompt.promptHash(parts).length)
        assertEquals(LabellerPrompt.promptHash(parts), LabellerPrompt.promptHash(again))
        assertNotEquals(LabellerPrompt.promptHash(parts), LabellerPrompt.promptHash(other))
    }
}
