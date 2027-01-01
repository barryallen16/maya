package app.maya.agent.core

sealed class QuickCommand {
    data class SetTimer(val seconds: Int, val label: String = "Maya timer") : QuickCommand()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "Maya alarm") : QuickCommand()
    data class SetAlarmIn(val seconds: Int, val label: String = "Maya alarm") : QuickCommand()
    data class SnoozeAlarm(val minutes: Int? = null) : QuickCommand()
    data object DismissAlarm : QuickCommand()
    data object DismissTimer : QuickCommand()
    data object ShowAlarms : QuickCommand()
    data object ShowTimers : QuickCommand()
    data class OpenSettings(val action: String, val summary: String) : QuickCommand()
    data class TellTime(val date: Boolean) : QuickCommand()
    data class Media(val action: String) : QuickCommand()
    data class Volume(val direction: String, val percent: Int? = null) : QuickCommand()
    data class Torch(val on: Boolean) : QuickCommand()
    data class Navigate(val place: String) : QuickCommand()
    data class Answer(val text: String) : QuickCommand()
}

object QuickIntents {
    private val BLOCK_QUICK_REGEX = Regex(
        "\\b(cancel|delete|remove|stop|snooze|dismiss|change|edit|move|turn off|off|message|msg|text|whatsapp|tell|ask|search|play|watch|video|youtube|read|reply|and|then|also|after that|connect|turn|toggle|enable|disable|tap|scroll|type)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val DURATION_PART_REGEX = Regex("(\\d+(?:\\.\\d+)?)(?:-|\\s*)(h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)\\b", RegexOption.IGNORE_CASE)
    private val ALARM_REGEX = Regex("^(?:set|put|add|make|create|wake me up with)?\\s*(?:an?|me an?)?\\s*alarm\\s+(?:for|at)\\s+(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(am|pm)?$|^alarm\\s+(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(am|pm)?$", RegexOption.IGNORE_CASE)
    private val WAKE_AT_REGEX = Regex("^wake me(?: up)?\\s+at\\s+(\\d{1,2})(?:[:. ](\\d{2}))?\\s*(am|pm)?$()()()", RegexOption.IGNORE_CASE)
    private val SNOOZE_REGEX = Regex(
        "^(?:snooze(?:\\s+(?:the\\s+)?alarm)?(?:\\s+(?:for\\s+)?(.+))?|alarm(?:-?(?:a|ah|ai))?\\s+snooze(?:\\s+(?:pannu|pannunga|karo|kar do))?(?:\\s+(.+))?)$",
        RegexOption.IGNORE_CASE,
    )
    private val MORE_MINUTES_REGEX = Regex(
        "^(?:(?:give\\s+me|let\\s+me\\s+sleep|sleep)\\s+)?(.+?\\bmore\\s+(?:s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours))$",
        RegexOption.IGNORE_CASE,
    )
    private val DISMISS_ALARM_REGEX = Regex(
        "^(?:(?:dismiss|stop|cancel|turn\\s+off|switch\\s+off|off|silence)\\s+(?:the\\s+|my\\s+)?alarm|alarm(?:-?(?:a|ah|ai))?\\s+(?:dismiss|stop|cancel|off|nippattu|niruthu|band)(?:\\s+(?:pannu|pannunga|karo|kar do))?)$",
        RegexOption.IGNORE_CASE,
    )
    private val DISMISS_TIMER_REGEX = Regex(
        "^(?:(?:dismiss|stop|cancel|turn\\s+off|switch\\s+off|off|silence)\\s+(?:the\\s+|my\\s+)?timer|timer(?:-?(?:a|ah|ai))?\\s+(?:dismiss|stop|cancel|off|nippattu|niruthu|band)(?:\\s+(?:pannu|pannunga|karo|kar do))?)$",
        RegexOption.IGNORE_CASE,
    )
    private val SHOW_ALARMS_REGEX = Regex(
        "^(?:show|open|list|check|view)\\s+(?:all\\s+|my\\s+|the\\s+)?(?:clock\\s+)?alarms?$|^my\\s+alarms?$|^alarms?(?:\\s+(?:open|kaattu|kaatu|show)(?:\\s+(?:pannu|pannunga|karo))?)?$",
        RegexOption.IGNORE_CASE,
    )
    private val SHOW_TIMERS_REGEX = Regex(
        "^(?:show|open|list|check|view)\\s+(?:all\\s+|my\\s+|the\\s+)?(?:clock\\s+)?timers?$|^my\\s+timers?$|^timers?(?:\\s+(?:open|kaattu|kaatu|show)(?:\\s+(?:pannu|pannunga|karo))?)?$",
        RegexOption.IGNORE_CASE,
    )
    private val RELATIVE_ALARM_REGEX = Regex("^(?:(?:set|put|add|make|create)\\s+)?(?:an?\\s+|me\\s+an?\\s+)?alarm\\s+(?:in|after|for)\\s+(.+)$|^wake me(?: up)?\\s+(?:in|after)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val RELATIVE_ALARM_TA_REGEX = Regex("^(\\d+(?:\\.\\d+)?\\s*(?:h|hr|hrs|hour|hours|m|min|mins|minute|minutes|nimisham|nimishathula|nimidham|mani\\s*nerathula))\\s*(?:la|kku|ku|apram|appuram)?\\s*(?:alarm)(?:\\s+(?:vai|podu|set\\s+pannu|pannu))?$", RegexOption.IGNORE_CASE)
    private val TIME_QUESTION = Regex(
        "^(?:(?:what(?:'s| is) the |what )?time(?: is it| now| please| enna| ennachu| evlo| aachu| kya (?:hai|hua))?" +
            "|(?:can you )?(?:tell me |say )(?:the )?(?:time|current time)(?: now)?|(?:the )?current time" +
            "|(?:ippo |ipo |ippa )?(?:mani|time) (?:enna|evlo|ennachu|aachu|enna aachu)|(?:ippo |ipo )?enna (?:time|mani)(?: aachu)?" +
            "|kya time hai|time kya hai|kitne baje(?: hai| hain)?)$",
    )
    private val DATE_QUESTION = Regex(
        "^(?:what(?:'s| is) (?:the |today's )?(?:date|day)(?: today)?|what(?:'s| is) today(?:'s date)?|today'?s date|what day is (?:it|today)" +
            "|(?:can you )?tell me (?:the |today's )?date|(?:today |innaikku |inniki |inaiku |indha )?(?:date|thethi|kizhamai) (?:enna|ennachu)" +
            "|(?:innaikku|inniki|inaiku) enna (?:date|kizhamai|naal|thethi)|aaj (?:kya date hai|kaunsa din hai|kya din hai))$",
    )
    private val MEDIA_PATTERNS = listOf(
        "next" to Regex("^(?:play )?(?:the )?(?:next|adutha|aduththa)(?: song| track| paatu| video)?(?: podu| play pannu| pannu| please)?$|^skip(?: this)?(?: song| track)?$"),
        "previous" to Regex("^(?:play )?(?:the )?(?:previous|prev|munthaiya|mundhina|pazhaya)(?: song| track| paatu| video)(?: podu| play pannu| pannu)?$|^previous$|^go back to (?:the )?previous song$"),
        "pause" to Regex("^(?:pause|nippattu|niruthu)(?: the)?(?: song| music| video| paatu)?(?: pannu)?$|^(?:song|music|video|paatu)(?:-?a|-?va)? (?:pause pannu|nippattu|niruthu)$"),
        "play" to Regex("^(?:play|resume|continue)(?: the)?(?: song| music| video)?(?: pannu)?$|^(?:song|music|paatu)(?:-?a|-?va)? (?:play|resume) pannu$"),
    )
    private val VOLUME_UP = Regex("^(?:turn |increase (?:the )?|raise (?:the )?)?(?:volume|sound)(?: up| increase| adhigam pannu| athigama vai| koottu| kootu| jaasthi pannu| konjam adhigam pannu)$|^increase (?:the )?(?:volume|sound)$")
    private val VOLUME_DOWN = Regex("^(?:turn |decrease (?:the )?|lower (?:the )?|reduce (?:the )?)?(?:volume|sound)(?: down| decrease| kammi pannu| korai| koraichu vai| konjam kammi pannu)$|^(?:decrease|lower|reduce) (?:the )?(?:volume|sound)$")
    private val VOLUME_MUTE = Regex("^(?:mute|mute (?:the )?(?:phone|sound|volume)|(?:volume|sound) mute pannu|mute pannu)$")
    private val VOLUME_UNMUTE = Regex("^(?:unmute|unmute (?:the )?(?:phone|sound|volume)|unmute pannu)$")
    private val VOLUME_MAX = Regex("^(?:full volume(?: vai| podu)?|max(?:imum)? volume|volume (?:full|max)(?: pannu| vai)?)$")
    private val VOLUME_PERCENT = Regex("^(?:set |turn |put |reduce |lower |decrease |increase |raise |bring |make )?(?:my |the )?(?:media )?(?:volume|sound)(?: (?:up|down|level))?(?: (?:to|at))? (\\d{1,3})\\s*(?:%|percent|per cent)?(?: vai| pannu| podu)?$|^(\\d{1,3})\\s*(?:%|percent|per cent) (?:media )?(?:volume|sound)(?: vai| pannu| podu)?$")
    private val VOLUME_HALF = Regex("^(?:set |turn |put |reduce |lower )?(?:my |the )?(?:media )?(?:volume|sound)(?: (?:up|down))?(?: to)? half(?: vai| pannu)?$|^half (?:media )?(?:volume|sound)$")
    private val TORCH = Regex("^(?:turn |switch )?(?:the )?(torch|flash ?light|flash|light)(?:-?a)? (on|off)(?: pannu| panni vidu| please)?$|^(?:turn |switch )(on|off) (?:the )?(torch|flash ?light|flash)$")
    private val NAVIGATE = Regex("^(?:navigate|directions?|route|show (?:me )?the way|take me|show route) to (.+)$|^(.+?)\\s*-?\\s*(?:ku|kku|ukku|ikku) (?:vazhi|route|direction|way|map)(?: kaattu| kaatu| sollu| podu| kaami)?$")
    private val ARITHMETIC = Regex("^(?:what is |what's |how much is |calculate )?(-?\\d+(?:\\.\\d+)?) ?(plus|\\+|minus|-|into|times|x|\\*|multiplied by|divided by|by|/) ?(-?\\d+(?:\\.\\d+)?)(?: evlo| enna| how much| equals| =)?$")
    private val MERIDIEM_REGEX = Regex("(?:(?<=\\d)|\\b)([ap])\\.?\\s?m\\b\\.?", RegexOption.IGNORE_CASE)
    private const val SETTINGS_OPEN_TAIL = "(?:\\s+(?:open|kaattu|kaatu|show)(?:\\s+(?:pannu|panni|pannunga|karo|kar do|பண்ணு|பண்ணுங்க))?)?"
    private val WIFI_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?wi-?fi(?:\\s+settings)?$SETTINGS_OPEN_TAIL$", RegexOption.IGNORE_CASE)
    private val BT_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?bluetooth(?:\\s+settings)?$SETTINGS_OPEN_TAIL$", RegexOption.IGNORE_CASE)
    private val DISPLAY_REGEX = Regex("^(?:open|show|go to)?\\s*(?:the\\s+)?(?:display|brightness)(?:\\s+settings)?$SETTINGS_OPEN_TAIL$", RegexOption.IGNORE_CASE)

    private fun arithmetic(m: MatchResult): QuickCommand? {
        val a = m.groupValues[1].toDoubleOrNull() ?: return null
        val b = m.groupValues[3].toDoubleOrNull() ?: return null
        val (word, value) = when (m.groupValues[2]) {
            "plus", "+" -> "plus" to a + b
            "minus", "-" -> "minus" to a - b
            "into", "times", "x", "*", "multiplied by" -> "into" to a * b
            else -> if (b == 0.0) return null else "divided by" to a / b
        }
        val shown = if (value == Math.rint(value) && kotlin.math.abs(value) < 1e12) value.toLong().toString()
        else "%.2f".format(java.util.Locale.US, value).trimEnd('0').trimEnd('.')
        fun n(x: Double) = if (x == Math.rint(x)) x.toLong().toString() else x.toString()
        return QuickCommand.Answer("${n(a)} $word ${n(b)}, விடை $shown.")
    }

    private fun durationSeconds(text: String): Int? {
        val parts = DURATION_PART_REGEX.findAll(text).toList()
        if (parts.isEmpty()) return null
        val total = parts.sumOf { m ->
            val count = m.groupValues[1].toDoubleOrNull() ?: 0.0
            val unit = m.groupValues[2].lowercase()
            when {
                unit.startsWith("h") -> count * 3600
                unit.startsWith("m") -> count * 60
                else -> count
            }
        }
        return kotlin.math.round(total).toInt()
    }

    fun needsIndicTranslation(text: String): Boolean = text.any { it in '\u0900'..'\u0DFF' }

    fun match(raw: String): QuickCommand? {
        val text = raw.trim().lowercase()
            .replace(Regex("^(?:hey |hi |ok |okay )?maya[,.!]?\\s*"), "")
            .replace(Regex("\\bplease\\b"), " ")
            .replace(MERIDIEM_REGEX) { "${it.groupValues[1].lowercase()}m" }
            .replace(Regex("[,!?]+"), " ")
            .replace(Regex("\\.+\\s*$"), "")
            .replace(Regex("\\bhalf an hour\\b|\\bhalf hour\\b"), "30 minutes")
            .replace(Regex("\\ban hour\\b"), "1 hour")
            .replace(Regex("\\ba minute\\b"), "1 minute")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isEmpty()) return null
        val question = text.removeSuffix(" maya").trim()
        if (TIME_QUESTION.matches(question)) return QuickCommand.TellTime(date = false)
        if (DATE_QUESTION.matches(question)) return QuickCommand.TellTime(date = true)
        MEDIA_PATTERNS.firstOrNull { it.second.matches(question) }?.let { return QuickCommand.Media(it.first) }
        when {
            VOLUME_UP.matches(question) -> return QuickCommand.Volume("up")
            VOLUME_DOWN.matches(question) -> return QuickCommand.Volume("down")
            VOLUME_MUTE.matches(question) -> return QuickCommand.Volume("mute")
            VOLUME_UNMUTE.matches(question) -> return QuickCommand.Volume("unmute")
            VOLUME_MAX.matches(question) -> return QuickCommand.Volume("max")
            VOLUME_HALF.matches(question) -> return QuickCommand.Volume("set", 50)
        }
        VOLUME_PERCENT.matchEntire(question)?.let { m ->
            val pct = (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull()
            if (pct != null && pct in 0..100) return QuickCommand.Volume("set", pct)
        }
        TORCH.matchEntire(question)?.let { m ->
            val state = m.groupValues[2].ifEmpty { m.groupValues[3] }
            return QuickCommand.Torch(state == "on")
        }
        ARITHMETIC.matchEntire(question)?.let { m -> arithmetic(m)?.let { return it } }
        NAVIGATE.matchEntire(question)?.let { m ->
            val place = m.groupValues[1].ifEmpty { m.groupValues[2] }.trim().removePrefix("the ").trim()
            if (place.length in 2..80 && !BLOCK_QUICK_REGEX.containsMatchIn(place)) return QuickCommand.Navigate(place)
        }
        SNOOZE_REGEX.matchEntire(question)?.let { m ->
            val rawSpan = m.groupValues[1].ifEmpty { m.groupValues[2] }.trim()
            if (rawSpan.isEmpty()) return QuickCommand.SnoozeAlarm(null)
            val span = rawSpan.replace(Regex("\\bmore\\s+"), "")
            val rest = span.replace(DURATION_PART_REGEX, "").replace(Regex("\\b(and|from now|for)\\b"), "").trim()
            val seconds = durationSeconds(span)
            if (seconds != null && rest.isEmpty() && seconds in 60..3600) {
                return QuickCommand.SnoozeAlarm((seconds / 60).coerceIn(1, 60))
            }
        }
        MORE_MINUTES_REGEX.matchEntire(question)?.let { m ->
            val span = m.groupValues[1].replace(Regex("\\bmore\\s+"), "")
            val rest = span.replace(DURATION_PART_REGEX, "").replace(Regex("\\b(and|from now|for)\\b"), "").trim()
            val seconds = durationSeconds(span)
            if (seconds != null && rest.isEmpty() && seconds in 1..86400) {
                return QuickCommand.SetTimer(seconds, label = "Wake up")
            }
        }
        if (DISMISS_ALARM_REGEX.matches(question) && !question.contains(" and ") && !question.contains(" then ")) {
            return QuickCommand.DismissAlarm
        }
        if (DISMISS_TIMER_REGEX.matches(question) && !question.contains(" and ") && !question.contains(" then ")) {
            return QuickCommand.DismissTimer
        }
        if (SHOW_ALARMS_REGEX.matches(question)) return QuickCommand.ShowAlarms
        if (SHOW_TIMERS_REGEX.matches(question)) return QuickCommand.ShowTimers
        if (BLOCK_QUICK_REGEX.containsMatchIn(text)) return null

        if (text.contains("timer") && !text.contains(" in ")) {
            val stripped = text
                .replace(DURATION_PART_REGEX, "")
                .replace(Regex("\\b(set|start|put|make|add|create|a|an|me|the|for|of|timer|please)\\b"), "")
                .trim()
            val totalSeconds = durationSeconds(text)
            if (totalSeconds != null && stripped.isEmpty() && totalSeconds in 1..86400) return QuickCommand.SetTimer(totalSeconds)
        }

        RELATIVE_ALARM_REGEX.find(text)?.let { m ->
            val span = m.groupValues[1].ifEmpty { m.groupValues[2] }.replace(Regex("\\bmore\\s+"), "")
            val rest = span.replace(DURATION_PART_REGEX, "").replace(Regex("\\b(and|from now)\\b"), "").trim()
            val seconds = durationSeconds(span)
            if (seconds != null && rest.isEmpty() && seconds in 60..86400) return QuickCommand.SetAlarmIn(seconds)
        }

        RELATIVE_ALARM_TA_REGEX.find(text)?.let { m ->
            val normalized = m.groupValues[1].replace(Regex("nimisham|nimishathula|nimidham"), "min").replace(Regex("mani\\s*nerathula"), "hour")
            val seconds = durationSeconds(normalized)
            if (seconds != null && seconds in 60..86400) return QuickCommand.SetAlarmIn(seconds)
        }

        (ALARM_REGEX.find(text) ?: WAKE_AT_REGEX.find(text))?.let { m ->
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
