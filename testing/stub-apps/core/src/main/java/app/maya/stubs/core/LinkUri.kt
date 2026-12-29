package app.maya.stubs.core

import java.io.ByteArrayOutputStream

class LinkUri private constructor(
    val raw: String,
    val scheme: String,
    val host: String,
    val rawPath: String,
    val rawQuery: String?,
) {
    val isOpaque: Boolean get() = host.isEmpty() && !raw.substringAfter(':', "").startsWith("//")

    val pathSegments: List<String>
        get() = rawPath.split('/').filter { it.isNotEmpty() }.map { decode(it, plusAsSpace = false) }

    fun query(name: String): String? = queryPairs().firstOrNull { it.first == name }?.second

    fun queryPairs(): List<Pair<String, String>> = parseQuery(rawQuery)

    companion object {
        fun parse(text: String): LinkUri {
            val raw = text.trim()
            val noFragment = raw.substringBefore('#')
            val colon = noFragment.indexOf(':')
            val schemeOk = colon > 0 && noFragment.substring(0, colon).all { it.isLetterOrDigit() || it in "+-." } &&
                noFragment[0].isLetter()
            val scheme = if (schemeOk) noFragment.substring(0, colon).lowercase() else ""
            val rest = if (schemeOk) noFragment.substring(colon + 1) else noFragment
            if (rest.startsWith("//")) {
                val afterSlashes = rest.substring(2)
                val authorityEnd = afterSlashes.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) afterSlashes.length else it }
                val authority = afterSlashes.substring(0, authorityEnd)
                val host = authority.substringAfterLast('@').substringBefore(':').lowercase()
                val pathAndQuery = afterSlashes.substring(authorityEnd)
                return LinkUri(raw, scheme, host, pathAndQuery.substringBefore('?'), pathAndQuery.substringAfter('?', "").takeIf { '?' in pathAndQuery })
            }
            val q = rest.indexOf('?')
            return if (q >= 0) {
                LinkUri(raw, scheme, "", rest.substring(0, q), rest.substring(q + 1))
            } else {
                LinkUri(raw, scheme, "", rest, null)
            }
        }

        fun parseQuery(rawQuery: String?): List<Pair<String, String>> {
            if (rawQuery.isNullOrEmpty()) return emptyList()
            return rawQuery.split('&').filter { it.isNotEmpty() }.map { part ->
                val eq = part.indexOf('=')
                if (eq < 0) {
                    decode(part, plusAsSpace = true) to ""
                } else {
                    decode(part.substring(0, eq), plusAsSpace = true) to decode(part.substring(eq + 1), plusAsSpace = true)
                }
            }
        }

        fun decode(text: String, plusAsSpace: Boolean): String {
            if ('%' !in text && !(plusAsSpace && '+' in text)) return text
            val out = ByteArrayOutputStream(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '%' && i + 2 < text.length && hex(text[i + 1]) >= 0 && hex(text[i + 2]) >= 0) {
                    out.write(hex(text[i + 1]) * 16 + hex(text[i + 2]))
                    i += 3
                } else if (c == '+' && plusAsSpace) {
                    out.write(' '.code)
                    i++
                } else if (Character.isHighSurrogate(c) && i + 1 < text.length) {
                    out.write(text.substring(i, i + 2).toByteArray(Charsets.UTF_8))
                    i += 2
                } else {
                    out.write(c.toString().toByteArray(Charsets.UTF_8))
                    i++
                }
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        private fun hex(c: Char): Int = when (c) {
            in '0'..'9' -> c - '0'
            in 'a'..'f' -> c - 'a' + 10
            in 'A'..'F' -> c - 'A' + 10
            else -> -1
        }
    }
}
