package app.maya.agent.core

import app.maya.agent.sarvam.SarvamException
import java.net.UnknownHostException

data class LoopResult(
    val status: String,
    val steps: Int,
    val summary: String,
)

interface AgentRuntime {
    fun captureTree(): ScreenTree
    fun askModel(systemPrompt: String, userPrompt: String): String
    fun askVision(systemPrompt: String, userPrompt: String): String?
    fun scoreRisk(tree: ScreenTree, action: Action, target: TargetInfo?): Double?
    fun confirm(prompt: String): Boolean
    fun execute(action: Action, snapshot: ScreenNode?): Boolean
    fun isStopped(): Boolean
}

class AgentLoop(
    private val runtime: AgentRuntime,
    private val trustedContacts: Set<String> = emptySet(),
    private val maxSteps: Int = DEFAULT_MAX_STEPS,
    private val screenWidth: Int = 1000,
    private val screenHeight: Int = 1000,
    private val settleMs: Long = 0L,
    private val onEvent: (String) -> Unit = {},
) {
    fun run(goal: String): LoopResult {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) {
            return LoopResult("parse_error", 0, "Empty goal")
        }
        val history = ArrayDeque<String>()
        for (step in 1..maxSteps) {
            if (runtime.isStopped()) {
                return LoopResult("stopped", step - 1, "Stopped")
            }
            val tree = runtime.captureTree()
            onEvent("step=$step pkg=${tree.packageName.ifEmpty { "unknown" }} nodes=${tree.nodes.size} masked=${tree.sensitiveMasked}")
            if (tree.sensitiveMasked) {
                return LoopResult("masked", step - 1, "Paused on sensitive app")
            }
            val userPrompt = buildUserPrompt(cleanGoal, step, history, tree)
            val raw = try {
                if (tree.isEmpty) {
                    runtime.askVision(SYSTEM_PROMPT, userPrompt)
                        ?: return LoopResult("parse_error", step, "Screen unreadable")
                } else {
                    runtime.askModel(SYSTEM_PROMPT, userPrompt)
                }
            } catch (e: SarvamException) {
                return if (e.statusCode == 499 || runtime.isStopped()) {
                    LoopResult("stopped", step, "Stopped")
                } else {
                    LoopResult("api_error", step, "Sarvam API ${e.statusCode}")
                }
            } catch (_: UnknownHostException) {
                return LoopResult("offline", step, "No internet connection")
            } catch (e: Exception) {
                return if (runtime.isStopped()) {
                    LoopResult("stopped", step, "Stopped")
                } else {
                    LoopResult("api_error", step, e.message?.take(60) ?: "Request failed")
                }
            }
            var action = parseFirstAction(raw)
            if (action is Action.Look) {
                onEvent("step=$step vision_fallback=look")
                val visionRaw = try {
                    runtime.askVision(SYSTEM_PROMPT, userPrompt)
                        ?: return LoopResult("parse_error", step, "Vision unavailable")
                } catch (e: SarvamException) {
                    return if (e.statusCode == 499 || runtime.isStopped()) {
                        LoopResult("stopped", step, "Stopped")
                    } else {
                        LoopResult("api_error", step, "Sarvam API ${e.statusCode}")
                    }
                } catch (_: UnknownHostException) {
                    return LoopResult("offline", step, "No internet connection")
                }
                action = parseFirstAction(visionRaw)
                if (action is Action.Look) {
                    return LoopResult("parse_error", step, "Repeated look")
                }
            }
            if (action == null) {
                onEvent("step=$step parse_error len=${raw.length}")
                return LoopResult("parse_error", step, "Unrecognized action")
            }
            onEvent("step=$step action=${describeAction(action)}")
            if (action is Action.Done) {
                return LoopResult("done", step, action.summary.ifEmpty { "Done" })
            }
            if (runtime.isStopped()) {
                return LoopResult("stopped", step, "Stopped")
            }
            val snapshot = resolveSnapshot(tree, action)
            if (needsSafetyCheck(action)) {
                val target = snapshot?.toTargetInfo()
                val calledPrism = SafetyGate.needsPrismScore(action, target, trustedContacts)
                val risk = if (calledPrism) runtime.scoreRisk(tree, action, target) else null
                val prompt = SafetyGate.reasonToConfirm(action, target, trustedContacts, risk)
                val riskLog = when {
                    !calledPrism -> "not_needed"
                    risk == null -> "null"
                    else -> "%.2f".format(risk)
                }
                onEvent("step=$step risk=$riskLog confirm=${prompt != null} hasTarget=${target != null}")
                if (prompt != null) {
                    val contextPrompt = buildConfirmPrompt(tree.packageName, prompt, calledPrism && risk == null)
                    if (!runtime.confirm(contextPrompt)) {
                        return LoopResult("denied", step, "Cancelled")
                    }
                    if (runtime.isStopped()) {
                        return LoopResult("stopped", step, "Stopped")
                    }
                }
            }
            val ok = runtime.execute(action, snapshot)
            onEvent("step=$step execute=$ok")
            val labelTag = snapshot?.label?.replace("\n", " ")?.trim()?.take(24)
                ?.takeIf { it.isNotEmpty() }
                ?.let { " \"$it\"" }
                .orEmpty()
            val entry = "${describeAction(action)}$labelTag@${tree.packageName}"
            if (!ok) {
                if (action is Action.Scroll) {
                    history.addLast("$entry(FAILED)")
                    if (history.size > 4) history.removeFirst()
                    continue
                }
                return LoopResult("execute_failed", step, "Action failed")
            }
            if (action is Action.Tap && SafetyGate.isMessageSend(snapshot?.toTargetInfo())) {
                return LoopResult("done", step, "Message sent")
            }
            if (settleMs > 0L && action !is Action.Wait) {
                val waitMs = if (action is Action.Open) maxOf(settleMs, OPEN_SETTLE_MS) else settleMs
                runtime.execute(Action.Wait(waitMs), null)
            }
            history.addLast(entry)
            if (history.size > 4) history.removeFirst()
        }
        return LoopResult("max_steps", maxSteps, "Stopped after $maxSteps steps")
    }

    private fun buildUserPrompt(goal: String, step: Int, history: Collection<String>, tree: ScreenTree): String {
        val recent = if (history.isEmpty()) "none" else history.joinToString(" -> ")
        val hint = if (history.lastOrNull()?.startsWith("Type(") == true) {
            "\nNote: Text was just typed. Do not call type again; tap the Send/Search button or reply done."
        } else {
            ""
        }
        return "Goal: $goal\nStep: $step/$maxSteps\nRecent actions: $recent$hint\n\n${tree.format()}"
    }

    private fun parseFirstAction(raw: String): Action? {
        for (rawLine in raw.lineSequence()) {
            val cleaned = rawLine.trim()
                .trim('`')
                .removePrefix("- ")
                .removePrefix("* ")
                .trim()
            if (cleaned.isEmpty()) continue
            val parsed = Action.parse(cleaned)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun resolveSnapshot(tree: ScreenTree, action: Action): ScreenNode? {
        return when (action) {
            is Action.Tap -> tree.findById(action.elementId)
            is Action.LongPress -> tree.findById(action.elementId)
            is Action.Type -> action.elementId?.let { tree.findById(it) }
            is Action.Scroll -> action.elementId?.let { tree.findById(it) }
            is Action.Point -> {
                val px = (action.x * screenWidth) / 1000
                val py = (action.y * screenHeight) / 1000
                tree.findAtPoint(px, py)
            }
            else -> null
        }
    }

    private fun needsSafetyCheck(action: Action): Boolean {
        return action is Action.Tap || action is Action.LongPress || action is Action.Point
    }

    private fun describeAction(action: Action): String {
        return when (action) {
            is Action.Tap -> "Tap(${action.elementId})"
            is Action.LongPress -> "LongPress(${action.elementId})"
            is Action.Point -> "Point(${action.x},${action.y})"
            is Action.Type -> "Type(${action.elementId ?: "focus"})"
            is Action.Scroll -> "Scroll(${action.direction})"
            is Action.Open -> "Open(${action.appName})"
            is Action.Wait -> "Wait(${action.ms})"
            Action.Back -> "Back"
            Action.Home -> "Home"
            Action.Look -> "Look"
            is Action.Done -> "Done"
        }
    }

    private fun buildConfirmPrompt(pkg: String, basePrompt: String, riskUnavailable: Boolean): String {
        val app = pkg.substringAfterLast('.').ifEmpty { "screen" }
        val why = if (riskUnavailable) "\n(risk check unavailable)" else ""
        return "[$app] $basePrompt$why"
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 8
        const val OPEN_SETTLE_MS = 1_200L

        const val SYSTEM_PROMPT = "You are Maya, an Android screen agent. " +
            "Reply with exactly one action line and no explanation. " +
            "Valid actions: tap <id>, longpress <id>, point <0-1000> <0-1000>, " +
            "type <id> <text>, scroll <down|up>, open <app>, look, back, home, " +
            "wait <ms>, done <short summary>. " +
            "Rules: Never tap buttons inside app.maya.agent; use open <app> or home first. " +
            "Never call open for the app already shown in package:. " +
            "For type, prefer the element id (example: type 44 hi) and check #id hints like #send or #entry. " +
            "After typing into a field, tap the Send or submit button next; never repeat type twice in a row. " +
            "After tapping Send for a single message task, immediately reply done on the next step. " +
            "Do not repeat the same scroll if nothing changed; reply done once the goal is reached."
    }
}
