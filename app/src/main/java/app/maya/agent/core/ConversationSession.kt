package app.maya.agent.core

data class DialogueTurn(
    val role: String,
    val text: String,
)

class ConversationSession(
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val maxTurns: Int = DEFAULT_MAX_TURNS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val turns = ArrayDeque<DialogueTurn>()
    private var lastActivityMs: Long = 0L

    @Volatile
    var turnEpoch: Long = 0L
        private set

    var activeApp: String? = null
        private set

    var activeContact: String? = null
        private set

    var activeDraft: String? = null
        private set

    var lastOutcome: String? = null
        private set

    var clarifyCount: Int = 0
        private set

    @Synchronized
    fun bumpEpoch(): Long {
        turnEpoch += 1L
        return turnEpoch
    }

    @Synchronized
    fun isCurrentEpoch(epoch: Long): Boolean = turnEpoch == epoch

    @Synchronized
    fun expireIfIdle(): Boolean {
        if (lastActivityMs == 0L) return false
        if (clockMs() - lastActivityMs <= idleTimeoutMs) return false
        clear()
        return true
    }

    @Synchronized
    fun recordUser(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        expireIfIdle()
        appendTurn(USER, clean)
    }

    @Synchronized
    fun recordMaya(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        expireIfIdle()
        val last = turns.lastOrNull()
        if (last != null && last.role == MAYA && last.text == clean.take(MAX_TURN_CHARS)) return
        appendTurn(MAYA, clean)
    }

    @Synchronized
    fun clearTaskContext() {
        activeApp = null
        activeContact = null
        activeDraft = null
        clarifyCount = 0
        lastActivityMs = clockMs()
    }

    @Synchronized
    fun resetAll() = clear()

    @Synchronized
    fun updateContext(
        app: String? = activeApp,
        contact: String? = activeContact,
        draft: String? = activeDraft,
        outcome: String? = lastOutcome,
    ) {
        expireIfIdle()
        activeApp = app?.trim()?.takeIf { it.isNotEmpty() }
        activeContact = contact?.trim()?.takeIf { it.isNotEmpty() }
        activeDraft = draft?.trim()?.takeIf { it.isNotEmpty() }
        lastOutcome = outcome?.trim()?.takeIf { it.isNotEmpty() }
        lastActivityMs = clockMs()
    }

    @Synchronized
    fun resetClarify() {
        clarifyCount = 0
    }

    @Synchronized
    fun remainingClarify(maxTurns: Int = DEFAULT_MAX_CLARIFY_TURNS): Int {
        expireIfIdle()
        return (maxTurns - clarifyCount).coerceAtLeast(0)
    }

    @Synchronized
    fun nextClarify(maxTurns: Int = DEFAULT_MAX_CLARIFY_TURNS): Boolean {
        expireIfIdle()
        if (clarifyCount >= maxTurns) return false
        clarifyCount += 1
        lastActivityMs = clockMs()
        return true
    }

    @Synchronized
    fun recentTurns(): List<DialogueTurn> {
        expireIfIdle()
        return turns.toList()
    }

    @Synchronized
    fun previousCommand(): String? {
        expireIfIdle()
        return turns.filter { it.role == USER }.dropLast(1).lastOrNull()?.text
    }

    private fun clear() {
        turns.clear()
        activeApp = null
        activeContact = null
        activeDraft = null
        lastOutcome = null
        clarifyCount = 0
        lastActivityMs = 0L
    }

    private fun appendTurn(role: String, text: String) {
        turns.addLast(DialogueTurn(role, text.take(MAX_TURN_CHARS)))
        while (turns.size > maxTurns) turns.removeFirst()
        lastActivityMs = clockMs()
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS = 90_000L
        const val DEFAULT_MAX_TURNS = 10
        const val DEFAULT_MAX_CLARIFY_TURNS = 2
        const val USER = "user"
        const val MAYA = "maya"
        private const val MAX_TURN_CHARS = 180
    }
}
