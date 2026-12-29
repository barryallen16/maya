package app.maya.agent.core

enum class VerifyOutcome {
    SUCCESS,
    FAILED,
    DRIFTED,
    UNEXPECTED,
    UNKNOWN,
}

object VerifyLoop {
    fun screenSignature(tree: ScreenTree): String {
        val structural = tree.nodes.joinToString("\n") { node ->
            "${node.packageName}|${node.role}|${node.viewId.orEmpty()}|${node.clickable}|${node.editable}|${node.scrollable}"
        }
        return "${tree.packageName}#${structural.hashCode()}"
    }

    private fun contentFingerprint(tree: ScreenTree): Int =
        tree.nodes.joinToString("|") { "${it.label}:${it.editable}:${it.clickable}" }.hashCode()

    fun targetKey(action: Action, snapshot: ScreenNode?): String = when (action) {
        is Action.Tap -> snapshot?.viewId?.takeIf { it.isNotBlank() }?.let { "tap:$it" }
            ?: snapshot?.bounds?.let { b -> "tap:${b.centerX / 40}_${b.centerY / 80}" }
            ?: "tap:${action.elementId}"
        is Action.LongPress -> snapshot?.viewId?.takeIf { it.isNotBlank() }?.let { "lp:$it" }
            ?: snapshot?.bounds?.let { b -> "lp:${b.centerX / 40}_${b.centerY / 80}" }
            ?: "lp:${action.elementId}"
        is Action.Point -> "pt:${action.x / 40}_${action.y / 40}"
        is Action.Type -> "type:${snapshot?.viewId?.takeIf { it.isNotBlank() } ?: "focus"}"
        is Action.Scroll -> "scroll:${action.direction}"
        is Action.Open -> "open:${action.appName.lowercase()}"
        Action.Back -> "back"
        Action.Home -> "home"
        Action.Look -> "look"
        is Action.Wait -> "wait"
        is Action.Ask -> "ask"
        is Action.Done -> "done"
    }

    fun classify(
        before: ScreenTree,
        after: ScreenTree?,
        action: Action,
        executed: Boolean,
        expectedPackage: String? = null,
    ): VerifyOutcome {
        if (action is Action.Wait || action is Action.Look) return VerifyOutcome.UNKNOWN
        if (!executed) return VerifyOutcome.FAILED
        if (after == null) return VerifyOutcome.UNKNOWN
        if (expectedPackage != null && before.packageName == expectedPackage && after.packageName != expectedPackage) {
            return VerifyOutcome.DRIFTED
        }
        val sameStructure = screenSignature(before) == screenSignature(after)
        val sameContent = contentFingerprint(before) == contentFingerprint(after)
        if (sameStructure && sameContent) return VerifyOutcome.FAILED
        if (expectedPackage == null && after.packageName != before.packageName && action !is Action.Open && action !is Action.Home && action !is Action.Back) {
            return VerifyOutcome.UNEXPECTED
        }
        return VerifyOutcome.SUCCESS
    }
}

class FailureStreakTracker(private val limit: Int = 3) {
    private var lastKey: String? = null
    private var count: Int = 0

    fun record(outcome: VerifyOutcome, actionKey: String, screenSig: String): Boolean {
        val key = "$actionKey@$screenSig"
        when (outcome) {
            VerifyOutcome.SUCCESS -> {
                lastKey = null
                count = 0
                return false
            }
            VerifyOutcome.UNKNOWN, VerifyOutcome.UNEXPECTED -> return false
            VerifyOutcome.FAILED, VerifyOutcome.DRIFTED -> {
                count = if (lastKey == key) count + 1 else 1
                lastKey = key
                return count >= limit
            }
        }
    }

    fun currentStreak(): Int = count
}
