package app.maya.contracts

sealed interface Decision {
    data class Proceed(val ri: ResolvedIntent, val confirm: ConfirmSpec?) : Decision

    data class Ask(val slot: Slot?, val line: LineSpec, val expected: AnswerType) : Decision

    data class Clarify(val slot: Slot, val candidates: List<Candidate>, val line: LineSpec) : Decision

    data class Refuse(val reason: RefuseReason, val line: LineSpec) : Decision
}

enum class RefuseReason {
    NOT_A_CAPABILITY,
    MONEY,
    DESTRUCTIVE,
    SELF_DISABLE,
    NOT_SHIPPED,
    NOT_INSTALLED,
    NO_NETWORK,
    NEEDS_GRANT,
    LOCKED,
    NEGATED,
    UNGROUNDED,
    UNSUPPORTED_IN_APP,
    NOISE,
}

sealed interface AnswerType {
    data object YesNo : AnswerType

    data object ContactAns : AnswerType

    data object TextAns : AnswerType

    data class ChoiceAns(val n: Int) : AnswerType

    data class SlotAns(val slot: Slot) : AnswerType
}

sealed interface Evidence {
    data class CallState(val offhook: Boolean, val withinMs: Int, val traceOk: Boolean) : Evidence

    data class ScreenPredicate(val modelId: ModelId, val stateId: StateId, val predicateId: String) : Evidence

    data class ApiReadback(val kind: String) : Evidence

    data class MediaSession(val pkg: String, val titleMatched: Boolean) : Evidence

    data class SendResult(val ok: Boolean) : Evidence
}

sealed interface Outcome {
    data class Verified(val evidence: Evidence, val line: LineSpec, val readValues: List<String>) : Outcome

    data class Failed(val reason: FailReason, val line: LineSpec, val screenRestored: Boolean) : Outcome

    data class NeedsInput(val slot: Slot?, val line: LineSpec, val expected: AnswerType) : Outcome

    data class Denied(val reason: DenyReason, val line: LineSpec) : Outcome

    data object Stopped : Outcome
}

enum class FailReason {
    PRECONDITION,
    CHOOSER_UNRESOLVED,
    HEADER_MISMATCH,
    TARGET_NOT_FOUND,
    INPUT_FAILED,
    POSTCONDITION_FAILED,
    UNKNOWN_STATE,
    TIMEOUT,
    MASKED,
    EXCEPTION,
    APP_LEFT,
    LOCKED,
}

enum class DenyReason { USER_SAID_NO, SILENCE, BLOCKED_TARGET, HAZARD, POLICY }

@JvmInline
value class PhraseId(val v: String)

data class LineSpec(val id: PhraseId, val args: Map<String, LineArg> = emptyMap())

sealed interface LineArg {
    data class Name(val s: String) : LineArg

    data class Num(val n: Int) : LineArg

    data class Money(val paise: Long) : LineArg

    data class Duration(val ms: Long) : LineArg

    data class Verbatim(val s: String) : LineArg
}

enum class SpanRule { SPAN_1, SPAN_2, SPAN_3, SPAN_4, SPAN_5, SPAN_6, SPAN_7 }

enum class GroundingRule { GR_1, GR_2, GR_3, GR_4, GR_5, GR_6, GR_7, GR_8 }

enum class TwinChoice { MAIN, CLONE, ASK }

data class SimChoice(val phoneAccountId: String?)

enum class WakeMode { OFF, ON }

@JvmInline
value class ModelId(val v: String)

@JvmInline
value class FlowId(val v: String)

@JvmInline
value class StateId(val v: String)

@JvmInline
value class MilestoneId(val v: String)

data class FlowCursor(
    val modelId: ModelId,
    val flowId: FlowId,
    val stepId: String,
    val snapshotSeq: Long,
    val fingerprintHash: Long,
)

data class IntentSpec(val action: String, val dataUri: String?, val pkg: String?, val categories: Set<String>)

sealed interface MemoryKey {
    data class PlanTemplate(val hash: Long) : MemoryKey

    data class Fact(val index: Int) : MemoryKey

    data class Pref(val name: String) : MemoryKey
}

enum class InputStrategy { A11Y_IME, SET_TEXT, FOCUS_SET_TEXT, PASTE, IME_WINDOW_KEYS, MAYA_IME }

sealed interface TypeResult {
    data class Typed(val strategy: InputStrategy) : TypeResult

    data class Failed(val tried: List<InputStrategy>) : TypeResult
}

enum class ListenMode { COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }

sealed interface EotEvent {
    data class Complete(val forcedFinal: Boolean) : EotEvent

    data object Resumed : EotEvent
}

sealed interface ListenResult {
    data class Heard(val u: Utterance) : ListenResult

    data object Silence : ListenResult

    data object Capped : ListenResult

    data class Failed(val reason: ListenFailReason) : ListenResult
}

enum class ListenFailReason { NETWORK, TIMEOUT, CANCELLED, AUDIO, EXCEPTION }
