package app.maya.agent.core

import java.text.Normalizer

data class ContactEntry(
    val name: String,
    val number: String,
    val starred: Boolean = false,
    val timesContacted: Int = 0,
    val primary: Boolean = false,
    val onWhatsApp: Boolean = false,
    val mobile: Boolean = false,
)

data class ContactMatch(val contact: ContactEntry, val score: Double)

sealed class ContactResolution {
    data class Found(val match: ContactMatch, val alternatives: List<ContactMatch>) : ContactResolution()
    data class Ambiguous(val candidates: List<ContactMatch>) : ContactResolution()
    data object NotFound : ContactResolution()
}

object ContactResolver {
    private const val MIN_SCORE = 0.62

    private class Indexed(
        val normalized: String,
        val compact: String,
        val tokens: List<String>,
        val folded: List<String>,
        val entry: ContactEntry,
    )

    private val cache = java.util.concurrent.atomic.AtomicReference<Pair<List<ContactEntry>, List<Indexed>>?>(null)

    fun normalize(name: String): String {
        val d = Normalizer.normalize(name, Normalizer.Form.NFKD)
        val sb = StringBuilder(d.length)
        var lastBaseLatin = false
        var pendingSpace = false
        for (ch in d) {
            val type = Character.getType(ch)
            val isMark = type == Character.NON_SPACING_MARK.toInt() ||
                type == Character.COMBINING_SPACING_MARK.toInt() ||
                type == Character.ENCLOSING_MARK.toInt()
            when {
                isMark -> if (!lastBaseLatin && !pendingSpace && sb.isNotEmpty()) sb.append(ch)
                Character.isLetterOrDigit(ch) -> {
                    if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
                    pendingSpace = false
                    sb.append(ch.lowercaseChar())
                    lastBaseLatin = ch.code < 0x0250
                }
                else -> {
                    pendingSpace = true
                    lastBaseLatin = false
                }
            }
        }
        return sb.toString()
    }

    fun score(spoken: String, savedName: String): Double {
        val s = normalize(spoken)
        val saved = normalize(savedName)
        if (s.isEmpty() || saved.isEmpty()) return 0.0
        val st = s.split(' ')
        val tt = saved.split(' ')
        return scoreParts(s, st, st.map(::fold), saved, saved.replace(" ", ""), tt, tt.map(::fold))
    }

    private fun scoreParts(
        s: String,
        sTokens: List<String>,
        sFolded: List<String>,
        saved: String,
        savedCompact: String,
        savedTokens: List<String>,
        savedFolded: List<String>,
    ): Double {
        if (s == saved) return 1.0
        var best = 0.0
        if (s.replace(" ", "") == savedCompact) best = 0.98
        for (i in sTokens.indices) {
            for (j in savedTokens.indices) {
                best = maxOf(best, tokenScore(sTokens[i], sFolded[i], savedTokens[j], savedFolded[j]))
            }
        }
        if (sTokens.size > 1 && sTokens.indices.all { i ->
                savedTokens.indices.any { j -> tokenScore(sTokens[i], sFolded[i], savedTokens[j], savedFolded[j]) >= 0.85 }
            }
        ) {
            best = maxOf(best, 0.93)
        }
        return best
    }

    private fun tokenScore(a: String, af: String, b: String, bf: String): Double {
        if (a == b) return 0.95
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        if (shorter.length >= 3 && longer.startsWith(shorter)) {
            return 0.8 + 0.1 * shorter.length / longer.length
        }
        val sim = foldedSimilarity(af, bf)
        return if (sim >= 0.72) sim * 0.9 else 0.0
    }

    private fun foldedSimilarity(x: String, y: String): Double {
        if (x == y) return 1.0
        val longer = maxOf(x.length, y.length)
        if (longer == 0) return 1.0
        if (1.0 - kotlin.math.abs(x.length - y.length).toDouble() / longer < 0.72) return 0.0
        return 1.0 - editDistance(x, y).toDouble() / longer
    }

    private fun fold(s: String): String {
        return s.replace("th", "t").replace("dh", "d").replace("ee", "i").replace("oo", "u")
            .replace("aa", "a").replace("w", "v").replace("ph", "f").replace("y", "i")
    }

    private fun editDistance(a: String, b: String): Int {
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, cur.size)
        }
        return prev[b.length]
    }

    private fun better(a: ContactEntry, b: ContactEntry): Boolean {
        return compareValuesBy(a, b, { it.primary }, { it.onWhatsApp }, { it.mobile }, { it.starred }, { it.timesContacted }) > 0
    }

    private fun index(contacts: List<ContactEntry>): List<Indexed> {
        cache.get()?.let { (key, idx) -> if (key === contacts) return idx }
        val byName = LinkedHashMap<String, ContactEntry>()
        for (c in contacts) {
            val n = normalize(c.name)
            if (n.isEmpty()) continue
            val prev = byName[n]
            if (prev == null || better(c, prev)) {
                byName[n] = c.copy(
                    starred = c.starred || prev?.starred == true,
                    timesContacted = maxOf(c.timesContacted, prev?.timesContacted ?: 0),
                )
            } else if (c.starred && !prev.starred) {
                byName[n] = prev.copy(starred = true)
            }
        }
        val idx = byName.map { (n, e) ->
            val t = n.split(' ')
            Indexed(n, n.replace(" ", ""), t, t.map(::fold), e)
        }
        cache.set(contacts to idx)
        return idx
    }

    fun matchByNumber(raw: String, contacts: List<ContactEntry>, preferredName: String = ""): List<ContactEntry> {
        val digits = raw.filter(Char::isDigit)
        if (digits.length !in 7..15 || contacts.isEmpty()) return emptyList()
        val exact = contacts.filter { it.number.filter(Char::isDigit) == digits }
        val pool = if (exact.isNotEmpty()) {
            exact
        } else {
            contacts.filter { c ->
                val cd = c.number.filter(Char::isDigit)
                cd.length >= 7 && (cd.endsWith(digits) || digits.endsWith(cd))
            }
        }
        if (pool.size <= 1 || preferredName.isBlank()) return pool
        val want = normalize(preferredName)
        val exactName = pool.filter { normalize(it.name) == want }
        if (exactName.isNotEmpty()) return exactName
        val scored = pool.map { it to score(preferredName, it.name) }
        val top = scored.maxOf { it.second }
        if (top >= MIN_SCORE) return scored.filter { it.second == top }.map { it.first }
        return pool
    }

    fun resolve(spoken: String, contacts: List<ContactEntry>): ContactResolution {
        val s = normalize(spoken)
        if (s.isEmpty() || contacts.isEmpty()) return ContactResolution.NotFound
        val st = s.split(' ')
        val sf = st.map(::fold)
        val ranked = index(contacts)
            .map { ContactMatch(it.entry, scoreParts(s, st, sf, it.normalized, it.compact, it.tokens, it.folded)) }
            .filter { it.score >= MIN_SCORE }
            .sortedWith(
                compareByDescending<ContactMatch> { it.score }
                    .thenByDescending { it.contact.starred }
                    .thenByDescending { it.contact.timesContacted },
            )
        if (ranked.isEmpty()) return ContactResolution.NotFound
        val topScore = ranked.first().score
        val tied = ranked.takeWhile { it.score == topScore }
        if (tied.size > 1) return ContactResolution.Ambiguous(tied.take(3))
        return ContactResolution.Found(ranked.first(), ranked.drop(1).take(2))
    }
}

sealed class DirectCommand {
    data class Call(val name: String, val whatsapp: Boolean, val number: String? = null) : DirectCommand()

    data class Message(val rest: String) : DirectCommand()
}

object DirectCommands {
    private val WAKE_PREFIX = Regex("^(hey|hi|ok|okay)?\\s*maya[,.!]?\\s*", RegexOption.IGNORE_CASE)
    private val CALL = Regex(
        "^(?:please\\s+)?(?:can you\\s+)?(?:make a (?:whatsapp )?call to|place a call to|give a call to|call to|call|phone|dial|ring)\\s+(.+?)$",
        RegexOption.IGNORE_CASE,
    )
    private val MESSAGE = Regex(
        "^(?:please\\s+)?(?:can you\\s+)?(?:send (?:a )?(?:whatsapp )?(?:message|msg|text)(?: to)?|send|message|msg|text|whatsapp|tell)\\s+(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private const val CALL_VERB =
        "(?:pannu|pannunga|panni vidu|panni|panu|pannuda|pannu da|podu|pottu|poodu|adi|adinga|pannuga|karo|kar do|kardo|karna|lagao|laga do|lagado|milao" +
            "|பண்ணு|பண்ணுங்க|பண்ணி விடு|போடு|போட்டு|அடி|அடிங்க)"
    private const val CASE_ENDING = "(?:kku|ukku|ku|kitta|kitte|ko|க்கு|உக்கு|கு|கிட்ட|ட்ட)"
    private const val CALL_WORD = "(?:call|phone|kaal|fone|கால்|போன்|ஃபோன்)"
    private val CALL_INDIC = Regex(
        "^(.+?)(?:\\s*-\\s*|\\s+)?$CASE_ENDING\\s+(?:oru\\s+|ஒரு\\s+|ek\\s+)?(whatsapp\\s+)?$CALL_WORD(?:\\s+$CALL_VERB)?(?:\\s+(?:please|pls|da|di|ma|pa|now|ippo))?$",
        RegexOption.IGNORE_CASE,
    )
    private val CALL_INDIC_BARE = Regex(
        "^(.+?)\\s+(?:oru\\s+|ஒரு\\s+)?(whatsapp\\s+)?$CALL_WORD\\s+$CALL_VERB(?:\\s+(?:please|pls|da|di|ma|pa|now|ippo))?$",
        RegexOption.IGNORE_CASE,
    )
    private val CALL_TAIL = Regex(
        "\\s+(?:on|in|via|through|using)\\s+whatsapp$|\\s+(?:from|in)\\s+(?:my\\s+)?contacts?$|\\s+(?:please|now|right now)$",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_PHONE = Regex(
        "(?:\\s+(?:on|at|to|number|no\\.?|num)){0,2}\\s*(\\+?\\d[\\d\\s\\-()]{5,18}\\d)\\s*$",
        RegexOption.IGNORE_CASE,
    )

    private fun stripTrailingPhone(text: String): Pair<String, String?> {
        val m = TRAILING_PHONE.find(text) ?: return text to null
        val rawNum = m.groupValues[1].trim()
        val digits = rawNum.filter(Char::isDigit)
        if (digits.length !in 7..15) return text to null
        val hasPlus = rawNum.startsWith("+")
        val normalized = if (hasPlus) "+$digits" else digits
        return text.substring(0, m.range.first).trim() to normalized
    }

    fun clean(raw: String): String {
        return raw.trim()
            .replace(WAKE_PREFIX, "")
            .trim()
            .trimEnd('.', '!', '?', ',')
            .trim()
    }

    fun parse(raw: String): DirectCommand? {
        val text = clean(raw)
        if (text.isEmpty()) return null
        CALL.find(text)?.let { m ->
            var name = m.groupValues[1].trim()
            val whatsapp = Regex("whatsapp", RegexOption.IGNORE_CASE).containsMatchIn(name) ||
                text.contains("whatsapp call", ignoreCase = true)
            var phone: String? = null
            var prev: String
            do {
                prev = name
                name = name.replace(CALL_TAIL, "").trim()
                if (phone == null) {
                    val (stripped, foundPhone) = stripTrailingPhone(name)
                    if (foundPhone != null) {
                        name = stripped
                        phone = foundPhone
                    }
                }
            } while (name != prev)
            name = name.removePrefix("to ").trim()
            val finalName = if (name.isEmpty() && phone != null) phone else name
            val verbOnly = Regex("^(?:pann|podu|pottu|karo|kar |kardo|panu)", RegexOption.IGNORE_CASE).containsMatchIn(finalName)
            if (finalName.isNotEmpty() && !verbOnly && finalName.split(' ').size <= 4) {
                return DirectCommand.Call(finalName, whatsapp, phone)
            }
        }
        val indicBase = text.replace(CALL_TAIL, "").trim()
        val (indicNoPhone, indicPhone) = stripTrailingPhone(indicBase)
        (CALL_INDIC.find(indicNoPhone) ?: CALL_INDIC_BARE.find(indicNoPhone))?.let { m ->
            val name = m.groupValues[1].trim().trimEnd('-').trim()
            val whatsapp = m.groupValues[2].isNotBlank()
            if (name.isNotEmpty() && name.split(' ').size <= 3) return DirectCommand.Call(name, whatsapp, indicPhone)
        }
        MESSAGE.find(text)?.let { m ->
            val rest = m.groupValues[1].trim()
            if (rest.split(' ').size >= 2) return DirectCommand.Message(rest)
        }
        return null
    }

    private val BODY_LEAD = Regex(
        "^(?:on whatsapp|via whatsapp|in whatsapp|on sms)?\\s*(?:saying|that|to say|telling|message|:|-)?\\s*",
        RegexOption.IGNORE_CASE,
    )

    fun splitRecipientAndBody(rest: String, contacts: List<ContactEntry>): Pair<ContactMatch, String>? {
        val words = rest.removePrefix("to ").trim().split(Regex("\\s+"))
        var best: Pair<ContactMatch, String>? = null
        for (n in 1..minOf(3, words.size - 1)) {
            val name = words.take(n).joinToString(" ")
            val body = words.drop(n).joinToString(" ").replace(BODY_LEAD, "").trim()
            if (body.isEmpty()) continue
            val found = ContactResolver.resolve(name, contacts) as? ContactResolution.Found ?: continue
            val current = best
            val lastWordIsName = ContactResolver.score(words[n - 1], found.match.contact.name) >= 0.7
            val sameContactLonger = current != null && found.match.contact == current.first.contact &&
                found.match.score >= current.first.score - 0.05 && lastWordIsName
            if (current == null || found.match.score > current.first.score + 0.02 || sameContactLonger) {
                best = found.match to body
            }
        }
        return best
    }

    private val TRAILING_CONNECTOR = Regex(
        "(?:\\b(?:saying|say|that|to|and|then|tell|send|message|msg|text|about|for|with|ki|ko|ku|kku|kitta|kitte|nu|enna|apram|appuram)|க்கு|கிட்ட|னு|அப்புறம்)$",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_MESSAGE = Regex(
        "^(?:(?:hey|hi|ok|okay)\\s+)?(?:maya\\s+)?(?:\\S+(?:\\s+\\S+)?)?\\s*-?\\s*(?:kku|ku|ukku|kitta|kitte|ko|க்கு|கிட்ட)?\\s*(?:whatsapp\\s+)?(?:message|msg|text|sollu|solli|bolo|anuppu|send|சொல்லு|அனுப்பு)(?:\\s+(?:pannu|pannunga|podu|anuppu|karo|kar do|bhejo|பண்ணு|பண்ணுங்க|போடு|அனுப்பு))?$",
        RegexOption.IGNORE_CASE,
    )

    fun looksUnfinished(text: String): Boolean {
        val t = clean(text).lowercase()
        if (t.isEmpty()) return false
        if (TRAILING_CONNECTOR.containsMatchIn(t)) return true
        return BARE_MESSAGE.matches(t) || t == "call" || t == "call pannu"
    }

    fun whatsappNumber(raw: String, defaultCountryCode: String = "91"): String? {
        val plus = raw.trim().startsWith("+")
        var digits = raw.filter(Char::isDigit)
        if (digits.isEmpty()) return null
        if (!plus) {
            digits = digits.trimStart('0')
            if (digits.length == 10) digits = defaultCountryCode + digits
        }
        return digits.takeIf { it.length in 11..15 }
    }
}
