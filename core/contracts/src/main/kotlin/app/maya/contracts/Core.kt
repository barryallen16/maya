package app.maya.contracts

import java.time.DayOfWeek

/** Opaque id of one user turn. Base design §3.3 (`TurnId`). */
@JvmInline
value class TurnId(val v: Long)

/** Monotonic time source injected into the turn scope. Base design §3.3 (`Clock`). */
interface Clock {
    fun nowMs(): Long
    fun elapsedMs(): Long
}

/** Cooperative cancellation token checked by blocking calls on the turn actor. Base design §3.3, §3.5 ARCH-4. */
interface CancelToken {
    val isCancelled: Boolean
    fun throwIfCancelled()
}

/** Per-turn context carried through every stage; language is passed explicitly. Base design §3.3 (`TurnCtx`). */
data class TurnCtx(val turnId: TurnId, val epoch: Long, val cancel: CancelToken, val clock: Clock)

/** User language. Base design §3.3 (`Lang`). */
enum class Lang { TA, EN, HI }

/** Script class of an utterance. Base design §3.3 (`Script`), §4.2 noise guard. */
enum class Script { TAMIL, DEVANAGARI, LATIN, MIXED, OTHER }

/** One STT word with audio and character offsets. Base design §3.3 (`Word`). */
data class Word(val text: String, val startMs: Int, val endMs: Int, val charStart: Int, val charEnd: Int)

/** Audio quality metrics of an utterance. Base design §3.3 (`Utterance.quality`), §6.2. */
data class AudioQuality(val rmsDb: Float, val speechMs: Int, val clipped: Boolean, val route: Route)

/** Transcript origin. Base design §3.3 (`UttSource`). */
enum class UttSource { STREAM_FINAL, REST_FALLBACK, TYPED_DEBUG }

/** Normalised transcript of one user utterance; [text] is never translated. Base design §3.3 (`Utterance`). */
data class Utterance(
    val text: String,
    val words: List<Word>,
    val script: Script,
    val lang: Lang,
    val sttLangTag: String?,
    val quality: AudioQuality,
    val source: UttSource,
)

/** Half-open character range `[start, end)` into an utterance. Base design §3.3 (`Span`), §4.3 SPAN-1. */
data class Span(val start: Int, val end: Int) {
    /** Number of characters covered; negative for a malformed span. Base design §4.3 SPAN-1. */
    val length: Int get() = end - start

    /** True when the span covers no characters. Base design §4.3 SPAN-1. */
    val isEmpty: Boolean get() = start >= end

    /** True when the span is well-formed within a text of [textLength]. Base design §4.3 SPAN-1. */
    fun inRange(textLength: Int): Boolean = start >= 0 && start <= end && end <= textLength

    /** True when [index] lies inside `[start, end)`. Base design §4.3 SPAN-1. */
    operator fun contains(index: Int): Boolean = index in start until end

    /** Returns the covered substring of [text]; throws when the span is out of range. Base design §4.3 SPAN-2. */
    fun substringOf(text: String): String {
        require(inRange(text.length)) { "span [$start,$end) out of range for length ${text.length}" }
        return text.substring(start, end)
    }
}

/** How CONTENT is grounded in the user's words. Base design §3.3 (`ContentMode`), §4.1. */
enum class ContentMode { NONE, VERBATIM, INDIRECT }

/** Which cascade tier produced a label. Base design §3.3 (`LabelSource`), §4.2. */
enum class LabelSource { DIALOGUE, RULE, ROUTER, LABELLER, ADAPTER }

/** One labelled intent with span arguments; values only come from spans or named entities. Base design §3.3, §4.1. */
data class LabelledIntent(
    val intent: IntentId,
    val negated: Boolean,
    val spans: Map<Slot, Span>,
    val contentMode: ContentMode,
    val rephrase: String?,
    val namedEntities: Map<Slot, String>,
    val source: LabelSource,
    val confidence: Float,
    val order: Int,
)

/** How an argument value was obtained. Base design §3.3 (`Provenance`), §4.5 GR-2. */
sealed interface Provenance {
    /** Value taken from an utterance span. Base design §3.3. */
    data class FromSpan(val span: Span) : Provenance

    /** Value supplied by a dialogue answer. Base design §3.3. */
    data class FromDialogue(val turnId: TurnId, val slot: Slot) : Provenance

    /** Value read from memory. Base design §3.3. */
    data class FromMemory(val key: MemoryKey) : Provenance

    /** Value chosen by the user. Base design §3.3. */
    data class FromUserChoice(val turnId: TurnId) : Provenance

    /** Value derived from a flagged INDIRECT rephrase. Base design §3.3, §4.1. */
    data class FromRephrase(val sourceSpan: Span) : Provenance

    /** Policy default, always spoken and read back. Base design §3.3, §4.1, §4.5 GR-2. */
    data object FromPolicyDefault : Provenance
}

/** E.164 phone number. Base design §3.3 (`PhoneNumber`). */
@JvmInline
value class PhoneNumber(val e164: String)

/** Contact identity used by the resolver and header check. Base design §3.3 (`ContactRef`), §4.4. */
data class ContactRef(val contactId: Long, val displayName: String, val number: PhoneNumber?, val hasWhatsApp: Boolean)

/** Resolved app identity. Base design §3.3 (`AppRef`), §4.4. */
data class AppRef(val pkg: String, val label: String, val modelId: String?)

/** Time value for alarm, timer and reminder intents. Base design §3.3 (`TimeSpec`), §4.4. */
sealed interface TimeSpec {
    /** Clock time with optional day offset and repeat days. Base design §3.3. */
    data class AtClock(val hour: Int, val minute: Int, val dayOffset: Int, val repeat: Set<DayOfWeek>) : TimeSpec

    /** Relative duration in milliseconds. Base design §3.3. */
    data class InDuration(val ms: Long) : TimeSpec
}

/** Place value for navigation and ride intents. Base design §3.3 (`PlaceRef`), §4.4. */
sealed interface PlaceRef {
    /** Saved home place. Base design §3.3, §4.4. */
    data object SavedHome : PlaceRef

    /** Saved work place. Base design §3.3, §4.4. */
    data object SavedWork : PlaceRef

    /** Spoken place name. Base design §3.3, §4.4. */
    data class Named(val text: String) : PlaceRef

    /** Current device location; sets `needsGps`. Base design §3.3, §4.4. */
    data object CurrentLocation : PlaceRef
}

/** Outgoing message channel. Base design §3.3 (`MessageChannel`), §2.3. */
enum class MessageChannel { WHATSAPP, SMS }

/** Typed argument value. Base design §3.3 (`Value`). */
sealed interface Value {
    /** Contact recipient value. Base design §3.3. */
    data class Contact(val ref: ContactRef) : Value

    /** Spoken or resolved phone number value. Base design §3.3. */
    data class Number(val n: PhoneNumber) : Value

    /** Free-text or verbatim value. Base design §3.3. */
    data class Text(val s: String) : Value

    /** Clock or duration value. Base design §3.3. */
    data class Time(val t: TimeSpec) : Value

    /** Resolved app value. Base design §3.3. */
    data class App(val ref: AppRef) : Value

    /** Place value. Base design §3.3. */
    data class Place(val ref: PlaceRef) : Value

    /** Search query value. Base design §3.3. */
    data class Query(val s: String) : Value

    /** Numeric level such as volume percent. Base design §3.3. */
    data class Level(val n: Int) : Value

    /** Index of a chosen candidate or numbered overlay item. Base design §3.3. */
    data class Choice(val index: Int) : Value

    /** Message channel value. Base design §3.3. */
    data class Channel(val c: MessageChannel) : Value

    /** Boolean flag value. Base design §3.3. */
    data class Flag(val b: Boolean) : Value

    /** Settings page value. Base design §3.3. */
    data class Page(val p: SettingsPage) : Value
}

/** A resolved argument with its provenance. Base design §3.3 (`Arg`). */
data class Arg(val value: Value, val prov: Provenance)

/** One candidate returned for ambiguity clarification. Base design §3.3 (`Candidate`). */
data class Candidate(val value: Value, val score: Float, val spokenLabel: String)

/** Intent after argument resolution; carries `needsGps` from the request frame. Base design §3.3, §2.3. */
data class ResolvedIntent(
    val intent: IntentId,
    val args: Map<Slot, Arg>,
    val label: LabelledIntent,
    val needsGps: Boolean,
)

/** Outcome of entity resolution. Base design §3.3 (`Resolution`), §4.4. */
sealed interface Resolution {
    /** Resolved intent ready for grounding and policy. Base design §3.3, §4.4. */
    data class Resolved(val ri: ResolvedIntent) : Resolution

    /** Ambiguous slot with at most three candidates. Base design §3.3, §4.4. */
    data class Ambiguous(val label: LabelledIntent, val slot: Slot, val candidates: List<Candidate>) : Resolution

    /** Required slot absent from the utterance. Base design §3.3, §4.4. */
    data class Missing(val label: LabelledIntent, val slot: Slot) : Resolution

    /** No entity above threshold; [heard] is read back. Base design §3.3, §4.4. */
    data class NotFound(val label: LabelledIntent, val slot: Slot, val heard: Span) : Resolution

    /** App not installed; never substitutes another app. Base design §3.3, §4.4. */
    data class NotInstalled(val label: LabelledIntent, val appName: String) : Resolution
}

/** Capability risk level. Base design §3.3 (`Risk`), §4.5. */
enum class Risk { NONE, CONFIRM_EACH, REFUSE }

/** Feature tier. Base design §3.3 (`Tier`), §2.2. */
enum class Tier { A, B, C }

/** Risk rule deciding confirmation per capability. Base design §3.3 (`RiskRule`), §4.5. */
sealed interface RiskRule {
    /** Risk applies regardless of device state. Base design §3.3. */
    data class Always(val risk: Risk) : RiskRule

    /** Risk depends on whether the speaker route is active. Base design §3.3, §8 SAFE-18. */
    data class WhenSpeakerOn(val base: Risk, val onSpeaker: Risk) : RiskRule
}

/** Android permission or capability grant. Base design §3.3 (`Grant`), §6.4. */
enum class Grant {
    RECORD_AUDIO,
    READ_CONTACTS,
    READ_PHONE_STATE,
    CALL_PHONE,
    ANSWER_PHONE_CALLS,
    SEND_SMS,
    POST_NOTIFICATIONS,
    NOTIFICATION_LISTENER,
    ACCESSIBILITY,
    RESTRICTED_SETTINGS_ALLOWED,
    BATTERY_EXEMPT,
    OEM_AUTOSTART,
    EXACT_ALARM,
    LOCATION,
    LOCATION_BACKGROUND,
    WRITE_SETTINGS,
    DND_ACCESS,
    MAYA_IME,
}

/** Opaque executor id (for example `noui.call`). Base design §3.3 (`ExecutorId`), §5.6. */
@JvmInline
value class ExecutorId(val v: String)

/** Executor selection rule; first matching rule wins. Base design §3.3 (`ExecutorRule`), §4.5. */
data class ExecutorRule(val whenSlot: Slot?, val equals: Value?, val id: ExecutorId)

/** Capability metadata used by PolicyEngine, feasibility and the executor router. Base design §3.3 (`Capability`), §4.5. */
data class Capability(
    val intent: IntentId,
    val riskRule: RiskRule,
    val tier: Tier,
    val shipped: Boolean,
    val requiredSlots: List<Set<Slot>>,
    val optionalSlots: Set<Slot>,
    val policyDefaults: Map<Slot, Value>,
    val grants: Set<Grant>,
    val gpsGrants: Set<Grant>,
    val needsNetwork: Boolean,
    val needsUnlock: Boolean,
    val executors: List<ExecutorRule>,
)

/** Card content shown with a spoken confirmation. Base design §3.3 (`ConfirmCard`), §6.3. */
data class ConfirmCard(
    val appName: String,
    val channel: MessageChannel?,
    val recipient: String?,
    val content: String?,
    val items: List<String>,
    val total: LineArg.Money?,
    val payment: String?,
)

/** Confirmation question and card specification. Base design §3.3 (`ConfirmSpec`), §4.5, §6.3. */
data class ConfirmSpec(
    val line: LineSpec,
    val card: ConfirmCard,
    val perTarget: Boolean,
    val readBack: List<Slot>,
    val windowMs: Int,
)
