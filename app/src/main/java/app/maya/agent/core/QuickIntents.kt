package app.maya.agent.core

sealed class QuickCommand {
    data class SetTimer(val seconds: Int, val label: String = "Maya timer") : QuickCommand()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "Maya alarm") : QuickCommand()
    data class OpenSettings(val action: String, val summary: String) : QuickCommand()
    data class Ask(val question: String) : QuickCommand()
}

object QuickIntents {
    private val MULTI_STEP_REGEX = Regex("\\b(and|then|connect|turn|toggle|enable|disable|tap|scroll|type)\\b", RegexOption.IGNORE_CASE)
    private val CONJUNCTION_REGEX = Regex("\\b(and|then|also|after that)\\b", RegexOption.IGNORE_CASE)
    private const val DURATION_UNITS = "seconds|second|secs|sec|minutes|minute|mins|min|hours|hour|hrs|hr|s|m|h"
    private val RELATIVE_ALARM_REGEX = Regex("\\balarm\\b.*?\\bin\\s+\\d+(?:\\.\\d+)?\\s*(?:${DURATION_UNITS})\\b", RegexOption.IGNORE_CASE)
    private val TIMER_WORD_REGEX = Regex("\\btimer\\b", RegexOption.IGNORE_CASE)
    private val DURATION_PAIR_REGEX = Regex("(\\d+(?:\\.\\d+)?)\\s*(${DURATION_UNITS})\\b", RegexOption.IGNORE_CASE)
    private val ALARM_REGEX = Regex("alarm.*?(\\d{1,2})(?:[:.](\\d{2})| (\\d{2}))?\\s*(?:([ap])\\.?m\\.?)?", RegexOption.IGNORE_CASE)
    private val SETTINGS_REGEX = Regex("^(open |go to |show )?(the )?(wifi|wi-fi|bluetooth|display|brightness)( settings)?$", RegexOption.IGNORE_CASE)

    fun match(raw: String): QuickCommand? {
        val text = raw.trim().lowercase().replace(Regex("[.,!?]+$"), "")
        if (text.isEmpty()) return null
        if (CONJUNCTION_REGEX.containsMatchIn(text)) return null

        if (RELATIVE_ALARM_REGEX.containsMatchIn(text)) {
            return QuickCommand.Ask("Do you want a timer or an alarm?")
        }

        if (TIMER_WORD_REGEX.containsMatchIn(text)) {
            var totalSeconds = 0.0
            DURATION_PAIR_REGEX.findAll(text).forEach { m ->
                val value = m.groupValues[1].toDoubleOrNull() ?: return@forEach
                val unit = m.groupValues[2].lowercase()
                totalSeconds += when {
                    unit.startsWith("h") -> value * 3600
                    unit.startsWith("m") -> value * 60
                    else -> value
                }
            }
            val seconds = Math.round(totalSeconds).toInt()
            if (seconds in 1..86400) return QuickCommand.SetTimer(seconds)
        }

        if (text.contains("alarm")) {
            ALARM_REGEX.find(text)?.let { m ->
                var hour = m.groupValues[1].toIntOrNull() ?: return@let
                val minute = (m.groupValues[2].ifEmpty { m.groupValues[3] }).toIntOrNull() ?: 0
                val meridiem = m.groupValues[4].lowercase()
                if (meridiem == "p" && hour in 1..11) hour += 12
                if (meridiem == "a" && hour == 12) hour = 0
                if (hour in 0..23 && minute in 0..59) return QuickCommand.SetAlarm(hour, minute)
            }
        }

        if (MULTI_STEP_REGEX.containsMatchIn(text)) return null
        if (SETTINGS_REGEX.matches(text)) {
            return when {
                text.contains("wifi") || text.contains("wi-fi") ->
                    QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings")
                text.contains("bluetooth") ->
                    QuickCommand.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Opened Bluetooth settings")
                else ->
                    QuickCommand.OpenSettings("android.settings.DISPLAY_SETTINGS", "Opened Display settings")
            }
        }
        return if (text == "settings" || text == "open settings" || text == "go to settings") {
            QuickCommand.OpenSettings("android.settings.SETTINGS", "Opened Settings")
        } else {
            null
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
    private val ACK_DENY_PHRASES = setOf(
        "stop", "cancel", "no", "wait", "okay", "ok", "thanks", "thank you",
        "never mind", "nothing", "done", "got it", "yes", "yes please",
    )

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
        pickMentionedApp(text, usable.filter { it.label.trim().lowercase() in GENERIC_LABELS })?.let { return it }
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
        return null
    }

    fun isUsableCommand(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.isEmpty()) return false
        val normalized = clean.lowercase().trimEnd('.', '!', '?', ',').trim()
        if (normalized in ACK_DENY_PHRASES) return false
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
