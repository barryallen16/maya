package app.maya.agent.core

data class TargetInfo(
    val packageName: String,
    val label: String,
    val role: String = "",
    val activeContact: String? = null,
    val viewId: String? = null,
)

object SafetyGate {
    /** Every tap on the in-call screen (End, Hold, Mute, keypad) changes a live call. */
    private val CALL_SCREEN_PACKAGES = setOf(
        "com.android.incallui",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
    )

    private const val WHATSAPP_PACKAGE = "com.whatsapp"
    private const val WHATSAPP_SEND_ID = "com.whatsapp:id/send"

    private val MESSAGING_PACKAGES = setOf(
        WHATSAPP_PACKAGE,
        "com.instagram.android",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "org.telegram.messenger",
    )

    private val ALWAYS_CONFIRM_WORDS = listOf(
        "pay", "payment", "payments", "paying", "paid", "buy", "order", "purchase", "checkout",
        "place order", "subscribe", "transfer", "withdraw", "book", "confirm", "delete", "remove",
        "erase", "uninstall", "factory", "donate", "post", "publish",
        "sign out", "log out", "logout", "approve",
        "install", "call", "accept", "allow", "grant",
        "block", "report", "share", "forward", "unsubscribe",
        "recharge", "add money",
        "भुगतान", "खरीदें", "हटाएं", "मिटाएं", "पुष्टि", "बुक", "ऑर्डर",
        "अनइंस्टॉल", "लॉग आउट", "साइन आउट",
        "செலுத்து", "பணம் செலுத்து", "வாங்கு", "நீக்கு", "அழி",
        "உறுதிப்படுத்து", "முன்பதிவு",
        "చెల్లించు", "చెల్లింపు", "కొనండి", "తొలగించు", "నిర్ధారించు", "బుక్",
    )

    private val MESSAGE_SEND_WORDS = listOf(
        "send", "reply",
        "भेजें", "जवाब",
        "அனுப்பு", "பதில்",
        "పంపు", "పంపండి", "ప్రత్యుత్తరం",
    )

    private val SAFE_LABELS = setOf(
        "search", "search youtube", "navigate up", "back", "more options", "close",
    )

    private val ALWAYS_REGEX = ALWAYS_CONFIRM_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    private val MESSAGE_REGEX = MESSAGE_SEND_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    private fun viewIdShortName(viewId: String?): String {
        if (viewId.isNullOrBlank()) return ""
        return viewId.substringAfterLast('/').replace('_', ' ').replace('-', ' ').trim()
    }

    private fun matchesWord(patterns: List<Regex>, label: String, viewIdText: String): Boolean {
        return patterns.any { it.containsMatchIn(label) || it.containsMatchIn(viewIdText) }
    }

    private fun isSafeLabel(label: String): Boolean = label.trim().lowercase() in SAFE_LABELS

    fun isMessageSend(target: TargetInfo?): Boolean {
        if (target == null) return false
        if (target.packageName != WHATSAPP_PACKAGE) return false
        if (target.activeContact.isNullOrBlank()) return false
        if (target.viewId == WHATSAPP_SEND_ID) return true
        return target.viewId == null && target.label.trim().equals("send", ignoreCase = true)
    }

    fun isMessagingSend(action: Action, target: TargetInfo?): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        val label = target.label.trim()
        val viewIdText = viewIdShortName(target.viewId)
        if (matchesWord(ALWAYS_REGEX, label, viewIdText)) return false
        if (isMessageSend(target)) return true
        return target.packageName in MESSAGING_PACKAGES && matchesWord(MESSAGE_REGEX, label, viewIdText)
    }

    fun allowsAutoSendConfirm(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
    ): Boolean {
        if (target == null || !isMessagingSend(action, target) || !isMessageSend(target)) return false
        val contact = target.activeContact?.trim() ?: return false
        return trustedContacts.any { it.trim().equals(contact, ignoreCase = true) }
    }

    fun needsPrismScore(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
    ): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        val label = target.label.trim()
        if (label.isEmpty()) return false
        val viewIdText = viewIdShortName(target.viewId)
        if (matchesWord(ALWAYS_REGEX, label, viewIdText)) return false
        if (matchesWord(MESSAGE_REGEX, label, viewIdText)) return false
        if (isSafeLabel(label)) return false
        return true
    }

    fun reasonToConfirm(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
        prismRiskScore: Double? = null,
        prismThreshold: Double = 0.65,
    ): String? {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts) return null
        if (target == null) return formatPrompt(null)
        if (target.packageName in CALL_SCREEN_PACKAGES) return formatPrompt(target)
        val label = target.label.trim()
        if (label.isEmpty()) return formatPrompt(target)
        val viewIdText = viewIdShortName(target.viewId)

        if (matchesWord(ALWAYS_REGEX, label, viewIdText)) {
            return formatPrompt(target)
        }

        if (matchesWord(MESSAGE_REGEX, label, viewIdText)) {
            return formatPrompt(target)
        }

        if (isSafeLabel(label)) return null

        if (prismRiskScore == null || !(prismRiskScore < prismThreshold)) {
            return formatPrompt(target)
        }
        return null
    }

    private fun formatPrompt(target: TargetInfo?): String {
        if (target == null) return "Allow an unlabeled screen tap?"
        val label = target.label.replace("\n", " ").trim().take(48)
        val contact = target.activeContact?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            label.isNotEmpty() && contact != null -> "Allow tap on \"$label\" for $contact?"
            label.isNotEmpty() -> "Allow tap on \"$label\"?"
            contact != null -> "Allow unlabeled action in chat with $contact?"
            else -> "Allow unlabeled ${target.role.ifEmpty { "item" }} tap?"
        }
    }
}

enum class VoiceReply {
    ALLOW,
    DENY,
    UNKNOWN,
}

object VoiceConfirm {
    private val DENY_WORDS = setOf(
        "no", "nope", "not", "never", "cancel", "stop", "abort", "deny", "decline", "dont",
        "wait", "wrong", "nahi", "nahin", "mat", "ruko", "galat", "band",
        "kaadu", "kadu", "vaddu", "oddu", "aapu",
        "illa", "illai", "venda", "vendam", "vena", "venam",
        "niruthu", "niruthunga", "thappu",
    )

    private val ALLOW_WORDS = setOf(
        "allow", "yes", "yeah", "yep", "ok", "okay", "confirm", "send", "proceed",
        "sure", "approve", "haan", "han", "bhejo", "bhej", "theek", "thik",
        "avunu", "pampinchu", "pampu", "sare",
        "aama", "aamaa", "ama", "amaa", "sari", "seri",
        "anuppu", "anuppunga", "pannunga", "panlam",
    )

    fun parse(raw: String): VoiceReply {
        val tokens = raw.lowercase()
            .replace("'", "")
            .replace("\u2019", "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return VoiceReply.UNKNOWN
        if (tokens.any { it in DENY_WORDS }) return VoiceReply.DENY
        if (tokens.any { it in ALLOW_WORDS }) return VoiceReply.ALLOW
        return VoiceReply.UNKNOWN
    }
}
