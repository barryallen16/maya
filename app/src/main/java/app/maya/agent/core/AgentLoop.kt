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
    fun confirm(prompt: String, allowAutoSend: Boolean): Boolean = confirm(prompt)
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
        var lastActionDesc: String? = null
        var lastTree: ScreenTree? = null
        var lastTypedText: String? = null
        var repeatCount = 0
        for (step in 1..maxSteps) {
            if (runtime.isStopped()) {
                return LoopResult("stopped", step - 1, "Stopped")
            }
            var tree = runtime.captureTree()
            if (tree.sensitiveMasked && tree.packageName.isEmpty() && settleMs > 0L && !runtime.isStopped()) {
                repeat(2) {
                    if (tree.sensitiveMasked && tree.packageName.isEmpty() && !runtime.isStopped()) {
                        runtime.execute(Action.Wait(settleMs), null)
                        tree = runtime.captureTree()
                    }
                }
            }
            if (!tree.sensitiveMasked && tree.nodes.size in 1..2 && settleMs > 0L && !runtime.isStopped()) {
                runtime.execute(Action.Wait(settleMs), null)
                tree = runtime.captureTree()
            }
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
                } catch (e: Exception) {
                    return if (runtime.isStopped()) {
                        LoopResult("stopped", step, "Stopped")
                    } else {
                        LoopResult("api_error", step, e.message?.take(60) ?: "Request failed")
                    }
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
            val missingId = when (action) {
                is Action.Tap -> snapshot == null
                is Action.LongPress -> snapshot == null
                is Action.Type -> action.elementId != null && snapshot == null
                is Action.Scroll -> action.elementId != null && snapshot == null
                else -> false
            }
            if (missingId) {
                val validMax = tree.nodes.maxOfOrNull { it.id } ?: 0
                onEvent("step=$step invalid_id=${describeAction(action)} maxId=$validMax")
                history.addLast("${describeAction(action)}@${tree.packageName}(INVALID_ID max=$validMax)")
                if (history.size > 4) history.removeFirst()
                continue
            }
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
                    val autoSend = SafetyGate.allowsAutoSendConfirm(action, target)
                    val contextPrompt = if (autoSend) {
                        val draft = lastTypedText ?: tree.findDraftMessage()
                        buildMessagePreviewPrompt(tree.packageName, target?.activeContact, draft)
                    } else {
                        buildConfirmPrompt(tree.packageName, prompt, cleanGoal, calledPrism && risk == null)
                    }
                    if (!runtime.confirm(contextPrompt, autoSend)) {
                        return LoopResult("denied", step, "Cancelled")
                    }
                    if (runtime.isStopped()) {
                        return LoopResult("stopped", step, "Stopped")
                    }
                }
            }
            val ok = runtime.execute(action, snapshot)
            if (ok && action is Action.Type) {
                lastTypedText = action.text
            }
            onEvent("step=$step execute=$ok")
            val labelTag = snapshot?.label?.replace("\n", " ")?.trim()?.take(24)
                ?.takeIf { it.isNotEmpty() }
                ?.let { " \"$it\"" }
                .orEmpty()
            val entry = "${describeAction(action)}$labelTag@${tree.packageName}"
            val actionDesc = describeAction(action)
            if (actionDesc == lastActionDesc && lastTree?.matchesContent(tree) == true) {
                repeatCount++
            } else {
                lastActionDesc = actionDesc
                lastTree = tree
                repeatCount = 1
            }
            if (!ok) {
                if (action is Action.Scroll || action is Action.Tap || action is Action.Open || action is Action.Type) {
                    history.addLast("$entry(FAILED)")
                    if (history.size > 4) history.removeFirst()
                    if (settleMs > 0L && step < maxSteps) runtime.execute(Action.Wait(settleMs), null)
                    continue
                }
                return LoopResult("execute_failed", step, "Action failed")
            }
            if (action is Action.Tap && SafetyGate.isMessageSend(snapshot?.toTargetInfo())) {
                return LoopResult("done", step, "Message sent")
            }
            val settled = if (settleMs > 0L && action !is Action.Wait) {
                waitUntilSettled(tree, action is Action.Open)
            } else {
                null
            }
            val unchanged = settled != null && settled.matchesContent(tree)
            if (unchanged && repeatCount >= 3) {
                return LoopResult("stuck", step, "Screen did not change")
            }
            history.addLast(if (unchanged) "$entry(NO_CHANGE)" else entry)
            if (history.size > 4) history.removeFirst()
        }
        return LoopResult("max_steps", maxSteps, "Stopped after $maxSteps steps")
    }

    private fun buildUserPrompt(goal: String, step: Int, history: Collection<String>, tree: ScreenTree): String {
        val recent = if (history.isEmpty()) "none" else history.joinToString(" -> ")
        val last = history.lastOrNull()
        val notes = mutableListOf<String>()
        if (tree.packageName == "app.maya.agent") {
            notes.add("Note: You are inside Maya itself. Do not tap Maya buttons; emit open <app> or done.")
        }
        APP_RULES[tree.packageName]?.let { notes.add(it) }
        if (last?.startsWith("Type(") == true && last.endsWith("(FAILED)")) {
            notes.add("Note: Previous type failed because the target was not editable. Pick an (editable) field, tap Back, or tap the chat/message button first.")
        } else if (last?.startsWith("Type(") == true) {
            notes.add("Note: Text was just typed. Do not call type again; tap the Send/Search button or reply done.")
        } else if (last?.startsWith("Scroll(") == true && last.endsWith("(FAILED)")) {
            val failedScroll = last.substringBefore("@").ifEmpty { "scroll" }
            notes.add("Note: Previous $failedScroll hit the end of the list or failed. Do not repeat $failedScroll; tap a visible item or reply done.")
        } else if (last?.startsWith("Open(") == true && last.endsWith("(NO_CHANGE)")) {
            notes.add("Note: Previous open did not leave this screen. Tap a visible matching app option instead of repeating open.")
        } else if (last?.startsWith("Open(") == true && last.endsWith("(FAILED)")) {
            notes.add("Note: Previous open failed. Emit open with only a single short app name (example: open settings), or use home.")
        } else if (last?.endsWith("(NO_CHANGE)") == true) {
            val repeated = last.substringBefore("@").ifEmpty { "previous action" }
            notes.add("Note: $repeated did not change the screen. Pick a different element, scroll, open the target app, or reply done.")
        } else if (last?.contains("(INVALID_ID") == true) {
            notes.add("Note: That element id does not exist on this screen. Pick an id shown in brackets above, or emit open <app> / done.")
        } else if (last?.startsWith("Tap(") == true && last.endsWith("(FAILED)")) {
            notes.add("Note: Previous tap failed because the screen changed. Pick from the current element IDs or reply done.")
        }
        val hint = if (notes.isEmpty()) "" else "\n" + notes.joinToString("\n")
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

    private fun buildConfirmPrompt(pkg: String, basePrompt: String, goal: String, riskUnavailable: Boolean): String {
        val app = pkg.substringAfterLast('.').ifEmpty { "screen" }
        val task = goal.replace("\n", " ").trim().take(50)
        val why = if (riskUnavailable) "\n(risk check unavailable)" else ""
        return "[$app] $basePrompt\nTask: $task$why"
    }

    private fun buildMessagePreviewPrompt(pkg: String, contact: String?, draft: String?): String {
        val app = pkg.substringAfterLast('.').ifEmpty { "screen" }
        val to = contact?.trim()?.takeIf { it.isNotEmpty() } ?: "chat"
        val body = draft?.replace("\n", " ")?.trim()?.take(100)?.takeIf { it.isNotEmpty() } ?: "this message"
        return "[$app] Send to $to:\n\"$body\""
    }

    private fun waitUntilSettled(previous: ScreenTree, isOpen: Boolean): ScreenTree? {
        val stepWait = if (isOpen) OPEN_SETTLE_MS / 3 else minOf(settleMs, SETTLE_POLL_MS)
        var last = previous
        var latest: ScreenTree? = null
        repeat(SETTLE_MAX_POLLS) { idx ->
            if (runtime.isStopped()) return latest
            runtime.execute(Action.Wait(stepWait), null)
            val current = runtime.captureTree()
            latest = current
            if (current.sensitiveMasked && current.packageName.isNotEmpty()) return current
            val changedFromPrev = !current.matchesContent(previous)
            val stable = current.matchesContent(last)
            if (current.nodes.size >= 3 && (changedFromPrev && stable || (idx > 0 && stable))) {
                return current
            }
            last = current
        }
        return latest
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 8
        const val OPEN_SETTLE_MS = 1_200L
        private const val SETTLE_POLL_MS = 150L
        private const val SETTLE_MAX_POLLS = 3

        private val APP_RULES = mapOf(
            "android" to "App tip: This is a system app chooser. Tap the matching app row (avoid Clone unless asked); never emit open here.",
            "com.android.settings" to "App tip: If the goal screen is already open, reply done immediately; otherwise scroll down once or tap Search.",
            "com.whatsapp" to "App tip: Tap the chat row (#contact_row_container) or Search to open a chat, never #contact_photo. Then type the message, tap #send, and reply done.",
            "com.instagram.android" to "App tip: If Messages, Requests, or a DM chat list is already visible and the goal is to view messages, reply done immediately. Otherwise tap Search or DM once; never repeat #direct_tab or the same scroll.",
        )

        const val SYSTEM_PROMPT = "You are Maya, an Android screen agent. " +
            "Reply with exactly one action line and no explanation. " +
            "Valid actions: tap <id>, longpress <id>, point <0-1000> <0-1000>, " +
            "type <id> <text>, scroll <down|up>, open <app>, look, back, home, " +
            "wait <ms>, done <short summary>. " +
            "Rules: Never tap buttons inside app.maya.agent; use open <single app name> (example: open settings) or home first. " +
            "Only on com.android.launcher, if the named app is missing from the screen, emit open <app name> instead of tapping a different app. " +
            "Never call open for the app already shown in package:, and never repeat open on an app chooser. " +
            "Write casual chat message replies and bodies you type in natural Tanglish (conversational Tamil in English letters, like 'Eppo ezhundha?' or 'Saaptiya?'), unless an exact English word or phrase (like 'Hi') is requested. " +
            "Never invent element ids outside the list shown. " +
            "For type, prefer the element id (example: type 44 hi) and check #id hints like #send or #entry. " +
            "After typing into a field, tap the Send or submit button next; never repeat type twice in a row. " +
            "After tapping Send for a single message task, immediately reply done on the next step. " +
            "Do not repeat the same scroll if nothing changed; reply done once the goal is reached."
    }
}
