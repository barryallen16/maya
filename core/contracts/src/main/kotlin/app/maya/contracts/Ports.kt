package app.maya.contracts

/** Result of understanding one utterance. Base design §3.4 (`Understander`), §4.2. */
sealed interface Understanding {
    /** One or more labelled intents from the cascade. Base design §3.4, §4.2. */
    data class Labels(val items: List<LabelledIntent>) : Understanding

    /** Answer-only text through `local.info`; never an executor argument. Base design §3.4, §4.3. */
    data class Answer(val text: String, val lang: Lang) : Understanding

    /** Request outside the capability registry. Base design §3.4, §4.3. */
    data object Unsupported : Understanding

    /** Noise guard triggered; re-prompt once. Base design §3.4, §4.2. */
    data object Noise : Understanding

    /** Labeller could not run; offline rules still work. Base design §3.4, §4.3. */
    data class LabellerUnavailable(val cause: LlmErrorKind) : Understanding
}

/** Result of one cascade tier. Base design §3.4 (`UnderstandTier`), §4.2. */
sealed interface TierResult {
    /** Tier produced confident labels. Base design §3.4, §4.2. */
    data class Labelled(val items: List<LabelledIntent>) : TierResult

    /** Tier abstains so the next cascade tier runs. Base design §3.4, §4.2. */
    data object Abstain : TierResult
}

/** Result of SpanVerifier; a rejection drops the intent. Base design §3.4 (`SpanVerifier`), §4.3. */
sealed interface SpanCheck {
    /** All spans pass SPAN-1..7. Base design §3.4, §4.3. */
    data class Ok(val items: List<LabelledIntent>) : SpanCheck

    /** Item at [index] is dropped by [rule]. Base design §3.4, §4.3. */
    data class Rejected(val index: Int, val rule: SpanRule) : SpanCheck
}

/** Result of GroundingGate. Base design §3.4 (`GroundingGate`), §4.5 GR-1..8. */
sealed interface Grounding {
    /** All grounding rules GR-1..8 pass. Base design §3.4, §4.5. */
    data object Ok : Grounding

    /** [rule] failed on [slot]. Base design §3.4, §4.5. */
    data class Violation(val rule: GroundingRule, val slot: Slot) : Grounding
}

/** Result of the WhatsApp header check. Base design §3.4 (`EntityResolver.matchHeader`), §4.4. */
enum class HeaderMatch { MATCH, MISMATCH, BLANK }

/** Result of a spoken confirmation. Base design §3.4 (`ConfirmPort`), §6.3. */
sealed interface ConfirmResult {
    /** Explicit yes; the only result that licenses execution. Base design §6.3 SAFE-1. */
    data object Yes : ConfirmResult

    /** Explicit no. Base design §6.3. */
    data object No : ConfirmResult

    /** Silence is no. Base design §6.3. */
    data object Silence : ConfirmResult

    /** Unclear answer; re-ask once. Base design §6.3. */
    data object Unclear : ConfirmResult

    /** Edit frame; re-Decide and re-confirm. Base design §6.3. */
    data class Edit(val u: Utterance) : ConfirmResult
}

/** Result of Executor.preflight. Base design §3.4 (`Executor.preflight`), §5.6. */
sealed interface Preflight {
    /** Preflight checks pass. Base design §3.4, §5.6. */
    data object Ok : Preflight

    /** Preflight blocks execution with [reason] and optional missing [grant]. Base design §3.4, §5.6. */
    data class Blocked(val reason: RefuseReason, val grant: Grant?) : Preflight
}

/** Purpose of an LLM call. Base design §3.4 (`LlmPurpose`), §3.5 ARCH-2. */
enum class LlmPurpose { LABEL, MILESTONE_STEP, SCREEN_VISION }

/** Failure kind of an LLM call. Base design §3.4 (`LlmResult.Err`). */
enum class LlmErrorKind { NETWORK, RATE_LIMIT, TIMEOUT, BAD_JSON, CANCELLED, SERVER }

/** JSON-mode LLM request. Base design §3.4 (`LlmRequest`), §4.3. */
data class LlmRequest(
    val stablePrefix: String,
    val turnPart: String,
    val schemaJson: String,
    val maxTokens: Int,
    val purpose: LlmPurpose,
)

/** Declared-state vision request; carries a screenshot only for `SCREEN_VISION`. Base design §3.4 (`LlmPort.vision`), §5.3, §8 PRIV-3. */
data class VisionRequest(
    val stablePrefix: String,
    val turnPart: String,
    val screenshotPng: ByteArray,
    val schemaJson: String,
    val maxTokens: Int,
)

/** Result of an LLM call. Base design §3.4 (`LlmResult`). */
sealed interface LlmResult {
    /** Successful JSON response with measured [latencyMs]. Base design §3.4. */
    data class Ok(val json: String, val latencyMs: Int) : LlmResult

    /** Failed call with [kind]. Base design §3.4. */
    data class Err(val kind: LlmErrorKind) : LlmResult
}

/** Marker supertype for typed telemetry events generated from `telemetry/events.json`. Base design §3.4, §8 PRIV-1. */
interface TelemetryEvent

/** Device feasibility snapshot used by PolicyEngine and executors. Base design §3.4 (`DeviceEnv`), §4.5. */
data class DeviceEnv(
    val online: Boolean,
    val locked: Boolean,
    val locationOn: Boolean,
    val grants: Set<Grant>,
    val callState: CallPhase,
    val speakerOn: Boolean,
    val installed: PackagesPort,
)

/** Cascade entry point; returns labels, an answer, unsupported or noise. Base design §3.4 (`Understander`), §4.2. */
interface Understander {
    fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding
}

/** One cascade tier with an abstain result. Base design §3.4 (`UnderstandTier`), §4.2. */
interface UnderstandTier {
    val source: LabelSource
    fun label(u: Utterance, d: DialogueState, ctx: TurnCtx): TierResult
}

/** Rejects malformed or ungrounded spans before resolution. Base design §3.4 (`SpanVerifier`), §4.3 SPAN-1..7. */
interface SpanVerifier {
    fun verify(u: Utterance, d: DialogueState, items: List<LabelledIntent>): SpanCheck
}

/** Resolves contacts, apps, places and verifies message headers. Base design §3.4 (`EntityResolver`), §4.4. */
interface EntityResolver {
    fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution
    fun matchHeader(expected: ContactRef, headerText: String, resolvedNumber: PhoneNumber?): HeaderMatch
}

/** Checks grounding rules GR-1..8 before execution. Base design §3.4 (`GroundingGate`), §4.5. */
interface GroundingGate {
    fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding
}

/** Applies decision precedence and risk policy. Base design §3.4 (`PolicyEngine`), §3.5. */
interface PolicyEngine {
    fun decide(r: Resolution, g: Grounding?, u: Utterance, d: DialogueState, env: DeviceEnv): Decision
}

/** Sole owner of dialogue answers and overrides. Base design §3.4 (`DialogueManager`), §7 DLG-1..8. */
interface DialogueManager {
    fun onUnderstanding(d: DialogueState, u: Utterance, x: Understanding): DialogueStep
    fun onDecision(d: DialogueState, dec: Decision): DialogueState
    fun onOutcome(d: DialogueState, o: Outcome): DialogueState
}

/** Executor selected for a capability; verifies before reporting success. Base design §3.4 (`Executor`), §5.6. */
interface Executor {
    val id: ExecutorId
    fun preflight(ri: ResolvedIntent, env: DeviceEnv): Preflight
    fun run(ri: ResolvedIntent, ctx: TurnCtx): Outcome
}

/** Chooses the executor leg for a resolved intent in fixed order. Base design §3.4 (`ExecutorRouter`), §5.1. */
interface ExecutorRouter {
    fun executorFor(ri: ResolvedIntent, env: DeviceEnv): Executor?
}

/** Spoken confirmation and card handoff. Base design §3.4 (`ConfirmPort`), §6.3. */
interface ConfirmPort {
    fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult
}

/** Overlay port for cards and the audio state pill. Base design §3.4 (`OverlayPort`), §6.3. */
interface OverlayPort {
    fun showCard(c: ConfirmCard)
    fun hideCard()
    fun pill(state: AudioState)
    fun hideForAction(ms: Int)
}

/** LLM transport port; only `:core:understand` and `:core:flow` import it. Base design §3.4 (`LlmPort`), §3.5 ARCH-2. */
interface LlmPort {
    fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult
    fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult
}

/** Contact list access port. Base design §3.4 (`ContactsPort`), §4.4. */
interface ContactsPort {
    fun all(): List<ContactRef>
    fun byId(id: Long): ContactRef?
}

/** App-private key-value storage port. Base design §3.4 (`KeyValueStore`), §7. */
interface KeyValueStore {
    fun get(k: String): String?
    fun put(k: String, v: String?)
}

/** Installed package and intent resolution port. Base design §3.4 (`PackagesPort`), §4.4. */
interface PackagesPort {
    fun launchable(): List<AppRef>
    fun isEnabled(pkg: String): Boolean
    fun resolves(i: IntentSpec): List<String>
}

/** Microphone listener port returning the listen result and EOT events. Base design §3.4 (`Listener`), §6.2. */
interface Listener {
    fun listen(lease: CaptureLease, mode: ListenMode, ctx: TurnCtx, onEot: (EotEvent) -> Unit): ListenResult
}

/** Typed telemetry sink; PRIV-1 restricts events to enums, counts, hashes and closed ids. Base design §3.4 (`Telemetry`), §8 PRIV-1. */
interface Telemetry {
    fun emit(e: TelemetryEvent)
}

/** App-private account preferences owned by the orchestrator. Base design §3.4 (`AccountPrefsPort`), §5.6. */
interface AccountPrefsPort {
    fun get(): AccountPrefsData
    fun update(f: (AccountPrefsData) -> AccountPrefsData)
}

/** Learned plan template cache; written only after Verified outcomes. Base design §3.4 (`PlanCachePort`), §7. */
interface PlanCachePort {
    fun lookup(u: Utterance): LabelledIntent?
    fun onVerified(u: Utterance, li: LabelledIntent, o: Outcome.Verified)
    fun onReplayFailed(key: MemoryKey.PlanTemplate)
}

/** Read access to plan cache, account prefs and taught personal facts. Base design §3.4 (`MemoryPort`), §7. */
interface MemoryPort {
    val planCache: PlanCachePort
    val prefs: AccountPrefsPort
    fun facts(): List<String>
}
