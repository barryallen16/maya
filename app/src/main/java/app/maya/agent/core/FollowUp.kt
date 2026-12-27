package app.maya.agent.core

/**
 * Rules for the short listening window after a finished task, when the next command needs no
 * wake word. The window opens after a spoken command that finished, and a command heard in it may
 * not open another one, so background talk can never keep the microphone open turn after turn.
 */
object FollowUp {
    /** How many windows may follow one another: the command heard in a window opens none. */
    const val MAX_CHAINED = 1

    /** A window may open after [status] when the command was spoken and [depth] windows came before it. */
    fun mayOpenWindow(status: String, spoken: Boolean, depth: Int): Boolean =
        status == "done" && spoken && depth < MAX_CHAINED

    /**
     * A follow-up must be a real command: not silence, a cancel word, a stray yes/no, or a closing
     * word such as "thanks" or "okay", which ends the window without a model call.
     */
    fun isCommand(text: String): Boolean {
        val clean = text.trim()
        if (!AppMatcher.isUsableCommand(clean) || ConversationFlow.isCancelOrStop(clean)) return false
        val normalized = clean.lowercase().trimEnd('.', '!', '?', ',').replace(Regex("\\s+"), " ").trim()
        if (normalized in CLOSING_WORDS) return false
        val words = clean.split(Regex("\\s+")).count { word -> word.any { it.isLetter() } }
        return !(words <= 2 && VoiceConfirm.parse(clean) != VoiceReply.UNKNOWN)
    }

    private val CLOSING_WORDS = setOf(
        "ok", "okay", "ok thanks", "okay thanks", "thanks", "thank you", "thank you maya", "thanks maya", "never mind",
        "nothing", "nothing else", "that's all", "thats all", "done", "got it", "fine", "good", "super", "nandri",
        "romba nandri", "pothum", "podhum", "seri", "sari", "shukriya", "dhanyavaad", "dhanyavad", "bas", "theek hai",
    )
}
