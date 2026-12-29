package app.maya.understand.spans

import app.maya.contracts.AudioQuality
import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Utterance
import app.maya.contracts.UttSource

/** Fixtures shared by the SPAN-1..4 tests. */
internal object SpanTestSupport {
    fun utterance(text: String, lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = emptyList(),
        script = Script.LATIN,
        lang = lang,
        sttLangTag = null,
        quality = AudioQuality(0.5f, 500, false, Route.PHONE_MIC),
        source = UttSource.STREAM_FINAL,
    )

    fun label(
        intent: IntentId = IntentId.MESSAGE_SEND,
        spans: Map<Slot, Span> = emptyMap(),
        contentMode: ContentMode = ContentMode.NONE,
        rephrase: String? = null,
        source: LabelSource = LabelSource.RULE,
        order: Int = 0,
    ): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = false,
        spans = spans,
        contentMode = contentMode,
        rephrase = rephrase,
        namedEntities = emptyMap(),
        source = source,
        confidence = 1.0f,
        order = order,
    )
}
