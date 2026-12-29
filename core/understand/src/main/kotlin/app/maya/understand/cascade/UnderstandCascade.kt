package app.maya.understand.cascade

import app.maya.contracts.DialogueState
import app.maya.contracts.Lang
import app.maya.contracts.LabelledIntent
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.UnderstandTier
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance

/**
 * U8 cascade owner of base design §4.2 (cheapest first; first confident tier wins).
 *
 * Tier order is fixed and forward-only: rules → plan cache → router → labeller. A tier that returns
 * [TierResult.Abstain] passes control to the next; the first [TierResult.Labelled] wins and later
 * tiers are skipped, never run and never allowed to overwrite it. A tier below its confidence
 * threshold (`CascadeConfig.routerConfidence`, `CascadeConfig.labellerConfidence`) counts as
 * abstain and the cascade continues. A tier that throws or returns
 * nothing counts as abstain for that utterance and the cascade continues; the run is recorded in
 * [CascadeTrace] (`decided | abstained | skipped:reason`) with tier names and counts only — no
 * utterance text and no span values (PRIV-1).
 *
 * When every tier abstains the cascade returns [Understanding.Labels] with an empty list; there is
 * no free-agent fallback. Clarify budget is `DialogueState.clarifyBudget` (CLARIFY_BUDGET = 2), not
 * owned here. `shortcut: EOT hold is not implemented (blocked:K0.8), add when the reference weights arrive`
 * — [CascadeConfig.eotEnabled] stays default OFF and is carried in the trace only until then.
 */
class UnderstandCascade(
    private val rules: UnderstandTier,
    private val router: UnderstandTier?,
    private val labeller: UnderstandTier?,
    private val cfg: CascadeConfig = CascadeConfig(),
    private val planCache: UnderstandTier? = null,
) {
    /** Last run's metadata-only trace; a fresh run resets it. */
    var trace: CascadeTrace = CascadeTrace(emptyList(), null, cfg.eotEnabled)
        private set

    /** Contract-faithful entry point: tier order is forward-only and content-free in [trace]. */
    fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding {
        val slots = buildTiers()
        val steps = ArrayList<TierStep>(slots.size)
        var winner: String? = null
        for ((index, slot) in slots.withIndex()) {
            val tier = slot.tier
            if (tier == null) {
                steps += TierStep(slot.name, TierOutcome.SKIPPED, SkipReason.DISABLED, 0)
                continue
            }
            val items = labelOrNull(tier, u, d, ctx, slot.name, steps)
            if (items == null) continue
            if (items.isEmpty()) {
                steps += TierStep(slot.name, TierOutcome.ABSTAINED, null, 0)
                continue
            }
            if (!isConfident(slot.name, items)) {
                steps += TierStep(slot.name, TierOutcome.ABSTAINED, null, items.size)
                continue
            }
            winner = slot.name
            steps += TierStep(slot.name, TierOutcome.DECIDED, null, items.size)
            for (later in index + 1 until slots.size) {
                steps += TierStep(slots[later].name, TierOutcome.SKIPPED, SkipReason.HIGHER_TIER_WON, 0)
            }
            trace = CascadeTrace(steps, winner, cfg.eotEnabled)
            return Understanding.Labels(items)
        }
        trace = CascadeTrace(steps, null, cfg.eotEnabled)
        return Understanding.Labels(emptyList())
    }

    /** Convenience overload for callers without a dialogue state; passes an empty one. */
    fun understand(u: Utterance, ctx: TurnCtx): Understanding = understand(u, emptyDialogueState(u.lang), ctx)

    /** Runs one tier; a throw or a null result counts as abstain and is recorded in [steps]. */
    private fun labelOrNull(
        tier: UnderstandTier,
        u: Utterance,
        d: DialogueState,
        ctx: TurnCtx,
        name: String,
        steps: MutableList<TierStep>,
    ): List<LabelledIntent>? = try {
        when (val result = tier.label(u, d, ctx)) {
            is TierResult.Labelled -> result.items
            TierResult.Abstain -> emptyList()
        }
    } catch (t: Throwable) {
        steps += TierStep(name, TierOutcome.ABSTAINED, SkipReason.THREW, 0)
        null
    }

    /** §4.2 thresholds: router confident at ≥ 0.8, labeller at ≥ 0.6 per intent. */
    private fun isConfident(name: String, items: List<LabelledIntent>): Boolean = when (name) {
        "router" -> items.all { it.confidence >= cfg.routerConfidence }
        "labeller" -> items.all { it.confidence >= cfg.labellerConfidence }
        else -> true
    }

    /** Fixed cascade order with the configured tiers; a null tier is carried as a disabled slot. */
    private fun buildTiers(): List<Slot> = listOf(
        Slot("rules", rules),
        Slot("planCache", planCache),
        Slot("router", router),
        Slot("labeller", labeller.takeIf { cfg.maxLabellerAttempts >= 1 }),
    )

    /** One tier slot in fixed order: [name] is the trace name, [tier] is null when disabled. */
    private data class Slot(val name: String, val tier: UnderstandTier?)

    /** Minimal idle dialogue state when the caller has none; the cascade owns no conversation state. */
    private fun emptyDialogueState(lang: Lang): DialogueState = DialogueState(
        turnId = TurnId(0),
        epoch = 0,
        lang = lang,
        queue = emptyList(),
        partial = null,
        flowCursor = null,
        filled = emptyMap(),
        pending = null,
        lastOutcome = null,
        clarifyBudget = 2,
        lastUtteranceText = null,
    )
}
