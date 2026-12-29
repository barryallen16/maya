package app.maya.resolve.misc

import app.maya.contracts.PhoneNumber

/**
 * E.164 normalisation for raw digits in a span. Base design §4.4 ("raw numbers → `Value.Number`").
 *
 * Accepts `+`-prefixed numbers and bare digits; a bare 10-digit subscriber number gets the default
 * country code (91). Anything shorter than 7 or longer than 15 digits is not a number.
 */
object PhoneNumbers {
    private const val DEFAULT_COUNTRY_CODE = "91"

    /** E.164 form of [raw], or null when [raw] is not a phone number. */
    fun toE164(raw: String): PhoneNumber? {
        val trimmed = raw.trim()
        val digits = trimmed.filter(Char::isDigit)
        if (digits.length !in 7..15) return null
        var national = digits
        if (!trimmed.startsWith("+")) {
            national = national.trimStart('0')
            if (national.length == 10) national = DEFAULT_COUNTRY_CODE + national
        }
        return if (national.length in 11..15) PhoneNumber("+$national") else null
    }

    /** True when [text] is a raw phone number (optional `+`, spaces, hyphens and parentheses only). */
    fun looksLikeNumber(text: String): Boolean {
        val stripped = text.trim()
        if (stripped.isEmpty()) return false
        val body = stripped.replace(Regex("[\\s\\-()]"), "")
        return body.isNotEmpty() && body[0].let { it == '+' || it.isDigit() } &&
            body.drop(if (body[0] == '+') 1 else 0).all(Char::isDigit) &&
            toE164(stripped) != null
    }

    /** Digits of [e164] or of a raw number; used to compare headers and resolved numbers. */
    fun digits(raw: String): String = raw.filter(Char::isDigit)
}
