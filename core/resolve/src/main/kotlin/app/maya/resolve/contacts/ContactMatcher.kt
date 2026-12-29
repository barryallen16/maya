package app.maya.resolve.contacts

import app.maya.contracts.Candidate
import app.maya.contracts.ContactRef
import app.maya.contracts.ContactsPort
import app.maya.contracts.HeaderMatch
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Value
import app.maya.resolve.misc.PhoneNumbers
import app.maya.text.PhoneticFold

sealed interface ContactMatch {
    data class Resolved(val contact: ContactRef, val score: Float) : ContactMatch

    data class Number(val number: PhoneNumber) : ContactMatch

    data class Ambiguous(val candidates: List<Candidate>) : ContactMatch

    data object NotFound : ContactMatch
}

class ContactMatcher(private val contacts: ContactsPort) {
    private var cached: List<ContactRef> = emptyList()
    private var index: ContactIndex = ContactIndex.build(emptyList())

    fun refresh(): ContactIndex {
        val list = contacts.all()
        if (list != cached) {
            cached = list
            index = ContactIndex.build(list)
        }
        return index
    }

    fun match(spanText: String): ContactMatch {
        val text = spanText.trim()
        if (text.isEmpty()) return ContactMatch.NotFound
        if (PhoneNumbers.looksLikeNumber(text)) {
            PhoneNumbers.toE164(text)?.let { return ContactMatch.Number(it) }
        }
        val queryTokens = PhoneticFold.words(text).filterNot { it in DENYLIST }
        if (queryTokens.isEmpty()) return ContactMatch.NotFound
        val scored = refresh().entries
            .map { it to score(queryTokens, it) }
            .filter { it.second >= CANDIDATE_SCORE }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return ContactMatch.NotFound
        val top = scored[0]
        val second = scored.getOrNull(1)?.second ?: 0
        val resolved = top.second >= RESOLVE_SCORE && top.second - second >= MIN_GAP
        if (resolved) {
            return ContactMatch.Resolved(top.first.ref, top.second / 100f)
        }
        val candidates = scored.take(3).map { (entry, points) ->
            Candidate(
                value = Value.Contact(entry.ref),
                score = points / 100f,
                spokenLabel = spokenLabel(entry),
            )
        }
        return ContactMatch.Ambiguous(candidates)
    }

    fun matchHeader(expected: ContactRef, headerText: String, resolvedNumber: PhoneNumber?): HeaderMatch {
        if (!isVisible(headerText)) return HeaderMatch.BLANK
        val headerDigits = PhoneNumbers.digits(headerText)
        if (headerDigits.length >= 7) {
            val headerNumber = PhoneNumbers.toE164(headerDigits)?.let { PhoneNumbers.digits(it.e164) } ?: headerDigits
            val targets = listOfNotNull(
                resolvedNumber?.let { PhoneNumbers.digits(it.e164) },
                expected.number?.let { PhoneNumbers.digits(it.e164) },
            )
            if (headerNumber in targets) return HeaderMatch.MATCH
        }
        val headerFolded = PhoneticFold.fold(headerText)
        if (headerFolded.isEmpty()) return HeaderMatch.MISMATCH
        val expectedTokens = PhoneticFold.words(expected.displayName)
        if (expectedTokens.isEmpty()) return HeaderMatch.MISMATCH
        val headerTokens = PhoneticFold.words(headerText).filterNot { it in DENYLIST }
        val points = score(headerTokens, IndexedContact(expected, expectedTokens, expectedTokens.joinToString(" ")))
        return if (points >= HEADER_SCORE) HeaderMatch.MATCH else HeaderMatch.MISMATCH
    }

    private fun spokenLabel(entry: IndexedContact): String {
        val name = entry.ref.displayName.trim()
        val names = refresh().entries.count { it.ref.displayName.trim().equals(name, ignoreCase = true) }
        val number = entry.ref.number
        return if (names > 1 && number != null) "$name ${number.e164.takeLast(4)}" else name
    }

    private companion object {
        const val RESOLVE_SCORE = 85
        const val CANDIDATE_SCORE = 60
        const val MIN_GAP = 10
        const val HEADER_SCORE = 90

        val DENYLIST: Set<String> = listOf(
            "paaru", "house", "veetla", "sir", "okay", "appadiye", "playing", "center", "side", "back",
        ).flatMap { PhoneticFold.words(it) }.toSet()

        val CASE_SUFFIX: Set<String> = listOf(
            "kku", "ku", "kitta", "oda", "ke", "ko", "se", "ki", "ka", "la", "le", "nu", "na",
        ).flatMap { PhoneticFold.words(it) }.toSet()

        fun trimSuffixes(queryTokens: List<String>): List<String> {
            val trimmed = queryTokens.dropLastWhile { it in CASE_SUFFIX }
            return trimmed.ifEmpty { queryTokens }
        }

        fun score(queryTokens: List<String>, contact: IndexedContact): Int {
            if (queryTokens.isEmpty() || contact.tokens.isEmpty()) return 0
            val tokens = contact.tokens
            if (queryTokens == tokens) return 100
            val trimmed = trimSuffixes(queryTokens)
            if (trimmed == tokens) return 95
            if (isRunAtStart(trimmed, tokens) || isRunAtStart(tokens, trimmed)) return 90
            if (containsRun(trimmed, tokens) || containsRun(tokens, trimmed)) return 85
            if (allIn(trimmed, tokens) || allIn(tokens, trimmed)) return 85
            val q = trimmed.joinToString(" ")
            val foldSim = similarity(q, contact.fold)
            val tokenSim = trimmed.maxOf { qt -> tokens.maxOf { ct -> similarity(qt, ct) } }
            val best = maxOf(foldSim, tokenSim)
            return if (trimmed.size == tokens.size) best else minOf(best, 89)
        }

        fun similarity(a: String, b: String): Int {
            val maxLen = maxOf(a.length, b.length)
            if (maxLen == 0) return 0
            return (100 * (maxLen - editDistance(a, b))) / maxLen
        }

        fun isRunAtStart(run: List<String>, wider: List<String>): Boolean =
            wider.size > run.size && wider.subList(0, run.size) == run

        fun containsRun(run: List<String>, wider: List<String>): Boolean {
            if (run.size >= wider.size) return false
            for (start in 0..wider.size - run.size) {
                if (wider.subList(start, start + run.size) == run) return true
            }
            return false
        }

        fun allIn(small: List<String>, large: List<String>): Boolean {
            if (small.size > large.size) return false
            return small.all { it in large }
        }

        fun editDistance(a: String, b: String): Int {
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

        fun isVisible(text: String): Boolean {
            if (text.isEmpty()) return false
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                if (Character.isWhitespace(cp)) continue
                val type = Character.getType(cp)
                if (type == Character.FORMAT.toInt() || type == Character.CONTROL.toInt()) continue
                return true
            }
            return false
        }
    }
}
