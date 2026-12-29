package app.maya.agent.core

import org.json.JSONArray
import org.json.JSONObject

/** A cached plan ready to run, with the contacts its steps point at. */
data class PlanReplay(val key: String, val plan: Plan, val candidates: List<ContactMatch>, val confidence: Double)

/**
 * Task memory for the planner, after MobileGPT: a plan that worked is stored as a template of the
 * spoken command, with the parts that change between uses (the person, the message, numbers and
 * search terms) cut out as slots. "Vikram-kku message pannu X" then replays for any X or any
 * other contact without a model call.
 *
 * Only values that can be found in the spoken words become slots, so a message body or a search
 * query is never stored: the template keeps the command words, the steps keep slot references.
 * Plans whose free text did not come from the words (an answer, a place taken from a fact) are
 * not cached, because they can go stale.
 */
class PlanCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(
        val pattern: List<String>,
        val say: String,
        val steps: JSONArray,
        val context: String,
        var lastUsed: Long,
        var hits: Int,
    ) {
        val key: String get() = pattern.joinToString(" ")
        val literals: Int get() = pattern.count { slotName(it) == null }
    }

    private val entries = ArrayList<Entry>()

    val size: Int get() = entries.size

    /**
     * Learns from a finished plan. Returns false (and stores nothing) unless the plan succeeded and
     * every step can be rebuilt from the words.
     */
    fun learn(transcript: String, plan: Plan, contactNames: List<String>, status: String, context: String = ""): Boolean {
        if (status != "done" || plan.steps.isEmpty() || plan.steps.size > Planner.MAX_STEPS) return false
        if (plan.steps.any { it is PlanStep.ReadScreen }) return false
        val toks = tokenize(transcript)
        if (toks.isEmpty() || toks.size > MAX_WORDS) return false
        val slots = Slots(transcript, toks)
        val encoded = JSONArray()
        // Exact spans first: a message or query must not lose a word to a fuzzy contact match.
        val ordered = plan.steps.withIndex().sortedBy { if (it.value.hasContact()) 1 else 0 }
        val out = arrayOfNulls<JSONObject>(plan.steps.size)
        for ((i, step) in ordered) {
            out[i] = encode(step, slots, contactNames) ?: return false
        }
        out.forEach { encoded.put(it) }
        // Free text the planner wrote itself must not carry a value that changes between uses.
        val uiTexts = plan.steps.filterIsInstance<PlanStep.UiTask>().flatMap { listOfNotNull(it.goal, it.hint) }
        if (uiTexts.any { text -> slots.values().any { it.length >= 3 && text.contains(it, ignoreCase = true) } }) return false
        val pattern = slots.pattern()
        if (pattern.count { slotName(it) == null } < MIN_LITERALS) return false
        val say = if (slots.isEmpty()) plan.say else GENERIC_SAY
        val now = clock()
        entries.removeAll { it.key == pattern.joinToString(" ") && it.context == context }
        entries.add(Entry(pattern, say, encoded, context, now, 1))
        evict()
        return true
    }

    /** Finds a stored template for [transcript] and rebuilds its plan for the contacts on the phone. */
    fun lookup(transcript: String, contacts: List<ContactEntry>, context: String = ""): PlanReplay? {
        val toks = tokenize(transcript)
        if (toks.isEmpty() || toks.size > MAX_WORDS) return null
        var best: Pair<Entry, PlanReplay>? = null
        for (entry in entries) {
            if (entry.context != context) continue
            val bindings = ArrayList<Map<String, IntRange>>()
            bind(entry.pattern, toks, 0, 0, HashMap(), bindings)
            for (b in bindings) {
                val replay = build(entry, b, transcript, toks, contacts) ?: continue
                if (replay.confidence < MIN_CONFIDENCE) continue
                val current = best
                if (current == null || replay.confidence > current.second.confidence + 1e-9 ||
                    (replay.confidence >= current.second.confidence - 1e-9 && entry.literals > current.first.literals)
                ) {
                    best = entry to replay
                }
            }
        }
        val found = best ?: return null
        found.first.lastUsed = clock()
        found.first.hits++
        return found.second
    }

    /** Drops a template whose replay failed or was refused, so the planner is asked next time. */
    fun invalidate(key: String) {
        entries.removeAll { it.key == key }
    }

    fun clear() = entries.clear()

    fun toJson(): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().put("p", JSONArray(e.pattern)).put("say", e.say).put("steps", e.steps)
                    .put("ctx", e.context).put("used", e.lastUsed).put("hits", e.hits),
            )
        }
        return JSONObject().put("v", CACHE_VERSION).put("entries", arr).toString()
    }

    private fun evict() {
        while (entries.size > maxEntries) {
            entries.remove(entries.minByOrNull { it.lastUsed } ?: return)
        }
    }

    /** Tracks which words of the command became slots while a plan is being learned. */
    private class Slots(val text: String, val toks: List<Tok>) {
        private val spans = ArrayList<Pair<IntRange, String>>()
        private val counters = HashMap<Char, Int>()
        private val byContact = HashMap<Int, String>()

        fun isEmpty() = spans.isEmpty()
        fun free(r: IntRange) = spans.none { (s, _) -> r.first <= s.last && s.first <= r.last }
        fun values(): List<String> = spans.map { (r, _) -> text.substring(toks[r.first].start, toks[r.last].end) }

        fun add(kind: Char, r: IntRange): String {
            val n = counters.getOrDefault(kind, 0)
            counters[kind] = n + 1
            val name = "$kind$n"
            spans.add(r to name)
            return name
        }

        fun contact(index: Int, name: String): String? {
            byContact[index]?.let { return it }
            var best: Pair<IntRange, Double>? = null
            for (len in 1..3) {
                for (i in 0..toks.size - len) {
                    val r = i until i + len
                    if (!free(r)) continue
                    val s = ContactResolver.score(text.substring(toks[r.first].start, toks[r.last].end), name)
                    val cur = best
                    if (s >= LEARN_CONTACT_SCORE && (cur == null || s > cur.second + 0.02)) best = r to s
                }
            }
            val r = best?.first ?: return null
            return add('c', r).also { byContact[index] = it }
        }

        /** The words of [value] as one run in the command, or null when the planner changed them. */
        fun exact(kind: Char, value: String): String? {
            val want = tokenize(value).map { it.norm }
            if (want.isEmpty()) return null
            for (i in 0..toks.size - want.size) {
                val r = i until i + want.size
                if (free(r) && want.indices.all { toks[i + it].norm == want[it] }) return add(kind, r)
            }
            return null
        }

        /** A spoken number whose value is [value] / factor, from [factors]; null keeps it literal. */
        fun number(value: Int, factors: List<Int>): String? {
            val hits = toks.indices.filter { i ->
                val n = toks[i].norm.takeIf { w -> w.all(Char::isDigit) && w.length <= 6 }?.toIntOrNull()
                n != null && n > 0 && free(i..i) && factors.any { f -> n * f == value }
            }
            if (hits.size != 1) return null
            val i = hits.single()
            val factor = factors.first { toks[i].norm.toInt() * it == value }
            val name = add('n', i..i)
            return if (factor == 1) "{$name}" else "{$name}x$factor"
        }

        fun digits(value: String): String? {
            val hits = toks.indices.filter { toks[it].norm == value && free(it..it) }
            if (hits.size != 1) return null
            return "{${add('n', hits.single()..hits.single())}}"
        }

        fun pattern(): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < toks.size) {
                val span = spans.firstOrNull { it.first.first == i }
                if (span != null) {
                    out.add("{${span.second}}")
                    i = span.first.last + 1
                } else {
                    out.add(toks[i].norm)
                    i++
                }
            }
            return out
        }
    }

    private fun encode(step: PlanStep, slots: Slots, names: List<String>): JSONObject? {
        fun contact(i: Int): String? = names.getOrNull(i)?.let { slots.contact(i, it) }?.let { "{$it}" }
        fun exact(kind: Char, v: String): String? = slots.exact(kind, v)?.let { "{$it}" }
        val o = JSONObject()
        when (step) {
            is PlanStep.Call -> o.put("tool", "call").put("contact", contact(step.contactIndex) ?: return null)
            is PlanStep.WhatsAppCall -> o.put("tool", "whatsapp_call").put("contact", contact(step.contactIndex) ?: return null)
            is PlanStep.WhatsAppMessage -> {
                o.put("tool", "whatsapp_message")
                o.put("text", exact('t', step.text) ?: return null)
                o.put("contact", contact(step.contactIndex) ?: return null)
            }
            is PlanStep.CallNumber -> o.put("tool", "call_number").put("number", slots.digits(step.number) ?: step.number)
            is PlanStep.SetTimer -> o.put("tool", "set_timer").put("seconds", slots.number(step.seconds, listOf(1, 60, 3600)) ?: step.seconds)
            is PlanStep.AlarmIn -> o.put("tool", "alarm_in").put("minutes", slots.number(step.minutes, listOf(1, 60)) ?: step.minutes)
            is PlanStep.SetAlarm -> {
                o.put("tool", "set_alarm")
                val hour: Any = slots.number(step.hour, listOf(1))
                    ?: (if (step.hour > 12) slots.number(step.hour - 12, listOf(1))?.let { "$it+12" } else null)
                    ?: step.hour
                o.put("hour", hour)
                o.put("minute", if (step.minute == 0) 0 else slots.number(step.minute, listOf(1)) ?: step.minute)
            }
            is PlanStep.Navigate -> o.put("tool", "navigate").put("place", exact('q', step.place) ?: return null)
            is PlanStep.YouTubeSearch -> o.put("tool", "youtube_search").put("query", exact('q', step.query) ?: return null)
            is PlanStep.WebSearch -> o.put("tool", "web_search").put("query", exact('q', step.query) ?: return null)
            is PlanStep.OpenApp -> o.put("tool", "open_app").put("app", step.packageName)
            is PlanStep.Media -> o.put("tool", "media").put("action", step.action)
            is PlanStep.Volume -> o.put("tool", "volume").put("direction", step.direction).apply { step.percent?.let { put("percent", it) } }
            is PlanStep.Torch -> o.put("tool", "torch").put("on", step.on)
            is PlanStep.SettingsPanel -> o.put("tool", "settings").put("panel", step.panel)
            is PlanStep.Global -> o.put("tool", "global").put("action", step.action)
            is PlanStep.ReadScreen -> o.put("tool", "read_screen")
            is PlanStep.UiTask -> o.put("tool", "ui_task").put("goal", step.goal).put("app", step.app ?: JSONObject.NULL)
                .put("hint", step.hint ?: JSONObject.NULL)
            // Answers go stale and questions need the user; neither is worth replaying. Message
            // reading/replying depends on what has arrived, and app links are cheap to re-plan.
            is PlanStep.Say, is PlanStep.Ask, is PlanStep.ReadMessages, is PlanStep.ReplyMessage, is PlanStep.AppLink -> return null
            // An errand depends on what the app shows and what the user answers on the way.
            is PlanStep.AppTask -> return null
        }
        return o
    }

    private fun build(entry: Entry, b: Map<String, IntRange>, text: String, toks: List<Tok>, contacts: List<ContactEntry>): PlanReplay? {
        val values = b.mapValues { (_, r) -> text.substring(toks[r.first].start, toks[r.last].end) }
        val candidates = ArrayList<ContactMatch>()
        val contactIndex = HashMap<String, Int>()
        var confidence = 1.0
        for ((name, spoken) in values) {
            if (name[0] != 'c') continue
            val found = ContactResolver.resolve(spoken, contacts) as? ContactResolution.Found ?: return null
            // Two people that close is the planner's job: it can ask which one.
            if (found.alternatives.any { it.score >= found.match.score - AMBIGUITY_MARGIN }) return null
            confidence = minOf(confidence, found.match.score)
            val at = candidates.indexOfFirst { it.contact == found.match.contact }
            contactIndex[name] = if (at >= 0) at else candidates.size.also { candidates.add(found.match) }
        }
        val steps = ArrayList<PlanStep>()
        for (i in 0 until entry.steps.length()) {
            steps.add(decode(entry.steps.getJSONObject(i), values, contactIndex) ?: return null)
        }
        return PlanReplay(entry.key, Plan(entry.say, steps), candidates, confidence)
    }

    private fun decode(o: JSONObject, values: Map<String, String>, contactIndex: Map<String, Int>): PlanStep? {
        fun ref(v: String): String? = slotName(v)
        fun str(key: String): String? {
            val v = o.optString(key)
            return ref(v)?.let { values[it] } ?: v.takeIf { it.isNotEmpty() && ref(it) == null }
        }
        fun contact(): Int? = ref(o.optString("contact"))?.let { contactIndex[it] }
        fun num(key: String): Int? {
            val v = o.opt(key)
            if (v is Number) return v.toInt()
            val m = NUM_REF.matchEntire(v?.toString().orEmpty()) ?: return null
            val n = values[m.groupValues[1]]?.toIntOrNull() ?: return null
            val factor = m.groupValues[2].toIntOrNull() ?: 1
            val offset = m.groupValues[3].toIntOrNull() ?: 0
            return n * factor + offset
        }
        fun nullable(key: String): String? = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        return when (o.optString("tool")) {
            "call" -> contact()?.let { PlanStep.Call(it) }
            "whatsapp_call" -> contact()?.let { PlanStep.WhatsAppCall(it) }
            "whatsapp_message" -> {
                val c = contact() ?: return null
                str("text")?.takeIf { it.length <= 1000 }?.let { PlanStep.WhatsAppMessage(c, it) }
            }
            "call_number" -> str("number")?.takeIf { n -> n.all { it.isDigit() || it == '+' } && n.count(Char::isDigit) in 3..15 }
                ?.let { PlanStep.CallNumber(it) }
            "set_timer" -> num("seconds")?.takeIf { it in 1..86_400 }?.let { PlanStep.SetTimer(it) }
            "alarm_in" -> num("minutes")?.takeIf { it in 1..1_440 }?.let { PlanStep.AlarmIn(it) }
            "set_alarm" -> {
                val h = num("hour") ?: return null
                val m = num("minute") ?: return null
                if (h in 0..23 && m in 0..59) PlanStep.SetAlarm(h, m) else null
            }
            "navigate" -> str("place")?.take(200)?.let { PlanStep.Navigate(it) }
            "youtube_search" -> str("query")?.take(200)?.let { PlanStep.YouTubeSearch(it) }
            "web_search" -> str("query")?.take(200)?.let { PlanStep.WebSearch(it) }
            "open_app" -> str("app")?.let { PlanStep.OpenApp(it) }
            "media" -> str("action")?.let { PlanStep.Media(it) }
            "volume" -> str("direction")?.let {
                val pct = if (o.has("percent") && !o.isNull("percent")) o.optInt("percent", -1).takeIf { p -> p in 0..100 } else null
                PlanStep.Volume(it, pct)
            }
            "torch" -> PlanStep.Torch(o.optBoolean("on"))
            "settings" -> str("panel")?.let { PlanStep.SettingsPanel(it) }
            "global" -> str("action")?.let { PlanStep.Global(it) }
            "read_screen" -> PlanStep.ReadScreen
            "ui_task" -> str("goal")?.let { PlanStep.UiTask(it, nullable("app"), nullable("hint")) }
            else -> null
        }
    }

    internal data class Tok(val norm: String, val start: Int, val end: Int)

    companion object {
        const val CACHE_VERSION = 2
        const val DEFAULT_MAX_ENTRIES = 64
        const val MIN_CONFIDENCE = 0.85
        const val GENERIC_SAY = "சரி."
        private const val MIN_LITERALS = 2
        private const val MAX_WORDS = 60
        private const val MAX_BINDINGS = 24
        private const val LEARN_CONTACT_SCORE = 0.85
        private const val AMBIGUITY_MARGIN = 0.03
        private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]+")
        private val GLUED_CASE = Regex("^([a-z]{3,}?)(ukku|kku|kitta)$")
        private val CASE_ALIASES = mapOf("ku" to "kku", "ukku" to "kku", "ikku" to "kku", "kitte" to "kitta")
        private val NUM_REF = Regex("^\\{(n\\d+)\\}(?:x(\\d+))?(?:\\+(\\d+))?$")
        private val SLOT = Regex("^\\{([ctnq]\\d+)\\}")

        private fun slotName(piece: String): String? = SLOT.find(piece)?.groupValues?.get(1)

        /**
         * Words of a command, lowercased. Tamil case endings are split off and spelled one way
         * ("Nagakku", "Naga-ku" and "Naga kku" all give "naga kku") so the person is a word of its own.
         */
        internal fun tokenize(text: String): List<Tok> {
            val out = ArrayList<Tok>()
            for (m in WORD.findAll(text)) {
                val w = m.value.lowercase()
                val start = m.range.first
                val glued = GLUED_CASE.matchEntire(w)
                if (glued != null) {
                    val stem = glued.groupValues[1].length
                    out.add(Tok(w.substring(0, stem), start, start + stem))
                    out.add(Tok(CASE_ALIASES[glued.groupValues[2]] ?: glued.groupValues[2], start + stem, m.range.last + 1))
                } else {
                    out.add(Tok(CASE_ALIASES[w] ?: w, start, m.range.last + 1))
                }
            }
            return out
        }

        private fun bind(p: List<String>, toks: List<Tok>, pi: Int, ti: Int, bound: HashMap<String, IntRange>, out: MutableList<Map<String, IntRange>>) {
            if (out.size >= MAX_BINDINGS) return
            if (pi == p.size) {
                if (ti == toks.size) out.add(HashMap(bound))
                return
            }
            val slot = slotName(p[pi])
            if (slot == null) {
                if (ti < toks.size && toks[ti].norm == p[pi]) bind(p, toks, pi + 1, ti + 1, bound, out)
                return
            }
            val maxLen = when (slot[0]) { 'c' -> 3; 'n' -> 1; 'q' -> 30; else -> MAX_WORDS }
            for (len in 1..maxLen) {
                val end = ti + len
                if (end > toks.size) break
                if (slot[0] == 'n' && !toks[ti].norm.all(Char::isDigit)) break
                bound[slot] = ti until end
                bind(p, toks, pi + 1, end, bound, out)
                bound.remove(slot)
            }
        }

        fun fromJson(raw: String?, maxEntries: Int = DEFAULT_MAX_ENTRIES, clock: () -> Long = System::currentTimeMillis): PlanCache {
            val cache = PlanCache(maxEntries, clock)
            val root = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return cache
            if (root.optInt("v", 1) < CACHE_VERSION) return cache
            val arr = root.optJSONArray("entries") ?: return cache
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val p = o.optJSONArray("p") ?: continue
                val steps = o.optJSONArray("steps") ?: continue
                cache.entries.add(
                    Entry(List(p.length()) { p.optString(it) }, o.optString("say"), steps, o.optString("ctx"), o.optLong("used"), o.optInt("hits")),
                )
            }
            cache.evict()
            return cache
        }
    }
}

private fun PlanStep.hasContact(): Boolean =
    this is PlanStep.Call || this is PlanStep.WhatsAppCall || this is PlanStep.WhatsAppMessage
