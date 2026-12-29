package app.maya.understand.cascade

enum class TierOutcome { DECIDED, ABSTAINED, SKIPPED }

enum class SkipReason { DISABLED, HIGHER_TIER_WON, NO_TIER, THREW }

data class TierStep(val tier: String, val outcome: TierOutcome, val reason: SkipReason?, val count: Int)

data class CascadeTrace(
    val steps: List<TierStep>,
    val winner: String?,
    val eotEnabled: Boolean = false,
) {
    val decided: Boolean get() = winner != null
}
