package app.maya.contracts

sealed interface Understanding {
    data class Labels(val items: List<LabelledIntent>) : Understanding

    data class Answer(val text: String, val lang: Lang) : Understanding

    data object Unsupported : Understanding

    data object Noise : Understanding

    data class LabellerUnavailable(val cause: LlmErrorKind) : Understanding
}

sealed interface TierResult {
    data class Labelled(val items: List<LabelledIntent>) : TierResult

    data object Abstain : TierResult
}

sealed interface SpanCheck {
    data class Ok(val items: List<LabelledIntent>) : SpanCheck

    data class Rejected(val index: Int, val rule: SpanRule) : SpanCheck
}

sealed interface Grounding {
    data object Ok : Grounding

    data class Violation(val rule: GroundingRule, val slot: Slot) : Grounding
}

enum class HeaderMatch { MATCH, MISMATCH, BLANK }

sealed interface ConfirmResult {
    data object Yes : ConfirmResult

    data object No : ConfirmResult

    data object Silence : ConfirmResult

    data object Unclear : ConfirmResult

    data class Edit(val u: Utterance) : ConfirmResult
}

sealed interface Preflight {
    data object Ok : Preflight

    data class Blocked(val reason: RefuseReason, val grant: Grant?) : Preflight
}

enum class LlmPurpose { LABEL, MILESTONE_STEP, SCREEN_VISION }

enum class LlmErrorKind { NETWORK, RATE_LIMIT, TIMEOUT, BAD_JSON, CANCELLED, SERVER }

data class LlmRequest(
    val stablePrefix: String,
    val turnPart: String,
    val schemaJson: String,
    val maxTokens: Int,
    val purpose: LlmPurpose,
)

data class VisionRequest(
    val stablePrefix: String,
    val turnPart: String,
    val screenshotPng: ByteArray,
    val schemaJson: String,
    val maxTokens: Int,
)

sealed interface LlmResult {
    data class Ok(val json: String, val latencyMs: Int) : LlmResult

    data class Err(val kind: LlmErrorKind) : LlmResult
}

interface TelemetryEvent

data class DeviceEnv(
    val online: Boolean,
    val locked: Boolean,
    val locationOn: Boolean,
    val grants: Set<Grant>,
    val callState: CallPhase,
    val speakerOn: Boolean,
    val installed: PackagesPort,
)

interface Understander {
    fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding
}

interface UnderstandTier {
    val source: LabelSource
    fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult
}

interface SpanVerifier {
    fun verify(u: Utterance, d: DialogueState, items: List<LabelledIntent>): SpanCheck
}

interface EntityResolver {
    fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution
    fun matchHeader(expected: ContactRef, headerText: String, resolvedNumber: PhoneNumber?): HeaderMatch
}

interface GroundingGate {
    fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding
}

interface PolicyEngine {
    fun decide(r: Resolution, g: Grounding?, u: Utterance, d: DialogueState, env: DeviceEnv): Decision
}

interface DialogueManager {
    fun onUnderstanding(d: DialogueState, u: Utterance, x: Understanding): DialogueStep
    fun onDecision(d: DialogueState, dec: Decision): DialogueState
    fun onOutcome(d: DialogueState, o: Outcome): DialogueState
}

interface Executor {
    val id: ExecutorId
    fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight
    fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome
}

interface ExecutorRouter {
    fun executorFor(ri: ResolvedIntent, env: DeviceEnv): Executor?
}

interface ConfirmPort {
    fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult
}

interface OverlayPort {
    fun showCard(c: ConfirmCard)
    fun hideCard()
    fun pill(state: AudioState)
    fun hideForAction(ms: Int)
}

interface LlmPort {
    fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult
    fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult
}

interface ContactsPort {
    fun all(): List<ContactRef>
    fun byId(id: Long): ContactRef?
}

interface KeyValueStore {
    fun get(k: String): String?
    fun put(k: String, v: String?)
}

interface PackagesPort {
    fun launchable(): List<AppRef>
    fun isEnabled(pkg: String): Boolean
    fun resolves(i: IntentSpec): List<String>
}

interface Listener {
    fun listen(lease: CaptureLease, mode: ListenMode, ctx: TurnCtx, onEot: (EotEvent) -> Unit): ListenResult
}

interface Telemetry {
    fun emit(e: TelemetryEvent)
}

interface AccountPrefsPort {
    fun get(): AccountPrefsData
    fun update(f: (AccountPrefsData) -> AccountPrefsData)
}

interface PlanCachePort {
    fun lookup(u: Utterance): LabelledIntent?
    fun onVerified(u: Utterance, li: LabelledIntent, o: Outcome.Verified)
    fun onReplayFailed(key: MemoryKey.PlanTemplate)
}

interface MemoryPort {
    val planCache: PlanCachePort
    val prefs: AccountPrefsPort
    fun facts(): List<String>
}
