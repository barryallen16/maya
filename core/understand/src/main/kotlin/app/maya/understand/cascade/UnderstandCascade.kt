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

class UnderstandCascade(
    private val rules: UnderstandTier,
    private val router: UnderstandTier?,
    private val labeller: UnderstandTier?,
    private val cfg: CascadeConfig = CascadeConfig(),
    private val planCache: UnderstandTier? = null,
) {
    var trace: CascadeTrace = CascadeTrace(emptyList(), null, cfg.eotEnabled)
        private set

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

    fun understand(u: Utterance, ctx: TurnCtx): Understanding = understand(u, emptyDialogueState(u.lang), ctx)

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

    private fun isConfident(name: String, items: List<LabelledIntent>): Boolean = when (name) {
        "router" -> items.all { it.confidence >= cfg.routerConfidence }
        "labeller" -> items.all { it.confidence >= cfg.labellerConfidence }
        else -> true
    }

    private fun buildTiers(): List<Slot> = listOf(
        Slot("rules", rules),
        Slot("planCache", planCache),
        Slot("router", router),
        Slot("labeller", labeller.takeIf { cfg.maxLabellerAttempts >= 1 }),
    )

    private data class Slot(val name: String, val tier: UnderstandTier?)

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
