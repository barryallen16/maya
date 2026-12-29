package app.maya.understand.cascade

import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.UnderstandTier
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource

/** Fixtures shared by the cascade tests. */
internal object CascadeTestSupport {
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

    fun label(
        intent: IntentId = IntentId.CALL,
        source: LabelSource = LabelSource.RULE,
        order: Int = 0,
    ): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = false,
        spans = emptyMap(),
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = source,
        confidence = 1.0f,
        order = order,
    )

    /** Scripted tier that records how many times it was called. */
    class FakeTier(
        override val source: LabelSource,
        private val label: (Utterance) -> TierResult,
    ) : UnderstandTier {
        var calls = 0
            private set

        override fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult {
            calls++
            return label(u)
        }
    }

    fun abstaining(source: LabelSource): FakeTier = FakeTier(source) { TierResult.Abstain }

    fun deciding(source: LabelSource, intent: IntentId = IntentId.CALL): FakeTier =
        FakeTier(source) { TierResult.Labelled(listOf(label(intent, source))) }

    fun throwing(source: LabelSource): FakeTier = FakeTier(source) { throw IllegalStateException("boom") }
}
