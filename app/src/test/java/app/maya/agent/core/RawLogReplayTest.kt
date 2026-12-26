package app.maya.agent.core

import app.maya.agent.sarvam.SarvamException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class RawLogReplayTest {
    private class ReplayRuntime(
        private val trees: ArrayDeque<ScreenTree>,
        private val replies: ArrayDeque<String>,
        private val visionReplies: ArrayDeque<String> = ArrayDeque(),
        private val errors: ArrayDeque<Throwable?> = ArrayDeque(),
        private val executeResults: ArrayDeque<Boolean> = ArrayDeque(),
    ) : AgentRuntime {
        val executed = mutableListOf<Action>()
        var visionCalls = 0
        var lastTree = trees.first()

        override fun captureTree(): ScreenTree {
            if (trees.isNotEmpty()) lastTree = trees.removeFirst()
            return lastTree
        }

        override fun askModel(systemPrompt: String, userPrompt: String): String {
            if (errors.isNotEmpty()) {
                val err = errors.removeFirst()
                if (err != null) throw err
            }
            return if (replies.isNotEmpty()) replies.removeFirst() else "done Done"
        }

        override fun askVision(systemPrompt: String, userPrompt: String): String? {
            visionCalls++
            return if (visionReplies.isNotEmpty()) visionReplies.removeFirst() else null
        }

        override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = 0.05

        override fun confirm(prompt: String): Boolean = false

        override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
            executed.add(action)
            return if (executeResults.isNotEmpty()) executeResults.removeFirst() else true
        }

        override fun isStopped(): Boolean = false
    }

    @Test
    fun rejectsBtMisheardSendAsSameAndHandlesRepeatedBareEdit() {
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("Same.", allowRevise = true))
        assertEquals(ConfirmOutcome.Deny, VoiceConfirm.parseConfirm("Same.", allowRevise = false))

        assertTrue(ConversationFlow.isBareEdit("Change."))
        assertTrue(ConversationFlow.isBareEdit("Change change."))
        val editing = FlowState.EditingDraft("Alice", "old draft", "whatsapp", clarifyLeft = 1)
        val ask = ConversationFlow.reduce(editing, "Change change.")
        assertTrue(ask is FlowAction.Ask)
        val stop = ConversationFlow.reduce((ask as FlowAction.Ask).nextState, "Change.")
        assertTrue(stop is FlowAction.NeedsInput)
    }

    @Test
    fun cancelsAskFlowAndRefusesMissingRecipientOrCommandEcho() {
        val cancelInAsk = ConversationFlow.reduce(
            FlowState.DraftingMessage(contact = "Alice", draft = null, app = "whatsapp"),
            "Cancel karo.",
        )
        assertEquals(FlowAction.CancelAndReset, cancelInAsk)

        // The planner hands a message with no person to the flow as a draft waiting for its recipient.
        val missingRecipient = ConversationFlow.reduce(
            FlowState.DraftingMessage(contact = null, draft = "Veettukku vandhuttana?", app = "whatsapp"),
            "Veettukku vandhuttanaannu kelu.",
            matchedContacts = emptyList(),
        )
        assertTrue(missingRecipient is FlowAction.Ask)
        assertEquals("Yaarukku anuppanum?", (missingRecipient as FlowAction.Ask).question)

        val echoedContact = ConversationFlow.reduce(
            FlowState.DraftingMessage(contact = "Bob", draft = null, app = "whatsapp"),
            "Bob-ku message pannu.",
            matchedContacts = listOf("Bob"),
        )
        assertTrue(echoedContact is FlowAction.Ask)
        assertEquals("Enna message anuppanum?", (echoedContact as FlowAction.Ask).question)
    }

    @Test
    fun blocksUnlabeledRecyclerViewTapAndSupportsVisionLookFallback() {
        val recycler = ScreenNode(
            1,
            "app.morphe.android.youtube",
            "",
            "RecyclerView",
            null,
            Bounds(0, 200, 1080, 1800),
            clickable = true,
            editable = false,
            scrollable = true,
        )
        val search = ScreenNode(
            2,
            "app.morphe.android.youtube",
            "Search",
            "ImageView",
            "app.morphe.android.youtube:id/menu_item_view",
            Bounds(900, 80, 1040, 180),
            clickable = true,
            editable = false,
            scrollable = false,
        )
        val events = mutableListOf<String>()
        val runtime = ReplayRuntime(
            trees = ArrayDeque(listOf(ScreenTree("app.morphe.android.youtube", listOf(recycler, search)))),
            replies = ArrayDeque(listOf("tap 1", "look")),
            visionReplies = ArrayDeque(listOf("done Video player is open")),
        )
        val result = AgentLoop(runtime, maxSteps = 4, onEvent = { events.add(it) }).run("play a song on youtube")
        assertEquals("done", result.status)
        assertEquals(1, runtime.visionCalls)
        assertTrue(events.any { it.contains("recycler_tap_blocked") })
        assertTrue(events.any { it.contains("vision_fallback=look") })
        assertFalse(runtime.executed.contains(Action.Tap(1)))
    }

    @Test
    fun retriesTruncatedReplyAndRecoversAfterTypingNonEditableContactTitle() {
        val title = ScreenNode(
            3,
            "com.whatsapp",
            "Alice",
            "TextView",
            "com.whatsapp:id/contact_title",
            Bounds(120, 80, 600, 160),
            clickable = false,
            editable = false,
            scrollable = false,
        )
        val entry = ScreenNode(
            4,
            "com.whatsapp",
            "Message",
            "EditText",
            "com.whatsapp:id/entry",
            Bounds(100, 2000, 860, 2120),
            clickable = true,
            editable = true,
            scrollable = false,
        )
        val events = mutableListOf<String>()
        val runtime = ReplayRuntime(
            trees = ArrayDeque(listOf(ScreenTree("com.whatsapp", listOf(title, entry)))),
            replies = ArrayDeque(listOf("ignored", "type 3 Vandhuttiya?", "type 4 Vandhuttiya?", "done Draft ready")),
            errors = ArrayDeque(listOf(SarvamException(502, "truncated reply"), null, null, null)),
            executeResults = ArrayDeque(listOf(false, true)),
        )
        val result = AgentLoop(runtime, maxSteps = 6, onEvent = { events.add(it) }).run("message Alice Vandhuttiya?")
        assertEquals("done", result.status)
        assertTrue(events.any { it.contains("truncate_retry") })
        assertEquals(Action.Type(4, "Vandhuttiya?"), runtime.executed.last())
    }

    @Test
    fun recoversFromWrongChatRowAndReportsOfflineErrors() {
        val wrongRow = ScreenNode(
            27,
            "com.whatsapp",
            "Charlie · hi",
            "LinearLayout",
            "com.whatsapp:id/conversations_row_contact_name",
            Bounds(0, 300, 1080, 480),
            clickable = true,
            editable = false,
            scrollable = false,
        )
        val search = ScreenNode(
            2,
            "com.whatsapp",
            "Search",
            "EditText",
            "com.whatsapp:id/search_input",
            Bounds(40, 160, 1040, 260),
            clickable = true,
            editable = true,
            scrollable = false,
        )
        val events = mutableListOf<String>()
        val runtime = ReplayRuntime(
            trees = ArrayDeque(listOf(ScreenTree("com.whatsapp", listOf(search, wrongRow)))),
            replies = ArrayDeque(listOf("tap 27", "type 2 Bob", "done Searched Bob")),
        )
        val result = AgentLoop(
            runtime,
            expectedContact = "Bob",
            maxSteps = 4,
            onEvent = { events.add(it) },
        ).run("message Bob hi")
        assertEquals("done", result.status)
        assertTrue(events.any { it.contains("wrong_chat_blocked") })
        assertFalse(runtime.executed.contains(Action.Tap(27)))

        val offlineRuntime = ReplayRuntime(
            trees = ArrayDeque(listOf(ScreenTree("com.whatsapp", listOf(search)))),
            replies = ArrayDeque(),
            errors = ArrayDeque(listOf(UnknownHostException("offline"))),
        )
        val offline = AgentLoop(offlineRuntime, maxSteps = 2).run("open whatsapp")
        assertEquals("offline", offline.status)
    }
}
