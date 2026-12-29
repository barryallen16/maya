package app.maya.understand.labeller

import app.maya.contracts.ContentMode
import app.maya.contracts.IntentId
import app.maya.contracts.Json
import app.maya.contracts.JsonValue
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.SpanRule
import app.maya.contracts.Utterance
import app.maya.understand.spans.SpanValidator

/**
 * What the labeller derived from the model output — a closed shape the caller turns into speech
 * (the labeller never speaks and never reaches an executor, ARCH-2).
 */
sealed interface LabellerOutput {
    /** One or more verified labels, in verb order. */
    data class Labels(val items: List<LabelledIntent>) : LabellerOutput

    /** `answerOnly` placeholder: the caller speaks a line, never another executor or web search. */
    data class Answer(val text: String, val lang: Lang) : LabellerOutput

    /** `UNSUPPORTED`: the caller refuses with NOT_A_CAPABILITY and offers an alternative. */
    data object Unsupported : LabellerOutput

    /** The call failed (NETWORK/TIMEOUT/...); offline rules and router still work. */
    data class Unavailable(val kind: app.maya.contracts.LlmErrorKind) : LabellerOutput

    /** Malformed reply after the single retry: the caller says "I didn't get that". */
    data object Unclear : LabellerOutput
}

/**
 * Parses the strict JSON output of base design §4.3 into [LabellerOutput].
 *
 * Shape: `{"intents":[{"intent","negated","order","spans":{...},"contentMode","rephrase","named",
 * "confidence"}],"answerOnly"}`. An `intent` must be a closed [IntentId] or `UNSUPPORTED`
 * ([UNSUPPORTED_INTENT]); an unknown name drops that intent. Spans are verified with
 * [SpanValidator] (SPAN-1..4): an out-of-range or overlapping span drops the intent, so its slots
 * become Missing in the caller. INDIRECT needs a non-empty `rephrase` in the utterance's script
 * class (SPAN-3), else the content falls back to VERBATIM with read-back; the labeller never
 * invents rephrase text. `order` must be unique and in verb order (duplicates and out-of-verb
 * order are dropped); survivors are renumbered in verb order. `negated`, `confidence` and `named`
 * are kept as returned.
 *
 * A malformed document yields null, and [failureReason] names why with a closed string; neither
 * carries the utterance or the model text (PRIV-1).
 */
object LabellerResponse {
    /** The closed escape-hatch intent name of §4.3. */
    const val UNSUPPORTED_INTENT: String = "UNSUPPORTED"

    /** Closed reason names of a failed parse; never content-bearing. */
    const val REASON_BAD_JSON: String = "bad_json"
    const val REASON_BAD_SHAPE: String = "bad_shape"

    /** Parses [json] for [u]; null on malformed JSON or a shape outside §4.3. */
    fun parse(json: String, u: Utterance): LabellerOutput? =
        parseTree(json)?.let { fromTree(it, u) }

    /** Closed reason of a failed [parse], or null when the input parsed. */
    fun failureReason(json: String, u: Utterance): String? {
        val tree = parseTree(json) ?: return REASON_BAD_JSON
        return if (fromTree(tree, u) == null) REASON_BAD_SHAPE else null
    }

    private fun parseTree(json: String): JsonValue? =
        try {
            Json.parse(json)
        } catch (e: IllegalArgumentException) {
            null
        }

    private fun fromTree(tree: JsonValue, u: Utterance): LabellerOutput? {
        val root = tree as? JsonValue.Obj ?: return null
        if ((root.entries["answerOnly"] as? JsonValue.Bool)?.value == true) return answerPlaceholder(root, u)
        val array = root.entries["intents"] as? JsonValue.Arr ?: return null
        for (entry in array.items) {
            val name = ((entry as? JsonValue.Obj)?.entries?.get("intent") as? JsonValue.Str)?.value
            if (name == UNSUPPORTED_INTENT) return LabellerOutput.Unsupported
        }
        val labels = array.items.mapNotNull { parseIntent(it, u) }
        return LabellerOutput.Labels(verified(u, labels))
    }

    /** `answerOnly` never runs an executor or a web search: the caller speaks this text only. */
    private fun answerPlaceholder(root: JsonValue.Obj, u: Utterance): LabellerOutput {
        val text = (root.entries["answer"] as? JsonValue.Str)?.value ?: u.text
        return LabellerOutput.Answer(text, u.lang)
    }

    /** Parses one intent object; null when its `intent` is not a closed [IntentId]. */
    private fun parseIntent(tree: JsonValue, u: Utterance): LabelledIntent? {
        val obj = tree as? JsonValue.Obj ?: return null
        val name = (obj.entries["intent"] as? JsonValue.Str)?.value ?: return null
        val intent = IntentId.fromNameOrNull(name) ?: return null
        val spans = parseSpans(obj.entries["spans"]) ?: return null
        val mode = parseMode(obj, u, spans)
        return LabelledIntent(
            intent = intent,
            negated = (obj.entries["negated"] as? JsonValue.Bool)?.value ?: false,
            spans = spans,
            contentMode = mode.first,
            rephrase = mode.second,
            namedEntities = parseNamed(obj.entries["named"]),
            source = LabelSource.LABELLER,
            confidence = floatOf(obj.entries["confidence"]) ?: 1.0f,
            order = intOf(obj.entries["order"]) ?: 0,
        )
    }

    /** `null` when the spans value is not an object, so the whole intent is dropped. */
    private fun parseSpans(tree: JsonValue?): Map<Slot, Span>? {
        val obj = tree as? JsonValue.Obj ?: return null
        val out = LinkedHashMap<Slot, Span>()
        for ((name, value) in obj.entries) {
            val slot = Slot.fromNameOrNull(name) ?: continue
            val bounds = (value as? JsonValue.Arr)?.items?.mapNotNull { intOf(it) } ?: continue
            if (bounds.size != 2) continue
            out[slot] = Span(bounds[0], bounds[1])
        }
        return out
    }

    private fun parseNamed(tree: JsonValue?): Map<Slot, String> {
        val obj = tree as? JsonValue.Obj ?: return emptyMap()
        val out = LinkedHashMap<Slot, String>()
        for ((name, value) in obj.entries) {
            val slot = Slot.fromNameOrNull(name) ?: continue
            val text = (value as? JsonValue.Str)?.value ?: continue
            out[slot] = text
        }
        return out
    }

    /** SPAN-3: INDIRECT only with a non-blank rephrase in the utterance's script class, else VERBATIM. */
    private fun parseMode(obj: JsonValue.Obj, u: Utterance, spans: Map<Slot, Span>): Pair<ContentMode, String?> {
        val raw = (obj.entries["contentMode"] as? JsonValue.Str)?.value?.uppercase()
        val rephrase = (obj.entries["rephrase"] as? JsonValue.Str)?.value
        val announced = raw ?: if (rephrase != null) ContentMode.INDIRECT.name else ContentMode.NONE.name
        return when (announced) {
            ContentMode.INDIRECT.name ->
                if (rephrase != null && !rephrase.isBlank() &&
                    SpanValidator.validate(u, listOf(indirectProbe(spans, rephrase)))
                        .none { it.rule == SpanRule.SPAN_3 }
                ) {
                    ContentMode.INDIRECT to rephrase
                } else {
                    ContentMode.VERBATIM to null
                }
            ContentMode.VERBATIM.name -> ContentMode.VERBATIM to null
            else -> ContentMode.NONE to null
        }
    }

    private fun indirectProbe(spans: Map<Slot, Span>, rephrase: String): LabelledIntent = LabelledIntent(
        intent = IntentId.ANSWER_ONLY,
        negated = false,
        spans = spans,
        contentMode = ContentMode.INDIRECT,
        rephrase = rephrase,
        namedEntities = emptyMap(),
        source = LabelSource.LABELLER,
        confidence = 1f,
        order = 0,
    )

    /**
     * SPAN-1..4 per intent plus SPAN-7 order: an intent whose spans fail or whose `order` repeats
     * is dropped, and an intent whose declared `order` puts it after one whose verb starts later
     * is dropped. Survivors are kept in verb order (earliest span start) and renumbered.
     */
    private fun verified(u: Utterance, items: List<LabelledIntent>): List<LabelledIntent> {
        val spanOk = items.filter { SpanValidator.validate(u, listOf(it)).isEmpty() }.sortedBy { it.order }
        val kept = ArrayList<LabelledIntent>(spanOk.size)
        var previousOrder = Int.MIN_VALUE
        var previousVerb = Int.MIN_VALUE
        for (item in spanOk) {
            val verb = item.spans.values.minOfOrNull { s -> s.start } ?: Int.MAX_VALUE
            if (item.order <= previousOrder) continue
            if (verb < previousVerb) continue
            kept += item
            previousOrder = item.order
            previousVerb = verb
        }
        return kept.mapIndexed { i, item -> item.copy(order = i) }
    }

    private fun intOf(v: JsonValue?): Int? = when (v) {
        is JsonValue.IntNum -> v.value.toInt()
        is JsonValue.FloatNum -> v.value.toInt()
        else -> null
    }

    private fun floatOf(v: JsonValue?): Float? = when (v) {
        is JsonValue.FloatNum -> v.value.toFloat()
        is JsonValue.IntNum -> v.value.toFloat()
        else -> null
    }
}
