package app.maya.stubs.core

import java.io.ByteArrayOutputStream

/**
 * A lenient URI split into the parts the stubs need. android.net.Uri is unavailable in JVM unit
 * tests and java.net.URI rejects the unencoded text other callers may send, so this parser never
 * throws. It handles hierarchical links (`https://host/path?query`) and opaque ones
 * (`google.navigation:q=...`, `geo:0,0?q=...`, `spotify:search:...`).
 */
class LinkUri private constructor(
    val raw: String,
    /** Lower case, or "" when the text has no scheme. */
    val scheme: String,
    /** Lower case host without port or user info; "" for opaque links. */
    val host: String,
    /** The path still percent-encoded ("" when absent). For opaque links, the part before '?'. */
    val rawPath: String,
    /** The query string without '?', still encoded, or null. */
    val rawQuery: String?,
) {
    val isOpaque: Boolean get() = host.isEmpty() && !raw.substringAfter(':', "").startsWith("//")

    /** Decoded path segments, empty ones dropped. */
    val pathSegments: List<String>
        get() = rawPath.split('/').filter { it.isNotEmpty() }.map { decode(it, plusAsSpace = false) }

    /** The first value of [name] in the query, decoded ('+' as space, as android.net.Uri does). */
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
            // Opaque: "q=Chennai&mode=d" for google.navigation, "0,0?q=..." for geo.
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

        /** Percent-decodes UTF-8. Malformed escapes are kept as written instead of failing. */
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
                    // Keep surrogate pairs together so emoji survive.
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
