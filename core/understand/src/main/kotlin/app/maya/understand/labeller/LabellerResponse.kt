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

sealed interface LabellerOutput {
    data class Labels(val items: List<LabelledIntent>) : LabellerOutput

    data class Answer(val text: String, val lang: Lang) : LabellerOutput

    data object Unsupported : LabellerOutput

    data class Unavailable(val kind: app.maya.contracts.LlmErrorKind) : LabellerOutput

    data object Unclear : LabellerOutput
}

object LabellerResponse {
    const val UNSUPPORTED_INTENT: String = "UNSUPPORTED"

    const val REASON_BAD_JSON: String = "bad_json"
    const val REASON_BAD_SHAPE: String = "bad_shape"

    fun parse(json: String, u: Utterance): LabellerOutput? =
        parseTree(json)?.let { fromTree(it, u) }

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

    private fun answerPlaceholder(root: JsonValue.Obj, u: Utterance): LabellerOutput {
        val text = (root.entries["answer"] as? JsonValue.Str)?.value ?: u.text
        return LabellerOutput.Answer(text, u.lang)
    }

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
