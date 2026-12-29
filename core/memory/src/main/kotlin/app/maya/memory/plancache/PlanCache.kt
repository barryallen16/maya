package app.maya.memory.plancache

import app.maya.contracts.ContentMode
import app.maya.contracts.KeyValueStore
import app.maya.contracts.LabelledIntent
import app.maya.contracts.LabelSource
import app.maya.contracts.MemoryKey
import app.maya.contracts.Outcome
import app.maya.contracts.PlanCachePort
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.Utterance
import app.maya.memory.ContentHash
import app.maya.text.CandidateSpan
import app.maya.text.OffsetTokenizer
import app.maya.text.Placeholder
import app.maya.text.TemplateNormaliser

/**
 * Learned plan-template cache. Base design §7 ("PlanCache"), §3.4 (`PlanCachePort`).
 *
 * A key is the content hash of the surface template: the normalised utterance with resolver
 * candidate spans replaced by typed placeholders (`{CONTACT}`, `{NUMBER}`, `{TIME}`). The value is
 * `{intent, slotPlaceholders, contentMode}` — no names, numbers or bodies. Written only after
 * `Outcome.Verified`, never for questions, failures, negation, reads or INDIRECT content, and only
 * when the content slot is absent (a placeholder-free tail). A hit re-spans the stored template onto
 * the new utterance; any unmapped placeholder or literal mismatch is a miss. Replay re-resolves and
 * re-confirms is the caller's job; [onReplayFailed] deletes the entry. 64 entries, LRU, persisted
 * under a content-hash key in [store].
 */
class PlanCache(
    private val store: KeyValueStore,
    private val capacity: Int = CAPACITY,
) : PlanCachePort {

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    /** The stored template text plus its placeholder kinds in template order. */
    data class Template(val text: String, val placeholders: List<Placeholder.Kind>)

    private val entries = LinkedHashMap<Long, CachedPlan>()

    init {
        for (plan in PlanCacheStore.load(store).takeLast(capacity)) {
            entries[ContentHash.of(plan.template)] = plan
        }
    }

    /** Number of cached plan templates. */
    val size: Int get() = entries.size

    /** Keys currently held, least-recently-used first. */
    fun keys(): List<MemoryKey.PlanTemplate> = entries.keys.map { MemoryKey.PlanTemplate(it) }

    override fun onVerified(u: Utterance, li: LabelledIntent, o: Outcome.Verified) {
        if (!PlanCacheEligibility.isWritable(li)) return
        val template = templateOf(u, li) ?: return
        val plan = CachedPlan(template.text, li.intent, template.placeholders, li.contentMode)
        val hash = ContentHash.of(template.text)
        entries.remove(hash)
        entries[hash] = plan
        while (entries.size > capacity) entries.remove(entries.keys.first())
        PlanCacheStore.save(store, entries.values.toList())
    }

    override fun lookup(u: Utterance): LabelledIntent? {
        val normalized = OffsetTokenizer.normalise(u.text)
        if (normalized.isEmpty()) return null
        for ((hash, plan) in entries.entries) {
            val template = Template(plan.template, plan.placeholders)
            val spans = respan(normalized, template) ?: continue
            touch(hash)
            return labelled(plan, spans)
        }
        return null
    }

    override fun onReplayFailed(key: MemoryKey.PlanTemplate) {
        if (entries.remove(key.hash) != null) PlanCacheStore.save(store, entries.values.toList())
    }

    /** The stored template for [u] when it re-spans; null on a miss. */
    fun storedTemplate(u: Utterance): Template? {
        val normalized = OffsetTokenizer.normalise(u.text)
        for (plan in entries.values) {
            val template = Template(plan.template, plan.placeholders)
            if (respan(normalized, template) != null) return template
        }
        return null
    }

    private fun touch(hash: Long) {
        val plan = entries.remove(hash) ?: return
        entries[hash] = plan
        PlanCacheStore.save(store, entries.values.toList())
    }

    private fun templateOf(u: Utterance, li: LabelledIntent): Template? {
        val candidates = li.spans.entries.mapNotNull { (slot, span) ->
            val kind = kindOf(slot) ?: return@mapNotNull null
            CandidateSpan(span.start, span.end, kind)
        }
        val surface = TemplateNormaliser.template(u.text, candidates)
        if (surface.template.isEmpty()) return null
        val kinds = surface.placeholders.map { it.kind }
        if (kinds.isEmpty() && li.spans.isNotEmpty()) return null
        return Template(surface.template, kinds)
    }

    /** Re-spans [template] onto [text]; null when a placeholder cannot be mapped or a literal differs. */
    private fun respan(text: String, template: Template): Map<Slot, Span>? {
        val tokens = OffsetTokenizer.tokenize(text)
        val items = tokeniseTemplate(template)
        if (items.isEmpty() || tokens.isEmpty()) return null
        val mapping = match(items, tokens) ?: return null
        val rawTokens = OffsetTokenizer.tokenizeRaw(text)
        val slots = LinkedHashMap<Slot, Span>()
        var placeholderIndex = 0
        for ((itemIndex, item) in items.withIndex()) {
            if (item !is TemplateItem.Placeholder) continue
            val slot = slotOf(template.placeholders[placeholderIndex])
            placeholderIndex++
            if (slot in slots) return null
            val run = mapping.getValue(itemIndex)
            slots[slot] = Span(rawTokens[run.first].start, rawTokens[run.last].end)
        }
        return slots
    }

    /** Backtracks template items against utterance tokens; returns the token run per placeholder index. */
    private fun match(items: List<TemplateItem>, tokens: List<app.maya.text.Token>): Map<Int, IntRange>? {
        val runs = HashMap<Int, IntRange>()
        return if (matchFrom(items, 0, tokens, 0, runs)) runs else null
    }

    private fun matchFrom(
        items: List<TemplateItem>,
        itemIndex: Int,
        tokens: List<app.maya.text.Token>,
        tokenIndex: Int,
        runs: MutableMap<Int, IntRange>,
    ): Boolean {
        if (itemIndex == items.size) return tokenIndex == tokens.size
        when (val item = items[itemIndex]) {
            is TemplateItem.Literal -> {
                if (tokenIndex >= tokens.size || tokens[tokenIndex].text != item.text) return false
                return matchFrom(items, itemIndex + 1, tokens, tokenIndex + 1, runs)
            }
            is TemplateItem.Placeholder -> {
                for (end in tokenIndex + 1..tokens.size) {
                    runs[itemIndex] = tokenIndex until end
                    if (matchFrom(items, itemIndex + 1, tokens, end, runs)) return true
                }
                runs.remove(itemIndex)
                return false
            }
        }
    }

    private fun tokeniseTemplate(template: Template): List<TemplateItem> {
        val items = ArrayList<TemplateItem>()
        var placeholderIndex = 0
        for (word in template.text.split(' ')) {
            if (word.startsWith("{") && word.endsWith("}")) {
                items += TemplateItem.Placeholder(placeholderIndex)
                placeholderIndex++
            } else {
                items += TemplateItem.Literal(word)
            }
        }
        return items
    }

    private fun labelled(plan: CachedPlan, spans: Map<Slot, Span>): LabelledIntent =
        LabelledIntent(
            intent = plan.intent,
            negated = false,
            spans = spans,
            contentMode = plan.contentMode,
            rephrase = null,
            namedEntities = emptyMap(),
            source = LabelSource.DIALOGUE,
            confidence = 1f,
            order = 0,
        )

    companion object {
        const val CAPACITY = 64

        /** Slot → typed placeholder; only resolver candidate slots carry placeholders. */
        fun kindOf(slot: Slot): Placeholder.Kind? = when (slot) {
            Slot.RECIPIENT -> Placeholder.Kind.CONTACT
            Slot.NUMBER -> Placeholder.Kind.NUMBER
            Slot.TIME -> Placeholder.Kind.TIME
            else -> null
        }

        /** Typed placeholder → slot. */
        fun slotOf(kind: Placeholder.Kind): Slot = when (kind) {
            Placeholder.Kind.CONTACT -> Slot.RECIPIENT
            Placeholder.Kind.NUMBER -> Slot.NUMBER
            Placeholder.Kind.TIME -> Slot.TIME
        }
    }
}
