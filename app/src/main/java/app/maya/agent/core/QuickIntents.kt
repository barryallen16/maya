package app.maya.agent.core

sealed class QuickCommand {
    data class SetTimer(val seconds: Int, val label: String = "Maya timer") : QuickCommand()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "Maya alarm") : QuickCommand()
    data class OpenSettings(val action: String, val summary: String) : QuickCommand()
}

object QuickIntents {
    private val BLOCK_QUICK_REGEX = Regex(
        "\\b(cancel|delete|remove|stop|turn off|off|message|msg|text|whatsapp|tell|ask|search|play|watch|video|youtube|read|reply|and|then|connect|turn|toggle|enable|disable|tap|scroll|type)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val DURATION_PART_REGEX = Regex("(\\d+)\\s*(h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)\\b", RegexOption.IGNORE_CASE)
    private val ALARM_REGEX = Regex("^(?:set|put|add|make|create|wake me up with)?\\s*(?:an?|me an?)?\\s*alarm\\s+(?:for|at)\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?$|^alarm\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?$", RegexOption.IGNORE_CASE)
    private val WIFI_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?wi-?fi(?:\\s+settings)?$", RegexOption.IGNORE_CASE)
    private val BT_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?bluetooth(?:\\s+settings)?$", RegexOption.IGNORE_CASE)
    private val DISPLAY_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?(?:display|brightness)(?:\\s+settings)?$", RegexOption.IGNORE_CASE)

    fun needsIndicTranslation(text: String): Boolean = text.any { it in '\u0900'..'\u0DFF' }

    fun match(raw: String): QuickCommand? {
        val text = raw.trim().lowercase().replace(Regex("[.,!?]+$"), "").replace(Regex("\\s+"), " ")
        if (text.isEmpty() || BLOCK_QUICK_REGEX.containsMatchIn(text)) return null

        if (text.contains("timer") && !text.contains(" in ")) {
            val parts = DURATION_PART_REGEX.findAll(text).toList()
            val stripped = text
                .replace(DURATION_PART_REGEX, "")
                .replace(Regex("\\b(set|start|put|make|add|create|a|an|me|the|for|timer|please)\\b"), "")
                .trim()
            if (parts.isNotEmpty() && stripped.isEmpty()) {
                val totalSeconds = parts.sumOf { m ->
                    val count = m.groupValues[1].toIntOrNull() ?: 0
                    val unit = m.groupValues[2].lowercase()
                    when {
                        unit.startsWith("h") -> count * 3600
                        unit.startsWith("m") -> count * 60
                        else -> count
                    }
                }
                if (totalSeconds in 1..86400) return QuickCommand.SetTimer(totalSeconds)
            }
        }

        ALARM_REGEX.find(text)?.let { m ->
            var hour = (m.groupValues[1].ifEmpty { m.groupValues[4] }).toIntOrNull() ?: return@let
            val minute = (m.groupValues[2].ifEmpty { m.groupValues[5] }).toIntOrNull() ?: 0
            val meridiem = (m.groupValues[3].ifEmpty { m.groupValues[6] }).lowercase()
            if (meridiem == "pm" && hour in 1..11) hour += 12
            if (meridiem == "am" && hour == 12) hour = 0
            if (hour in 0..23 && minute in 0..59) return QuickCommand.SetAlarm(hour, minute)
        }

        return when {
            WIFI_REGEX.matches(text) ->
                QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings")
            BT_REGEX.matches(text) ->
                QuickCommand.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Opened Bluetooth settings")
            DISPLAY_REGEX.matches(text) ->
                QuickCommand.OpenSettings("android.settings.DISPLAY_SETTINGS", "Opened Display settings")
            text == "settings" || text == "open settings" || text == "go to settings" ->
                QuickCommand.OpenSettings("android.settings.SETTINGS", "Opened Settings")
            else -> null
        }
    }
}

data class AppEntry(
    val label: String,
    val packageName: String,
    val activityName: String = "",
)

object AppMatcher {
    private val GENERIC_LABELS = setOf("phone", "contacts", "camera", "notes", "files")
    private val WHATSAPP_TRIGGERS = listOf("message", "messages", "msg", "ping")

    fun findTargetApp(
        goal: String,
        apps: List<AppEntry>,
        trustedContacts: Set<String> = emptySet(),
    ): AppEntry? {
        val text = goal.trim().lowercase()
        if (text.isEmpty() || apps.isEmpty()) return null
        val usable = apps.filter { it.label.trim().length >= 3 && !it.label.trim().equals("maya", ignoreCase = true) }
        pickMentionedApp(text, usable.filter { app ->
            val label = app.label.trim().lowercase()
            label !in GENERIC_LABELS && label != "messages"
        })?.let { return it }
        if (containsWholeWord(text, "sms") || text.contains("open messages") || text.contains("messages app")) {
            return apps.firstOrNull {
                it.label.trim().equals("messages", ignoreCase = true) || it.packageName == "com.android.mms"
            }
        }
        val mentionsTrustedContact = trustedContacts.any { contact ->
            val clean = contact.trim().lowercase()
            clean.length >= 3 && containsWholeWord(text, clean)
        } && !containsWholeWord(text, "call") && !containsWholeWord(text, "dial") &&
            !containsWholeWord(text, "email") && !containsWholeWord(text, "mail") &&
            !containsWholeWord(text, "gmail")
        if (WHATSAPP_TRIGGERS.any { containsWholeWord(text, it) } || mentionsTrustedContact) {
            return apps.firstOrNull {
                it.packageName == "com.whatsapp" || it.label.trim().equals("whatsapp", ignoreCase = true)
            }
        }
        pickMentionedApp(text, usable.filter { it.label.trim().lowercase() in GENERIC_LABELS })?.let { return it }
        return null
    }

    fun isUsableCommand(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        if (QuickIntents.match(clean) != null) return true
        val letters = clean.count { it.isLetter() }
        val words = clean.split(Regex("\\s+")).count { word -> word.any { it.isLetter() } }
        return letters >= 4 && (words >= 2 || letters >= 5)
    }

    private fun pickMentionedApp(text: String, apps: List<AppEntry>): AppEntry? {
        val mentions = apps.mapNotNull { app ->
            val label = app.label.trim().lowercase()
            val mention = Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(label)}(?=[^\\p{L}\\p{N}]|$)", RegexOption.IGNORE_CASE)
                .find(text) ?: return@mapNotNull null
            val preferred = Regex("\\b(open|on|in|using)\\s+${Regex.escape(label)}(?=[^\\p{L}\\p{N}]|$)", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
            AppMention(app, preferred, mention.range.first)
        }
        return mentions.minWithOrNull(
            compareByDescending<AppMention> { it.preferred }
                .thenBy { it.mentionIndex }
                .thenByDescending { it.app.label.trim().length },
        )?.app
    }

    private data class AppMention(val app: AppEntry, val preferred: Boolean, val mentionIndex: Int)

    private fun containsWholeWord(haystack: String, word: String): Boolean {
        val pattern = "(^|[^\\p{L}\\p{N}])${Regex.escape(word)}([^\\p{L}\\p{N}]|\$)"
        return Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(haystack)
    }
}
