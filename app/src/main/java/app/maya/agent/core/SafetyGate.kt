package app.maya.agent.core

data class TargetInfo(
    val packageName: String,
    val label: String,
    val role: String = "",
    val activeContact: String? = null,
)

object SafetyGate {
    private const val WHATSAPP_PACKAGE = "com.whatsapp"

    private val ALWAYS_CONFIRM_WORDS = listOf(
        "pay", "purchase", "checkout", "place order", "transfer", "withdraw",
        "book", "confirm", "delete", "erase", "uninstall", "factory", "donate",
        "post", "publish", "sign out", "log out", "logout", "approve",
    )

    private val MESSAGE_SEND_WORDS = listOf("send", "reply")

    private val ALWAYS_REGEX = ALWAYS_CONFIRM_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    private val MESSAGE_REGEX = MESSAGE_SEND_WORDS.map {
        Regex("(^|[^\\p{L}])${Regex.escape(it)}([^\\p{L}]|$)", RegexOption.IGNORE_CASE)
    }

    fun isMessageSend(target: TargetInfo?): Boolean {
        val label = target?.label?.trim().orEmpty()
        return label.isNotEmpty() && MESSAGE_REGEX.any { it.containsMatchIn(label) }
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
        if (target == null) return formatPrompt("")
        val label = target.label.trim()

        if (ALWAYS_REGEX.any { it.containsMatchIn(label) }) {
            return formatPrompt(label)
        }

        val isMessageSend = MESSAGE_REGEX.any { it.containsMatchIn(label) }
        if (isMessageSend) {
            val trusted = target.packageName == WHATSAPP_PACKAGE &&
                isTrustedContact(target.activeContact, trustedContacts)
            return if (trusted) null else formatPrompt(label)
        }

        if (prismRiskScore == null || !(prismRiskScore < prismThreshold)) {
            return formatPrompt(label)
        }
        return null
    }

    private fun isTrustedContact(contact: String?, trustedContacts: Set<String>): Boolean {
        val normalized = contact?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return false
        return trustedContacts.any { it.trim().lowercase() == normalized }
    }

    private fun formatPrompt(label: String): String {
        return if (label.isNotEmpty()) "Allow tap on \"${label.take(40)}\"?" else "Allow this action?"
    }
}
