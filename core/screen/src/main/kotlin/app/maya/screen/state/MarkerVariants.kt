package app.maya.screen.state

import app.maya.contracts.ScreenSnapshot

/**
 * Runtime facts about the device that OEM/version variants match against. Base design §5.2
 * (`variants [{markers | oem, appVersionRange, ...}]`).
 */
data class VariantEnvironment(
    val oem: String? = null,
    val appVersion: String? = null,
)

/**
 * One runtime layout variant: its marker selectors decide whether it applies, and its selector
 * overrides replace the model's selectors for that snapshot. Base design §5.2 (`variants`).
 */
data class MarkerVariant(
    val key: String,
    val markers: List<String>,
    val selectorsOverride: Map<String, String> = emptyMap(),
    val statesOverride: List<StateSpec> = emptyList(),
    val oem: String? = null,
    val appVersionRange: String? = null,
)

/**
 * Picks the variant that applies to a snapshot. Marker variants win first; otherwise the most
 * specific `oem`/version-range variant wins, and the base model is used when none matches.
 * Base design §5.2.
 */
object MarkerVariants {
    /** Returns the chosen variant, or null when the base model applies. */
    fun choose(
        snapshot: ScreenSnapshot,
        variants: List<MarkerVariant>,
        env: VariantEnvironment = VariantEnvironment(),
    ): MarkerVariant? {
        val markerHit = variants.firstOrNull { variant ->
            variant.markers.isNotEmpty() && variant.markers.all { StateMatcher.exists(snapshot, it) }
        }
        if (markerHit != null) return markerHit
        return variants.filter { it.matchesEnvironment(env) }.maxByOrNull { it.specificity() }
    }

    /** Model selectors with [variant]'s overrides applied; [variant] null leaves them unchanged. */
    fun applySelectors(base: Map<String, String>, variant: MarkerVariant?): Map<String, String> {
        variant ?: return base
        return LinkedHashMap(base).apply { putAll(variant.selectorsOverride) }
    }

    /** Model states with [variant]'s overrides applied; [variant] null leaves them unchanged. */
    fun applyStates(base: List<StateSpec>, variant: MarkerVariant?): List<StateSpec> {
        variant ?: return base
        return if (variant.statesOverride.isEmpty()) base else variant.statesOverride
    }

    /** True when every declared OEM/version constraint of [variant] holds for [env]. */
    private fun MarkerVariant.matchesEnvironment(env: VariantEnvironment): Boolean =
        oemOrVersionOnly() &&
            (oem == null || oem.equals(env.oem, ignoreCase = true)) &&
            (appVersionRange == null || versionInRange(env.appVersion, appVersionRange))

    /** A marker variant is chosen by its markers, never by an OEM/version match alone. */
    private fun MarkerVariant.oemOrVersionOnly(): Boolean = markers.isEmpty()

    /** An `oem` constraint outranks a version range, which outranks an unconstrained variant. */
    private fun MarkerVariant.specificity(): Int =
        (if (oem != null) 2 else 0) + (if (appVersionRange != null) 1 else 0)

    /** `appVersionRange` is `<lo>..<hi>` (inclusive) over dot-separated version numbers. */
    private fun versionInRange(version: String?, range: String): Boolean {
        val parsed = version?.let(VERSION::matchEntire) ?: return false
        val bounds = range.split("..")
        val lo = bounds.firstOrNull()?.trim()?.let(VERSION::matchEntire)
        val hi = bounds.drop(1).firstOrNull()?.trim()?.let(VERSION::matchEntire)
        if (bounds.size == 2 && (lo == null || hi == null)) return false
        return (lo == null || compare(parsed, lo) >= 0) && (hi == null || compare(parsed, hi) <= 0)
    }

    private fun compare(a: MatchResult, b: MatchResult): Int {
        val left = a.groupValues[1].split('.').map(String::toInt)
        val right = b.groupValues[1].split('.').map(String::toInt)
        for (i in 0 until maxOf(left.size, right.size)) {
            val cmp = (left.getOrNull(i) ?: 0).compareTo(right.getOrNull(i) ?: 0)
            if (cmp != 0) return cmp
        }
        return 0
    }

    private val VERSION = Regex("""(\d+(?:\.\d+)*)""")
}
