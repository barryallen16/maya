package app.maya.understand.rules.comm

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.understand.rules.RuleFamily
import app.maya.understand.rules.RuleLabel
import app.maya.understand.rules.RuleTokens
import app.maya.understand.rules.control.NegationRules
import app.maya.understand.spans.SpanTools

internal object CallMessageRules : RuleFamily {
    private val CALL_VERBS = setOf("call", "phone", "dial", "kuppidu", "kuppuda", "kuuppitu", "kuppitu", "kuupidu", "ring")
    private val SEND_VERBS = setOf(
        "send", "anuppu", "anuppunga", "anuppi", "vidu", "pannu", "pannunga", "bhejo", "bhej",
    )
    private val MESSAGE_NOUNS = setOf("message", "msg", "text", "sms", "whatsapp", "whatsapp-la")
    private val REPLY_VERBS = setOf("reply", "pathil", "bathil", "badhil")
    private val QUOTE_MARKERS: Set<String> = SpanTools.QUOTE_MARKERS.map { it.lowercase() }.toSet()
    private val SAY_MARKERS = setOf("saying", "sollu", "sollunga", "solli", "bolo", "kehte")
    private val RECIPIENT_LEAD = setOf(
        "a", "an", "to", "for", "kitta", "kittae", "the", "my", "send", "sms", "whatsapp", "whatsapp-la",
        "reply", "ko", "ku", "kku", "message", "msg", "text", "me",
    )
    private val RECIPIENT_STOP = setOf(
        "after", "at", "by", "before", "am", "pm", "tomorrow", "today", "tonight", "now", "later", "tonite",
    )
    private val INTRO_WORDS = setOf(
        "send", "anuppu", "anuppunga", "whatsapp", "whatsapp-la", "sms", "message", "msg", "text",
        "to", "kitta", "kittae", "reply", "the",
    )
    private val CHANNELS = setOf("whatsapp", "whatsapp-la", "sms")
    private val SPEAKER_WORDS = setOf("speaker", "speakerpodu", "speaker-on", "speakeron", "loud")
    private val ANSWER_WORDS = setOf("answer", "pick", "edhu", "yedhu", "attandu")
    private val DECLINE_WORDS = setOf(
        "decline", "reject", "cut", "pikkaadha", "pikkadha", "pikkaat", "vizhathi", "nizhathi", "pikkadha-",
    )
    private val END_WORDS = setOf("end", "hangup", "hang-up", "moodu", "niruthu", "cut", "close")

    override fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        if (t.latin.isEmpty()) return emptyList()
        callControl(t)?.let { return it }
        return when {
            t.latin.any { it in REPLY_VERBS } -> reply(t)
            isMessageFrame(t) -> messageSend(t)
            else -> call(t)
        }
    }

    private fun callControl(t: RuleTokens): List<LabelledIntent>? {
        val hasCallNoun = t.latin.any { it == "call" || it == "calls" || it == "phone" }
        val speaker = t.latin.any { it in SPEAKER_WORDS }
        val answer = t.latin.any { it in ANSWER_WORDS }
        val decline = t.latin.any { it in DECLINE_WORDS }
        val end = t.latin.any { it in END_WORDS }
        return when {
            speaker && (hasCallNoun || t.latin.any { it in CALL_VERBS || it == "podu" || it == "on" }) ->
                listOf(RuleLabel.intent(IntentId.CALL_SPEAKER))
            answer && hasCallNoun -> listOf(RuleLabel.intent(IntentId.CALL_ANSWER))
            decline -> listOf(RuleLabel.intent(IntentId.CALL_DECLINE))
            end && hasCallNoun -> listOf(RuleLabel.intent(IntentId.CALL_END))
            else -> null
        }
    }

    private fun reply(t: RuleTokens): List<LabelledIntent> {
        val verbAt = t.latin.indexOfFirst { it in REPLY_VERBS }
        val spans = mutableMapOf<Slot, Span>()
        recipientSpan(t, verbAt + 1)?.let { spans[Slot.RECIPIENT] = it }
        contentSpan(t)?.let { spans[Slot.CONTENT] = it }
        val mode = if (Slot.CONTENT in spans) ContentMode.VERBATIM else ContentMode.NONE
        return listOf(RuleLabel.intent(IntentId.MESSAGE_REPLY, spans, contentMode = mode, negated = NegationRules.negatesAt(t, verbAt)))
    }

    private fun isMessageFrame(t: RuleTokens): Boolean {
        val nounAt = t.latin.indexOfFirst { it in MESSAGE_NOUNS }
        if (nounAt < 0) return false
        val send = t.latin.any { it in SEND_VERBS }
        val channel = t.latin.any { it in CHANNELS }
        val messageVerb = t.latin[nounAt] == "message" || t.latin[nounAt] == "text"
        return send || channel || messageVerb
    }

    private fun messageSend(t: RuleTokens): List<LabelledIntent> {
        val spans = mutableMapOf<Slot, Span>()
        recipientSpan(t)?.let { spans[Slot.RECIPIENT] = it }
        contentSpan(t)?.let { spans[Slot.CONTENT] = it }
        channelSpan(t)?.let { spans[Slot.CHANNEL] = it }
        val mode = if (Slot.CONTENT in spans) ContentMode.VERBATIM else ContentMode.NONE
        return listOf(RuleLabel.intent(IntentId.MESSAGE_SEND, spans, contentMode = mode, negated = NegationRules.negatesAt(t, sendVerbAt(t))))
    }

    private fun sendVerbAt(t: RuleTokens): Int =
        t.latin.indexOfFirst { it in SEND_VERBS }.takeIf { it >= 0 }
            ?: t.latin.indexOfFirst { it in MESSAGE_NOUNS }.coerceAtLeast(0)

    private fun call(t: RuleTokens): List<LabelledIntent> {
        val verbAt = t.latin.indexOfFirst { it in CALL_VERBS }
        if (verbAt < 0) return emptyList()
        val spans = mutableMapOf<Slot, Span>()
        val after = recipientSpan(t, verbAt + 1)
        val before = recipientSpan(t, 0, stopAt = verbAt)
        (after ?: before)?.let { spans[Slot.RECIPIENT] = it }
        numberSpan(t)?.let { spans[Slot.NUMBER] = it }
        if (Slot.RECIPIENT !in spans && Slot.NUMBER !in spans) return emptyList()
        return listOf(RuleLabel.intent(IntentId.CALL, spans, negated = NegationRules.negatesAt(t, verbAt)))
    }

    private fun recipientSpan(t: RuleTokens, from: Int = 0, stopAt: Int = t.content.size): Span? {
        var first = -1
        for (i in from until stopAt.coerceAtMost(t.content.size)) {
            val word = t.content[i].latin
            if (word in RECIPIENT_LEAD || word in SEND_VERBS || word in CALL_VERBS) continue
            if (word in QUOTE_MARKERS || word in SAY_MARKERS || word in CHANNELS || word in RECIPIENT_STOP) break
            first = i
            break
        }
        if (first < 0) return null
        var last = first
        for (i in first + 1 until stopAt.coerceAtMost(t.content.size)) {
            val word = t.content[i].latin
            if (word in SEND_VERBS || word in CALL_VERBS || word in SAY_MARKERS || word in QUOTE_MARKERS) break
            if (word in CHANNELS || word in MESSAGE_NOUNS || word in RECIPIENT_STOP) break
            last = i
        }
        return t.spanOf(first, last)
    }

    private fun contentSpan(t: RuleTokens): Span? {
        val sayAt = t.latin.indexOfFirst { it in SAY_MARKERS }
        val quoteAt = t.latin.indexOfFirst { it in QUOTE_MARKERS }
        if (sayAt < 0 && quoteAt < 0) return null
        if (sayAt >= 0) return spanAfter(t, sayAt + 1)
        if (quoteAt < 0) return null
        return spanBefore(t, quoteAt)
    }

    private fun spanAfter(t: RuleTokens, start: Int): Span? {
        if (start >= t.content.size) return null
        val span = t.spanOf(start, t.content.size - 1)
        return if (span.isEmpty) null else SpanTools.trimQuoteMarkers(t.u.text, span.start, span.end)
    }

    private fun spanBefore(t: RuleTokens, quoteAt: Int): Span? {
        val intro = t.content.take(quoteAt).indexOfLast { it.latin in INTRO_WORDS }
        val start = intro + 1
        if (start >= quoteAt) return null
        val span = t.spanOf(start, quoteAt - 1)
        return if (span.isEmpty) null else SpanTools.trimQuoteMarkers(t.u.text, span.start, span.end)
    }

    private fun numberSpan(t: RuleTokens): Span? {
        val index = t.content.indexOfFirst { token -> token.text.count { it.isDigit() } >= PHONE_MIN_DIGITS }
        return if (index >= 0) t.content[index].span else null
    }

    private fun channelSpan(t: RuleTokens): Span? {
        val at = t.content.indexOfFirst { it.latin in CHANNELS }
        return if (at >= 0) t.content[at].span else null
    }

    private const val PHONE_MIN_DIGITS = 7
}
