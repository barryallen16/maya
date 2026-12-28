# App model schema and runtime contract

Status: frozen Wave 0 contract, 2026-12-28.
This document is the single source of truth for Waves 1 to 4.
If a packet needs a field or behavior not defined here, stop and update this file first.

## 1. ScreenTree and CapturedScreen contract

Target files: `app/src/main/java/app/maya/agent/core/ScreenTree.kt` and `app/src/main/java/app/maya/agent/service/ActionExecutor.kt`.

### ScreenNode additions

Keep all existing constructor parameters in the exact same order and append optional fields with defaults so zero existing call sites break:

```kotlin
data class ScreenNode(
    val id: Int,
    val packageName: String,
    val label: String,
    val role: String,
    val viewId: String?,
    val bounds: Bounds,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean = true,
    val activeContact: String? = null,
    val password: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val parentId: Int? = null,
    val depth: Int = 0,
    val text: String = "",
    val contentDesc: String = "",
    val selected: Boolean = false,
    val focused: Boolean = false,
)
```

Rules for `ActionExecutor.snapshotOf(...)`:
- `text` = `node.text?.toString()?.trim().orEmpty()`.
- `contentDesc` = `node.contentDescription?.toString()?.trim().orEmpty()`.
- `selected` = `node.isSelected`.
- `focused` = `node.isFocused`.
- `label` stays unchanged (direct `text`, else `contentDesc`, else `hintText`, else rolled-up child text for clickable non-editable nodes).
- `depth` = recursion depth from root (root is `0`).
- `parentId` = the `id` of the nearest ancestor added to `out`, or `null` if none.

Rules for `ActionExecutor.walk(...)`:
- Set `val hasResourceId = !node.viewIdResourceName.isNullOrBlank()`.
- Keep a node in `out` when `interactive || keepText || hasResourceId` (up to `MAX_COLLECT_NODES = 360`).
- Record `keptParentId = id` when a node is added to `out`, and pass `keptParentId` to its children.
- This keeps Rapido's `ComposeView` nodes (`fe_list_item_*`, `fe_payment_method_btn`, `fe_book_now_btn`) in `rawTree` even when `clickable == false` and direct text is empty, while linking their child description `View` via `parentId`.

Rules for `selectScreenNodes(...)`:
- Keep `MAX_VISIBLE_NODES = 120` for the LLM tree.
- Exclude nodes where `!editable && !clickable && !scrollable && !checkable && label.isEmpty()` from the 120-node LLM selection so empty `viewId`-only containers never consume LLM node budget.
- Remap `parentId` for kept nodes using `oldToNewId[node.parentId]` (`null` when the ancestor was not kept).

Rules for `CapturedScreen` and recycling:
```kotlin
data class CapturedScreen(
    val tree: ScreenTree,
    val liveNodes: Map<Int, AccessibilityNodeInfo>,
    val rawTree: ScreenTree = tree,
    val rawLiveNodes: Map<Int, AccessibilityNodeInfo> = liveNodes,
)
```
- `rawTree` holds all `out` nodes (up to `360`) with their original `1..N` IDs; `rawLiveNodes` maps those exact IDs to their `AccessibilityNodeInfo` objects.
- `liveNodes` is a subset of `rawLiveNodes`.
- Do NOT recycle dropped nodes inside `ActionExecutor.captureScreen()` if they are still in `rawLiveNodes`.
- In `MayaScreenBridge.kt`, store `rawLiveNodes` alongside `liveNodes` and recycle the previous `rawLiveNodes.values` on the next capture (and once in `finally`).
  Because every entry of `liveNodes` also lives in `rawLiveNodes`, recycling `prevRawLiveNodes.values` frees every node once without double-recycling.
- In `AgentRuntime` (`AgentLoop.kt:12-28`), add one default method so zero test fakes break:
  `fun captureRawTree(): ScreenTree = captureTree()`
- In `MayaScreenBridge.kt`, when executing an `Action` against a `ScreenNode` that came from `rawTree`, resolve `liveNode` via `rawLiveNodes[snapshot.id]` when `fromRawTree` is used (or pass `FlowRuntime` a separate `executeRaw(action, snapshot)` default method on `AgentRuntime`: `fun executeRaw(action: Action, snapshot: ScreenNode?): Boolean = execute(action, snapshot)`).
  Never look up a `rawTree` ID inside the renumbered `liveNodes` map.

Keep `Action.kt` strictly as the LLM wire parser.
Do NOT add selector strings to `Action.parse(...)`.
Do NOT add a second bounds-center tap fallback; `ActionExecutor.kt:513-523` already dispatches a gesture at `(bounds.centerX, bounds.centerY)` when `!allowed`.

## 2. Selector grammar

Target file: `app/src/main/java/app/maya/agent/core/apps/Selector.kt`.
Pure Kotlin, zero Android imports.

### Atom syntax

Whitespace separates ANDed predicates on a single node unless joined by a combinator.
Values may be bare (no spaces) or double-quoted (`"..."`, supporting `\"` and `\\`).
Regex values use `/pattern/` (always compiled with `RegexOption.IGNORE_CASE`).

| Atom | Matches when |
|---|---|
| `id:<value>` | `node.viewId != null` and either `node.viewId == value` (when `value` contains `:id/`) or `node.viewId.substringAfter(":id/") == value` (exact, case-sensitive) |
| `id~:/<regex>/` | `node.viewId != null` and regex matches `node.viewId.substringAfter(":id/", node.viewId)` |
| `text:<value>` | exact case-insensitive match against `node.text` (or regex if `/.../`) |
| `text~:<value>` | substring case-insensitive match against `node.text` (or regex if `/.../`) |
| `desc:<value>` | exact case-insensitive match against `node.contentDesc` (or regex if `/.../`) |
| `desc~:<value>` | substring case-insensitive match against `node.contentDesc` (or regex if `/.../`) |
| `label:<value>` | exact case-insensitive match against `node.label` (or regex if `/.../`) |
| `label~:<value>` | substring case-insensitive match against `node.label` (or regex if `/.../`) |
| `class:<name>` | `node.role.equals(name, ignoreCase = true)` |
| `clickable:true\|false` | `node.clickable == value` |
| `editable:true\|false` | `node.editable == value` |
| `scrollable:true\|false` | `node.scrollable == value` |
| `checkable:true\|false` | `node.checkable == value` |
| `checked:true\|false` | `node.checked == value` |
| `enabled:true\|false` | `node.enabled == value` |
| `selected:true\|false` | `node.selected == value` |
| `focused:true\|false` | `node.focused == value` |
| `visible` | `node.bounds.width > 0 && node.bounds.height > 0` |
| `has:<expr>` | at least one strict descendant (reachable by walking `parentId` links back to `node.id`) matches `<expr>` |

### Combinators

- `A > B` (spaces around `>` optional): matches node `n` matching `B` whose direct `parentId` node matches `A`.
- `A >> B`: matches node `n` matching `B` that has any ancestor matching `A` (reachable via `parentId`).
- Note: the previous draft wrote `parent>` and `child`; the canonical syntax is `A > B` (direct parent-child) and `A >> B` (ancestor-descendant), plus `has:<atom-or-quoted-expr>` for filtering a parent by a descendant.
- Precedence: `>` and `>>` split left-to-right at top level (outside quotes, slashes, and `has:(...)`).
- Wrap multi-atom `has:` expressions in parentheses: `has:(class:View desc~:/₹|estimated fare/)`.
  If parentheses are missing, `has:` reads one single atom up to the next top-level whitespace.

### Parsing and resolution API

```kotlin
data class MatchOptions(
    val requireUnique: Boolean = false,
    val requireVisible: Boolean = true,
)

object SelectorParser {
    fun parse(raw: String): Selector
}

object SelectorMatcher {
    fun findAll(tree: ScreenTree, selector: Selector, options: MatchOptions = MatchOptions(requireVisible = false)): List<ScreenNode>
    fun findFirst(tree: ScreenTree, selector: Selector, options: MatchOptions = MatchOptions()): ScreenNode?
    fun findUnique(tree: ScreenTree, selector: Selector, options: MatchOptions = MatchOptions(requireUnique = true)): ScreenNode?
    fun exists(tree: ScreenTree, selector: Selector, options: MatchOptions = MatchOptions(requireVisible = false)): Boolean
}
```

Rules:
- `SelectorParser.parse` throws `IllegalArgumentException` with the selector text and reason on invalid syntax (never silently ignores unknown tokens).
- `findAll` returns matches in `tree.nodes` order (top-to-bottom traversal order).
- `findUnique` returns `null` when match count is `0` or `>= 2`.
- `visible` filters `bounds.width > 0 && bounds.height > 0`.
  Default `requireVisible = true` for `findFirst` and `findUnique` (tap targets), and `false` for `exists` and `findAll` (predicate checks may match off-screen or zero-bounds markers only when asked).
- Guard `parentId` walks with a visited `HashSet<Int>` (max hops `64`) so malformed fixtures can never infinite-loop.
- Bind `{slot}` placeholders before parsing by calling `renderTemplate(raw, slots)`.
  Escape slot values for exact literal match when substituting into `text:`/`desc:`/`label:`, and wrap in double quotes with `\"` and `\\` escaped.

## 3. App model JSON schema

Path: `app/src/main/assets/apps/<id>.json`.
Loader: `app/src/main/java/app/maya/agent/core/apps/AppModelLoader.kt`.
JSON parser: `org.json.JSONObject` / `JSONArray` (built into Android, `testImplementation("org.json:json:20240303")` on JVM).

Always use this helper (raw `optString` returns `"null"` for JSON `null`):
```kotlin
fun JSONObject.optNonBlank(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
```

### Top-level object

| Field | Type | Required | Rules |
|---|---|---|---|
| `schemaVersion` | Int | yes | Must equal `1` |
| `id` | String | yes | Snake case (`[a-z0-9_]+`), matches filename `<id>.json` |
| `displayName` | String | yes | Human app name (e.g. `"Rapido"`) |
| `packages` | String[] | yes | Ordered preference list of package names; non-empty |
| `aliases` | String[] | no | Spoken aliases, lowercase |
| `states` | StateDef[] | yes | Ordered list; first matching state wins when calling `StateMatcher.match(tree, model)` |
| `selectors` | Map<String, String> | yes | Named selector strings; every value must parse with `SelectorParser.parse` and is stored parsed in `AppModel.compiledSelectors: Map<String, Selector>` |
| `traps` | TrapDef[] | no | Popups/dialogs dismissed automatically before a step runs |
| `noUiHandlers` | NoUiHandler[] | no | Ordered no-UI handlers checked before launching a UI flow |
| `flows` | FlowDef[] | yes | At least one flow per model |
| `safety` | SafetyDef | yes | Required even if lists are empty |

### StateDef

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | String | yes | Unique within model |
| `activity` | String? | no | Optional activity suffix hint (never sufficient alone) |
| `allOf` | Predicate[] | yes | Non-empty unless `anyOf` is non-empty; every predicate must match |
| `anyOf` | Predicate[] | no | If non-empty, at least one predicate must match |
| `noneOf` | Predicate[] | no | None may match |

Predicate object: `{ "selector": "<raw selector or @selectorName>", "minCount": 1, "maxCount": null, "visible": false }`.
- If `selector` starts with `@`, resolve the name from `model.selectors` (validation fails on unknown `@name`).
- `minCount` defaults to `1`; `maxCount` null means unbounded.
- `allOf` + `anyOf` + `noneOf` evaluate against `rawTree`.

### TrapDef

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | String | yes | Unique within model |
| `whenState` | String? | no | Optional state ID guard |
| `match` | Predicate | yes | Popup marker |
| `action` | String | yes | `"tap"` or `"back"` |
| `target` | String? | conditional | Required when `action == "tap"`; `@selectorName` or raw selector |
| `forbidWhen` | String? | no | Optional state ID or `@selectorName`; if matched, do NOT dismiss (for example, never dismiss a payment sheet) |
| `onlyWhenSlot` | Map<String, String>? | no | Optional condition (for example, `{"keepLocationOff": "true"}`) |

### NoUiHandler

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | String | yes | Unique within model |
| `capability` | String | yes | Matches a `FlowDef.id` or standalone name (e.g. `"set_alarm"`, `"qs_pause"`) |
| `kind` | String | yes | One of `"api"`, `"intent"`, `"deep_link"`, `"notification_action"`, `"qs_tile"` |
| `action` | String? | no | Android intent action or API handler key registered in `NoUiRegistry` |
| `uriTemplate` | String? | no | URI template with `{slot}` placeholders (UTF-8 percent-encoded using `DeepLinks.encode`) |
| `packageMode` | String | no | `"resolved"` (default, uses enabled package from `model.packages`), `"none"`, or exact package string |
| `preflight` | String[] | no | Allowed values: `"enabled_package"`, `"resolve_activity"`, `"notification_access"`, `"location_enabled"`, `"active_media_session"` |
| `verify` | String | no | `"activity_foreground"`, `"none"`, or state ID |

### FlowDef

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | String | yes | Unique within model |
| `description` | String | yes | One short sentence (feeds planner capability list in Wave 3) |
| `slots` | SlotDef[] | no | `{ "name": String, "required": Boolean, "type": "string"\|"int"\|"bool"\|"enum", "values": String[]? }` |
| `utteranceExamples` | String[] | no | 2 to 4 short examples |
| `entryStates` | String[] | no | Valid starting state IDs |
| `successState` | String? | no | Optional state ID checked on completion |
| `successAllOf` | Predicate[] | no | Alternative/extra postcondition predicates |
| `steps` | FlowStepDef[] | yes | Ordered steps executed by `FlowRunner` |
| `maxStepFailures` | Int | no | Default `2`; after this many failed steps, hand off or fail |

### FlowStepDef

| Field | Type | Required | Rules |
|---|---|---|---|
| `id` | String | yes | Unique within flow |
| `op` | String | yes | One of: `"open_app"`, `"open_link"`, `"tap"`, `"type"`, `"scroll"`, `"back"`, `"wait_state"`, `"assert_state"`, `"read_text"`, `"read_rows"`, `"ask_user"`, `"confirm"`, `"delegate_no_ui"`, `"stop"` |
| `preState` | String? | no | Expected state ID before step runs (skipped when null) |
| `target` | String? | conditional | `@selectorName` or raw selector (supports `{slot}` interpolation) |
| `value` | String? | conditional | Text to type, URI template, scroll direction (`"up"\|"down"`), slot name, or spoken prompt |
| `expectState` | String? | no | State ID to wait for after step runs |
| `timeoutMs` | Long | no | Default `5000`; range `300..15000` |
| `skipIfState` | String? | no | Skip step cleanly when already in this state |
| `skipIfMissingSlot` | String? | no | Skip step cleanly when named slot is null/blank |
| `onFail` | String | no | `"retry_once"` (default), `"fallback_agent"`, `"ask_user"`, `"fail"` |

### SafetyDef

| Field | Type | Required | Rules |
|---|---|---|---|
| `confirmBeforeSelectors` | String[] | no | `@selectorName` or raw selectors that always require confirmation |
| `blockedSelectors` | String[] | no | `@selectorName` or raw selectors that `FlowRunner` must never tap |
| `irreversibleSteps` | String[] | no | Flow step IDs that always require manual confirmation |

### Minimal valid example (`rapido.json` excerpt)

```json
{
  "schemaVersion": 1,
  "id": "rapido",
  "displayName": "Rapido",
  "packages": ["com.rapido.passenger"],
  "aliases": ["rapido", "rapido bike", "rapido auto"],
  "selectors": {
    "loc_no_thanks": "id:button2 label:\"No, thanks\"",
    "home_pickup_bar": "id:pickup_location_text",
    "drop_field": "id:drop_text",
    "pickup_field": "id:pickup_text",
    "fare_row": "id~:/^fe_list_item_/ has:(class:View desc~:/estimated fare/)",
    "payment_btn": "id:fe_payment_method_btn",
    "book_now_btn": "id:fe_book_now_btn"
  },
  "states": [
    {
      "id": "location_dialog",
      "allOf": [{ "selector": "id:button2" }, { "selector": "text~:\"Location Accuracy\"" }]
    },
    {
      "id": "fare_estimate",
      "allOf": [{ "selector": "@payment_btn" }, { "selector": "@book_now_btn" }]
    },
    {
      "id": "trip_search",
      "allOf": [{ "selector": "@drop_field" }, { "selector": "@pickup_field" }]
    },
    {
      "id": "home",
      "allOf": [{ "selector": "@home_pickup_bar" }]
    }
  ],
  "traps": [
    {
      "id": "dismiss_location_accuracy",
      "whenState": "location_dialog",
      "match": { "selector": "@loc_no_thanks" },
      "action": "tap",
      "target": "@loc_no_thanks"
    }
  ],
  "noUiHandlers": [],
  "flows": [
    {
      "id": "read_fares",
      "description": "Enter drop and pickup in Rapido, read vehicle fares and payment mode, and stop before Book Now.",
      "slots": [
        { "name": "to", "required": true, "type": "string" },
        { "name": "from", "required": false, "type": "string" }
      ],
      "utteranceExamples": ["check rapido fare to CMBT", "how much is rapido auto to airport"],
      "entryStates": ["home", "trip_search", "fare_estimate"],
      "successState": "fare_estimate",
      "steps": [
        { "id": "open", "op": "open_app", "expectState": "home", "timeoutMs": 6000 },
        { "id": "open_trip", "op": "tap", "target": "@home_pickup_bar", "skipIfState": "trip_search", "expectState": "trip_search" },
        { "id": "enter_drop", "op": "type", "target": "@drop_field", "value": "{to}", "timeoutMs": 5000 },
        { "id": "read", "op": "read_rows", "target": "@fare_row", "preState": "fare_estimate" },
        { "id": "stop_at_fares", "op": "stop", "preState": "fare_estimate" }
      ]
    }
  ],
  "safety": {
    "confirmBeforeSelectors": ["@book_now_btn"],
    "blockedSelectors": ["id:fe_bargain_book_btn"],
    "irreversibleSteps": []
  }
}
```

### Loader validation rules (`AppModelLoader.parse`)

Throw `IllegalArgumentException` with `<modelId>: <field>: <reason>` if any of these fail:
1. `schemaVersion != 1`.
2. `id` does not match `[a-z0-9_]+`, or `packages` is empty.
3. Duplicate state ID, trap ID, handler ID, flow ID, or step ID inside a flow.
4. Any selector in `selectors`, `states`, `traps`, `flows`, or `safety` fails `SelectorParser.parse`.
5. Any `@name` reference is missing from `model.selectors`.
6. Any `preState`, `expectState`, `skipIfState`, `whenState`, `entryStates`, or `successState` references an unknown state ID.
7. Any `step.op` or `handler.kind` or `trap.action` is outside the allowed enums above.
8. Any `timeoutMs` is outside `300..15000`, or `maxStepFailures` is `< 1`.

## 4. Flow runtime contract (`agent/flow/`)

Files:
- `app/src/main/java/app/maya/agent/flow/FlowContext.kt`
- `app/src/main/java/app/maya/agent/flow/FlowStep.kt`
- `app/src/main/java/app/maya/agent/flow/FlowRunner.kt`

```kotlin
data class FlowContext(
    val model: AppModel,
    val flow: FlowDef,
    val slots: Map<String, String>,
    val resolvedPackage: String,
    val readValues: MutableMap<String, List<String>> = LinkedHashMap(),
    val attemptHistory: MutableList<String> = ArrayList(),
    var failures: Int = 0,
)

sealed class FlowOutcome {
    data class Done(val summary: String, val steps: Int, val stateId: String?, val values: Map<String, List<String>>) : FlowOutcome()
    data class FallbackToAgent(val goal: String, val stateId: String?, val history: List<String>, val maxSteps: Int = 4) : FlowOutcome()
    data class NeedsInput(val question: String, val slotName: String?) : FlowOutcome()
    data class Denied(val reason: String) : FlowOutcome()
    data class Failed(val reason: String, val stateId: String?, val steps: Int) : FlowOutcome()
    data object Stopped : FlowOutcome()
}
```

Exact execution order per step in `FlowRunner.run(ctx)`:
1. Check `runtime.isStopped() || !runtime.isEpochCurrent()`; return `FlowOutcome.Stopped`.
2. Capture `raw = runtime.captureRawTree()`.
3. If `raw.sensitiveMasked`, return `FlowOutcome.Failed("masked", null, steps)`.
4. Compute `currentState = StateMatcher.match(raw, model)?.id`.
5. Run matching `model.traps` (skip if `forbidWhen` matches; check `onlyWhenSlot`).
   If a trap fired, wait `300ms`, re-capture, and repeat trap check up to 3 times.
6. If `step.skipIfState != null && currentState == step.skipIfState`, continue to next step.
7. If `step.skipIfMissingSlot != null && ctx.slots[step.skipIfMissingSlot].isNullOrBlank()`, continue to next step.
8. If `step.preState != null && currentState != step.preState`, record failure and apply `step.onFail`.
9. Resolve target node (for `tap`, `type`, `scroll`, `read_text`, `read_rows`) on `raw` with `{slot}` substituted.
10. Before `tap`, check `model.safety.blockedSelectors` (if matched, return `FlowOutcome.Denied("blocked_target")`).
11. If step ID is in `model.safety.irreversibleSteps` or target matches `model.safety.confirmBeforeSelectors`, call `runtime.confirmAction(...)`; if not `ConfirmOutcome.Approve`, return `FlowOutcome.Denied("user_denied")`.
12. Execute via `runtime.executeRaw(action, node)`.
    Always pass `rawTree` nodes through `executeRaw`.
13. If `step.expectState != null`, poll `runtime.captureRawTree()` every `300ms` until `StateMatcher.match(...)?.id == step.expectState` or `step.timeoutMs` elapses.
14. If step failed, increment `ctx.failures`, append `"${step.id}@${currentState ?: "unknown"}"` to `ctx.attemptHistory`.
    If `ctx.failures >= flow.maxStepFailures`, return `FlowOutcome.FallbackToAgent(...)` with `maxSteps = 4`.
    Otherwise apply `onFail`: `retry_once` retries the step once; `ask_user` returns `NeedsInput`; `fallback_agent` returns `FallbackToAgent`; `fail` returns `Failed`.
15. After the last step, verify `flow.successState` and `flow.successAllOf` on a fresh `rawTree`.
    Return `FlowOutcome.Done(...)` only if all pass; otherwise return `FlowOutcome.Failed("postcondition_failed", currentState, steps)`.

## 5. Redacted fixture format and redaction rules

Target path: `app/src/test/resources/fixtures/<app>_<screen>.json`.
Converter: `a11y-study/tools/fixture.py`.

JSON format:
```json
{
  "app": "rapido",
  "screen": "fare_estimate",
  "source": "06-fares.xml",
  "packageName": "com.rapido.passenger",
  "activity": "NewYearAlias",
  "nodes": [
    {
      "id": 1,
      "parentId": null,
      "depth": 0,
      "role": "ComposeView",
      "viewId": null,
      "text": "",
      "contentDesc": "",
      "label": "",
      "bounds": [0, 0, 1080, 2400],
      "clickable": false,
      "editable": false,
      "scrollable": false,
      "enabled": true,
      "checkable": false,
      "checked": false,
      "selected": false,
      "focused": false
    }
  ]
}
```

Redaction rules (applied automatically by `fixture.py` before writing):
- Preserve verbatim: `role`, `viewId` (except user-specific suffixes containing 6+ digits), `bounds`, and all boolean flags (`clickable`, `editable`, `scrollable`, `enabled`, `checkable`, `checked`, `selected`, `focused`).
- Preserve structural UI strings from an explicit per-app allowlist (button labels like `"Send"`, `"No, thanks"`, `"Turn on"`, `"Book Now"`, `"Search"`, `"Play video"`, `"Pause video"`, `"Cash"`).
- Replace everything else in `text`, `contentDesc`, and `label` using deterministic tokens:
  - Phone numbers (`+?\d[\d\s-]{8,}\d`) -> `<PHONE_N>`
  - Emails -> `<EMAIL_N>`
  - Currency amounts (`₹\s?\d[\d,]*`) -> keep structure with synthetic digits (such as `₹100` or `₹150`) so fare parsers still run cleanly
  - Contact/chat/person names and message bodies -> `<CONTACT_N>` / `<MSG_N>`
  - Addresses / place names -> `<PLACE_N>`
  - Video / song titles -> `<TITLE_N>`
  - Queries -> `<QUERY_N>`
- Fail the converter with exit code `1` if the output JSON contains any remaining 10+ digit sequence or `@` email pattern.

## 6. Selector lint contract (`a11y-study/tools/lint_selectors.py`)

CLI:
```text
python a11y-study/tools/lint_selectors.py --models app/src/main/assets/apps --fixtures app/src/test/resources/fixtures [--captures a11y-study]
```
Checks:
1. Every model JSON parses cleanly (mirrors `AppModelLoader` rules).
2. Every selector parses under the section 2 grammar.
3. Every `@selectorName` referenced by a state, trap, flow, or safety block exists.
4. For each fixture matching `model.id`, every state in the fixture's screen matches the expected state ID, and every selector declared for that state matches at least one node (and exactly one if marked unique) with non-zero bounds.
Exit code: `0` when zero errors, `1` otherwise.
Never print raw text from `--captures`; print only `model`, `selectorName`, `fixture/captureLabel`, `matchCount`, and `reason`.

## 7. Planner `AppFlow` contract (Wave 3)

Tool step added to `Planner.kt`:
```json
{"tool":"app_flow","app":"<model id>","flow":"<flow id>","slots":{"<slotName>":"<value>"}}
```
Kotlin step:
```kotlin
data class AppFlow(val modelId: String, val flowId: String, val slots: Map<String, String>) : PlanStep()
```
Rules:
- Reject any `modelId` or `flowId` not loaded by `AppModelRegistry`.
- Reject missing required slots by converting them to `PlanStep.Ask` without launching the flow.
- Route `AppFlow` through the `ROOT_CAUSES.md` grounding gate and capability policy before calling `FlowRunner.run`.
- `NoUiRegistry` runs before `FlowRunner`: if `model.noUiHandlers` has a matching `capability` whose preflight passes, execute that handler and verify it before opening the UI flow.

## 8. Wave 0 phone-probe commands (run on OnePlus 7T)

Run these two checks once before Wave 1 packets 2, 4, and 6 finish their conditional branches.

### Check A: Rapido live `AccessibilityService` flags on `ComposeView`

1. Open Rapido on the trip-search screen, tap the drop field once, type 4 characters (`cmbt`), and trigger Maya's debug screen dump (or inspect `ActionExecutor.captureScreen().rawTree` metadata via a one-off logcat line showing only `role`, `viewId`, `clickable`, `editable`, `focusable`, `bounds`, never user text).
2. Record the boolean result in `docs/wave0-probe.md`:
   - `RAPIDO_INPUT_IS_EDITABLE = true | false`
   - `RAPIDO_DROP_HAS_ACTION_SET_TEXT = true | false`
   - `RAPIDO_FARE_ROW_IS_CLICKABLE = true | false`
   - `RAPIDO_FARE_ROW_HAS_VIEW_ID = true | false`
3. Branch rule for Wave 1 Packet 2:
   - If `RAPIDO_INPUT_IS_EDITABLE == true` and `ACTION_SET_TEXT` succeeds: do NOT add a non-EditText input path.
   - If `RAPIDO_INPUT_IS_EDITABLE == false` or `ACTION_SET_TEXT` fails: add `typeViaFocusOrPaste` in `ActionExecutor.kt` (tap node bounds center, wait `200ms`, resolve `service.findFocus(FOCUS_INPUT)`, then run `ACTION_SET_TEXT` with the existing `pasteViaNodeOrChip` fallback).

### Check B: DeskClock intent resolution

Run from host:
```text
adb shell cmd package query-activities -a android.intent.action.DISMISS_ALARM
adb shell cmd package query-activities -a android.intent.action.SNOOZE_ALARM
adb shell cmd package query-activities -a android.intent.action.SHOW_ALARMS
adb shell cmd package query-activities -a android.intent.action.DISMISS_TIMER
adb shell cmd package query-activities -a android.intent.action.SHOW_TIMERS
```
Record which actions return a DeskClock activity in `docs/wave0-probe.md`.
Branch rule for Wave 1 Packet 6:
- Add a `NoUiRegistry` handler and remove the matching verb from `BLOCK_QUICK_REGEX` ONLY for actions that resolved to a DeskClock activity above.
- Leave every unresolved action in `BLOCK_QUICK_REGEX` (handled by UI flow in Wave 4).
