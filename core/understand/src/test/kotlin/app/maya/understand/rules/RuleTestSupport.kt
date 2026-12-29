package app.maya.understand.rules

import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.Lang
import app.maya.contracts.LabelledIntent
import app.maya.contracts.OutcomeSummary
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.TierResult
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.text.ScriptDetector
import app.maya.understand.rules.RuleTier

/** Fixtures shared by the rule tests: a synthetic utterance and an empty dialogue state. */
internal object RuleTestSupport {
    private val clock = object : Clock {
        override fun nowMs(): Long = 0
        override fun elapsedMs(): Long = 0
    }
    private val cancel = object : CancelToken {
        override val isCancelled: Boolean = false
        override fun throwIfCancelled() = Unit
    }

    val ctx: TurnCtx = TurnCtx(TurnId(1), 1, cancel, clock)

    fun utterance(text: String, lang: Lang = Lang.EN, sttTag: String? = null): Utterance = Utterance(
        text = text,
        words = emptyList(),
        script = ScriptDetector.detect(text),
        lang = lang,
        sttLangTag = sttTag,
        quality = AudioQuality(0f, 500, false, Route.PHONE_MIC),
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

    /** A dialogue state whose last outcome is a verified ringing alarm, so dismiss/snooze applies. */
    fun ringingState(lang: Lang = Lang.EN): DialogueState = state(lang).copy(
        lastOutcome = OutcomeSummary(
            intent = IntentId.ALARM_SET,
            target = null,
            contentRef = null,
            turnId = TurnId(1),
            verified = true,
        ),
    )

    /** Runs the tier and returns its labels, or an empty list when it abstains. */
    fun labels(text: String, lang: Lang = Lang.EN, sttTag: String? = null): List<LabelledIntent> {
        val result = RuleTier().label(utterance(text, lang, sttTag), state(lang), ctx)
        return (result as? TierResult.Labelled)?.items ?: emptyList()
    }

    fun result(text: String, lang: Lang = Lang.EN, sttTag: String? = null): TierResult =
        RuleTier().label(utterance(text, lang, sttTag), state(lang), ctx)

    /** Runs the tier against [d] instead of the default empty state. */
    fun labelsWith(text: String, d: DialogueState, lang: Lang = Lang.EN): List<LabelledIntent> {
        val result = RuleTier().label(utterance(text, lang), d, ctx)
        return (result as? TierResult.Labelled)?.items ?: emptyList()
    }
}
