package app.maya.agent.core

import org.json.JSONObject

sealed class FactCommand {
    data class Teach(val key: String, val value: String) : FactCommand()
    data class Forget(val key: String) : FactCommand()
    data object ForgetAll : FactCommand()
}

class PersonalFacts(initial: Map<String, String> = emptyMap()) {
    private val facts = LinkedHashMap<String, String>(initial)

    fun all(): Map<String, String> = LinkedHashMap(facts)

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

    fun promptBlock(): String? {
        if (facts.isEmpty()) return null
        val lines = facts.map { (k, v) ->
            when {
                k.startsWith(PLACE) -> {
                    val kind = k.removePrefix(PLACE)
                    "- ${kind.replaceFirstChar { it.uppercase() }} (${PLACE_WORDS[kind]?.joinToString("/").orEmpty()}): $v"
                }
                k.startsWith(ALIAS) -> "- ${k.removePrefix(ALIAS)} is saved in contacts as \"$v\""
                else -> "- ${k.removePrefix(PERSON)}: the user's $v"
            }
        }
        return "About the user (they told Maya; use only when the command refers to it):\n" + lines.joinToString("\n")
    }

    fun fingerprint(): String = facts.entries.joinToString("|") { "${it.key}=${it.value}" }.hashCode().toString(16)

    fun mentionedPeople(text: String): List<String> {
        val lower = text.lowercase()
        val out = LinkedHashSet<String>()
        facts.forEach { (k, v) ->
            when {
                k.startsWith(PERSON) -> {
                    if (Regex("(^|[^\\p{L}])${Regex.escape(v.lowercase())}").containsMatchIn(lower)) {
                        out.add(k.removePrefix(PERSON))
                    }
                }
                k.startsWith(ALIAS) -> {
                    val role = k.removePrefix(ALIAS)
                    if (Regex("(^|[^\\p{L}])${Regex.escape(role.lowercase())}").containsMatchIn(lower)) {
                        out.add(v)
                    }
                }
            }
        }
        return out.toList()
    }

    fun toJson(): String = JSONObject(facts as Map<*, *>).toString()

    companion object {
        const val MAX_FACTS = 20
        const val PLACE_PREFIX = "place:"
        const val PERSON_PREFIX = "person:"
        const val ALIAS_PREFIX = "alias:"
        private const val MAX_VALUE = 60
        private const val PLACE = PLACE_PREFIX
        private const val PERSON = PERSON_PREFIX
        private const val ALIAS = ALIAS_PREFIX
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
        private val FORGET_ALIAS = Regex(
            "^(?:forget|erase)\\s+(?:$MY\\s+)?(\\p{L}+(?:\\s+\\p{L}+)?)\\s+(?:contact|alias)$" +
                "|^(?:$MY\\s+)?(\\p{L}+(?:\\s+\\p{L}+)?)\\s+(?:contact|alias)(?:-?(?:a|ah|ai|va|vai))?\\s+$FORGET_TA$",
            RegexOption.IGNORE_CASE,
        )
        private val FORGET_PERSON = Regex(
            "^(?:forget|erase)\\s+(?:about\\s+)?(\\p{L}+(?:\\s+\\p{L}+)?)$|^(\\p{L}+(?:\\s+\\p{L}+)??)(?:-?(?:a|ah|ai|va|vai))?\\s+(?:pathi\\s+)?$FORGET_TA$",
            RegexOption.IGNORE_CASE,
        )
        private val TEACH_ALIAS_IS_SAVED = Regex(
            "^(?:$MY\\s+)?(\\p{L}[\\p{L}.]*(?:\\s+\\p{L}[\\p{L}.]*)??)\\s+(?:is\\s+)?saved\\s+as\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )
        private val TEACH_ALIAS_SAVE_AS = Regex(
            "^save\\s+(?:$MY\\s+)?(\\p{L}[\\p{L}.]*(?:\\s+\\p{L}[\\p{L}.]*)??)\\s+as\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )
        private val TEACH_ALIAS_CONTACT_IS = Regex(
            "^(?:$MY\\s+)?(\\p{L}[\\p{L}.]*(?:\\s+\\p{L}[\\p{L}.]*)??)(?:'s)?\\s+(?:contact(?:\\s+name)?|alias)\\s+is\\s+(.+)$",
            RegexOption.IGNORE_CASE,
        )
        private val TEACH_ALIAS_TA = Regex(
            "^(?:$MY\\s+)?(\\p{L}[\\p{L}.]*(?:\\s+\\p{L}[\\p{L}.]*)??)(?:-?(?:va|vai|a|ah|ai))\\s+(.+?)(?:-?(?:nu|nnu|enna|endru))\\s+(?:save|nyabagam|gnabagam)\\s+(?:pannu|panniko|vechuko|vechukko)$",
            RegexOption.IGNORE_CASE,
        )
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

        private fun value(raw: String): String? {
            val v = raw.replace(FILLER_TAIL, "").replace(Regex("[^\\p{L}\\p{M}\\p{N} .,'/-]"), "").trim().trimEnd(',', '.')
            if (v.length !in 2..MAX_VALUE || NOT_A_VALUE.containsMatchIn(v)) return null
            return v
        }

        private fun aliasValue(raw: String): String? {
            val v = raw.replace(FILLER_TAIL, "")
                .replace(Regex("^[\"']+|[\"']+$"), "")
                .replace(Regex("[^\\p{L}\\p{M}\\p{N} .,'/-]"), "")
                .trim()
                .trimEnd(',', '.')
            if (v.length !in 2..MAX_VALUE || NOT_A_VALUE.containsMatchIn(v) || v.none { it.isLetter() }) return null
            return v
        }

        private fun name(raw: String?): String? {
            val n = raw?.trim().orEmpty()
            if (n.length !in 2..30 || n.lowercase() in NOT_A_NAME || n.split(' ').any { it.lowercase() in NOT_A_NAME }) return null
            return n.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        }

        fun parseCommand(raw: String): FactCommand? {
            val text = clean(raw)
            if (text.isEmpty() || text.length > 120) return null
            if (FORGET_ALL.matches(text)) return FactCommand.ForgetAll
            FORGET_PLACE.matchEntire(text)?.let { m ->
                val kind = placeKind(m.groupValues[1].ifEmpty { m.groupValues[2] }) ?: return null
                return FactCommand.Forget(PLACE + kind)
            }
            FORGET_ALIAS.matchEntire(text)?.let { m ->
                return name(m.groupValues[1].ifEmpty { m.groupValues[2] })?.let { FactCommand.Forget(ALIAS + it) }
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
            for (re in listOf(TEACH_ALIAS_IS_SAVED, TEACH_ALIAS_SAVE_AS, TEACH_ALIAS_CONTACT_IS, TEACH_ALIAS_TA)) {
                re.matchEntire(text)?.let { m ->
                    val role = name(m.groupValues[1]) ?: return null
                    val saved = aliasValue(m.groupValues[2]) ?: return null
                    return FactCommand.Teach(ALIAS + role, saved)
                }
            }
            TEACH_PERSON.matchEntire(text)?.let { m ->
                val who = name(m.groupValues[1]) ?: return null
                return FactCommand.Teach(PERSON + who, m.groupValues[2].lowercase())
            }
            return null
        }

        fun reply(cmd: FactCommand, changed: Boolean): String = when (cmd) {
            is FactCommand.Teach -> when {
                cmd.key.startsWith(ALIAS) ->
                    "சரி, ${cmd.key.removePrefix(ALIAS)} contact-ஆ ${cmd.value}-னு ஞாபகம் வச்சுக்கிறேன்."
                cmd.key.startsWith(PERSON) ->
                    "சரி, ${cmd.key.removePrefix(PERSON)} உங்க ${cmd.value}-னு ஞாபகம் வச்சுக்கிறேன்."
                else ->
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
                if ((k.startsWith(PLACE) || k.startsWith(PERSON) || k.startsWith(ALIAS)) && v.length in 1..MAX_VALUE) map[k] = v
            }
            return PersonalFacts(map.entries.toList().takeLast(MAX_FACTS).associate { it.key to it.value })
        }
    }
}
