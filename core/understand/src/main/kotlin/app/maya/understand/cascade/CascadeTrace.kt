package app.maya.understand.cascade

/** What one cascade tier did on this utterance. Base design §4.2 tier order. */
enum class TierOutcome { DECIDED, ABSTAINED, SKIPPED }

/** Why a tier did not run; a closed reason, never utterance text. */
enum class SkipReason { DISABLED, HIGHER_TIER_WON, NO_TIER, THREW }

/** One tier's entry in [CascadeTrace]; names only, never content (PRIV-1). */
data class TierStep(val tier: String, val outcome: TierOutcome, val reason: SkipReason?, val count: Int)

/**
 * Metadata-only record of a cascade run for observability.
 *
 * Every field is a tier name, an outcome enum, a count or a switch — no utterance text and no span
 * value (PRIV-1). [steps] is in fixed cascade order; [winner] names the tier that returned labels,
 * or null when every tier abstained; [eotEnabled] mirrors `CascadeConfig.eotEnabled` (default OFF,
 * `blocked:K0.8`).
 */
data class CascadeTrace(
    val steps: List<TierStep>,
    val winner: String?,
    val eotEnabled: Boolean = false,
) {
    /** True when the run committed to one tier; later tiers are skipped, never re-run. */
    val decided: Boolean get() = winner != null
}
