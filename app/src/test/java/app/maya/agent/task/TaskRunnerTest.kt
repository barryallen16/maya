package app.maya.agent.task

import app.maya.agent.core.Action
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.Bounds
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree
import app.maya.agent.core.TargetInfo
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRunnerTest {
    private class FakeRuntime : AgentRuntime {
        override fun captureTree(): ScreenTree = ScreenTree(
            packageName = "com.rapido.passenger",
            nodes = listOf(
                ScreenNode(1, "com.rapido.passenger", "Confirm pickup", "Button", "com.rapido.passenger:id/confirm", Bounds(0, 0, 100, 100), true, false, false),
            ),
        )

        override fun askModel(systemPrompt: String, userPrompt: String): String = "DONE done"

        override fun askVision(systemPrompt: String, userPrompt: String): String? = null

        override fun execute(action: Action, snapshot: ScreenNode?): Boolean = true

        override fun confirm(prompt: String): Boolean = false

        override fun confirmAction(prompt: String, allowAutoSend: Boolean, allowRevise: Boolean): ConfirmOutcome = ConfirmOutcome.Deny

        override fun askUser(question: String): String? = null

        override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = 0.1

        override fun isSensitiveApp(appName: String): Boolean = false

        override fun isStopped(): Boolean = false
    }

    @Test
    fun agentStepForwardsAgentLoopEventsToLog() {
        val events = mutableListOf<String>()
        val runner = TaskRunner(
            runtime = FakeRuntime(),
            task = AppTask(TaskKind.RIDE, "com.rapido.passenger", emptyMap()),
            lang = "en",
            installed = { true },
            log = { events.add(it) },
        )
        runner.agentStep("finish booking", maxSteps = 2)
        assertTrue(events.joinToString("\n"), events.any { it.startsWith("step=1 ") })
    }
}
