package app.maya.appmodels

import app.maya.screen.selector.Selector

/**
 * Compiled app model for one app package family. Base design §5.2, schema §3 amended.
 *
 * [compiledSelectors] holds the parsed form of [selectors] so callers never re-parse. [modelHash]
 * is the SHA-256 hex digest of the canonical JSON the model was parsed from; see [AppModelLoader].
 */
data class AppModel(
    val id: String,
    val displayName: String,
    val packages: List<String>,
    val aliases: List<String>,
    val selectors: Map<String, String>,
    val compiledSelectors: Map<String, Selector>,
    val states: List<StateDef>,
    val traps: List<TrapDef>,
    val noUiHandlers: List<NoUiHandler>,
    val flows: List<FlowDef>,
    val variants: List<VariantDef>,
    val overlays: Map<String, String>,
    val pii: List<String>,
    val allowedHandoffPackages: List<String>,
    val gestureOnly: List<String>,
    val vocabularies: Map<String, List<String>>,
    val parsers: List<ParserDef>,
    val inputs: Map<String, InputDef>,
    val hazards: Hazards,
    val fixtures: List<String>,
    val unverifiedVariants: List<String>,
    val modelHash: String,
)

/** State marker: `allOf` plus `anyOf` alternative sets and `noneOf`. Base design §5.2. */
data class StateDef(
    val id: String,
    val activity: String?,
    val allOf: List<Predicate>,
    val anyOf: List<List<Predicate>>,
    val noneOf: List<Predicate>,
)

/** One selector predicate; [selector] is a raw selector or `@selectorName`. Schema §3. */
data class Predicate(
    val selector: String,
    val minCount: Int = 1,
    val maxCount: Int? = null,
    val visible: Boolean = false,
)

/** Popup or dialog dismissed before a step runs. Schema §3. */
data class TrapDef(
    val id: String,
    val whenState: String?,
    val match: Predicate,
    val action: String,
    val target: String?,
    val forbidWhen: String?,
    val onlyWhenSlot: Map<String, String>,
)

/** No-UI handler checked before launching a UI flow. Schema §3, base design §5.2 (`hazards.neverDismiss`). */
data class NoUiHandler(
    val id: String,
    val capability: String,
    val kind: String,
    val action: String?,
    val uriTemplate: String?,
    val packageMode: String,
    val preflight: List<String>,
    val verify: String?,
)

/** One user-facing capability flow. Base design §5.2: success is a postcondition, never a state id. */
data class FlowDef(
    val id: String,
    val description: String,
    val slots: List<SlotDef>,
    val utteranceExamples: List<String>,
    val entryStates: List<String>,
    val steps: List<FlowStepDef>,
    val milestones: List<MilestoneDef>,
    val postconditions: List<PostconditionDef>,
    val maxStepFailures: Int,
)

/** Flow slot; [type] is `string`, `int`, `bool` or `enum` (with [values]). Schema §3. */
data class SlotDef(
    val name: String,
    val required: Boolean,
    val type: String,
    val values: List<String>,
)

/** Ordered flow step. Base design §5.2 step ops plus the schema ops. */
data class FlowStepDef(
    val id: String,
    val op: String,
    val preState: String?,
    val target: String?,
    val value: String?,
    val expectState: String?,
    val timeoutMs: Long,
    val skipIfState: String?,
    val skipIfMissingSlot: String?,
    val onFail: String,
    val tapMode: String,
    val row: String?,
    val fields: List<String>,
    val parser: String?,
    val into: String?,
    val max: Int?,
    val container: String?,
    val quietMs: Int?,
    val maxMs: Int?,
    val strategy: String?,
    val keypad: String?,
    val line: String?,
    val readBack: Boolean,
    val postcondition: String?,
    val uriTemplate: String?,
    val packageMode: String?,
    val by: PickRowBy?,
)

/** `pick_row` tie-break matching: parser output field [field] compared by [matchMode]. Base design §5.2. */
data class PickRowBy(
    val parser: String,
    val field: String,
    val equals: String,
    val matchMode: String,
)

/** Text parser with typed groups: `money`, `int`, `duration`, `bool:<lit>`, `text`. Base design §5.2. */
data class ParserDef(
    val id: String,
    val appliesTo: String,
    val pattern: String,
    val types: Map<String, String>,
)

/** Input strategy list for an `@sel` target. Base design §5.2, §5.4. */
data class InputDef(
    val strategies: List<String>,
    val minChars: Int,
    val verify: String?,
)

/** The only hazard form: blocked, confirmBefore, irreversible, neverDismiss, requireYesFor. Base design §5.2. */
data class Hazards(
    val blocked: List<String>,
    val confirmBefore: List<String>,
    val irreversible: List<String>,
    val neverDismiss: List<String>,
    val requireYesFor: List<String>,
)

/** Flow milestone; failures inside `agentAllowed` ones may call the agent once. Base design §5.2, §5.3. */
data class MilestoneDef(
    val id: String,
    val reached: List<Predicate>,
    val steps: List<String>,
    val agentAllowed: Boolean,
    val agentBudget: Int,
)

/** The only success form: `allOf` predicates plus owner-side evidence. Base design §5.2. */
data class PostconditionDef(
    val id: String,
    val allOf: List<Predicate>,
    val parser: String?,
    val evidence: String,
)

/** Marker or OEM/version variant overriding selectors and states. Base design §5.2. */
data class VariantDef(
    val key: String,
    val markers: List<Predicate>,
    val oem: String?,
    val appVersionRange: String?,
    val selectorsOverride: Map<String, String>,
    val statesOverride: List<StateDef>,
)

/** Named value list (for example OEM quick-settings tile labels). Base design §5.2. */
data class Vocabulary(
    val name: String,
    val values: List<String>,
)
