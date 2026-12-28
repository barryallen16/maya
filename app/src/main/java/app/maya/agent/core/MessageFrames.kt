package app.maya.agent.core

/**
 * A message command cut into its parts from the user's own words: who it is for, what to send,
 * and whether those words are to be sent as said ([Kind.DICTATED]), rephrased for the recipient
 * ([Kind.INDIRECT], "ask him if ..."), or are missing ([Kind.MISSING], "Vikram-kitta kelu").
 *
 * The content is a span of the utterance, so dictated text can't be translated or invented, and
 * words inside it (a name, "call", an alarm time) never add a recipient or another action.
 */
data class MessageFrame(val recipient: String?, val content: String?, val kind: Kind) {
    enum class Kind { DICTATED, INDIRECT, MISSING }
}

object MessageFrames {
    private val I = setOf(RegexOption.IGNORE_CASE)
    private const val LEAD = "(?:please |can you |could you |hey maya,? |maya,? )?"

    private data class Rule(val re: Regex, val kind: MessageFrame.Kind)

    private val RULES = listOf(
        // English with a marker: "send a message to Amma saying …", "tell Naga that …", "WhatsApp Appa: …"
        Rule(Regex("^$LEAD(?:send|text|message|whatsapp|ping|drop a message to|tell|inform|let)\\s+(?:a (?:message|whatsapp|text) to\\s+)?(?<rcpt>.+?)\\s+(?:a (?:message|whatsapp|text)\\s+)?(?:on whatsapp\\s+)?(?:saying|that|know that)\\s+(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        Rule(Regex("^$LEAD(?:send|text|message|whatsapp|ping)\\s+(?:a (?:message|whatsapp|text) to\\s+)?(?<rcpt>[^:\\d]{1,40}?)\\s*:\\s+(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        // English, asking or telling someone to do something: rephrased for them
        Rule(Regex("^$LEAD(?:ask|tell|remind)\\s+(?<rcpt>.+?)\\s+(?<content>(?:if|whether|what|when|where|why|how|who|to)\\b.+)$", I), MessageFrame.Kind.INDIRECT),
        Rule(Regex("^$LEAD(?:ask)\\s+(?<rcpt>\\S+(?:\\s+\\S+)?)\\s*$", I), MessageFrame.Kind.MISSING),
        // Tanglish: "Vikram-kku … nu message anuppu", "Appa kitta … nu solli vidu", "… nu kelu"
        Rule(Regex("^(?<rcpt>.+?)(?:-?(?:ukku|kku|ku)|\\s+kitta|\\s+kitte|-kitta)\\s+(?<content>.+?)\\s+n+u\\s+kelu\\s*$", I), MessageFrame.Kind.INDIRECT),
        Rule(Regex("^(?<rcpt>.+?)(?:\\s+kitta|\\s+kitte|-kitta)\\s+kelu\\s*$", I), MessageFrame.Kind.MISSING),
        Rule(Regex("^(?<rcpt>.+?)(?:-?(?:ukku|kku|ku)|\\s+kitta|\\s+kitte)\\s+(?<content>.+?)\\s+n+u\\s+(?:oru\\s+)?(?:message\\s+|whatsapp\\s+)?(?:anuppu|anupu|sollu|solli vidu|pannu|podu)\\s*$", I), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>.+?)-?(?:ukku|kku|ku|க்கு|வுக்கு)\\s+(?:oru\\s+)?(?:message|whatsapp|msg|மெசேஜ்)\\s+(?:pannu|podu|anuppu|பண்ணு|போடு|அனுப்பு)\\s*[,]?\\s+(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>.+?)\\s+kitta\\s+sollu\\s+(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        // Hindi: "Naga ko message bhejo ki …", "Amma ko bol do …", "Vikram se poocho …"
        Rule(Regex("^(?<rcpt>.+?)\\s+ko\\s+(?:message|whatsapp|msg)\\s+(?:bhejo|karo|kar do)\\s+(?:ki\\s+)?(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>.+?)\\s+ko\\s+(?:bol do|bolo|bata do|batao)\\s+(?:ki\\s+)?(?<content>.+)$", I), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>.+?)\\s+se\\s+(?:poocho|pucho|puchho|puchiye|poochho)\\s+(?:ki\\s+)?(?<content>.+)$", I), MessageFrame.Kind.INDIRECT),
        // Tamil and Hindi script
        Rule(Regex("^(?<rcpt>\\S+?)(?:க்கு|வுக்கு)\\s+(?<content>.+?)\\s*(?:னு|ன்னு)\\s+மெசேஜ்\\s+(?:பண்ணு|அனுப்பு)\\s*$"), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>\\S+?)(?:க்கு|வுக்கு)\\s+மெசேஜ்\\s+(?:அனுப்பு|பண்ணு)\\s+(?<content>.+)$"), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>\\S+)\\s+கிட்ட\\s+(?<content>.+?)\\s+கேளு\\s*$"), MessageFrame.Kind.INDIRECT),
        Rule(Regex("^(?<rcpt>\\S+)\\s+को\\s+(?:मैसेज|मेसेज)\\s+(?:भेजो|करो)\\s+(?:कि\\s+)?(?<content>.+)$"), MessageFrame.Kind.DICTATED),
        Rule(Regex("^(?<rcpt>\\S+)\\s+से\\s+पूछो\\s+(?:कि\\s+)?(?<content>.+)$"), MessageFrame.Kind.INDIRECT),
    )

    // English with no marker: "message Vikram I'm on the way". The recipient is the leading words that name a contact.
    private val PLAIN = Regex("^$LEAD(?:text|message|whatsapp|ping|tell)\\s+(?:to\\s+)?(?<rest>.+)$", I)
    // Reported speech ("tell Vikram he should come early") is rephrased, not sent as said.
    private val THIRD_PERSON = Regex("\\b(he|she|him|her|his|hers|they|them|their|woh|vo|usko|use|avan|aval|avanga)\\b", I)
    private const val MIN_SCORE = 0.85

    fun parse(utterance: String, contacts: List<String>): MessageFrame? {
        val text = utterance.trim().trimEnd('.', '!')
        for (rule in RULES) {
            val m = rule.re.matchEntire(text) ?: continue
            val rcpt = m.groups["rcpt"]?.value?.let(::cleanRecipient)
            val content = runCatching { m.groups["content"]?.value }.getOrNull()?.let(::clean)
            if (rcpt.isNullOrEmpty()) continue
            // Several recipients ("Vikram and Naga"): the planner handles lists.
            if (Regex("(?i)\\s(and|&|aur|um)\\s|,").containsMatchIn(rcpt)) return null
            val kind = when {
                rule.kind == MessageFrame.Kind.MISSING || content.isNullOrEmpty() -> MessageFrame.Kind.MISSING
                rule.kind == MessageFrame.Kind.DICTATED && THIRD_PERSON.containsMatchIn(content) && TELLING.containsMatchIn(text) -> MessageFrame.Kind.INDIRECT
                else -> rule.kind
            }
            return MessageFrame(rcpt, content, kind)
        }
        val m = PLAIN.matchEntire(text) ?: return null
        val words = m.groups["rest"]!!.value.trim().split(Regex("\\s+"))
        // The recipient is never longer than the contact's name; a longer match wins only when it names
        // a contact that long ("Jaya Akka" over "Jaya"), so a misspelled name can't swallow the message.
        val scored = (1..minOf(3, words.size)).mapNotNull { k ->
            val prefix = words.take(k).joinToString(" ").trimEnd(',', ':')
            val named = contacts.filter { it.isNotBlank() && nameWords(it) >= k }
            val score = named.maxOfOrNull { ContactResolver.score(prefix, it) } ?: 0.0
            val exact = named.any { ContactResolver.normalize(it) == ContactResolver.normalize(prefix) }
            Triple(k, score, exact).takeIf { score >= MIN_SCORE }
        }
        val top = scored.maxOfOrNull { it.second } ?: return null
        val tied = scored.filter { it.second >= top - 0.001 }
        // The longest tied span whose every word belongs to a contact's name: "Ravi office" for Ravi Kumar Office,
        // "Jaya Akka", but never "Vikraam I'm" or "Ravi office hi".
        val nameTokens = contacts.flatMap { ContactResolver.normalize(it).split(' ') }.filter { it.isNotEmpty() }.toSet()
        val k = tied.filter { (k, _, exact) ->
            exact || words.take(k).drop(1).all { ContactResolver.normalize(it) in nameTokens }
        }.maxOfOrNull { it.first } ?: tied.minOf { it.first }
        // "Vikram and Naga …": more than one recipient; the planner handles lists.
        if (words.getOrNull(k)?.lowercase() in setOf("and", "&", "um", "aur")) return null
        val content = clean(words.drop(k).joinToString(" "))
        val rcpt = cleanRecipient(words.take(k).joinToString(" "))
        val kind = when {
            content.isNullOrEmpty() -> MessageFrame.Kind.MISSING
            THIRD_PERSON.containsMatchIn(content) && TELLING.containsMatchIn(text) -> MessageFrame.Kind.INDIRECT
            else -> MessageFrame.Kind.DICTATED
        }
        return MessageFrame(rcpt, content, kind)
    }

    private fun nameWords(name: String): Int = ContactResolver.normalize(name).split(' ').count { it.isNotEmpty() }

    private val TELLING = Regex("^$LEAD(tell|inform|let)\\b", I)

    /** The command without the message itself: what is left is all that may decide actions. */
    fun withoutContent(utterance: String, frame: MessageFrame): String =
        frame.content?.let { utterance.replace(it, " ", ignoreCase = true) } ?: utterance

    private val LEADING = Regex("^(?:(?:a (?:message|whatsapp|text)|on whatsapp|saying|that|:)\\s*)+", RegexOption.IGNORE_CASE)

    private fun clean(raw: String?): String? {
        var s = raw?.trim() ?: return null
        s = s.replace(LEADING, "").trim()
        s = s.removeSurrounding("\"").removeSurrounding("'").removeSurrounding("“", "”").removeSurrounding("‘", "’").trim()
        s = s.replace(Regex("\\s+n+u$", RegexOption.IGNORE_CASE), "").trim().trimEnd(',')
        return s.takeIf { it.isNotEmpty() }
    }

    private fun cleanRecipient(raw: String): String =
        raw.trim().trimEnd(',', ':')
            .replace(Regex("^to\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(?:a (?:message|whatsapp|text)|on whatsapp)$", RegexOption.IGNORE_CASE), "")
            .trim()
}
