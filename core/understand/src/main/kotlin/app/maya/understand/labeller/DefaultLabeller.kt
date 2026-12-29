package app.maya.understand.labeller

import app.maya.contracts.DialogueState
import app.maya.contracts.LabelSource
import app.maya.contracts.LlmErrorKind
import app.maya.contracts.LlmPort
import app.maya.contracts.LlmPurpose
import app.maya.contracts.LlmRequest
import app.maya.contracts.LlmResult
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.UnderstandTier
import app.maya.contracts.Understanding
import app.maya.contracts.Utterance
import app.maya.understand.cascade.CascadeConfig

/**
 * Labeller tier of base design §4.2/§4.3: one [LlmPort] call per utterance, strict JSON parsed
 * into labels, an answer placeholder or the `UNSUPPORTED` escape hatch.
 *
 * Failure handling (§4.3): a malformed response is retried exactly once, then the turn yields
 * [LabellerOutput.Unclear] ("I didn't get that" is the caller's line); a `NETWORK`/`TIMEOUT`/
 * `RATE_LIMIT`/`SERVER`/`CANCELLED` call yields [LabellerOutput.Unavailable] so offline rules and
 * the router still work. Nothing is thrown out of the labeller, and no error carries utterance or
 * model text (PRIV-1): a failure is only a closed [LlmErrorKind] name.
 *
 * `confidence` below [CascadeConfig.labellerConfidence] (default 0.6, §4.2) abstains per intent so
 * the cascade can Ask for the intent. The labeller never speaks and never reaches an executor.
 */
class DefaultLabeller(
    private val llm: LlmPort,
    private val promptCtx: LabellerContext = LabellerContext(),
    private val cfg: CascadeConfig = CascadeConfig(),
) : UnderstandTier {
    override val source: LabelSource = LabelSource.LABELLER

    /** Contract tier entry point; never throws. */
    override fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult =
        when (val out = labelOutput(u, d, ctx)) {
            is LabellerOutput.Labels -> {
                val confident = out.items.filter { it.confidence >= cfg.labellerConfidence }
                if (confident.isEmpty()) TierResult.Abstain else TierResult.Labelled(confident)
            }
            is LabellerOutput.Answer,
            LabellerOutput.Unsupported,
            LabellerOutput.Unclear,
            is LabellerOutput.Unavailable,
            -> TierResult.Abstain
        }

    /** Full labeller result for a caller that owns the speech and the refusal lines. Never throws. */
    fun labelOutput(u: Utterance, d: DialogueState, ctx: TurnCtx): LabellerOutput =
        try {
            run(u, d, ctx)
        } catch (e: Throwable) {
            // The labeller is a boundary: an unexpected throw counts as an unavailable call.
            LabellerOutput.Unavailable(LlmErrorKind.SERVER)
        }

    /** One call, one BAD_JSON retry, closed answers. */
    private fun run(u: Utterance, d: DialogueState, ctx: TurnCtx): LabellerOutput {
        val parts = LabellerPrompt.build(u, d, promptCtx)
        val request = LlmRequest(
            stablePrefix = parts.prefix,
            turnPart = parts.turn,
            schemaJson = LabellerResponseSchema.text,
            maxTokens = MAX_TOKENS,
            purpose = LlmPurpose.LABEL,
        )
        val first = call(request, ctx)
        if (first is LlmResult.Err) return LabellerOutput.Unavailable(first.kind)
        val json = (first as LlmResult.Ok).json
        LabellerResponse.parse(json, u)?.let { return it }
        val second = call(request, ctx)
        if (second is LlmResult.Err) return LabellerOutput.Unavailable(second.kind)
        val retried = (second as LlmResult.Ok).json
        return LabellerResponse.parse(retried, u) ?: LabellerOutput.Unclear
    }

    private fun call(req: LlmRequest, ctx: TurnCtx): LlmResult =
        try {
            llm.chatJson(req, ctx)
        } catch (e: Throwable) {
            LlmResult.Err(LlmErrorKind.NETWORK)
        }

    companion object {
        /** §4.3 `max_tokens` for the labeller request. */
        const val MAX_TOKENS: Int = 350

        /** §4.3 model id; kept out of Maya-owned identifiers (ARCH-7) and reported as a gap. */
        const val MODEL: String = "sarvam-105b-conversations"

        /** §4.3 request knobs that [LlmRequest] does not carry; reported as a gap. */
        const val TEMPERATURE: Double = 0.0
        const val REASONING: Boolean = false
    }
}

/** Convenience: the [Understanding] of a labeller result, for callers outside the cascade. */
fun LabellerOutput.asUnderstanding(): Understanding = when (this) {
    is LabellerOutput.Labels -> Understanding.Labels(items)
    is LabellerOutput.Answer -> Understanding.Answer(text, lang)
    LabellerOutput.Unsupported -> Understanding.Unsupported
    is LabellerOutput.Unavailable -> Understanding.LabellerUnavailable(kind)
    // No-labels understanding: the caller speaks the "I didn't get that" line for an empty list.
    LabellerOutput.Unclear -> Understanding.Labels(emptyList())
}
