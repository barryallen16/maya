package app.maya.agent.core

object MessageGoal {
    private val TRIGGERS = listOf("message", "msg", "ping", "tell", "ask", "reply")
    private val NON_MESSAGE_ACTIONS = listOf("call", "dial", "email", "mail", "gmail")

    fun isMessageGoal(goal: String, trustedContacts: Set<String> = emptySet()): Boolean {
        val text = goal.trim().lowercase()
        if (text.isEmpty()) return false
        if (TRIGGERS.any { containsWholeWord(text, it) }) return true
        if (NON_MESSAGE_ACTIONS.any { containsWholeWord(text, it) }) return false
        // Mirrors AppMatcher's trusted-contact WhatsApp trigger for goals that name only a contact.
        return trustedContacts.any { contact ->
            val clean = contact.trim().lowercase()
            clean.length >= 3 && containsWholeWord(text, clean)
        }
    }

    private fun containsWholeWord(haystack: String, word: String): Boolean =
        Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(word)}([^\\p{L}\\p{N}]|\$)", RegexOption.IGNORE_CASE).containsMatchIn(haystack)
}
