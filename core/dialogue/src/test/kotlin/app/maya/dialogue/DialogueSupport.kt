package app.maya.dialogue

import app.maya.contracts.Arg
import app.maya.contracts.AudioQuality
import app.maya.contracts.Candidate
import app.maya.contracts.Clock
import app.maya.contracts.ContactRef
import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.PhoneNumber
import app.maya.contracts.ResolvedIntent
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnId
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource
import app.maya.contracts.Value

/** Deterministic clock for dialogue tests; [advance] moves time forward. */
class TestClock(private val startMs: Long = 0L) : Clock {
    var currentMs: Long = startMs
        private set

    override fun nowMs(): Long = currentMs

    override fun elapsedMs(): Long = currentMs - startMs

    fun advance(ms: Long) {
        currentMs += ms
    }
}

/** Builders shared by the dialogue tests. */
object DialogueSupport {
    fun utterance(text: String, lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = emptyList(),
        script = Script.LATIN,
        lang = lang,
        sttLangTag = null,
        quality = AudioQuality(0.5f, 500, false, Route.PHONE_MIC),
        source = UttSource.STREAM_FINAL,
    )

    fun label(intent: IntentId, spans: Map<Slot, Span> = emptyMap()): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = false,
        spans = spans,
        contentMode = ContentMode.NONE,
        rephrase = null,
        namedEntities = emptyMap(),
        source = LabelSource.RULE,
        confidence = 1f,
        order = 0,
    )

    fun resolved(intent: IntentId, args: Map<Slot, Arg> = emptyMap()): ResolvedIntent = ResolvedIntent(
        intent = intent,
        args = args,
        label = label(intent),
        needsGps = false,
    )

    fun contactArg(name: String): Arg = Arg(
        Value.Contact(ContactRef(1L, name, PhoneNumber("+919000000001"), true)),
        app.maya.contracts.Provenance.FromSpan(Span(0, 4)),
    )

    fun candidate(label: String): Candidate = Candidate(Value.Text(label), 0.9f, label)

    fun state(
        lang: Lang = Lang.EN,
        queue: List<ResolvedIntent> = emptyList(),
        partial: LabelledIntent? = null,
        pending: app.maya.contracts.PendingQuestion? = null,
        clarifyBudget: Int = CLARIFY_BUDGET,
        lastUtteranceText: String? = null,
        turnId: TurnId = TurnId(1),
    ): DialogueState = DialogueState(
        turnId = turnId,
        epoch = 1,
        lang = lang,
        queue = queue,
        partial = partial,
        flowCursor = null,
        filled = emptyMap(),
        pending = pending,
        lastOutcome = null,
        clarifyBudget = clarifyBudget,
        lastUtteranceText = lastUtteranceText,
    )
}
