package app.maya.contracts

/** PolicyEngine decision in precedence order. Base design §3.3 (`Decision`), §3.5. */
sealed interface Decision {
    /** Proceed to execution, optionally after [confirm]. Base design §3.3, §3.5. */
    data class Proceed(val ri: ResolvedIntent, val confirm: ConfirmSpec?) : Decision

    /** Ask for one missing slot. Base design §3.3, §3.5. */
    data class Ask(val slot: Slot?, val line: LineSpec, val expected: AnswerType) : Decision

    /** Ask the user to choose among ambiguous candidates. Base design §3.3, §3.5. */
    data class Clarify(val slot: Slot, val candidates: List<Candidate>, val line: LineSpec) : Decision

    /** Refuse with a spoken reason line. Base design §3.3, §3.5. */
    data class Refuse(val reason: RefuseReason, val line: LineSpec) : Decision
}

/** Why a request is refused by policy. Base design §3.3 (`RefuseReason`), §4.5. */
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

/** Expected answer type for an Ask. Base design §3.3 (`AnswerType`), §4.2. */
sealed interface AnswerType {
    /** Spoken yes/no answer. Base design §3.3, §6.3. */
    data object YesNo : AnswerType

    /** Single contact-name span answer. Base design §3.3, §4.2. */
    data object ContactAns : AnswerType

    /** Whole-utterance verbatim CONTENT answer. Base design §3.3, §4.2 DLG-1. */
    data object TextAns : AnswerType

    /** Choice by index. Base design §3.3, §4.2. */
    data class ChoiceAns(val n: Int) : AnswerType

    /** Typed value for one slot. Base design §3.3, §4.2. */
    data class SlotAns(val slot: Slot) : AnswerType
}

/** Verification evidence required before speaking success. Base design §3.3 (`Evidence`), §5.6. */
sealed interface Evidence {
    /** Call-state listener evidence with GR-3 trace and offhook latency. Base design §3.3, §5.6. */
    data class CallState(val offhook: Boolean, val withinMs: Int, val traceOk: Boolean) : Evidence

    /** Model postcondition evidence on a fresh snapshot. Base design §3.3, §5.3. */
    data class ScreenPredicate(val modelId: ModelId, val stateId: StateId, val predicateId: String) : Evidence

    /** API readback evidence identified by [kind]. Base design §3.3, §5.6. */
    data class ApiReadback(val kind: String) : Evidence

    /** MediaSession title match evidence. Base design §3.3, §2.1 B1/B2. */
    data class MediaSession(val pkg: String, val titleMatched: Boolean) : Evidence

    /** SmsManager or reply send result. Base design §3.3, §5.6. */
    data class SendResult(val ok: Boolean) : Evidence
}

/** Result of a verified executor run. Base design §3.3 (`Outcome`), §5.6. */
sealed interface Outcome {
    /** Verified success; the only outcome that may speak success. Base design §3.3, §8 SAFE-16. */
    data class Verified(val evidence: Evidence, val line: LineSpec, val readValues: List<String>) : Outcome

    /** Honest failure with FR-16 [screenRestored] flag. Base design §3.3, §5.3 FR-16. */
    data class Failed(val reason: FailReason, val line: LineSpec, val screenRestored: Boolean) : Outcome

    /** Execution needs one user input before continuing. Base design §3.3. */
    data class NeedsInput(val slot: Slot?, val line: LineSpec, val expected: AnswerType) : Outcome

    /** Denied by confirmation, hazard or policy. Base design §3.3, §5.3. */
    data class Denied(val reason: DenyReason, val line: LineSpec) : Outcome

    /** Cancelled at a stage with no later side effect. Base design §3.3, §3.5 ARCH-4. */
    data object Stopped : Outcome
}

/** Why an execution failed. Base design §3.3 (`FailReason`). */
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

/** Why execution was denied at a confirmation or hazard gate. Base design §3.3 (`DenyReason`), §5.3. */
enum class DenyReason { USER_SAID_NO, SILENCE, BLOCKED_TARGET, HAZARD, POLICY }

/** Opaque phrase id in `phrases/ids.json`. Base design §3.3 (`PhraseId`), §6.2. */
@JvmInline
value class PhraseId(val v: String)

/** Phrase table lookup with typed arguments. Base design §3.3 (`LineSpec`), §6.2. */
data class LineSpec(val id: PhraseId, val args: Map<String, LineArg> = emptyMap())

/** Typed argument to a phrase. Base design §3.3 (`LineArg`), §6.2. */
sealed interface LineArg {
    /** Contact, app or place name argument. Base design §3.3, §6.2. */
    data class Name(val s: String) : LineArg

    /** Count argument. Base design §3.3, §6.2. */
    data class Num(val n: Int) : LineArg

    /** Money amount in paise. Base design §3.3, §6.2. */
    data class Money(val paise: Long) : LineArg

    /** Duration in milliseconds. Base design §3.3, §6.2. */
    data class Duration(val ms: Long) : LineArg

    /** Verbatim content argument; never scanned by policy. Base design §3.3, §2.3, §6.2. */
    data class Verbatim(val s: String) : LineArg
}

/** SpanVerifier rejection rules. Base design §3.3 (`SpanRule`), §4.3. */
enum class SpanRule { SPAN_1, SPAN_2, SPAN_3, SPAN_4, SPAN_5, SPAN_6, SPAN_7 }

/** GroundingGate rules. Base design §3.3 (`GroundingRule`), §4.5. */
enum class GroundingRule { GR_1, GR_2, GR_3, GR_4, GR_5, GR_6, GR_7, GR_8 }

/** Twin-app choice for WhatsApp main vs clone. Base design §3.3 (`TwinChoice`), §5.6. */
enum class TwinChoice { MAIN, CLONE, ASK }

/** SIM choice; null `phoneAccountId` means ask once. Base design §3.3 (`SimChoice`), §5.6. */
data class SimChoice(val phoneAccountId: String?)

/** Wake-word mode. Base design §3.3 (`WakeMode`), §6.4. */
enum class WakeMode { OFF, ON }

/** Opaque model id validated against the model registry. Base design §3.3 (`ModelId`). */
@JvmInline
value class ModelId(val v: String)

/** Opaque flow id validated against the model registry. Base design §3.3 (`FlowId`). */
@JvmInline
value class FlowId(val v: String)

/** Opaque state id validated against the model registry. Base design §3.3 (`StateId`). */
@JvmInline
value class StateId(val v: String)

/** Opaque milestone id validated against the model registry. Base design §3.3 (`MilestoneId`). */
@JvmInline
value class MilestoneId(val v: String)

/** Resume cursor for a mid-flow ask. Base design §3.3 (`FlowCursor`), §5.3. */
data class FlowCursor(
    val modelId: ModelId,
    val flowId: FlowId,
    val stepId: String,
    val snapshotSeq: Long,
    val fingerprintHash: Long,
)

/** Android intent specification used by PackagesPort. Base design §3.3 (`IntentSpec`), §3.4. */
data class IntentSpec(val action: String, val dataUri: String?, val pkg: String?, val categories: Set<String>)

/** Key into memory storage. Base design §3.3 (`MemoryKey`), §7. */
sealed interface MemoryKey {
    /** Content-hash key of a surface plan template. Base design §7. */
    data class PlanTemplate(val hash: Long) : MemoryKey

    /** Index of a taught personal fact. Base design §7. */
    data class Fact(val index: Int) : MemoryKey

    /** Named account preference key. Base design §7. */
    data class Pref(val name: String) : MemoryKey
}

/** Text input strategies tried in order by ScreenPort.type. Base design §3.3 (`InputStrategy`), §5.4. */
enum class InputStrategy { A11Y_IME, SET_TEXT, FOCUS_SET_TEXT, PASTE, IME_WINDOW_KEYS, MAYA_IME }

/** Result of a text input attempt. Base design §3.3 (`TypeResult`), §5.4. */
sealed interface TypeResult {
    /** Text was typed and verified using [strategy]. Base design §5.4. */
    data class Typed(val strategy: InputStrategy) : TypeResult

    /** All strategies in [tried] failed. Base design §5.4. */
    data class Failed(val tried: List<InputStrategy>) : TypeResult
}

/** Listening mode for a capture lease. Base design §3.3 (`ListenMode`), §6.2. */
enum class ListenMode { COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }

/** End-of-turn event emitted by EotPolicy. Base design §3.3 (`EotEvent`), §6.2. */
sealed interface EotEvent {
    /** End of turn detected; [forcedFinal] flushes partials at the cap. Base design §6.2. */
    data class Complete(val forcedFinal: Boolean) : EotEvent

    /** Speech resumed before the end-of-turn decision. Base design §6.2. */
    data object Resumed : EotEvent
}

/** Result of one listen call. Base design §3.3 (`ListenResult`), §6.2. */
sealed interface ListenResult {
    /** Final transcript heard. Base design §3.3, §6.2. */
    data class Heard(val u: Utterance) : ListenResult

    /** No speech captured. Base design §3.3, §6.2. */
    data object Silence : ListenResult

    /** Hard 15 s cap reached; speaks `LISTEN_CAP`. Base design §3.3, §6.2. */
    data object Capped : ListenResult

    /** Listen failed for [reason]. Base design §3.3, §6.2. */
    data class Failed(val reason: ListenFailReason) : ListenResult
}

/** Why a listener call failed. Base design §3.3 (`ListenResult.Failed`), §6.2. */
enum class ListenFailReason { NETWORK, TIMEOUT, CANCELLED, AUDIO, EXCEPTION }
