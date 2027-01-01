package app.maya.agent.core

object MediaHandoff {
    private val PLAYBACK_MEDIA_ACTIONS = setOf("play", "next", "previous")
    private val MEDIA_PATHS = setOf("quick", "agent", "plan")
    private val QUICK_PLAYBACK_SUMMARIES = setOf(
        "play பண்றேன்",
        "அடுத்த பாட்டு",
        "முந்தைய பாட்டு",
        "next song",
        "previous song",
        "play कर रहे हैं",
        "अगला गाना",
        "पिछला गाना",
    )
    private val PLAY_START_REGEX = Regex("^(?:now\\s+)?playing(?:\\s+.+)?$", RegexOption.IGNORE_CASE)

    fun isPlaybackMediaAction(command: QuickCommand?): Boolean =
        command is QuickCommand.Media && command.action.trim().lowercase() in PLAYBACK_MEDIA_ACTIONS

    fun shouldSilenceOutcome(path: String, status: String, summary: String): Boolean {
        if (status != "done" || path !in MEDIA_PATHS) return false
        val trimmed = summary.trim()
        if (trimmed.isEmpty() || trimmed.endsWith("?")) return false
        val normalized = trimmed.trimEnd('.', '!', '।').trim().lowercase()
        if (normalized.isEmpty()) return false
        return normalized in QUICK_PLAYBACK_SUMMARIES || PLAY_START_REGEX.matches(normalized)
    }
}
