package app.maya.agent.core

import org.json.JSONObject

/** A spoken request to remember or forget something about the user. */
sealed class FactCommand {
    /** [key] is "place:home", "place:office", ... or "person:<Name>"; [value] is the place or the relation. */
    data class Teach(val key: String, val value: String) : FactCommand()
    data class Forget(val key: String) : FactCommand()
    data object ForgetAll : FactCommand()
}

/**
 * What the user told Maya about their life ("en veedu Anna Nagar", "Vikram en friend"). The planner
 * gets these as a short "About the user" block, so "veetukku vazhi kaattu" can become a route to
 * a real place. Kept small and only on the phone.
 */
class PersonalFacts(initial: Map<String, String> = emptyMap()) {
    private val facts = LinkedHashMap<String, String>(initial)

    fun all(): Map<String, String> = LinkedHashMap(facts)

    /** Applies [cmd]; returns false when there was nothing to forget. */
    fun apply(cmd: FactCommand): Boolean = when (cmd) {
        is FactCommand.Teach -> {
            facts.keys.firstOrNull { it.equals(cmd.key, ignoreCase = true) }?.let { facts.remove(it) }
            facts[cmd.key] = cmd.value
            while (facts.size > MAX_FACTS) facts.remove(facts.keys.first())
            true
        }
        is FactCommand.Forget -> {
            val k = facts.keys.firstOrNull { it.equals(cmd.key, ignoreCase = true) }
            k != null && facts.remove(k) != null
        }
        is FactCommand.ForgetAll -> (facts.isNotEmpty()).also { facts.clear() }
    }

    /** The planner's "About the user" block, or null when nothing was taught. */
    fun promptBlock(): String? {
        if (facts.isEmpty()) return null
        val lines = facts.map { (k, v) ->
            when {
                k.startsWith(PLACE) -> {
                    val kind = k.removePrefix(PLACE)
                    "- ${kind.replaceFirstChar { it.uppercase() }} (${PLACE_WORDS[kind]?.joinToString("/").orEmpty()}): $v"
                }
                else -> "- ${k.removePrefix(PERSON)}: the user's $v"
            }
        }
        return "About the user (they told Maya; use only when the command refers to it):\n" + lines.joinToString("\n")
    }

    /** Changes whenever the facts do, so plans learned under old facts are not replayed. */
    fun fingerprint(): String = facts.entries.joinToString("|") { "${it.key}=${it.value}" }.hashCode().toString(16)

    /** People the command refers to by relation ("en friend-kku call pannu" -> Vikram). */
    fun mentionedPeople(text: String): List<String> {
        val lower = text.lowercase()
        return facts.filterKeys { it.startsWith(PERSON) }.filter { (_, relation) ->
            Regex("(^|[^\\p{L}])${Regex.escape(relation.lowercase())}").containsMatchIn(lower)
        }.keys.map { it.removePrefix(PERSON) }
    }

    fun toJson(): String = JSONObject(facts as Map<*, *>).toString()

    companion object {
        const val MAX_FACTS = 20
        private const val MAX_VALUE = 60
        private const val PLACE = "place:"
        private const val PERSON = "person:"
        private val PLACE_WORDS = linkedMapOf(
            "home" to listOf("veedu", "veetu", "home", "house", "ghar"),
            "office" to listOf("office", "aapis", "work"),
            "college" to listOf("college", "kalloori"),
            "school" to listOf("school", "palli"),
        )
        private val PLACE_ALT = PLACE_WORDS.values.flatten().joinToString("|")
        private const val MY = "(?:en|enga|ennoda|engaloda|my|mera|meri|hamara)"
        private const val RELATIONS = "best friend|close friend|friend|nanban|thozhi|anna|thambi|akka|thangachi|thangai|amma|appa|" +
            "paati|thatha|wife|husband|manaivi|purushan|manager|boss|colleague|brother|sister|mother|father|son|daughter|" +
            "doctor|driver|neighbour|neighbor|dost|bhai|behen|didi|patni|pati|uncle|aunty|mama|chithi|chithappa|cousin|machan"
        private const val FORGET_TA = "(?:marandhudu|marandhidu|maranthudu|maranthidu|marandhu vidu|maranthu vidu|marandhuru|maranthuru|bhool jao|bhul jao)"
        private val TEACH_PLACE = Regex("^$MY\\s+($PLACE_ALT)(?:\\s+address)?\\s+(?:is\\s+)?(?:in\\s+|at\\s+|near\\s+)?(.+)$", RegexOption.IGNORE_CASE)
        private val LIVE_IN = Regex("^i\\s+(?:live|stay)\\s+(?:in|at|near)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val WORK_AT = Regex("^i\\s+work\\s+(?:at|in|for)\\s+(.+)$", RegexOption.IGNORE_CASE)
        private val TEACH_PERSON = Regex(
            "^(\\p{L}[\\p{L}.]*(?:\\s+\\p{L}[\\p{L}.]*)??)\\s+(?:is\\s+my|$MY)\\s+($RELATIONS)(?:\\s+(?:hai|than|thaan|dhaan))?$",
            RegexOption.IGNORE_CASE,
        )
        private val FORGET_PLACE = Regex(
            "^(?:forget|erase)\\s+(?:about\\s+)?(?:my\\s+)?($PLACE_ALT)(?:\\s+address)?$" +
                "|^(?:$MY\\s+)?($PLACE_ALT)(?:\\s+address)?(?:-?(?:a|ah|ai|va|vai))?\\s+$FORGET_TA$",
            RegexOption.IGNORE_CASE,
        )
        private val FORGET_ALL = Regex(
            "^(?:forget|erase)\\s+(?:everything|all)(?:\\s+about\\s+me)?$|^(?:ellathayum|ellathaiyum|ellam|ellaam|sab kuch)\\s+$FORGET_TA$",
            RegexOption.IGNORE_CASE,
        )
        private val FORGET_PERSON = Regex(
            "^(?:forget|erase)\\s+(?:about\\s+)?(\\p{L}+(?:\\s+\\p{L}+)?)$|^(\\p{L}+(?:\\s+\\p{L}+)??)(?:-?(?:a|ah|ai|va|vai))?\\s+(?:pathi\\s+)?$FORGET_TA$",
            RegexOption.IGNORE_CASE,
        )
        // A value with these is a question or a command about the place, not the place itself.
        private val NOT_A_VALUE = Regex(
            "\\b(enga|enna|where|what|which|evlo|kahan|kya|kidhar|vazhi|route|directions?|navigate|kaattu|kaatu|po|poganum|cab|auto|ride|" +
                "book|call|message|msg|pannu|podu|sollu|anuppu|open|search|play|ku|kku|ukku|irukka)\\b|\\?",
            RegexOption.IGNORE_CASE,
        )
        private val FILLER_TAIL = Regex(
            "(?:\\s+(?:la|le|il|irukku|irukkudhu|iruku|hai|he|than|thaan|dhaan|nu|remember|nyabagam vechuko|gnabagam vechuko|yaad rakho))+$",
            RegexOption.IGNORE_CASE,
        )
        private val NOT_A_NAME = setOf(
            "yaar", "who", "enna", "what", "avan", "aval", "avar", "idhu", "adhu", "this", "that", "he", "she", "it", "inga", "ange",
            "kaun", "kya", "neenga", "nee", "naan", "i", "you", "everything", "all", "me", "my", "en", "is",
        )

        private fun clean(raw: String): String = raw.trim()
            .replace(Regex("^(?:hey |hi |ok |okay )?maya[,.!]?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^remember\\s+(?:that\\s+)?", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[,!.]+$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()

        private fun placeKind(word: String): String? =
            PLACE_WORDS.entries.firstOrNull { (_, words) -> words.any { it.equals(word, ignoreCase = true) } }?.key

        /** Letters, digits and a few separators only: the value goes into a model prompt. */
        private fun value(raw: String): String? {
            val v = raw.replace(FILLER_TAIL, "").replace(Regex("[^\\p{L}\\p{M}\\p{N} .,'/-]"), "").trim().trimEnd(',', '.')
            if (v.length !in 2..MAX_VALUE || NOT_A_VALUE.containsMatchIn(v)) return null
            return v
        }

        private fun name(raw: String?): String? {
            val n = raw?.trim().orEmpty()
            if (n.length !in 2..30 || n.lowercase() in NOT_A_NAME || n.split(' ').any { it.lowercase() in NOT_A_NAME }) return null
            return n.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }

        /** Recognises "teach" and "forget" commands; anything else returns null and goes on as usual. */
        fun parseCommand(raw: String): FactCommand? {
            val text = clean(raw)
            if (text.isEmpty() || text.length > 120) return null
            if (FORGET_ALL.matches(text)) return FactCommand.ForgetAll
            FORGET_PLACE.matchEntire(text)?.let { m ->
                val kind = placeKind(m.groupValues[1].ifEmpty { m.groupValues[2] }) ?: return null
                return FactCommand.Forget(PLACE + kind)
            }
            FORGET_PERSON.matchEntire(text)?.let { m ->
                return name(m.groupValues[1].ifEmpty { m.groupValues[2] })?.let { FactCommand.Forget(PERSON + it) }
            }
            TEACH_PLACE.matchEntire(text)?.let { m ->
                val kind = placeKind(m.groupValues[1]) ?: return null
                return value(m.groupValues[2])?.let { FactCommand.Teach(PLACE + kind, it) }
            }
            LIVE_IN.matchEntire(text)?.let { m -> return value(m.groupValues[1])?.let { FactCommand.Teach(PLACE + "home", it) } }
            WORK_AT.matchEntire(text)?.let { m -> return value(m.groupValues[1])?.let { FactCommand.Teach(PLACE + "office", it) } }
            TEACH_PERSON.matchEntire(text)?.let { m ->
                val who = name(m.groupValues[1]) ?: return null
                return FactCommand.Teach(PERSON + who, m.groupValues[2].lowercase())
            }
            return null
        }

        /** What Maya says back, in the Tamil-with-English style of its other replies. */
        fun reply(cmd: FactCommand, changed: Boolean): String = when (cmd) {
            is FactCommand.Teach -> if (cmd.key.startsWith(PERSON)) {
                "சரி, ${cmd.key.removePrefix(PERSON)} உங்க ${cmd.value}-னு ஞாபகம் வச்சுக்கிறேன்."
            } else {
                "சரி, உங்க ${cmd.key.removePrefix(PLACE)} ${cmd.value}-னு ஞாபகம் வச்சுக்கிறேன்."
            }
            is FactCommand.Forget -> if (changed) "சரி, மறந்துட்டேன்." else "அதைப் பத்தி எதுவும் save ஆகல."
            is FactCommand.ForgetAll -> "சரி, எல்லாத்தையும் மறந்துட்டேன்."
        }

        fun fromJson(raw: String?): PersonalFacts {
            val o = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return PersonalFacts()
            val map = LinkedHashMap<String, String>()
            for (k in o.keys()) {
                val v = o.optString(k)
                if ((k.startsWith(PLACE) || k.startsWith(PERSON)) && v.length in 1..MAX_VALUE) map[k] = v
            }
            return PersonalFacts(map.entries.toList().takeLast(MAX_FACTS).associate { it.key to it.value })
        }
    }
}
