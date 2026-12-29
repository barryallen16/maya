package app.maya.agent.core

sealed class Action {
    data class Tap(val elementId: Int) : Action()
    data class LongPress(val elementId: Int) : Action()
    data class Point(val x: Int, val y: Int) : Action()
    data class Type(val elementId: Int?, val text: String) : Action()
    data class Scroll(val direction: String, val elementId: Int? = null) : Action()
    data class Open(val appName: String) : Action()
    data class Ask(val question: String) : Action()
    data object Look : Action()
    data object Back : Action()
    data object Home : Action()
    data class Wait(val ms: Long) : Action()
    data class Done(val summary: String) : Action()

    companion object {
        private val XML_ARTIFACT = Regex("</?(?:invoke|user|assistant|p|div|tool|tool_call|arg_value|end_header_id)>|<\\|[^>]+\\|>", RegexOption.IGNORE_CASE)
        private val INLINE_NEXT_ACTION = Regex(
            "\\s+(?:(?:tap|longpress|type|scroll|wait)\\s+\\[?\\d+\\]?(?=\\s|$)|done\\s*(?:[:\\-]|(?:filled|stopped|typed|selected|created|opened|completed|sent|waiting)\\b))",
            RegexOption.IGNORE_CASE,
        )
        private val TRAILING_PROSE_DONE = Regex(
            "(?:^|[\\s.!])done\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )
        private val VALID_SCROLL_DIRS = setOf("up", "down", "left", "right", "forward", "backward")
        private val UNIT_WORDS = setOf(
            "min", "mins", "minute", "minutes", "sec", "secs", "second", "seconds",
            "hr", "hrs", "hour", "hours", "day", "days", "am", "pm", "rs", "rupees", "kg", "km",
        )

        private fun parseId(token: String?): Int? {
            return token?.trim('[', ']', '(', ')', ',', '.', '!', ':')?.toIntOrNull()
        }

        fun parse(line: String): Action? {
            val trimmed = line
                .substringBefore('|')
                .replace(XML_ARTIFACT, "")
                .trim()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split(Regex("\\s+"), limit = 3)
            val verb = parts[0].lowercase().trimEnd('.', '!', ',', ':')
            return when (verb) {
                "tap" -> parseId(parts.getOrNull(1))?.let { Tap(it) }
                "longpress" -> parseId(parts.getOrNull(1))?.let { LongPress(it) }
                "point" -> {
                    val x = parseId(parts.getOrNull(1)) ?: return null
                    val y = parseId(parts.getOrNull(2)) ?: return null
                    Point(x.coerceIn(0, 1000), y.coerceIn(0, 1000))
                }
                "type" -> {
                    val second = parts.getOrNull(1) ?: return null
                    val id = parseId(second)
                    if (id != null) {
                        val rawText = parts.getOrNull(2)?.trim().orEmpty()
                        val text = rawText.split(INLINE_NEXT_ACTION, limit = 2).first().trim()
                        if (text.isEmpty()) return null
                        val firstWord = text.substringBefore(' ').lowercase().trimEnd('.', ',', '!', '?')
                        if (!second.startsWith("[") && firstWord in UNIT_WORDS) {
                            Type(null, trimmed.substringAfter(' ').trim())
                        } else {
                            Type(id, text)
                        }
                    } else if (second.startsWith("#") || second.startsWith("[")) {
                        null
                    } else {
                        Type(null, trimmed.substringAfter(' ').trim())
                    }
                }
                "scroll" -> {
                    val second = parts.getOrNull(1) ?: return null
                    val id = parseId(second)
                    if (id != null) {
                        val dir = parts.getOrNull(2)?.lowercase() ?: return null
                        if (dir !in VALID_SCROLL_DIRS) null else Scroll(dir, id)
                    } else {
                        val dir = second.lowercase()
                        if (dir !in VALID_SCROLL_DIRS) null else Scroll(dir, null)
                    }
                }
                "open" -> trimmed.substringAfter(' ', "").trim().takeIf { it.isNotEmpty() }?.let { Open(it) }
                "ask" -> trimmed.substringAfter(' ', "").trim().takeIf { it.isNotEmpty() }?.let { Ask(it) }
                "look" -> Look
                "back" -> Back
                "home" -> Home
                "wait" -> Wait((parts.getOrNull(1)?.toLongOrNull() ?: 500L).coerceIn(100L, 5000L))
                "done" -> Done(trimmed.substringAfter(' ', "").trim().removeSurrounding("<", ">").trim())
                else -> {
                    val proseDone = TRAILING_PROSE_DONE.find(trimmed)?.groupValues?.getOrNull(1)
                        ?.trim()
                        ?.removeSurrounding("<", ">")
                        ?.trim()
                    if (!proseDone.isNullOrEmpty()) Done(proseDone) else null
                }
            }
        }
    }
}

object PostTapRules {
    const val ONEPLUS_CAMERA_PKG = "com.oneplus.camera"
    const val ONEPLUS_CAMERA_SHUTTER_ID = "com.oneplus.camera:id/primary_button_touch_receiver"

    val MUSIC_PACKAGES = setOf(
        DeepLinks.YOUTUBE_MUSIC_MORPHE,
        DeepLinks.YOUTUBE_MUSIC,
        DeepLinks.SPOTIFY,
    )

    val UTILITY_NON_SEARCH_APPS = setOf(
        "com.oneplus.calculator",
        "com.android.calculator2",
        "com.google.android.calculator",
        "com.oneplus.deskclock",
        "com.google.android.deskclock",
        "com.android.deskclock",
        ONEPLUS_CAMERA_PKG,
        "com.android.camera",
    )

    private val MUSIC_BLOCKED_VIEW_ID_SUFFIXES = listOf(
        ":id/player_page",
        ":id/mini_player_metadata",
        ":id/mini_player_play_pause_replay_button",
        ":id/mini_player_previous_button",
        ":id/mini_player_next_button",
        ":id/artist",
    )

    private val MUSIC_NON_TRACK_VIEW_ID_SUFFIXES = MUSIC_BLOCKED_VIEW_ID_SUFFIXES + listOf(
        ":id/search_edit_text",
        ":id/search_clear",
        ":id/toolbar_back_navigation",
        ":id/voice_search",
        ":id/sound_search",
    )

    private val MUSIC_CHROME_LABELS = setOf(
        "home", "search", "library", "action menu", "save to playlist",
        "download", "lyrics", "share", "back", "minimise", "minimize",
    )

    private val TRANSPORT_GOAL = Regex("\\b(pause|resume|next|previous|skip|stop|shuffle|repeat)\\b", RegexOption.IGNORE_CASE)
    private val PLAY_GOAL_STOP_WORDS = setOf(
        "play", "open", "search", "find", "first", "matching", "result", "results",
        "song", "songs", "music", "track", "video", "youtube", "spotify", "then",
        "strategy", "this", "that", "from", "with", "into", "showing", "already",
    )

    fun isCameraShutter(pkg: String, viewId: String?): Boolean =
        pkg == ONEPLUS_CAMERA_PKG && viewId == ONEPLUS_CAMERA_SHUTTER_ID

    fun isBlockedMusicChromeTap(pkg: String, viewId: String?, goal: String, playRequest: Boolean): Boolean {
        if (!playRequest || pkg !in MUSIC_PACKAGES || viewId.isNullOrBlank()) return false
        if (TRANSPORT_GOAL.containsMatchIn(goal)) return false
        val vid = viewId.lowercase()
        return MUSIC_BLOCKED_VIEW_ID_SUFFIXES.any { vid.endsWith(it) }
    }

    fun musicAlreadyPlayingSummary(
        pkg: String,
        viewId: String?,
        label: String,
        goal: String,
        playRequest: Boolean,
        miniPlayerLabels: List<String> = emptyList(),
    ): String? {
        if (!playRequest || pkg !in MUSIC_PACKAGES || viewId.isNullOrBlank()) return null
        val vid = viewId.lowercase()
        val isMiniChrome = vid.endsWith(":id/mini_player_metadata") ||
            vid.endsWith(":id/mini_player_play_pause_replay_button")
        if (!isMiniChrome) return null
        val allLabels = (listOf(label) + miniPlayerLabels).filter { it.isNotBlank() }
        val hasPause = allLabels.any { it.contains("pause", ignoreCase = true) }
        val hasPlayNotPause = !hasPause && allLabels.any {
            it.contains("play video", ignoreCase = true) || it.trim().equals("play", ignoreCase = true)
        }
        if (hasPlayNotPause) return null
        val goalTokens = ContactResolver.normalize(goal)
            .split(' ')
            .filter { it.length >= 4 && it !in PLAY_GOAL_STOP_WORDS }
        val matchingLabel = if (goalTokens.isNotEmpty()) {
            allLabels.firstOrNull { l ->
                val norm = ContactResolver.normalize(l)
                goalTokens.any { token -> norm.contains(token) }
            }
        } else {
            null
        }
        if (!hasPause && matchingLabel == null) return null
        val rawTitle = (matchingLabel ?: label).trim()
        val cleanTitle = rawTitle.takeIf { it.isNotEmpty() && !it.contains("pause", ignoreCase = true) }
        return if (cleanTitle != null) "Playing $cleanTitle" else "Playing"
    }

    fun musicAutoCompleteSummary(
        pkg: String,
        viewId: String?,
        label: String,
        goal: String,
        playRequest: Boolean,
        musicActiveAfterTap: Boolean,
        musicActiveBeforeTap: Boolean,
    ): String? {
        if (!playRequest || pkg !in MUSIC_PACKAGES || !musicActiveAfterTap) return null
        val vid = viewId?.lowercase().orEmpty()
        if (vid.isNotEmpty() && MUSIC_NON_TRACK_VIEW_ID_SUFFIXES.any { vid.endsWith(it) }) return null
        val clean = label.trim()
        if (clean.isEmpty() || clean.lowercase() in MUSIC_CHROME_LABELS) return null
        val startsWithPlay = clean.startsWith("play ", ignoreCase = true)
        val goalTokens = ContactResolver.normalize(goal)
            .split(' ')
            .filter { it.length >= 4 && it !in PLAY_GOAL_STOP_WORDS }
        val normLabel = ContactResolver.normalize(clean)
        val matchesGoal = goalTokens.any { token -> normLabel.contains(token) }
        val matched = when {
            startsWithPlay && (!musicActiveBeforeTap || matchesGoal) -> true
            matchesGoal && !musicActiveBeforeTap -> true
            else -> false
        }
        if (!matched) return null
        val title = clean.replace(Regex("^play\\s+", RegexOption.IGNORE_CASE), "").trim().ifEmpty { clean }
        return "Playing $title"
    }
}
