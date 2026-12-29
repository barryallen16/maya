package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasksWidgetReaderTest {
    private fun node(
        id: Int,
        pkg: String,
        label: String,
        viewId: String? = null,
        role: String = "TextView",
    ) = ScreenNode(
        id = id,
        packageName = pkg,
        label = label,
        role = role,
        viewId = viewId,
        bounds = Bounds(0, id * 50, 800, id * 50 + 40),
        clickable = false,
        editable = false,
        scrollable = false,
    )

    @Test
    fun extractsTasksFromHomeScreenWidgetAndSkipsChrome() {
        val tree = ScreenTree(
            packageName = "net.oneplus.launcher",
            nodes = listOf(
                node(1, "net.oneplus.launcher", "Home"),
                node(2, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Tasks", "com.google.android.apps.tasks:id/widget_header"),
                node(3, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Add a new task", "com.google.android.apps.tasks:id/widget_add_task"),
                node(4, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "3 sets of dress"),
                node(5, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Mark complete", "com.google.android.apps.tasks:id/checkbox"),
                node(6, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "2 sets of night dress"),
                node(7, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Towel"),
                node(8, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Charger"),
                node(9, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Towel"),
            ),
        )
        assertTrue(TasksWidgetReader.isTasksWidgetPresent(tree))
        assertEquals(
            listOf("3 sets of dress", "2 sets of night dress", "Towel", "Charger"),
            TasksWidgetReader.extractTasksFromWidget(tree),
        )
        assertEquals(
            "Tasks on your home screen: 3 sets of dress, 2 sets of night dress, Towel, Charger.",
            TasksWidgetReader.buildWidgetReadSummary(tree),
        )
    }

    @Test
    fun returnsNullInsideGoogleTasksAppOrWhenWidgetMissing() {
        val inApp = ScreenTree(
            packageName = TasksWidgetReader.GOOGLE_TASKS_PACKAGE,
            nodes = listOf(node(1, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Towel")),
        )
        assertFalse(TasksWidgetReader.isTasksWidgetPresent(inApp))
        assertNull(TasksWidgetReader.buildWidgetReadSummary(inApp))

        val plainHome = ScreenTree(
            packageName = "net.oneplus.launcher",
            nodes = listOf(node(1, "net.oneplus.launcher", "Clock")),
        )
        assertFalse(TasksWidgetReader.isTasksWidgetPresent(plainHome))
        assertNull(TasksWidgetReader.buildWidgetReadSummary(plainHome))
    }

    @Test
    fun agentLoopReadsTasksWidgetWithoutCallingModel() {
        val tree = ScreenTree(
            packageName = "net.oneplus.launcher",
            nodes = listOf(
                node(1, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Towel"),
                node(2, TasksWidgetReader.GOOGLE_TASKS_PACKAGE, "Charger"),
            ),
        )
        val events = mutableListOf<String>()
        val runtime = object : AgentRuntime {
            override fun captureTree() = tree
            override fun askModel(systemPrompt: String, userPrompt: String): String {
                throw AssertionError("Model should not be called when Tasks widget satisfies read goal")
            }
            override fun askVision(systemPrompt: String, userPrompt: String): String? = null
            override fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double? = 0.0
            override fun confirm(prompt: String) = true
            override fun execute(action: Action, snapshot: ScreenNode?) = true
            override fun isStopped() = false
        }
        val result = AgentLoop(runtime, maxSteps = 3, onEvent = { events.add(it) }).run("check my task list")
        assertEquals("done", result.status)
        assertEquals("Tasks on your home screen: Towel, Charger.", result.summary)
        assertTrue(events.any { it.contains("fast_path=tasks_widget") })
    }

    @Test
    fun requiresTasksCueForIsTasksReadGoal() {
        assertTrue(TasksWidgetReader.isTasksReadGoal("check my task list"))
        assertTrue(TasksWidgetReader.isTasksReadGoal("read my tasks"))
        assertTrue(TasksWidgetReader.isTasksReadGoal("open google tasks"))
        assertTrue(TasksWidgetReader.isTasksReadGoal("what is on my packing list"))
        assertTrue(TasksWidgetReader.isTasksReadGoal("show my todo"))
        assertTrue(TasksWidgetReader.isTasksReadGoal("check my to-do"))

        assertFalse(TasksWidgetReader.isTasksReadGoal("show the list of emails"))
        assertFalse(TasksWidgetReader.isTasksReadGoal("what should I carry"))
        assertFalse(TasksWidgetReader.isTasksReadGoal("check my reminder"))
        assertFalse(TasksWidgetReader.isTasksReadGoal("read my reminders"))
    }
}
