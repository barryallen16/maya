package app.maya.agent.core

object FollowUp {
    const val MAX_CHAINED = 1

    fun mayOpenWindow(status: String, spoken: Boolean, depth: Int): Boolean =
        status == "done" && spoken && depth < MAX_CHAINED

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
