package app.maya.agent.core

object TasksWidgetReader {
    const val GOOGLE_TASKS_PACKAGE = "com.google.android.apps.tasks"

    private val TASK_GOAL_WORDS = Regex(
        "\\b(task|tasks|google\\s+tasks|packing\\s+list|todo|to-do)\\b",
        RegexOption.IGNORE_CASE,
    )

    private val WIDGET_CHROME_LABELS = setOf(
        "tasks",
        "google tasks",
        "add a new task",
        "add task",
        "new task",
        "switch list",
        "more options",
        "complete",
        "mark complete",
        "mark as complete",
        "completed",
        "my tasks",
        "view list",
        "open tasks",
    )

    private val WIDGET_CHROME_VIEW_ID_SUFFIXES = listOf(
        "add_task",
        "new_task",
        "widget_header",
        "list_switcher",
        "complete_checkbox",
        "checkbox",
        "more_options",
        "widget_icon",
    )

    fun isTasksReadGoal(goal: String): Boolean = TASK_GOAL_WORDS.containsMatchIn(goal)

    fun isTasksWidgetPresent(tree: ScreenTree): Boolean {
        if (tree.packageName == GOOGLE_TASKS_PACKAGE) return false
        return tree.nodes.any { node ->
            node.packageName == GOOGLE_TASKS_PACKAGE ||
                node.viewId?.startsWith("$GOOGLE_TASKS_PACKAGE:id/") == true
        }
    }

    fun extractTasksFromWidget(tree: ScreenTree): List<String> {
        if (!isTasksWidgetPresent(tree)) return emptyList()
        val seen = LinkedHashSet<String>()
        for (node in tree.nodes) {
            val isTasksNode = node.packageName == GOOGLE_TASKS_PACKAGE ||
                node.viewId?.startsWith("$GOOGLE_TASKS_PACKAGE:id/") == true
            if (!isTasksNode) continue
            val vid = node.viewId?.lowercase().orEmpty()
            if (WIDGET_CHROME_VIEW_ID_SUFFIXES.any { vid.endsWith(it) }) continue
            val clean = node.label.trim()
            if (clean.isEmpty() || clean.length > 120) continue
            if (clean.lowercase() in WIDGET_CHROME_LABELS) continue
            seen.add(clean)
        }
        return seen.toList()
    }

    fun buildWidgetReadSummary(tree: ScreenTree): String? {
        val tasks = extractTasksFromWidget(tree)
        if (tasks.isEmpty()) return null
        return "Tasks on your home screen: ${tasks.joinToString(", ")}."
    }
}
