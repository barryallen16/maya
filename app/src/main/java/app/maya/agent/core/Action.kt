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
        private val XML_ARTIFACT = Regex("</?(?:invoke|user|assistant|p|div|tool|end_header_id)>|<\\|[^>]+\\|>", RegexOption.IGNORE_CASE)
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
                        val text = parts.getOrNull(2)?.trim().orEmpty()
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
                "done" -> Done(trimmed.substringAfter(' ', "").trim())
                else -> null
            }
        }
    }
}
