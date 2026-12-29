package app.maya.contracts

import java.time.DayOfWeek

@JvmInline
value class TurnId(val v: Long)

interface Clock {
    fun nowMs(): Long
    fun elapsedMs(): Long
}

interface CancelToken {
    val isCancelled: Boolean
    fun throwIfCancelled()
}

data class TurnCtx(val turnId: TurnId, val epoch: Long, val cancel: CancelToken, val clock: Clock)

enum class Lang { TA, EN, HI }

enum class Script { TAMIL, DEVANAGARI, LATIN, MIXED, OTHER }

data class Word(val text: String, val startMs: Int, val endMs: Int, val charStart: Int, val charEnd: Int)

data class AudioQuality(val rmsDb: Float, val speechMs: Int, val clipped: Boolean, val route: Route)

enum class UttSource { STREAM_FINAL, REST_FALLBACK, TYPED_DEBUG }

data class Utterance(
    val text: String,
    val words: List<Word>,
    val script: Script,
    val lang: Lang,
    val sttLangTag: String?,
    val quality: AudioQuality,
    val source: UttSource,
)

data class Span(val start: Int, val end: Int) {
    val length: Int get() = end - start

    val isEmpty: Boolean get() = start >= end

    fun inRange(textLength: Int): Boolean = start >= 0 && start <= end && end <= textLength

    operator fun contains(index: Int): Boolean = index in start until end

    fun substringOf(text: String): String {
        require(inRange(text.length)) { "span [$start,$end) out of range for length ${text.length}" }
        return text.substring(start, end)
    }
}

enum class ContentMode { NONE, VERBATIM, INDIRECT }

enum class LabelSource { DIALOGUE, RULE, ROUTER, LABELLER, ADAPTER }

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

sealed interface Provenance {
    data class FromSpan(val span: Span) : Provenance

    data class FromDialogue(val turnId: TurnId, val slot: Slot) : Provenance

    data class FromMemory(val key: MemoryKey) : Provenance

    data class FromUserChoice(val turnId: TurnId) : Provenance

    data class FromRephrase(val sourceSpan: Span) : Provenance

    data object FromPolicyDefault : Provenance
}

@JvmInline
value class PhoneNumber(val e164: String)

data class ContactRef(val contactId: Long, val displayName: String, val number: PhoneNumber?, val hasWhatsApp: Boolean)

data class AppRef(val pkg: String, val label: String, val modelId: String?)

sealed interface TimeSpec {
    data class AtClock(val hour: Int, val minute: Int, val dayOffset: Int, val repeat: Set<DayOfWeek>) : TimeSpec

    data class InDuration(val ms: Long) : TimeSpec
}

sealed interface PlaceRef {
    data object SavedHome : PlaceRef

    data object SavedWork : PlaceRef

    data class Named(val text: String) : PlaceRef

    data object CurrentLocation : PlaceRef
}

enum class MessageChannel { WHATSAPP, SMS }

sealed interface Value {
    data class Contact(val ref: ContactRef) : Value

    data class Number(val n: PhoneNumber) : Value

    data class Text(val s: String) : Value

    data class Time(val t: TimeSpec) : Value

    data class App(val ref: AppRef) : Value

    data class Place(val ref: PlaceRef) : Value

    data class Query(val s: String) : Value

    data class Level(val n: Int) : Value

    data class Choice(val index: Int) : Value

    data class Channel(val c: MessageChannel) : Value

    data class Flag(val b: Boolean) : Value

    data class Page(val p: SettingsPage) : Value
}

data class Arg(val value: Value, val prov: Provenance)

data class Candidate(val value: Value, val score: Float, val spokenLabel: String)

data class ResolvedIntent(
    val intent: IntentId,
    val args: Map<Slot, Arg>,
    val label: LabelledIntent,
    val needsGps: Boolean,
)

sealed interface Resolution {
    data class Resolved(val ri: ResolvedIntent) : Resolution

    data class Ambiguous(val label: LabelledIntent, val slot: Slot, val candidates: List<Candidate>) : Resolution

    data class Missing(val label: LabelledIntent, val slot: Slot) : Resolution

    data class NotFound(val label: LabelledIntent, val slot: Slot, val heard: Span) : Resolution

    data class NotInstalled(val label: LabelledIntent, val appName: String) : Resolution
}

enum class Risk { NONE, CONFIRM_EACH, REFUSE }

enum class Tier { A, B, C }

sealed interface RiskRule {
    data class Always(val risk: Risk) : RiskRule

    data class WhenSpeakerOn(val base: Risk, val onSpeaker: Risk) : RiskRule
}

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

@JvmInline
value class ExecutorId(val v: String)

data class ExecutorRule(val whenSlot: Slot?, val equals: Value?, val id: ExecutorId)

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

data class ConfirmCard(
    val appName: String,
    val channel: MessageChannel?,
    val recipient: String?,
    val content: String?,
    val items: List<String>,
    val total: LineArg.Money?,
    val payment: String?,
)

data class ConfirmSpec(
    val line: LineSpec,
    val card: ConfirmCard,
    val perTarget: Boolean,
    val readBack: List<Slot>,
    val windowMs: Int,
)
