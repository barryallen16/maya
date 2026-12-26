package app.maya.agent.core

data class TargetInfo(
    val packageName: String,
    val label: String,
    val role: String = "",
    val activeContact: String? = null,
    val viewId: String? = null,
)

object SafetyGate {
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
        "pay", "payment", "payments", "paying", "paid", "purchase", "checkout",
        "place order", "transfer", "withdraw", "book", "confirm", "delete",
        "erase", "uninstall", "factory", "donate", "post", "publish",
        "sign out", "log out", "logout", "approve",
    )

    private val MESSAGE_SEND_WORDS = listOf("send", "reply")

    private val ALWAYS_REGEX = ALWAYS_CONFIRM_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    private val MESSAGE_REGEX = MESSAGE_SEND_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    fun isMessageSend(target: TargetInfo?): Boolean {
        if (target == null) return false
        if (target.packageName != WHATSAPP_PACKAGE) return false
        if (target.activeContact.isNullOrBlank()) return false
        if (target.viewId == WHATSAPP_SEND_ID) return true
        return target.viewId == null && target.label.trim().equals("send", ignoreCase = true)
    }

    fun allowsAutoSendConfirm(action: Action, target: TargetInfo?): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        val label = target.label.trim()
        if (ALWAYS_REGEX.any { it.containsMatchIn(label) }) return false
        if (isMessageSend(target)) return true
        return target.packageName in MESSAGING_PACKAGES && MESSAGE_REGEX.any { it.containsMatchIn(label) }
    }

    fun needsPrismScore(
        action: Action,
        target: TargetInfo?,
        trustedContacts: Set<String> = emptySet(),
    ): Boolean {
        val acts = action is Action.Tap || action is Action.LongPress || action is Action.Point
        if (!acts || target == null) return false
        val label = target.label.trim()
        if (ALWAYS_REGEX.any { it.containsMatchIn(label) }) return false
        if (MESSAGE_REGEX.any { it.containsMatchIn(label) }) return false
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
        val label = target.label.trim()

        if (ALWAYS_REGEX.any { it.containsMatchIn(label) }) {
            return formatPrompt(target)
        }

        if (MESSAGE_REGEX.any { it.containsMatchIn(label) }) {
            return formatPrompt(target)
        }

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
            contact != null -> "Allow action in chat with $contact?"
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
        "no", "nope", "not", "cancel", "stop", "abort", "deny", "decline", "dont",
        "wait", "wrong", "illa", "illai", "venda", "vendam", "vena", "venam",
        "niruthu", "niruthunga", "thappu",
    )

    private val ALLOW_WORDS = setOf(
        "allow", "yes", "yeah", "yep", "ok", "okay", "confirm", "send", "proceed",
        "sure", "approve", "aama", "aamaa", "ama", "amaa", "sari", "seri",
        "anuppu", "anuppunga", "pannunga", "panlam",
    )

    fun parse(raw: String): VoiceReply {
        val tokens = raw.lowercase()
            .replace("'", "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return VoiceReply.UNKNOWN
        if (tokens.any { it in DENY_WORDS }) return VoiceReply.DENY
        if (tokens.any { it in ALLOW_WORDS }) return VoiceReply.ALLOW
        return VoiceReply.UNKNOWN
    }
}
