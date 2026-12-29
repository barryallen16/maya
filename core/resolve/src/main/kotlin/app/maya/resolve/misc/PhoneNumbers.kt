package app.maya.resolve.misc

import app.maya.contracts.PhoneNumber

object PhoneNumbers {
    private const val DEFAULT_COUNTRY_CODE = "91"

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

    fun looksLikeNumber(text: String): Boolean {
        val stripped = text.trim()
        if (stripped.isEmpty()) return false
        val body = stripped.replace(Regex("[\\s\\-()]"), "")
        return body.isNotEmpty() && body[0].let { it == '+' || it.isDigit() } &&
            body.drop(if (body[0] == '+') 1 else 0).all(Char::isDigit) &&
            toE164(stripped) != null
    }

    fun digits(raw: String): String = raw.filter(Char::isDigit)
}
