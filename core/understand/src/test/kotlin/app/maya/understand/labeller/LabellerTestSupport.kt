package app.maya.understand.labeller

import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.DialogueState
import app.maya.contracts.Lang
import app.maya.contracts.LlmPort
import app.maya.contracts.LlmRequest
import app.maya.contracts.LlmResult
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.contracts.VisionRequest

/** Fixtures shared by the labeller tests. */
internal object LabellerTestSupport {
    private val clock = object : Clock {
        override fun nowMs(): Long = 0
        override fun elapsedMs(): Long = 0
    }
    private val cancel = object : CancelToken {
        override val isCancelled: Boolean = false
        override fun throwIfCancelled() = Unit
    }

    val ctx: TurnCtx = TurnCtx(TurnId(1), 1, cancel, clock)

    fun utterance(text: String, lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = emptyList(),
        script = Script.LATIN,
        lang = lang,
        sttLangTag = null,
        quality = AudioQuality(0.5f, 500, false, Route.PHONE_MIC),
        source = UttSource.STREAM_FINAL,
    )

    fun state(lang: Lang = Lang.EN): DialogueState = DialogueState(
        turnId = TurnId(1),
        epoch = 1,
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

    /** Local fake LlmPort: records every request and replays queued results in order. */
    class FakeLlm(
        private val results: ArrayDeque<LlmResult> = ArrayDeque(),
        private val fallback: LlmResult = LlmResult.Ok("{}", 0),
        private val throwing: Boolean = false,
    ) : LlmPort {
        val requests = mutableListOf<LlmRequest>()

        fun enqueue(result: LlmResult) {
            results += result
        }

        override fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult {
            requests += req
            if (throwing) throw IllegalStateException("transport down")
            return results.removeFirstOrNull() ?: fallback
        }

        override fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult = LlmResult.Ok("{}", 0)
    }

    /** JSON for one labelled intent with the §4.3 shape. */
    fun json(
        intent: String,
        spans: String = "{}",
        mode: String = "NONE",
        rephrase: String? = null,
        order: Int = 0,
        negated: Boolean = false,
        confidence: Double = 0.9,
        answerOnly: Boolean = false,
    ): String = """{"intents":[{"intent":"$intent","negated":$negated,"order":$order,"spans":$spans,""" +
        """"contentMode":"$mode","rephrase":${rephrase?.let { "\"$it\"" } ?: "null"},"named":{},""" +
        """"confidence":$confidence}],"answerOnly":$answerOnly}"""
}
