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

/**
 * Call and message frames of base design §4.2 tier 2 (`CallRules`, `MessageFrameRules`).
 *
 * A frame is owned only when the utterance names its verb ("call", "phone", ta "கூப்பிடு" or
 * "-க்கு call pannu", "message", "WhatsApp" + send verb, "reply"); read phrasing belongs to
 * [ReadVsWriteRules]. A recipient is a recipient-word span, never the whole utterance. A raw phone
 * number is the span of its digits only (SPAN-4), so "call me after 6" yields no number. The CONTENT
 * span is trimmed of edge quote markers ("nu", "appadinnu", "apdinu", "-nu", "ன்னு") whether the
 * marker leads or trails the quote, so the sent text is byte-exact (SPAN-2). A missing CONTENT is
 * left out of [spans] for a policy Ask, never defaulted.
 */
internal object CallMessageRules : RuleFamily {
    private val CALL_VERBS = setOf("call", "phone", "dial", "kuppidu", "kuppuda", "kuuppitu", "kuppitu", "kuupidu", "ring")
    private val SEND_VERBS = setOf(
        "send", "anuppu", "anuppunga", "anuppi", "vidu", "pannu", "pannunga", "bhejo", "bhej",
    )
    private val MESSAGE_NOUNS = setOf("message", "msg", "text", "sms", "whatsapp", "whatsapp-la")
    private val REPLY_VERBS = setOf("reply", "pathil", "bathil", "badhil")
    /** SPAN-2 edge quote markers: the one shared set from [SpanTools]. */
    private val QUOTE_MARKERS: Set<String> = SpanTools.QUOTE_MARKERS.map { it.lowercase() }.toSet()
    private val SAY_MARKERS = setOf("saying", "sollu", "sollunga", "solli", "bolo", "kehte")
    private val RECIPIENT_LEAD = setOf(
        "a", "an", "to", "for", "kitta", "kittae", "the", "my", "send", "sms", "whatsapp", "whatsapp-la",
        "reply", "ko", "ku", "kku", "message", "msg", "text", "me",
    )
    /** Words that end a recipient scan: time phrases ("call me after 6" has no recipient). */
    private val RECIPIENT_STOP = setOf(
        "after", "at", "by", "before", "am", "pm", "tomorrow", "today", "tonight", "now", "later", "tonite",
    )
    /** Intro words that precede a quoted CONTENT when the quote marker trails it. */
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

    /** Call-control frames: answer/decline/end an incoming call and the speaker switch. */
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

    /** Reply frame: RECIPIENT (after the verb) and CONTENT (VERBATIM, after "saying"/"sollu"). */
    private fun reply(t: RuleTokens): List<LabelledIntent> {
        val verbAt = t.latin.indexOfFirst { it in REPLY_VERBS }
        val spans = mutableMapOf<Slot, Span>()
        recipientSpan(t, verbAt + 1)?.let { spans[Slot.RECIPIENT] = it }
        contentSpan(t)?.let { spans[Slot.CONTENT] = it }
        val mode = if (Slot.CONTENT in spans) ContentMode.VERBATIM else ContentMode.NONE
        return listOf(RuleLabel.intent(IntentId.MESSAGE_REPLY, spans, contentMode = mode, negated = NegationRules.negatesAt(t, verbAt)))
    }

    /** True when the utterance speaks a message noun with a send verb or a channel, or "message X". */
    private fun isMessageFrame(t: RuleTokens): Boolean {
        val nounAt = t.latin.indexOfFirst { it in MESSAGE_NOUNS }
        if (nounAt < 0) return false
        val send = t.latin.any { it in SEND_VERBS }
        val channel = t.latin.any { it in CHANNELS }
        val messageVerb = t.latin[nounAt] == "message" || t.latin[nounAt] == "text"
        return send || channel || messageVerb
    }

    /** Message send frame: RECIPIENT, CONTENT (VERBATIM) and CHANNEL spans as spoken. */
    private fun messageSend(t: RuleTokens): List<LabelledIntent> {
        val spans = mutableMapOf<Slot, Span>()
        recipientSpan(t)?.let { spans[Slot.RECIPIENT] = it }
        contentSpan(t)?.let { spans[Slot.CONTENT] = it }
        channelSpan(t)?.let { spans[Slot.CHANNEL] = it }
        val mode = if (Slot.CONTENT in spans) ContentMode.VERBATIM else ContentMode.NONE
        return listOf(RuleLabel.intent(IntentId.MESSAGE_SEND, spans, contentMode = mode, negated = NegationRules.negatesAt(t, sendVerbAt(t))))
    }

    /** The send/message verb index that opens the message frame. */
    private fun sendVerbAt(t: RuleTokens): Int =
        t.latin.indexOfFirst { it in SEND_VERBS }.takeIf { it >= 0 }
            ?: t.latin.indexOfFirst { it in MESSAGE_NOUNS }.coerceAtLeast(0)

    /** Call frame: a call verb with a recipient or number span, else abstain. */
    private fun call(t: RuleTokens): List<LabelledIntent> {
        val verbAt = t.latin.indexOfFirst { it in CALL_VERBS }
        if (verbAt < 0) return emptyList()
        val spans = mutableMapOf<Slot, Span>()
        // Tamil frames put the recipient before the verb ("Amma-vukku call pannu"); English after.
        val after = recipientSpan(t, verbAt + 1)
        val before = recipientSpan(t, 0, stopAt = verbAt)
        (after ?: before)?.let { spans[Slot.RECIPIENT] = it }
        numberSpan(t)?.let { spans[Slot.NUMBER] = it }
        if (Slot.RECIPIENT !in spans && Slot.NUMBER !in spans) return emptyList()
        return listOf(RuleLabel.intent(IntentId.CALL, spans, negated = NegationRules.negatesAt(t, verbAt)))
    }

    /** Recipient span: recipient words after [from], stopping at a content or quote marker or [stopAt]. */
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

    /**
     * CONTENT span: words between a leading quote/say marker and the last word, trimmed of a trailing
     * quote marker. A say marker ("saying", "sollu") introduces content that runs to the end of the
     * utterance; a trailing quote marker ("nu", "ன்னு") closes content that runs from after the
     * recipient/channel word up to the marker (SPAN-2).
     */
    private fun contentSpan(t: RuleTokens): Span? {
        val sayAt = t.latin.indexOfFirst { it in SAY_MARKERS }
        val quoteAt = t.latin.indexOfFirst { it in QUOTE_MARKERS }
        if (sayAt < 0 && quoteAt < 0) return null
        if (sayAt >= 0) return spanAfter(t, sayAt + 1)
        if (quoteAt < 0) return null
        return spanBefore(t, quoteAt)
    }

    /** Span from [start] to the last content token, or null when it is empty. */
    private fun spanAfter(t: RuleTokens, start: Int): Span? {
        if (start >= t.content.size) return null
        val span = t.spanOf(start, t.content.size - 1)
        return if (span.isEmpty) null else SpanTools.trimQuoteMarkers(t.u.text, span.start, span.end)
    }

    /** Span of the content before a trailing quote marker: from the first non-intro word to just before it. */
    private fun spanBefore(t: RuleTokens, quoteAt: Int): Span? {
        val intro = t.content.take(quoteAt).indexOfLast { it.latin in INTRO_WORDS }
        val start = intro + 1
        if (start >= quoteAt) return null
        val span = t.spanOf(start, quoteAt - 1)
        return if (span.isEmpty) null else SpanTools.trimQuoteMarkers(t.u.text, span.start, span.end)
    }

    /** Raw phone-number span: the token carrying at least seven digits (SPAN-4). */
    private fun numberSpan(t: RuleTokens): Span? {
        val index = t.content.indexOfFirst { token -> token.text.count { it.isDigit() } >= PHONE_MIN_DIGITS }
        return if (index >= 0) t.content[index].span else null
    }

    /** Channel span: the "WhatsApp"/"SMS" word that names the outgoing channel. */
    private fun channelSpan(t: RuleTokens): Span? {
        val at = t.content.indexOfFirst { it.latin in CHANNELS }
        return if (at >= 0) t.content[at].span else null
    }

    private const val PHONE_MIN_DIGITS = 7
}
