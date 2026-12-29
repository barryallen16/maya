package app.maya.agent.task

import app.maya.agent.core.Action
import app.maya.agent.core.AgentLoop
import app.maya.agent.core.AgentRuntime
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.LoopResult
import app.maya.agent.core.Playbooks
import app.maya.agent.core.ScreenNode
import app.maya.agent.core.ScreenTree

/**
 * Runs one [AppTask] as a series of checked milestones. Each milestone is verified on the real
 * screen before the next starts; known controls are tapped directly, and the screen agent is
 * used only for a single milestone when the screen is unfamiliar. Decisions the user must make
 * (which ride, the final yes) are asked through [AgentRuntime.askUser] and [AgentRuntime.confirmAction].
 */
class TaskRunner(
    internal val runtime: AgentRuntime,
    internal val task: AppTask,
    lang: String,
    private val installed: (String) -> Boolean,
    private val playbooks: Playbooks = Playbooks.EMPTY,
    private val screenWidth: Int = 1000,
    private val screenHeight: Int = 1000,
    internal val log: (String) -> Unit = {},
) {
    internal val phrases = TaskPhrases(lang)
    internal var steps = 0
        private set
    private var agentFallbacks = 0

    /** The app this task runs in: the one the planner named, else the first installed app for the kind. */
    internal val pkg: String? = task.app?.takeIf { installed(it) }
        ?: TaskApps.forKind[task.kind].orEmpty().firstOrNull { installed(it) }

    internal val appName: String get() = TaskApps.names[pkg ?: task.app.orEmpty()] ?: "the app"

    fun run(): LoopResult {
        val target = pkg ?: run {
            val wanted = task.app?.let { TaskApps.names[it] } ?: TaskApps.forKind[task.kind]?.firstOrNull()?.let { TaskApps.names[it] }
            log("kind=${task.kind.wire} result=not_installed")
            return LoopResult("failed", 0, phrases.notInstalled(wanted ?: "The app"))
        }
        log("kind=${task.kind.wire} app=$target slots=${task.slots.keys.sorted().joinToString(",")}")
        val result = when (task.kind) {
            TaskKind.RIDE -> RideFlow(this, target).run()
            TaskKind.METRO -> MetroFlow(this, target).run()
        }
        log("kind=${task.kind.wire} result=${result.status} steps=$steps fallbacks=$agentFallbacks")
        return result
    }

    // ---- shared helpers for the flows -----------------------------------------------------------

    internal fun stopped(): Boolean = runtime.isStopped() || !runtime.isEpochCurrent()

    /** The current screen, waiting briefly while it is empty or still loading. */
    internal fun capture(): ScreenTree {
        var tree = runtime.captureTree()
        var polls = 0
        while ((tree.isEmpty || tree.nodes.size <= SPARSE_NODES) && polls < CAPTURE_POLLS && !stopped()) {
            runtime.execute(Action.Wait(POLL_MS), null)
            tree = runtime.captureTree()
            polls++
        }
        return tree
    }

    /** Polls the screen until [done] holds or the time runs out; null on timeout. */
    internal fun waitFor(timeoutMs: Long, done: (ScreenTree) -> Boolean): ScreenTree? {
        val end = System.currentTimeMillis() + timeoutMs
        while (!stopped()) {
            val tree = runtime.captureTree()
            if (done(tree)) return tree
            if (System.currentTimeMillis() >= end) return null
            runtime.execute(Action.Wait(POLL_MS), null)
        }
        return null
    }

    internal fun tap(node: ScreenNode): Boolean {
        steps++
        return runtime.execute(Action.Tap(node.id), node)
    }

    internal fun tapBounds(node: ScreenNode): Boolean {
        val nx = ((node.bounds.centerX * 1000) / screenWidth.coerceAtLeast(1)).coerceIn(0, 1000)
        val ny = ((node.bounds.centerY * 1000) / screenHeight.coerceAtLeast(1)).coerceIn(0, 1000)
        steps++
        return runtime.execute(Action.Point(nx, ny), node)
    }

    internal fun type(node: ScreenNode, text: String): Boolean {
        steps++
        return runtime.execute(Action.Type(node.id, text), node)
    }

    internal fun back(): Boolean {
        steps++
        return runtime.execute(Action.Back, null)
    }

    internal fun open(packageName: String): Boolean {
        steps++
        return runtime.execute(Action.Open(TaskApps.names[packageName] ?: packageName), null)
    }

    /**
     * Closes what stands between the user and the task: promo popups, rating sheets, and the
     * location-accuracy prompt a ride needs. Never touches anything on a payment sheet, and never
     * "Cancel", which can cancel a booking.
     */
    internal fun dismissBlockers(tree: ScreenTree, dismissIds: List<String>): Boolean {
        if (isPaymentSheet(tree)) return false
        val node = dismissIds.firstNotNullOfOrNull { ScreenQuery.byId(tree, it) }?.takeIf { it.clickable || it.enabled }
            ?: tree.nodes.firstOrNull { it.clickable && it.enabled && DISMISS.matches(it.label.trim()) }
            ?: if (ScreenQuery.has(tree, LOCATION_PROMPT)) ScreenQuery.byLabel(tree, TURN_ON, clickable = true) else null
        node ?: return false
        if (CANCEL.matches(node.label.trim())) return false
        log("blocker=${if (TURN_ON.matches(node.label.trim())) "location" else "dismiss"}")
        tap(node)
        runtime.execute(Action.Wait(POLL_MS), null)
        return true
    }

    /** One milestone through the screen agent when the screen is unfamiliar. Its own "done" is not trusted. */
    internal fun agentStep(goal: String, maxSteps: Int = 4): LoopResult {
        agentFallbacks++
        log("fallback goal_chars=${goal.length} max=$maxSteps")
        val result = AgentLoop(
            runtime = runtime,
            playbooks = playbooks,
            maxSteps = maxSteps,
            maxClarifyTurns = 0,
            allowReviseConfirm = false,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            settleMs = 350L,
        ).run(goal)
        steps += result.steps
        return result
    }

    internal val fallbacksUsed: Int get() = agentFallbacks

    internal fun ask(question: String): String? = runtime.askUser(question)?.trim()?.takeIf { it.isNotEmpty() }

    internal fun confirm(prompt: String): Boolean = runtime.confirmAction(prompt) == ConfirmOutcome.Approve

    /** The model maps an answer it could not resolve by rules to a choice: one short call. */
    internal fun modelPick(answer: String, choices: List<Choice>): Int? {
        val list = choices.mapIndexed { i, c -> "${i + 1}. ${c.name}${c.fare?.let { " ₹$it" } ?: ""}" }.joinToString("\n")
        val raw = runCatching {
            runtime.askModel(
                "You match a spoken answer to one numbered option. Reply with only the option number, or 0 if the answer does not choose one.",
                "Options:\n$list\nAnswer: $answer",
            )
        }.getOrNull() ?: return null
        val n = Regex("\\d+").find(raw)?.value?.toIntOrNull() ?: return null
        return (n - 1).takeIf { it in choices.indices }
    }

    companion object {
        const val POLL_MS = 300L
        private const val CAPTURE_POLLS = 6
        private const val SPARSE_NODES = 2
        private val DISMISS = Regex("(?i)close|skip|not now|later|maybe later|no thanks|no, thanks|dismiss|got it|×|✕")
        private val CANCEL = Regex("(?i)cancel")
        private val TURN_ON = Regex("(?i)turn on")
        private val LOCATION_PROMPT = Regex("(?i)location accuracy|turn on location|improve location|location is off")
        private val PAY_TITLE = Regex("(?i)^pay ₹\\s?\\d")
        private val UPI_APP = Regex("(?i)google pay|\\bgpay\\b|phonepe|paytm|\\bbhim\\b|other upi|upi id|cumta upi")

        /** A payment sheet, by its structure: a "Pay ₹N" title and at least two ways to pay; one banner mentioning UPI is not one. */
        internal fun isPaymentSheet(tree: ScreenTree): Boolean =
            tree.nodes.any { PAY_TITLE.containsMatchIn(it.label.trim()) } && tree.nodes.count { UPI_APP.containsMatchIn(it.label) } >= 2
    }
}
