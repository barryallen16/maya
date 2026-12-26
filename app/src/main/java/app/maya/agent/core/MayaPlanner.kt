package app.maya.agent.core

import org.json.JSONArray
import org.json.JSONObject

sealed class PlanDecision {
    data class Reply(val spoken: String) : PlanDecision()
    data class Ask(val question: String, val candidates: List<String> = emptyList()) : PlanDecision()
    data class RunTasks(val tasks: List<PlannedTask>, val spokenAck: String = "") : PlanDecision()
}

object MayaPlanner {
    const val MAX_TOKENS = 448
    const val PAYMENT_REFUSAL = "Sorry, payment Maya pannaadhu."

    private val PAYMENT_REQUEST = Regex(
        "\\b(pay|payment|recharge|upi|gpay|g pay|google pay|phonepe|phone pe|paytm|bhim|bank balance|balance check" +
            "|(?:electricity|eb|current|water|gas|phone|mobile|credit card) bill|bill (?:pay|kattu|katta))\\b" +
            "|^(?=.*\\b(?:send|anuppu|transfer|kudu|bhejo)\\b)(?=.*(?:\\b(?:rs|rupees?|rupay|rubai|panam|money|paisa|bucks)\\b|\u20B9))",
        RegexOption.IGNORE_CASE,
    )
    private val MESSAGE_VERB = Regex(
        "\\b(message|msg|text|sollu|tell|bolo|kelu)\\b|\\bnu\\s+anuppu\\b",
        RegexOption.IGNORE_CASE,
    )

    private val COMPOUND_PAYMENT = Regex(
        "\\b(?:and|then|also|aur|phir)\\s+(?:pay|recharge|transfer|send\\s+\\d|bill)|,\\s*(?:pay|recharge|transfer)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val BALANCE_QUERY = Regex(
        "\\b(?:tell|show|check)\\s+(?:me\\s+)?(?:my\\s+)?(?:bank\\s+)?balance\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isPaymentRequest(transcript: String): Boolean {
        val text = transcript.trim()
        if (text.isEmpty() || !PAYMENT_REQUEST.containsMatchIn(text)) return false
        if (BALANCE_QUERY.containsMatchIn(text) || COMPOUND_PAYMENT.containsMatchIn(text)) return true
        val msgHit = MESSAGE_VERB.find(text)
        val payHit = PAYMENT_REQUEST.find(text)
        if (msgHit != null && payHit != null && msgHit.range.first < payHit.range.first) {
            return false
        }
        return true
    }

    const val SYSTEM_PROMPT = "You are Maya's planner for an Android voice agent. " +
        "Return ONLY one JSON object and no markdown or extra text. " +
        "Valid shapes:\n" +
        "1) {\"type\":\"reply\",\"spoken\":\"short natural reply\"}\n" +
        "2) {\"type\":\"ask\",\"question\":\"short question\",\"candidates\":[\"opt1\"]}\n" +
        "3) {\"type\":\"run\",\"spoken\":\"short ack\",\"tasks\":[{\"goal\":\"exact task\",\"app\":\"whatsapp|instagram|youtube|discord|settings|...\",\"contact\":\"exact name\",\"draft\":\"clean body\"}]}\n" +
        "Quick task objects allowed inside tasks: " +
        "{\"quick\":\"timer\",\"seconds\":600}, " +
        "{\"quick\":\"alarm\",\"hour\":7,\"minute\":30}, " +
        "{\"quick\":\"settings\",\"action\":\"wifi|bluetooth|display|settings\"}.\n" +
        "Rules:\n" +
        "- Resolve pronouns (him, her, that, it) and edits from <session>.\n" +
        "- If the user asks what is on screen, which channel is playing, or to read a visible message and <screen_summary> already shows the answer, return type reply with that exact fact.\n" +
        "- Never return type reply saying 'checking', 'opening', or 'done' without reading the actual answer from <screen_summary>. Use type run when you need to open or inspect an app.\n" +
        "- When the user wants to message someone and <contacts> is empty or ambiguous and <session> does not resolve it, return type ask instead of guessing. Never put placeholders like 'list contacts' in candidates.\n" +
        "- When a message request is missing the body, or when the user says only 'change'/'edit'/'maathu' with no new text, return type ask.\n" +
        "- Preserve Tamil/Tanglish, Hindi/Hinglish, or Telugu/Tenglish message text in romanized letters; never translate it into English unless asked.\n" +
        "- Strip command and quotative wrappers (-nu, appadinnu, sollittu, sollu, solliduchu, anuppu, bhejo, pampu, saying, tell, send) from draft.\n" +
        "- For non-message tasks (open YouTube, Discord, play video, read messages), leave contact and draft empty.\n" +
        "- Never reuse a cancelled draft or goal from <session> for a new request.\n" +
        "- Never set app to settings or emit quick settings when the user named another app like Discord or YouTube.\n" +
        "- Default 'message' to whatsapp unless SMS, Messages, Instagram, Telegram, Discord, or email is named.\n" +
        "- Keep spoken and question short (under 12 words) in Tanglish or English matching the user.\n" +
        "- Never return a quick action for payments, banking, deletes, or account security."

    fun buildUserPrompt(
        utterance: String,
        sessionSummary: String,
        matchedContacts: List<String>,
        foregroundPackage: String,
        activeDraftOverride: String? = null,
        screenSummary: String = "",
        originalRequest: String? = null,
    ): String {
        val contacts = if (matchedContacts.isEmpty()) "none" else matchedContacts.joinToString(", ")
        val fg = foregroundPackage.ifBlank { "unknown" }
        val screen = screenSummary.trim().takeIf { it.isNotEmpty() }?.let { "\n<screen_summary>\n$it\n</screen_summary>" }.orEmpty()
        val original = originalRequest?.trim()?.takeIf { it.isNotEmpty() && !it.equals(utterance.trim(), ignoreCase = true) }
            ?.let { "\n<original_request>\n$it\n</original_request>" }.orEmpty()
        val extra = activeDraftOverride?.takeIf { it.isNotBlank() }?.let { "\n<revision_draft>\n$it\n</revision_draft>" }.orEmpty()
        return "<utterance>\n${utterance.trim()}\n</utterance>$original\n" +
            "<session>\n${sessionSummary.ifBlank { "none" }}\n</session>\n" +
            "<contacts>\n$contacts\n</contacts>\n" +
            "<foreground>\n$fg\n</foreground>$screen$extra"
    }

    fun parse(raw: String): PlanDecision? {
        val jsonText = extractFirstJsonObject(raw) ?: return null
        val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        return when (obj.optString("type").trim().lowercase()) {
            "reply" -> {
                val spoken = obj.optString("spoken").trim()
                if (spoken.isEmpty()) null else PlanDecision.Reply(spoken)
            }
            "ask" -> {
                val question = obj.optString("question").trim()
                if (question.isEmpty()) return null
                val candidates = parseStringList(obj.optJSONArray("candidates"))
                PlanDecision.Ask(question, candidates)
            }
            "run" -> {
                val spoken = obj.optString("spoken").trim()
                val arr = obj.optJSONArray("tasks") ?: return null
                val tasks = mutableListOf<PlannedTask>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    parseTask(item)?.let { tasks.add(it) }
                }
                if (tasks.isEmpty()) null else PlanDecision.RunTasks(tasks, spoken)
            }
            "quick" -> {
                val quick = parseQuick(obj) ?: return null
                val spoken = obj.optString("spoken").trim()
                PlanDecision.RunTasks(listOf(PlannedTask(goal = quickGoal(quick), quick = quick)), spoken)
            }
            else -> null
        }
    }

    private fun parseTask(item: JSONObject): PlannedTask? {
        val quick = parseQuick(item)
        if (quick != null) {
            return PlannedTask(goal = quickGoal(quick), quick = quick)
        }
        val goal = item.optString("goal").trim()
        val app = item.optString("app").trim().takeIf { it.isNotEmpty() }
        val contact = item.optString("contact").trim().takeIf { it.isNotEmpty() }
        val draft = item.optString("draft").trim().takeIf { it.isNotEmpty() }
        if (goal.isEmpty() && contact != null && draft != null) {
            return PlannedTask(
                goal = "Message $contact on ${app ?: "whatsapp"}: $draft",
                app = app ?: "whatsapp",
                contact = contact,
                draft = draft,
            )
        }
        if (goal.isEmpty()) return null
        return PlannedTask(goal = goal, app = app, contact = contact, draft = draft)
    }

    private fun parseQuick(obj: JSONObject): QuickCommand? {
        return when (obj.optString("quick").trim().lowercase()) {
            "timer" -> {
                val seconds = obj.optInt("seconds", -1)
                if (seconds in 1..86400) QuickCommand.SetTimer(seconds) else null
            }
            "alarm" -> {
                val hour = obj.optInt("hour", -1)
                val minute = obj.optInt("minute", 0)
                if (hour in 0..23 && minute in 0..59) QuickCommand.SetAlarm(hour, minute) else null
            }
            "settings" -> when (obj.optString("action").trim().lowercase()) {
                "wifi", "wi-fi" -> QuickCommand.OpenSettings("android.settings.WIFI_SETTINGS", "Opened Wi-Fi settings")
                "bluetooth", "bt" -> QuickCommand.OpenSettings("android.settings.BLUETOOTH_SETTINGS", "Opened Bluetooth settings")
                "display", "brightness" -> QuickCommand.OpenSettings("android.settings.DISPLAY_SETTINGS", "Opened Display settings")
                "settings", "main" -> QuickCommand.OpenSettings("android.settings.SETTINGS", "Opened Settings")
                else -> null
            }
            else -> null
        }
    }

    private fun quickGoal(cmd: QuickCommand): String = when (cmd) {
        is QuickCommand.SetTimer -> "Set timer for ${cmd.seconds}s"
        is QuickCommand.SetAlarm -> "Set alarm for %02d:%02d".format(cmd.hour, cmd.minute)
        is QuickCommand.SetAlarmIn -> "Set alarm in ${cmd.seconds}s"
        is QuickCommand.OpenSettings -> cmd.summary
        is QuickCommand.TellTime -> if (cmd.date) "Tell today's date" else "Tell current time"
        is QuickCommand.Media -> "Media ${cmd.action}"
        is QuickCommand.Volume -> "Volume ${cmd.direction}"
        is QuickCommand.Torch -> if (cmd.on) "Torch on" else "Torch off"
        is QuickCommand.Navigate -> "Navigate to ${cmd.place}"
        is QuickCommand.Answer -> cmd.text
    }

    private val PLACEHOLDER_CANDIDATES = setOf("list contacts", "contact name", "opt1", "option 1", "none")

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = arr.optString(i).trim()
            if (s.isNotEmpty() && s.lowercase() !in PLACEHOLDER_CANDIDATES) out.add(s)
        }
        return out.take(5)
    }

    private fun extractFirstJsonObject(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until cleaned.length) {
            val c = cleaned[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return cleaned.substring(start, i + 1)
                }
            }
        }
        return null
    }
}
