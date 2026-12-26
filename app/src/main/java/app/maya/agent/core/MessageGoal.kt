package app.maya.agent.core

object MessageGoal {
    private val TRIGGERS = listOf("message", "msg", "ping", "tell", "ask", "reply")
    private val NON_MESSAGE_ACTIONS = listOf("call", "dial", "email", "mail", "gmail")
    private val OPEN_APP_PHRASES = listOf("open messages", "open whatsapp")
    private val TELL_ASK_ME_REGEX = Regex("\\b(tell|ask)\\s+me\\b", RegexOption.IGNORE_CASE)
    private val POSITIVE_TO_REGEX = Regex("\\b(send|text|whatsapp|dm)\\b.*\\bto\\b", RegexOption.IGNORE_CASE)

    fun isMessageGoal(goal: String, trustedContacts: Set<String> = emptySet()): Boolean {
        val text = goal.trim().lowercase()
        if (text.isEmpty()) return false
        if (NON_MESSAGE_ACTIONS.any { containsWholeWord(text, it) }) return false
        if (OPEN_APP_PHRASES.any { text.contains(it) }) return false
        if (TELL_ASK_ME_REGEX.containsMatchIn(text)) return false
        if (TRIGGERS.any { containsWholeWord(text, it) }) return true
        if (POSITIVE_TO_REGEX.containsMatchIn(text)) return true
        // Mirrors AppMatcher's trusted-contact WhatsApp trigger for goals that name only a contact.
        return trustedContacts.any { contact ->
            val clean = contact.trim().lowercase()
            clean.length >= 3 && containsWholeWord(text, clean)
        }
    }

    private fun containsWholeWord(haystack: String, word: String): Boolean =
        Regex("(^|[^\\p{L}\\p{N}])${Regex.escape(word)}([^\\p{L}\\p{N}]|\$)", RegexOption.IGNORE_CASE).containsMatchIn(haystack)
}
