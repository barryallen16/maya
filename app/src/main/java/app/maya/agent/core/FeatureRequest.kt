package app.maya.agent.core

data class FeatureRequestDraft(val text: String?) {
    val needsDescription: Boolean get() = text.isNullOrBlank()
}

object FeatureRequest {
    const val MAX_TEXT_CHARS = 500
    const val MAX_VERSION_CHARS = 40
    const val MAX_DEVICE_LABEL_CHARS = 80

    private val WAKE_PREFIX = Regex("^(?:hey\\s+|ok\\s+|hi\\s+)?maya[,\\s]+", RegexOption.IGNORE_CASE)
    private val PLEASE_PREFIX = Regex("^please\\s+", RegexOption.IGNORE_CASE)

    private val INTENT_PATTERNS = listOf(
        Regex("^(?:i\\s+(?:want|would\\s+like)\\s+to\\s+)?(?:request|suggest|submit|propose)\\s+(?:a\\s+)?(?:new\\s+)?feature(?:\\s+request)?(?:\\s*[:\\-,]\\s*|\\s+)(.*)$", RegexOption.IGNORE_CASE),
        Regex("^(?:i\\s+have\\s+a\\s+)?feature\\s+request(?:\\s*[:\\-,]\\s*|\\s+)(.*)$", RegexOption.IGNORE_CASE),
        Regex("^add\\s+(?:a\\s+)?(?:new\\s+)?feature(?:\\s*[:\\-,]\\s*|\\s+)(.*)$", RegexOption.IGNORE_CASE),
        Regex("^(?:puthu|pudhu|new)\\s+feature\\s+(?:venum|add\\s+pannu|add\\s+pannunga|request\\s+pannu|request\\s+pannunga)(?:\\s*[:\\-,]\\s*|\\s+)?(.*)$", RegexOption.IGNORE_CASE),
        Regex("^feature\\s+(?:venum|request\\s+pannu|request\\s+pannunga|add\\s+pannu|add\\s+pannunga)(?:\\s*[:\\-,]\\s*|\\s+)?(.*)$", RegexOption.IGNORE_CASE),
        Regex("^(?:புது\\s+)?(?:feature|ஃபீச்சர்)\\s+(?:வேணும்|ரிக்வெஸ்ட்|வேண்டும்)(?:\\s*[:\\-,]\\s*|\\s+)?(.*)$", RegexOption.IGNORE_CASE),
        Regex("^(?:i\\s+(?:want|would\\s+like)\\s+to\\s+)?(?:request|suggest|submit|propose)\\s+(?:a\\s+)?(?:new\\s+)?feature(?:\\s+request)?$", RegexOption.IGNORE_CASE),
        Regex("^(?:i\\s+have\\s+a\\s+)?feature\\s+request$", RegexOption.IGNORE_CASE),
        Regex("^add\\s+(?:a\\s+)?(?:new\\s+)?feature$", RegexOption.IGNORE_CASE),
    )

    private val LEADING_CONNECTOR = Regex("^(?:[:\\-,]+|(?:to|for|that|about|saying|nu|nnu|ன்னு|னு)\\s+)+", RegexOption.IGNORE_CASE)
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val PHONE = Regex("(?<!\\w)\\+?\\d[\\d\\s\\-()]{7,}\\d(?!\\w)")
    private val SECRET_ASSIGN = Regex("(?i)\\b(?:api[_-]?key|access[_-]?token|auth[_-]?token|client[_-]?secret|secret|password|token)\\s*[:=]\\s*\\S+")
    private val BEARER = Regex("(?i)\\bbearer\\s+[A-Za-z0-9._\\-]{8,}")
    private val KNOWN_KEY = Regex("\\b(?:sk-|AIza|ghp_|gho_|xox[baprs]-)[A-Za-z0-9_\\-]{8,}")
    private val REDACTED = "[redacted]"

    fun isIntent(raw: String): Boolean = parse(raw) != null

    fun parse(raw: String): FeatureRequestDraft? {
        val text = normalize(raw)
        if (text.isEmpty()) return null
        for (pattern in INTENT_PATTERNS) {
            val match = pattern.matchEntire(text) ?: continue
            val rest = match.groupValues.getOrNull(1).orEmpty()
            val cleaned = cleanDescription(rest)
            return FeatureRequestDraft(text = cleaned)
        }
        return null
    }

    fun buildPayloadJson(
        text: String,
        appVersion: String,
        timestampMillis: Long,
        deviceLabel: String? = null,
    ): String? {
        val cleanText = sanitize(text).trim().take(MAX_TEXT_CHARS)
        if (cleanText.isEmpty()) return null
        val cleanVersion = sanitize(appVersion).trim().take(MAX_VERSION_CHARS).ifEmpty { "unknown" }
        val cleanDevice = deviceLabel?.let { sanitize(it).trim().take(MAX_DEVICE_LABEL_CHARS) }?.takeIf { it.isNotEmpty() }
        val sb = StringBuilder()
        sb.append('{')
        sb.append("\"text\":").append(jsonString(cleanText))
        sb.append(",\"appVersion\":").append(jsonString(cleanVersion))
        sb.append(",\"timestampMillis\":").append(timestampMillis)
        if (cleanDevice != null) {
            sb.append(",\"deviceLabel\":").append(jsonString(cleanDevice))
        }
        sb.append('}')
        return sb.toString()
    }

    private fun normalize(raw: String): String =
        raw.trim()
            .replace(WAKE_PREFIX, "")
            .replace(PLEASE_PREFIX, "")
            .trimEnd('.', '!', '?')
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun cleanDescription(raw: String): String? {
        val cleaned = raw.trim()
            .replace(LEADING_CONNECTOR, "")
            .replace(Regex("^[:\\-,]+\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_TEXT_CHARS)
        return cleaned.takeIf { it.any(Char::isLetterOrDigit) }
    }

    private fun sanitize(raw: String): String =
        raw.replace(SECRET_ASSIGN, REDACTED)
            .replace(BEARER, REDACTED)
            .replace(KNOWN_KEY, REDACTED)
            .replace(EMAIL, REDACTED)
            .replace(PHONE, REDACTED)

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
