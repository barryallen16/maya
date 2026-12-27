package app.maya.agent.core

data class ContactMatchResult(
    val correctedText: String,
    val matchedNames: List<String>,
)

data class ContactPhoneRow(
    val name: String,
    val number: String,
    val contactId: Long = 0L,
    val onWhatsApp: Boolean = false,
    val primary: Boolean = false,
    val mobile: Boolean = false,
    val timesContacted: Int = 0,
)

object ContactMatcher {
    private val STOP_WORDS = setOf(
        "open", "send", "message", "messages", "msg", "text", "whatsapp", "instagram",
        "telegram", "youtube", "spotify", "chrome", "settings", "phone", "call", "dial",
        "mail", "email", "gmail", "play", "search", "timer", "alarm", "wifi", "bluetooth",
        "display", "brightness", "stop", "cancel", "wait", "hello", "hey", "maya", "please",
        "tell", "ask", "reply", "ping", "read", "show", "check", "from", "with", "that",
        "this", "what", "when", "where", "have", "been", "will", "would", "could", "should",
        "just", "now", "then", "also", "after", "before", "into", "onto", "about", "here",
        "there", "good", "morning", "night", "yeah", "okay", "sure", "done", "back", "home",
        "anuppu", "anuppunga", "sollu", "sollunga", "sollittu", "solliduchu", "appadinnu",
        "pannu", "pannunga", "panna", "panni", "pandradha", "pandradhu", "pandren", "panren",
        "podu", "podunga", "vaika", "vai", "edhu", "eppo", "enga", "enna", "ennenna",
        "saaptiya", "varen", "irukku", "irukka", "irukken", "irukkum", "irukkira",
        "ippa", "ippo", "indha", "andha", "unga", "avanga", "namma", "yaaroda", "aagudhu",
        "vandhu", "vandha", "vandhuttaen", "vandhuttiya", "vandhirukkiya", "edhana", "oru",
        "paattu", "padichu", "maathu", "maathunga", "change", "edit", "remove", "latest",
        "video", "content", "channel", "discord", "rapido", "facebook", "app", "box", "mark",
        "illa", "illai", "vendam", "venam", "aama", "sari", "seri", "bhejo", "pampu",
        "pampinchu", "nahi", "haan", "avunu", "vaddu",
    )

    private val SUFFIX_REGEX = Regex(
        "^([\\p{L}\\p{M}\\s]+?)(-(?:kku|kitta|kita|oda|od|ku|ke|ko|se|ki|ka|la|le|nu|na|க்கு|கிட்ட|ஓட|को|से|की|का|కు|కి|తో)|(?:kku|kitta|ku|க்கு|கிட்ட))$",
        RegexOption.IGNORE_CASE,
    )
    private val WORD_REGEX = Regex("[\\p{L}\\p{M}]+(?:-[\\p{L}\\p{M}]+)?")

    class ContactIndex internal constructor(
        internal val singleContacts: List<IndexedContact>,
        internal val multiContacts: List<IndexedContact>,
    ) {
        val isEmpty: Boolean get() = singleContacts.isEmpty() && multiContacts.isEmpty()
    }

    fun buildIndex(contacts: List<String>): ContactIndex {
        if (contacts.isEmpty()) return ContactIndex(emptyList(), emptyList())
        val indexed = contacts
            .map { it.trim() }
            .filter { it.length in 2..64 }
            .distinctBy { it.lowercase() }
            .mapNotNull { display ->
                val cleanLower = display.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), "").replace(Regex("\\s+"), " ").trim()
                if (cleanLower.length < 2) null
                else IndexedContact(display, cleanLower, phonetic(cleanLower), cleanLower.split(' ').size)
            }
        return ContactIndex(
            singleContacts = indexed.filter { it.wordCount == 1 },
            multiContacts = indexed.filter { it.wordCount in 2..3 },
        )
    }

    fun match(text: String, contacts: List<String>): ContactMatchResult {
        if (text.isBlank() || contacts.isEmpty()) return ContactMatchResult(text, emptyList())
        return match(text, buildIndex(contacts))
    }

    fun match(text: String, index: ContactIndex): ContactMatchResult {
        if (text.isBlank() || index.isEmpty) return ContactMatchResult(text, emptyList())
        val singleContacts = index.singleContacts
        val multiContacts = index.multiContacts
        val tokens = WORD_REGEX.findAll(text).toList()
        if (tokens.isEmpty()) return ContactMatchResult(text, emptyList())

        val replacements = ArrayList<Pair<IntRange, String>>()
        val matched = LinkedHashSet<String>()
        var i = 0
        while (i < tokens.size) {
            var multiHit: Pair<Int, String>? = null
            if (multiContacts.isNotEmpty()) {
                for (span in listOf(3, 2)) {
                    if (i + span > tokens.size) continue
                    val start = tokens[i].range.first
                    val end = tokens[i + span - 1].range.last
                    val phrase = text.substring(start, end + 1)
                    if (!phrase.contains(' ')) continue
                    val (stem, suffix) = splitSuffix(phrase)
                    val best = bestContact(stem, multiContacts)
                    if (best != null) {
                        multiHit = span to "$best$suffix"
                        matched.add(best)
                        replacements.add((start..end) to "$best$suffix")
                        break
                    }
                }
            }
            if (multiHit != null) {
                i += multiHit.first
                continue
            }

            val tok = tokens[i]
            val (stem, suffix) = splitSuffix(tok.value)
            val stemLower = stem.lowercase()
            if (stemLower.length >= 3 && stemLower !in STOP_WORDS) {
                val best = bestContact(stem, singleContacts)
                if (best != null) {
                    matched.add(best)
                    val replacement = "$best$suffix"
                    if (replacement != tok.value) {
                        replacements.add(tok.range to replacement)
                    }
                }
            }
            i++
        }

        if (replacements.isEmpty()) {
            return ContactMatchResult(text, matched.toList())
        }
        val sb = StringBuilder(text)
        for ((range, replacement) in replacements.asReversed()) {
            sb.replace(range.first, range.last + 1, replacement)
        }
        return ContactMatchResult(sb.toString(), matched.toList())
    }

    private fun splitSuffix(token: String): Pair<String, String> {
        val m = SUFFIX_REGEX.matchEntire(token) ?: return token to ""
        val stem = m.groupValues[1]
        val suffix = m.groupValues[2]
        return if (stem.length >= 3) stem to suffix else token to ""
    }

    private fun bestContact(raw: String, contacts: List<IndexedContact>): String? {
        val lower = raw.trim().lowercase()
        if (lower.length < 3) return null
        val exact = contacts.filter { it.lower == lower }
        if (exact.size == 1) return exact[0].display
        if (exact.size > 1) return null

        val pQuery = phonetic(lower)
        val pMatches = contacts.filter { it.phonetic == pQuery && pQuery.length >= 3 }
        if (pMatches.size == 1) return pMatches[0].display
        if (pMatches.size > 1) return null

        if (lower.length < 6) return null
        val maxDist = if (pQuery.length >= 9) 2 else 1
        var best: IndexedContact? = null
        var bestDist = Int.MAX_VALUE
        var tied = false
        for (c in contacts) {
            if (kotlin.math.abs(c.phonetic.length - pQuery.length) > maxDist) continue
            val dRaw = editDistance(lower, c.lower)
            val dPhon = editDistance(pQuery, c.phonetic)
            val candidateDist = minOf(dRaw, dPhon)
            val allowed = when {
                candidateDist == 1 && dRaw == 1 -> lower.length >= 6 && c.lower.length >= 6
                candidateDist == 1 -> pQuery.length >= 6 && c.phonetic.length >= 6 && dRaw <= 2
                candidateDist == 2 -> pQuery.length >= 9 && c.phonetic.length >= 9 && dRaw <= 2 && c.lower.firstOrNull() == lower.firstOrNull()
                else -> false
            }
            if (!allowed) continue
            if (candidateDist < bestDist) {
                bestDist = candidateDist
                best = c
                tied = false
            } else if (candidateDist == bestDist) {
                tied = true
            }
        }
        return if (!tied) best?.display else null
    }

    internal fun phonetic(input: String): String {
        var s = input.lowercase().replace(Regex("[^a-z]"), "")
        if (s.isEmpty()) return s
        s = s
            .replace("ph", "f")
            .replace("bh", "b")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("zh", "l")
            .replace("sh", "s")
            .replace("ck", "k")
            .replace("qu", "k")
            .replace("w", "v")
            .replace("ee", "i")
            .replace("oo", "u")
            .replace("aa", "a")
            .replace("ai", "e")
            .replace("y", "i")
        val sb = StringBuilder(s.length)
        var prev = '\u0000'
        for (ch in s) {
            if (ch != prev) sb.append(ch)
            prev = ch
        }
        return sb.toString()
    }

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            System.arraycopy(cur, 0, prev, 0, prev.size)
        }
        return prev[b.length]
    }

    internal data class IndexedContact(
        val display: String,
        val lower: String,
        val phonetic: String,
        val wordCount: Int,
    )

    fun normalizeWhatsAppNumber(raw: String, defaultCountryCode: String = "91"): String? {
        val plus = raw.trim().startsWith("+")
        var digits = raw.filter(Char::isDigit)
        if (digits.isEmpty()) return null
        if (!plus) {
            digits = digits.trimStart('0')
            if (digits.length == 10) digits = defaultCountryCode + digits
        }
        return digits.takeIf { it.length in 11..15 }
    }

    fun pickBestWhatsAppNumber(
        contactName: String,
        rows: List<ContactPhoneRow>,
        defaultCountryCode: String = "91",
    ): String? {
        val want = contactName.trim()
        if (want.isEmpty() || rows.isEmpty()) return null
        val merged = LinkedHashMap<String, ContactPhoneRow>()
        val contactIds = HashSet<Long>()
        for (row in rows) {
            if (!row.name.trim().equals(want, ignoreCase = true)) continue
            if (row.contactId != 0L) contactIds.add(row.contactId)
            val normalized = normalizeWhatsAppNumber(row.number, defaultCountryCode) ?: continue
            val prev = merged[normalized]
            merged[normalized] = if (prev == null) row.copy(number = normalized) else prev.copy(
                onWhatsApp = prev.onWhatsApp || row.onWhatsApp,
                primary = prev.primary || row.primary,
                mobile = prev.mobile || row.mobile,
                timesContacted = maxOf(prev.timesContacted, row.timesContacted),
            )
        }
        if (contactIds.size > 1) return null
        val list = merged.values.toList()
        if (list.isEmpty()) return null
        if (list.size == 1) return list[0].number
        val primaries = list.filter { it.primary }
        if (primaries.size == 1) return primaries[0].number
        val whatsapp = list.filter { it.onWhatsApp }
        if (whatsapp.size == 1) return whatsapp[0].number
        return null
    }
}
