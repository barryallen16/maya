package app.maya.screen.state

import app.maya.contracts.Fingerprint
import app.maya.contracts.ScreenSnapshot

/**
 * Structural screen fingerprint: package, activity hint and marker ids/descriptions only.
 * Node `text` is never hashed, so the hash stays stable under text changes. Base design §5.1.
 */
object FingerprintHasher {
    private const val SEPARATOR = '\u0000'

    /** FNV-1a 64-bit over the canonical `pkg`, activity hint and sorted markers. */
    fun hash(pkg: String, activityHint: String?, markers: List<String>): Long {
        var h = FNV_OFFSET
        fun feed(part: String) {
            for (ch in part) {
                h = (h xor ch.code.toLong()) * FNV_PRIME
            }
            h = (h xor SEPARATOR.code.toLong()) * FNV_PRIME
        }
        feed(pkg)
        feed(activityHint ?: "")
        for (marker in markers.sorted()) feed(marker)
        return h
    }

    /** Fingerprint of [snapshot] with its `text` fields excluded from the marker list. */
    fun fingerprint(snapshot: ScreenSnapshot, activityHint: String? = snapshot.fingerprint.activityHint): Fingerprint {
        val pkg = snapshot.fingerprint.pkg
        val markers = snapshot.nodes.mapNotNull { node ->
            val viewId: String? = node.viewId
            val id = viewId?.substringAfter(":id/", viewId).takeIf { !it.isNullOrEmpty() }
            val desc = node.desc.takeIf { it.isNotEmpty() }
            when {
                id != null && desc != null -> "$id=$desc"
                id != null -> id
                desc != null -> desc
                else -> null
            }
        }.distinct()
        return Fingerprint(pkg, activityHint, markers, hash(pkg, activityHint, markers))
    }

    private const val FNV_OFFSET = -3750763034362895579L
    private const val FNV_PRIME = 0x100000001b3L
}
