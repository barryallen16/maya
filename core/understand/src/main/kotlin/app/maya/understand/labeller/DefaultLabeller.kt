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

class DefaultLabeller(
    private val llm: LlmPort,
    private val promptCtx: LabellerContext = LabellerContext(),
    private val cfg: CascadeConfig = CascadeConfig(),
) : UnderstandTier {
    override val source: LabelSource = LabelSource.LABELLER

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

    fun labelOutput(u: Utterance, d: DialogueState, ctx: TurnCtx): LabellerOutput =
        try {
            run(u, d, ctx)
        } catch (e: Throwable) {
            LabellerOutput.Unavailable(LlmErrorKind.SERVER)
        }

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
        const val MAX_TOKENS: Int = 350

        const val MODEL: String = "sarvam-105b-conversations"

        const val TEMPERATURE: Double = 0.0
        const val REASONING: Boolean = false
    }
}

fun LabellerOutput.asUnderstanding(): Understanding = when (this) {
    is LabellerOutput.Labels -> Understanding.Labels(items)
    is LabellerOutput.Answer -> Understanding.Answer(text, lang)
    LabellerOutput.Unsupported -> Understanding.Unsupported
    is LabellerOutput.Unavailable -> Understanding.LabellerUnavailable(kind)
    LabellerOutput.Unclear -> Understanding.Labels(emptyList())
}
