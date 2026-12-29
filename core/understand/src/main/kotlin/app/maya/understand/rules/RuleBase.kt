package app.maya.understand.rules

import app.maya.contracts.ContentMode
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.contracts.Utterance
import app.maya.text.Fillers
import app.maya.text.OffsetTokenizer
import app.maya.text.Transliteration

/**
 * Shared token view and label factory for the rule families of base design §4.2 tier 2.
 *
 * [RuleTokens] keeps the original character offsets of every utterance word so a span is always a
 * slice of the native transcript, and carries the Latin-folded spelling used for keyword matching.
 * Rules return [LabelledIntent]s with `source = LabelSource.RULE` and confidence 1.0, or nothing at all.
 */
internal data class RuleToken(val text: String, val latin: String, val span: Span)

/** Offsets and folded forms of one utterance. */
internal class RuleTokens(val u: Utterance) {
    val original: List<RuleToken> = OffsetTokenizer.tokenizeRaw(u.text).map { token ->
        RuleToken(token.text, latinOf(token.text), Span(token.start, token.end))
    }

    /** Every token, fillers included. */
    val all: List<RuleToken> get() = original

    /** Non-filler tokens in order; a rule keyword must never be a filler. */
    val content: List<RuleToken> = original.filter { !Fillers.isFiller(it.latin) }

    val latin: List<String> get() = content.map { it.latin }

    /** True when no token survives the filler strip; the noise guard owns these. */
    val isNoise: Boolean get() = content.isEmpty()

    /** The span covering tokens [first]..[last] inclusive. */
    fun spanOf(first: Int, last: Int = first): Span =
        Span(content[first].span.start, content[last].span.end)

    /** The span covering the whole content, or null when empty. */
    fun contentSpan(): Span? =
        if (content.isEmpty()) null else Span(content.first().span.start, content.last().span.end)

    companion object {
        /** Lower-case Latin form of one token, punctuation dropped so `don't` reads `dont`. */
        fun latinOf(text: String): String =
            Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
                .trim(',', '.', '?', '!', '\'', '\u2019', ':', ';')
                .replace("'", "").replace("\u2019", "")

        fun of(u: Utterance): RuleTokens = RuleTokens(u)
    }
}

/**
 * Label factory shared by the rule families. A rule never invents a slot value: a slot it cannot
 * ground in the transcript is simply left out of [spans], which the resolver reports as Missing.
 */
internal object RuleLabel {
    /** A rule-supplied intent with confidence 1.0 and no utterance spans yet. */
    fun intent(
        id: IntentId,
        spans: Map<Slot, Span> = emptyMap(),
        contentMode: ContentMode = ContentMode.NONE,
        named: Map<Slot, String> = emptyMap(),
        negated: Boolean = false,
        order: Int = 0,
    ): LabelledIntent = LabelledIntent(
        intent = id,
        negated = negated,
        spans = spans,
        contentMode = contentMode,
        rephrase = null,
        namedEntities = named,
        source = LabelSource.RULE,
        confidence = 1.0f,
        order = order,
    )
}

/**
 * A rule family of base design §4.2 tier 2. [label] returns the intents it owns or an empty list to
 * abstain; a rule never calls a model or a port.
 */
internal interface RuleFamily {
    fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent>
}

/** Runs the rule families in §4.2 order and stops at the first that owns the utterance. */
internal class RuleBook(private val families: List<RuleFamily>) {
    /** Intents from the first family that owns the utterance, or an empty list when all abstain. */
    fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): List<LabelledIntent> {
        val tokens = RuleTokens.of(u)
        if (tokens.isNoise) return emptyList()
        for (family in families) {
            val items = family.label(tokens, d, ctx)
            if (items.isNotEmpty()) return items
        }
        return emptyList()
    }
}
