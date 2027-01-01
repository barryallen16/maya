package app.maya.agent.core

data class NumberNoteResult(val digits: String?) {
    val needsDigits: Boolean get() = digits == null
}

object NumberNote {
    private val WAKE_PREFIX = Regex("^(?:hey\\s+|ok\\s+|hi\\s+)?maya[,\\s]+", RegexOption.IGNORE_CASE)
    private val PLEASE_PREFIX = Regex("^please\\s+", RegexOption.IGNORE_CASE)

    private val INTENT_PATTERNS = listOf(
        Regex("\\b(?:note|write|jot|take|keep)\\s+(?:down\\s+)?(?:this\\s+|the\\s+|a\\s+)?(?:phone\\s+|mobile\\s+)?(?:number|no|num)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bsave\\s+(?:this\\s+|the\\s+|a\\s+)?(?:phone\\s+|mobile\\s+)?(?:number|no|num)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bremember\\s+(?:this\\s+|the\\s+)?(?:phone\\s+|mobile\\s+)?(?:number|no|num)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bdictate\\s+(?:a\\s+|this\\s+|the\\s+)?(?:phone\\s+|mobile\\s+)?(?:number|no|num)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:oru\\s+)?(?:number|no|num)\\s+(?:soldran|soldren|solren|solra|solluren|sollunga)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:number|no|num)(?:-?(?:a|ah|ai|va|vai))?\\s+(?:note|save|ezhuthiko|eludhiko|ezhudhu|eludhu|ezhuthunga|eluthunga)(?:\\s+(?:panniko|pannu|pannunga|panni\\s+vidu|vaiko|vai))?\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:indha|intha)\\s+(?:number|no|num)(?:-?(?:a|ah|ai|va|vai))?\\s+(?:note|save|ezhuthiko|eludhiko|ezhudhu|eludhu)\\b", RegexOption.IGNORE_CASE),
        Regex("(?:ஒரு\\s+)?(?:நம்ப(?:ர்|ரை)|எண்(?:ணை)?)\\s+(?:சொல்றேன்|சொல்கிறேன்|நோட்|சேவ்|எழுது)", RegexOption.IGNORE_CASE),
        Regex("(?:இந்த\\s+)?(?:நம்ப(?:ர்|ரை)|எண்(?:ணை)?)\\s+(?:நோட்|சேவ்|எழுது)", RegexOption.IGNORE_CASE),
    )

    private val WORD_DIGITS = mapOf(
        "zero" to '0',
        "oh" to '0',
        "poojiyam" to '0',
        "poojyam" to '0',
        "pujyam" to '0',
        "soonyam" to '0',
        "sunyam" to '0',
        "பூஜ்ஜியம்" to '0',
        "சூன்யம்" to '0',
        "ஜீரோ" to '0',
        "one" to '1',
        "onnu" to '1',
        "ondru" to '1',
        "ஒன்னு" to '1',
        "ஒன்று" to '1',
        "ஒன்" to '1',
        "two" to '2',
        "rendu" to '2',
        "irandu" to '2',
        "ரெண்டு" to '2',
        "இரண்டு" to '2',
        "டூ" to '2',
        "three" to '3',
        "moonu" to '3',
        "moondru" to '3',
        "மூனு" to '3',
        "மூணு" to '3',
        "மூன்று" to '3',
        "திரீ" to '3',
        "four" to '4',
        "naalu" to '4',
        "naangu" to '4',
        "நாலு" to '4',
        "நான்கு" to '4',
        "ஃபோர்" to '4',
        "five" to '5',
        "anju" to '5',
        "aindhu" to '5',
        "ainthu" to '5',
        "அஞ்சு" to '5',
        "ஐந்து" to '5',
        "ஃபைவ்" to '5',
        "six" to '6',
        "aaru" to '6',
        "ஆறு" to '6',
        "சிக்ஸ்" to '6',
        "seven" to '7',
        "ezhu" to '7',
        "ஏழு" to '7',
        "செவன்" to '7',
        "eight" to '8',
        "ettu" to '8',
        "எட்டு" to '8',
        "எய்ட்" to '8',
        "nine" to '9',
        "onbadhu" to '9',
        "ombodhu" to '9',
        "onbathu" to '9',
        "ombathu" to '9',
        "ஒன்பது" to '9',
        "நைன்" to '9',
    )

    private val PLUS_WORDS = setOf("+", "plus", "ப்ளஸ்", "பிளஸ்")
    private val DOUBLE_WORDS = setOf("double", "டபுள்")
    private val TRIPLE_WORDS = setOf("triple", "டிரிபிள்")
    private val SEPARATORS = Regex("[\\s\\-_(),.:;/!?\\[\\]]+")

    fun isIntent(raw: String): Boolean {
        val text = normalize(raw)
        if (text.isEmpty()) return false
        return INTENT_PATTERNS.any { it.containsMatchIn(text) }
    }

    fun parse(raw: String): NumberNoteResult? {
        if (!isIntent(raw)) return null
        return NumberNoteResult(digits = extractDigits(raw))
    }

    fun extractDigits(raw: String): String? {
        val tokens = tokenize(raw)
        if (tokens.isEmpty()) return null
        val out = StringBuilder()
        var repeat = 1
        for (i in tokens.indices) {
            val tok = tokens[i]
            when {
                tok in DOUBLE_WORDS -> {
                    if (repeat > 1) return null
                    repeat = 2
                }
                tok in TRIPLE_WORDS -> {
                    if (repeat > 1) return null
                    repeat = 3
                }
                tok in PLUS_WORDS -> {
                    if (repeat > 1) return null
                    out.append('+')
                }
                tok.all { it.isDigit() } -> {
                    if (repeat > 1 && tok.length != 1) return null
                    repeat(repeat) { out.append(tok) }
                    repeat = 1
                }
                tok == "o" && (out.isNotEmpty() || repeat > 1 || nextIsDigitToken(tokens, i + 1)) -> {
                    repeat(repeat) { out.append('0') }
                    repeat = 1
                }
                WORD_DIGITS.containsKey(tok) -> {
                    val d = WORD_DIGITS.getValue(tok)
                    repeat(repeat) { out.append(d) }
                    repeat = 1
                }
                else -> {
                    if (repeat > 1) return null
                }
            }
        }
        if (repeat > 1) return null
        val candidate = out.toString()
        val plusOk = candidate.indexOf('+') <= 0 && candidate.count { it == '+' } <= 1
        val digitCount = candidate.count(Char::isDigit)
        return candidate.takeIf { plusOk && digitCount in 3..15 }
    }

    fun dialIntent(digits: String): IntentSpec? =
        DeepLinks.build(DeepLinks.DIALER, LinkAction.ENTITY, digits)

    fun groupDigitsForSpeech(digits: String, lang: ReplyLanguage = ReplyLanguages.ENGLISH): String {
        val clean = digits.filter { it.isDigit() || it == '+' }
        if (clean.isEmpty()) return ""
        val hasPlus = clean.startsWith("+")
        val body = clean.removePrefix("+")
        val groups = groupBody(body).map { it.toCharArray().joinToString(" ") }
        val spoken = groups.joinToString(", ")
        if (!hasPlus) return spoken
        val plusWord = when (lang) {
            ReplyLanguages.TAMIL -> "பிளஸ்"
            ReplyLanguages.HINDI -> "प्लस"
            else -> "plus"
        }
        return "$plusWord $spoken"
    }

    fun confirmMessage(digits: String, lang: ReplyLanguage = ReplyLanguages.ENGLISH): String {
        val grouped = groupDigitsForSpeech(digits, lang)
        return when (lang) {
            ReplyLanguages.TAMIL -> "$grouped - இந்த நம்பர் தானா? Dialer-ல open பண்ணவா?"
            ReplyLanguages.HINDI -> "क्या नंबर $grouped सही है? Dialer में खोलूँ?"
            else -> "Got $grouped. Open it in the dialer?"
        }
    }

    private fun groupBody(body: String): List<String> = when {
        body.length <= 5 -> listOf(body)
        body.length == 7 -> listOf(body.substring(0, 3), body.substring(3))
        body.length == 8 -> listOf(body.substring(0, 4), body.substring(4))
        body.length == 10 -> listOf(body.substring(0, 5), body.substring(5))
        body.length == 11 -> listOf(body.substring(0, 3), body.substring(3, 7), body.substring(7))
        body.length == 12 && body.startsWith("91") -> listOf(
            body.substring(0, 2),
            body.substring(2, 7),
            body.substring(7),
        )
        else -> body.chunked(3)
    }

    private fun nextIsDigitToken(tokens: List<String>, index: Int): Boolean {
        val tok = tokens.getOrNull(index) ?: return false
        return tok.all { it.isDigit() } || WORD_DIGITS.containsKey(tok) || tok in DOUBLE_WORDS || tok in TRIPLE_WORDS
    }

    private fun tokenize(raw: String): List<String> =
        raw.lowercase()
            .replace("+", " + ")
            .split(SEPARATORS)
            .filter { it.isNotEmpty() }

    private fun normalize(raw: String): String =
        raw.trim()
            .replace(WAKE_PREFIX, "")
            .replace(PLEASE_PREFIX, "")
            .trimEnd('.', '!', '?')
            .replace(Regex("\\s+"), " ")
            .trim()
}
