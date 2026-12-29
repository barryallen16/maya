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

internal data class RuleToken(val text: String, val latin: String, val span: Span)

internal class RuleTokens(val u: Utterance) {
    val original: List<RuleToken> = OffsetTokenizer.tokenizeRaw(u.text).map { token ->
        RuleToken(token.text, latinOf(token.text), Span(token.start, token.end))
    }

    val all: List<RuleToken> get() = original

    val content: List<RuleToken> = original.filter { !Fillers.isFiller(it.latin) }

    val latin: List<String> get() = content.map { it.latin }

    val isNoise: Boolean get() = content.isEmpty()

    fun spanOf(first: Int, last: Int = first): Span =
        Span(content[first].span.start, content[last].span.end)

    fun contentSpan(): Span? =
        if (content.isEmpty()) null else Span(content.first().span.start, content.last().span.end)

    companion object {
        fun latinOf(text: String): String =
            Transliteration.toLatin(OffsetTokenizer.normalise(text)).lowercase()
                .trim(',', '.', '?', '!', '\'', '\u2019', ':', ';')
                .replace("'", "").replace("\u2019", "")

        fun of(u: Utterance): RuleTokens = RuleTokens(u)
    }
}

internal object RuleLabel {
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

internal interface RuleFamily {
    fun label(t: RuleTokens, d: DialogueState, ctx: TurnCtx): List<LabelledIntent>
}

internal class RuleBook(private val families: List<RuleFamily>) {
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
