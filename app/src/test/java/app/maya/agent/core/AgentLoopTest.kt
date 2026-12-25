package app.maya.agent.core

import app.maya.agent.sarvam.SarvamException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentLoopTest {
    private class FakeRuntime(
        private val trees: ArrayDeque<ScreenTree>,
        private val modelReplies: ArrayDeque<String> = ArrayDeque(),
        private val visionReplies: ArrayDeque<String?> = ArrayDeque(),
        private val riskScore: Double? = 0.1,
        private val allowConfirm: Boolean = true,
        private val executeOk: Boolean = true,
        var stopped: Boolean = false,
        var modelError: Exception? = null,
    ) : AgentRuntime {
        var modelCalls = 0
        var visionCalls = 0
        var confirmCalls = 0
        var riskCalls = 0
        val executed = mutableListOf<Action>()
        var lastRiskTarget: TargetInfo? = null
        var lastUserPrompt: String = ""

        override fun captureTree(): ScreenTree {
            return if (trees.size > 1) trees.removeFirst() else trees.first()
        }

        override fun askModel(systemPrompt: String, userPrompt: String): String {
            modelCalls++
            lastUserPrompt = userPrompt
            modelError?.let { throw it }
            return modelReplies.removeFirst()
        }

        override fun askVision(systemPrompt: String, userPrompt: String): String? {
            visionCalls++
            return visionReplies.removeFirst()
        }

        override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? {
            riskCalls++
            lastRiskTarget = target
            return riskScore
        }

        override fun confirm(prompt: String): Boolean {
            confirmCalls++
            return allowConfirm
        }

        override fun execute(action: Action, snapshot: ScreenNode?): Boolean {
            executed.add(action)
            return executeOk
        }

        override fun isStopped(): Boolean = stopped
    }

    private fun sampleTree(pkg: String = "com.android.settings", label: String = "Wi-Fi"): ScreenTree {
        return ScreenTree(
            packageName = pkg,
            nodes = listOf(
                ScreenNode(
                    id = 1,
                    packageName = pkg,
                    label = label,
                    role = "TextView",
                    viewId = "id/item",
                    bounds = Bounds(0, 200, 1000, 320),
                    clickable = true,
                    editable = false,
                    scrollable = false,
                ),
            ),
        )
    }

    @Test
    fun completesTaskWhenModelReturnsDone() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelReplies = ArrayDeque(listOf("tap 1", "done Opened Wi-Fi")),
        )
        val result = AgentLoop(runtime).run("open wifi")
        assertEquals("done", result.status)
        assertEquals(2, result.steps)
        assertEquals("Opened Wi-Fi", result.summary)
        assertEquals(listOf(Action.Tap(1)), runtime.executed)
        assertEquals(0, runtime.confirmCalls)
    }

    @Test
    fun stopsAtMaxSteps() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelReplies = ArrayDeque(listOf("scroll down", "scroll down", "scroll down")),
        )
        val result = AgentLoop(runtime, maxSteps = 2).run("keep scrolling")
        assertEquals("max_steps", result.status)
        assertEquals(2, result.steps)
        assertEquals(2, runtime.executed.size)
    }

    @Test
    fun haltsImmediatelyOnSensitiveScreenWithoutModelCall() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(ScreenTree("net.one97.paytm", emptyList(), sensitiveMasked = true))),
        )
        val result = AgentLoop(runtime).run("check balance")
        assertEquals("masked", result.status)
        assertEquals(0, runtime.modelCalls)
        assertEquals(0, runtime.visionCalls)
        assertTrue(runtime.executed.isEmpty())
    }

    @Test
    fun blocksTapWhenPrismReturnsNullAndConfirmDenied() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelReplies = ArrayDeque(listOf("tap 1")),
            riskScore = null,
            allowConfirm = false,
        )
        val result = AgentLoop(runtime).run("tap item")
        assertEquals("denied", result.status)
        assertEquals(1, runtime.confirmCalls)
        assertTrue(runtime.executed.isEmpty())
    }

    @Test
    fun usesVisionFallbackOnLookAndEmptyTree() {
        val empty = ScreenTree("com.example.canvas", emptyList())
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree(), empty)),
            modelReplies = ArrayDeque(listOf("look")),
            visionReplies = ArrayDeque(listOf("done Saw screen", "done Empty ok")),
        )
        val lookResult = AgentLoop(runtime).run("inspect")
        assertEquals("done", lookResult.status)
        assertEquals(1, runtime.visionCalls)

        val emptyResult = AgentLoop(runtime).run("inspect empty")
        assertEquals("done", emptyResult.status)
        assertEquals(2, runtime.visionCalls)
    }

    @Test
    fun stopsBeforeExecutingWhenKillSwitchActive() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            stopped = true,
        )
        val result = AgentLoop(runtime).run("tap wifi")
        assertEquals("stopped", result.status)
        assertEquals(0, runtime.modelCalls)
        assertTrue(runtime.executed.isEmpty())
    }

    @Test
    fun resolvesPointTargetAndSkipsPrismForKeywordBlock() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree(label = "Delete"))),
            modelReplies = ArrayDeque(listOf("point 500 250")),
            riskScore = 0.1,
            allowConfirm = false,
        )
        val result = AgentLoop(runtime, screenWidth = 1000, screenHeight = 1000).run("remove")
        assertEquals("denied", result.status)
        assertEquals(0, runtime.riskCalls)
        assertEquals(1, runtime.confirmCalls)
        assertFalse(runtime.executed.isNotEmpty())
        assertNull(SafetyGate.reasonToConfirm(Action.Wait(200), null))
    }

    @Test
    fun parsesWrappedActionLineAfterPreamble() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelReplies = ArrayDeque(listOf("Sure, checking now.\n`done Opened Wi-Fi`")),
        )
        val result = AgentLoop(runtime).run("open wifi")
        assertEquals("done", result.status)
        assertEquals("Opened Wi-Fi", result.summary)
    }

    @Test
    fun preservesStepCountOnOfflineAndApiError() {
        val offlineRuntime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelError = UnknownHostException("api.sarvam.ai"),
        )
        val offline = AgentLoop(offlineRuntime).run("open wifi")
        assertEquals("offline", offline.status)
        assertEquals(1, offline.steps)

        val apiRuntime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree())),
            modelError = SarvamException(429, "rate limit"),
        )
        val api = AgentLoop(apiRuntime).run("open wifi")
        assertEquals("api_error", api.status)
        assertEquals(1, api.steps)
        assertEquals("Sarvam API 429", api.summary)
    }

    @Test
    fun includesElementLabelInModelHistory() {
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(sampleTree(label = "Display"))),
            modelReplies = ArrayDeque(listOf("tap 1", "done Opened Display")),
        )
        val result = AgentLoop(runtime).run("open display")
        assertEquals("done", result.status)
        assertTrue(runtime.lastUserPrompt.contains("Tap(1) \"Display\"@com.android.settings"))
    }

    @Test
    fun stopsImmediatelyAfterSendingMessage() {
        val whatsapp = ScreenTree(
            packageName = "com.whatsapp",
            nodes = listOf(
                ScreenNode(
                    id = 1,
                    packageName = "com.whatsapp",
                    label = "Send",
                    role = "ImageButton",
                    viewId = "com.whatsapp:id/send",
                    bounds = Bounds(800, 800, 950, 920),
                    clickable = true,
                    editable = false,
                    scrollable = false,
                    activeContact = "Amma",
                ),
            ),
        )
        val runtime = FakeRuntime(
            trees = ArrayDeque(listOf(whatsapp)),
            modelReplies = ArrayDeque(listOf("tap 1", "tap 1")),
        )
        val result = AgentLoop(runtime, trustedContacts = setOf("Amma")).run("send hi")
        assertEquals("done", result.status)
        assertEquals(1, result.steps)
        assertEquals("Message sent", result.summary)
        assertEquals(1, runtime.executed.size)
        assertEquals(0, runtime.confirmCalls)
    }
}
