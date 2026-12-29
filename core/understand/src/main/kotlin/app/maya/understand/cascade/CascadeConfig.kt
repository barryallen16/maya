package app.maya.understand.cascade

/**
 * Tunables of the U8 cascade of base design §4.2.
 *
 * The cascade is cheapest-first and forward-only: rules → plan cache → router → labeller; the first
 * tier that returns confident labels wins. [routerConfidence] is the §4.2 router threshold (≥ 0.8
 * when enabled) and [labellerConfidence] is the per-intent labeller threshold (≥ 0.6; below → Ask
 * for the intent). Both thresholds are defaults from the design text. [maxLabellerAttempts] keeps
 * it a single pass (one labeller call per utterance, no retry loop); clarify budget lives in
 * `DialogueState.clarifyBudget` (CLARIFY_BUDGET = 2), never in the cascade.
 *
 * [eotEnabled] gates the EOT hold-the-turn behaviour and is default OFF (`blocked:K0.8`); see
 * [UnderstandCascade] for the shortcut note.
 */
data class CascadeConfig(
    val maxLabellerAttempts: Int = 1,
    val eotEnabled: Boolean = false,
    val routerConfidence: Float = ROUTER_CONFIDENCE,
    val labellerConfidence: Float = LABELLER_CONFIDENCE,
) {
    init {
        // One pass only: no retry loop, so the cap is exactly one labeller attempt per utterance.
        require(maxLabellerAttempts == 1) { "cascade caps labeller at one attempt per utterance" }
    }

    companion object {
        /** §4.2: the router is confident at ≥ 0.8 when enabled. */
        const val ROUTER_CONFIDENCE: Float = 0.8f

        /** §4.2: the labeller is confident at ≥ 0.6 per intent. */
        const val LABELLER_CONFIDENCE: Float = 0.6f
    }
}
