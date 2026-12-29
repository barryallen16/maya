package app.maya.appmodels

import app.maya.screen.selector.Selector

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

data class StateDef(
    val id: String,
    val activity: String?,
    val allOf: List<Predicate>,
    val anyOf: List<List<Predicate>>,
    val noneOf: List<Predicate>,
)

data class Predicate(
    val selector: String,
    val minCount: Int = 1,
    val maxCount: Int? = null,
    val visible: Boolean = false,
)

data class TrapDef(
    val id: String,
    val whenState: String?,
    val match: Predicate,
    val action: String,
    val target: String?,
    val forbidWhen: String?,
    val onlyWhenSlot: Map<String, String>,
)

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

data class SlotDef(
    val name: String,
    val required: Boolean,
    val type: String,
    val values: List<String>,
)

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

data class PickRowBy(
    val parser: String,
    val field: String,
    val equals: String,
    val matchMode: String,
)

data class ParserDef(
    val id: String,
    val appliesTo: String,
    val pattern: String,
    val types: Map<String, String>,
)

data class InputDef(
    val strategies: List<String>,
    val minChars: Int,
    val verify: String?,
)

data class Hazards(
    val blocked: List<String>,
    val confirmBefore: List<String>,
    val irreversible: List<String>,
    val neverDismiss: List<String>,
    val requireYesFor: List<String>,
)

data class MilestoneDef(
    val id: String,
    val reached: List<Predicate>,
    val steps: List<String>,
    val agentAllowed: Boolean,
    val agentBudget: Int,
)

data class PostconditionDef(
    val id: String,
    val allOf: List<Predicate>,
    val parser: String?,
    val evidence: String,
)

data class VariantDef(
    val key: String,
    val markers: List<Predicate>,
    val oem: String?,
    val appVersionRange: String?,
    val selectorsOverride: Map<String, String>,
    val statesOverride: List<StateDef>,
)

data class Vocabulary(
    val name: String,
    val values: List<String>,
)
