# Plan: compiled app models for Maya

Status: execution-ready plan for parallel smaller-model packets, 2026-12-28.
Contract file: `docs/app-model-schema.md` (read that file in full before starting any packet).
Inputs: the 11 studies under `a11y-study/` (2,915 lines across `REQUIREMENTS.md` files), `a11y-study/NO_UI_PATHS.md`, XML capture checks, code in `app/src/main/java/app/maya/agent/`, `ROOT_CAUSES.md`, `research/18-direction.md`, and `research/20-planner-designs.md`.

## Global rules for every packet

1. Read `docs/app-model-schema.md` and only the files listed under your packet's **Inputs**.
2. Create or edit ONLY the files listed under your packet's **Owned files**.
3. Never edit any file listed under **Forbidden files** (if a change there seems required, stop and report the exact blocker without editing it).
4. Add zero Gradle dependencies (`org.json` is already available in Android SDK and `testImplementation("org.json:json:20240303")`).
5. Never commit raw captures from `a11y-study/*/captures/`, never log user text/transcripts/prompts/labels, and never add agent names as commit co-authors.
6. Run unit tests after edits:
   - Windows PowerShell: `.\gradlew.bat :app:testDebugUnitTest`
   - Linux/macOS/CI: `python3 -I testing/run_tests.py unit`
7. Keep new files under 400 lines where possible; do not push `AgentLoop.kt` (993), `ActionExecutor.kt` (972), `MayaService.kt` (957), `Planner.kt` (902), or `MayaPlannerRunner.kt` (850) past 1,000 lines.
8. Do not add code comments that explain obvious steps, and do not invent abstractions outside `docs/app-model-schema.md`.
9. Commit each working packet as one small lowercase one-line commit (example: `add app model selector core`).

## Why Maya fails on apps today

1. App knowledge is 12 short playbook files (`app/src/main/assets/playbooks/`, 5,566 bytes total), duplicated for 3 apps in `Playbooks.kt:69` (`BUILT_IN`).
   `a11y-study/` has zero runtime consumers.
2. `ui_task` passes a 300-char goal and hint (`Planner.kt:807`) to a stateless 10-step `AgentLoop`.
3. `ScreenTree.format()` (`ScreenTree.kt:100`) and `selectScreenNodes()` (`ScreenTree.kt:175`) renumber nodes `1..120` every capture, dropping non-interactive markers (`nodePriority = 2`, line 191) and lacking `parentId`, `depth`, `selected`, `focused`, and separate `text` vs `contentDesc`.
4. `Action.kt:3-15` uses ephemeral integer IDs; `#viewId` exists only as a unique fallback (`AgentLoop.kt:553`).
5. `Planner.SYSTEM_PROMPT` (`Planner.kt:122-204`) is 13,445 bytes (12,523 chars), while `AgentLoop.kt:470` receives at most two playbook tips.
6. No per-flow postconditions exist outside narrow heuristics (toggle check, playback probe, camera shutter).
7. Proven bugs in current code and playbooks:
   - Rapido `06-fares.xml` has a `ComposeView` root with `clickable="false"` on all five `fe_list_item_*` rows, `fe_payment_method_btn`, and `fe_book_now_btn`; `ActionExecutor.walk()` (`ActionExecutor.kt:199`) drops wrapper `viewId` nodes when direct text is empty, and `RideFlow.rowTexts()` (`RideFlow.kt:204-206`) filters on `it.clickable && it.enabled` (reads zero choices).
   - `RideFlow.kt:273` omits `fe_payment_method_btn` from `PAYMENT_IDS`.
   - `RideFlow.kt:280` omits `Scooty` and `Auto Lite` from `VEHICLE_NAME` (collapses `Auto Lite` into `Auto`).
   - `RideFlow.kt:55,92` sets pickup before drop, while Rapido jumps straight to Fare Estimate when pickup is picked after drop.
   - `TaskRunner.kt:111,161-162` taps `"Turn on"` on `LocationSettingsCheckerActivity`, leaving the app when manual entry should keep location off.
   - `MayaService.kt:146` hardcodes `YOUTUBE_PKG = "com.google.android.youtube"` (disabled state 3 on the study phone), used by `MayaPlannerRunner.kt:593`.
   - `MayaPlannerRunner.kt:353,507-512` aborts to `ACTION_LOCATION_SOURCE_SETTINGS` when `!isLocationEnabled()` for Rapido, Uber, Maps, and `LOCATION_TASK_REGEX`.
   - `youtube.txt` asks to tap Search by numeric ID (none exists; `menu_item_view`).
   - `youtube_music.txt` gives `"Play <song name>"` and says to re-type `#search_edit_text` when it holds the query; in `05-search-results.xml`, `search_edit_text` keeps the query while results render, and the only `content-desc` starting with `"Play "` is `mini_player_play_pause_replay_button` (`"Play video"`).
   - `Action.kt:161` (`PostTapRules.musicAutoCompleteSummary`) checks `startsWith("play ")`.
   - `google_maps.txt` mentions `"Finding best route..."`, which is absent from `a11y-study/maps/REQUIREMENTS.md`.
   - `whatsapp.txt` advises dismissing backup popups with `"Not now"` or `"Later"`, though backup screens were never captured.
   - `rapido.txt` and `google_location.txt` tell the agent to tap `"Turn on"` unconditionally.
   - `QuickIntents.kt:22` (`BLOCK_QUICK_REGEX`) lists `cancel`, `delete`, `remove`, `stop`, and `snooze`, with zero Clock cancel/delete/snooze handlers implemented yet.
8. `RawLog.kt` callers (`MayaPlannerRunner.kt:153,169`, `MayaService.kt:590`, `MayaContactsAndMemory.kt:302`) currently write raw prompts, replies, transcripts, and headers, which fails `testing/e2e/maya_e2e/logcheck.py` until `ISSUES.md` section 4 is gated or reverted.

## Existing code to reuse (do not rewrite)

- `ActionExecutor.kt:513-523`: bounds-center gesture tap fallback when `!allowed`.
- `MayaContactsAndMemory.kt:286` (`sendWhatsApp`): `api.whatsapp.com/send`, header check, `#entry` wait, `#send` tap, clear verification.
- `DeepLinks.kt:110-128`: `YOUTUBE_MORPHE`, `YOUTUBE_MUSIC_MORPHE`, `EQUIVALENT_PACKAGES`, `resolvePackageAlias`.
- `MessageListener.reply` (`MessageListener.kt:151`): notification inline reply.
- `QuickIntents.kt` and `MayaPlannerRunner.kt`: `ACTION_SET_ALARM` and `ACTION_SET_TIMER`.
- `MayaMemoryStore` and `PageFingerprint.kt`: structural fingerprints and notes.

## Execution overview

| Wave | Mode | Packets | Gate before next wave |
|---|---|---|---|
| Wave 0 | Serial (1 agent + phone) | Probe Rapido `ComposeView` and DeskClock intents; write `docs/wave0-probe.md` | `docs/wave0-probe.md` exists with exact booleans |
| Wave 1 | Parallel (6 packets, zero file overlap) | P1.1 core, P1.2 ScreenTree+Executor, P1.3 fixtures, P1.4 Rapido fixes, P1.5 YT/Maps/playbooks, P1.6 NoUiRegistry | Unit tests green + independent review |
| Wave 2 | Parallel (4 packets, zero file overlap) | P2.1 FlowRunner, P2.2 WhatsApp model, P2.3 YT+YTM models, P2.4 Rapido model | Unit tests green + 3 live checks on OnePlus 7T + review |
| Wave 3 | Parallel (4 packets, zero file overlap) | P3.1 Planner, P3.2 AgentLoop notes+verify, P3.3 E2E scenarios, P3.4 Safety consolidation | Unit + E2E green + planner eval >= 91.4% + review |
| Wave 4 | Parallel (9 packets, zero file overlap) | 7 remaining app models + `lint_selectors.py` + telemetry | Selector lint + unit + E2E green + review |

Note: P1.3, P1.5, and P1.6 do not depend on P1.2.
P1.1 and P1.4 compile against the `ScreenNode` and `AgentRuntime` additions from P1.2, so merge P1.2 before compiling P1.1 and P1.4.
Only P1.2's optional non-EditText input branch and P1.6's Clock handler list read `docs/wave0-probe.md`.

## Wave 0: device probe (serial, 15 to 30 min)

- **Inputs:** `docs/app-model-schema.md` section 8.
- **Owned files:** `docs/wave0-probe.md` (create).
- **Forbidden files:** all Kotlin files, all assets.
- **Exact steps:**
  1. Run Check A from `docs/app-model-schema.md` section 8 on the OnePlus 7T (Rapido trip-search after typing `cmbt`, and fare screen).
  2. Run Check B (the 5 `adb shell cmd package query-activities` commands for DeskClock) from `docs/app-model-schema.md` section 8.
  3. Write `docs/wave0-probe.md` containing ONLY the 4 booleans from Check A and the resolved activity list (or `"none"`) for each of the 5 actions in Check B.
     Include zero place names, prices, or private text.
- **Done criteria:** `docs/wave0-probe.md` committed with all 9 values explicitly recorded (`true`/`false` or activity/`none`).

## Wave 1: foundations and proven fixes (parallel, 6 packets)

### Packet 1.1: model loader, selector parser, and state matcher

- **Inputs:** `docs/app-model-schema.md` sections 1, 2, 3; `app/src/main/java/app/maya/agent/core/ScreenTree.kt`.
- **Owned files (create):**
  - `app/src/main/java/app/maya/agent/core/apps/AppModel.kt`
  - `app/src/main/java/app/maya/agent/core/apps/AppModelLoader.kt`
  - `app/src/main/java/app/maya/agent/core/apps/Selector.kt`
  - `app/src/main/java/app/maya/agent/core/apps/StateMatcher.kt`
  - `app/src/test/java/app/maya/agent/core/apps/SelectorTest.kt`
  - `app/src/test/java/app/maya/agent/core/apps/AppModelLoaderTest.kt`
  - `app/src/test/java/app/maya/agent/core/apps/StateMatcherTest.kt`
- **Forbidden files:** `Action.kt`, `ScreenTree.kt`, `ActionExecutor.kt`, `RideFlow.kt`, `TaskRunner.kt`, `Playbooks.kt`, `QuickIntents.kt`, `Planner.kt`, `MayaPlannerRunner.kt`.
- **Exact steps:**
  1. Start from a checkout that includes Packet 1.2's `ScreenTree.kt` and `AgentLoop.kt` interface additions (exact field names in `docs/app-model-schema.md` section 1).
  2. In `AppModel.kt`, define immutable data classes matching every table in `docs/app-model-schema.md` section 3 (`AppModel` including `compiledSelectors: Map<String, Selector>`, `StateDef`, `Predicate`, `TrapDef`, `NoUiHandler`, `FlowDef`, `SlotDef`, `FlowStepDef`, `SafetyDef`).
  3. In `Selector.kt`, implement `SelectorParser.parse`, `SelectorMatcher.findAll`, `findFirst`, `findUnique`, `exists`, and `renderTemplate(raw, slots)` using every atom and combinator (`>`, `>>`, `has:`) from section 2.
     Use a visited `HashSet<Int>` (max 64 hops) when walking `parentId`.
     Throw `IllegalArgumentException` with the selector text on any unknown token or unclosed quote/slash/paren.
  4. In `AppModelLoader.kt`, implement `fun parse(json: String, expectedId: String? = null): AppModel` using `org.json.JSONObject` and `optNonBlank`, enforcing all 8 validation rules in section 3 and populating `compiledSelectors`.
  5. In `StateMatcher.kt`, implement `fun match(tree: ScreenTree, model: AppModel): StateDef?` (returns first state whose `allOf`, `anyOf`, `noneOf` pass on `tree`) and `fun evalPredicate(tree: ScreenTree, model: AppModel, predicate: Predicate): Boolean`.
- **Required tests:**
  - `SelectorTest`: exact `id:`, regex `id~:/.../`, `text:`, `text~:`, `desc:`, `desc~:`, `label:`, `class:`, booleans (`clickable`, `editable`, `selected`, `checked`, `enabled`), `visible` rejecting zero-bounds, `A > B`, `A >> B`, `has:(...)`, cycle guard on malformed `parentId`, `findUnique` returning `null` on 0 or 2 matches, `renderTemplate` escaping quotes, syntax error throwing `IllegalArgumentException`.
  - `AppModelLoaderTest`: minimal `rapido.json` example from `docs/app-model-schema.md` parses; each of the 8 validation rules throws `IllegalArgumentException`.
  - `StateMatcherTest`: first matching state wins; `noneOf` blocks match; `@selectorName` resolves; `minCount`/`maxCount` enforced.
- **Done criteria:** all 3 test files pass with `.\gradlew.bat :app:testDebugUnitTest --tests "app.maya.agent.core.apps.*"` (or full unit suite).

### Packet 1.2: ScreenTree fields and ActionExecutor `rawTree`

- **Inputs:** `docs/app-model-schema.md` section 1; `docs/wave0-probe.md`; `app/src/main/java/app/maya/agent/core/ScreenTree.kt`; `app/src/main/java/app/maya/agent/service/ActionExecutor.kt` (lines 36-40, 109-215, 330-375, 670-750, 955-972); `app/src/main/java/app/maya/agent/core/AgentLoop.kt` (lines 12-28 only); `app/src/main/java/app/maya/agent/service/MayaScreenBridge.kt` (lines 95-115, 235-260).
- **Owned files (edit):**
  - `app/src/main/java/app/maya/agent/core/ScreenTree.kt`
  - `app/src/main/java/app/maya/agent/service/ActionExecutor.kt`
  - `app/src/main/java/app/maya/agent/core/AgentLoop.kt` (ONLY lines 12-28: add default methods `captureRawTree()` and `executeRaw(...)` to `AgentRuntime`)
  - `app/src/main/java/app/maya/agent/service/MayaScreenBridge.kt` (ONLY store/recycle `rawLiveNodes` and implement `captureRawTree()` and `executeRaw(...)`)
  - `app/src/test/java/app/maya/agent/core/ScreenTreeTest.kt` (add tests)
- **Forbidden files:** `Action.kt`, `RideFlow.kt`, `TaskRunner.kt`, `Playbooks.kt`, `QuickIntents.kt`, `Planner.kt`, `MayaPlannerRunner.kt`, `MayaService.kt`.
- **Exact steps:**
  1. Add `parentId`, `depth`, `text`, `contentDesc`, `selected`, `focused` (with exact defaults from `docs/app-model-schema.md` section 1) to `ScreenNode`.
  2. Update `selectScreenNodes` to exclude empty-label non-interactive `viewId`-only nodes from the 120-node LLM cap and remap `parentId` via `oldToNewId`.
  3. Update `CapturedScreen` to include `rawTree` and `rawLiveNodes` (with defaults).
  4. In `ActionExecutor.walk()`, keep nodes when `interactive || keepText || hasResourceId`, track `keptParentId`, populate `parentId` / `depth` / `text` / `contentDesc` / `selected` / `focused` in `snapshotOf(...)`, and stop recycling `rawLiveNodes` inside `captureScreen()`.
  5. Do NOT touch `ActionExecutor.kt:513-523` (bounds-center tap already exists).
  6. Read `docs/wave0-probe.md`:
     - If `RAPIDO_INPUT_IS_EDITABLE == true && RAPIDO_DROP_HAS_ACTION_SET_TEXT == true`: leave `typeText(...)` untouched.
     - Otherwise: extract a small helper `typeViaFocusOrPaste(...)` in a new file `service/ActionExecutorInput.kt` (keeps `ActionExecutor.kt` under 1,000 lines) that taps bounds center, waits `200ms`, grabs `service.findFocus(FOCUS_INPUT)`, and runs `ACTION_SET_TEXT` (with clipboard paste fallback).
  7. In `AgentLoop.kt:12-28`, add default methods `fun captureRawTree(): ScreenTree = captureTree()` and `fun executeRaw(action: Action, snapshot: ScreenNode?): Boolean = execute(action, snapshot)`.
  8. In `MayaScreenBridge.kt`, keep `var rawLiveNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()`, recycle `prevRaw` once on each capture (do NOT recycle `prevLive` separately because `liveNodes` is a subset of `rawLiveNodes`), return `captured.rawTree` from `captureRawTree()`, and resolve `snapshot?.id` from `rawLiveNodes` inside `executeRaw(...)`.
- **Required tests in `ScreenTreeTest.kt`:**
  - `selectScreenNodesDropsEmptyNonInteractiveViewIdNodesFromLlmCap`
  - `selectScreenNodesRemapsParentIdAndNullsDroppedAncestor`
  - `screenNodeDefaultsPreserveExistingConstructorCalls`
- **Done criteria:** unit suite green; `ActionExecutor.kt` stays `<= 1000` lines; `AgentLoop.kt` stays `<= 1000` lines.

### Packet 1.3: redacted fixture pipeline

- **Inputs:** `docs/app-model-schema.md` section 5; `a11y-study/tools/a11y.py`; structure of `a11y-study/rapido/captures/06-fares.xml`, `a11y-study/youtube-music/captures/05-search-results.xml`, and one WhatsApp conversation XML with text in `entry`.
- **Owned files (create):**
  - `a11y-study/tools/fixture.py`
  - `a11y-study/tools/test_fixture.py`
  - `a11y-study/tools/FIXTURES.md`
  - `app/src/test/resources/fixtures/rapido_fare_estimate.json`
  - `app/src/test/resources/fixtures/youtube_music_search_results.json`
  - `app/src/test/resources/fixtures/whatsapp_chat_with_draft.json`
- **Forbidden files:** all Kotlin files, `a11y-study/*/captures/*` (read-only), `PLAN.md`.
- **Exact steps:**
  1. Write `a11y-study/tools/fixture.py` CLI:
     `python a11y-study/tools/fixture.py --input <xml> --app <id> --screen <screen> --out <json>`
  2. Parse XML with `xml.etree.ElementTree`, assign sequential `id` `1..N`, compute `parentId` and `depth`, parse `bounds="[x1,y1][x2,y2]"` into `[x1, y1, x2, y2]`, set `label = text or contentDesc`, map `class` suffix to `role`, and copy `clickable`, `scrollable`, `enabled`, `checkable`, `checked`, `selected`, `focused` (`editable = role in ("EditText", "AutoCompleteTextView")`).
  3. Apply all redaction rules from `docs/app-model-schema.md` section 5.
     Exit `1` if any 10+ digit run or email `@` remains in serialized output.
  4. Generate the 3 fixtures under `app/src/test/resources/fixtures/`.
     Never print raw XML text to stdout.
  5. Write `test_fixture.py` verifying redaction catches phone numbers, emails, names, preserves allowlisted button labels, preserves `parentId` links, and preserves synthetic rupee amounts.
- **Done criteria:** `python -B -m unittest a11y-study/tools/test_fixture.py` passes; grep across `app/src/test/resources/fixtures/` shows zero real phone numbers, zero emails, and zero contact names.

### Packet 1.4: fix the 5 proven Rapido bugs in `RideFlow.kt` and `TaskRunner.kt`

- **Inputs:** `app/src/main/java/app/maya/agent/task/RideFlow.kt`; `app/src/main/java/app/maya/agent/task/TaskRunner.kt`; `app/src/test/java/app/maya/agent/task/RideFlowTest.kt`; `a11y-study/rapido/REQUIREMENTS.md`.
- **Owned files (edit):**
  - `app/src/main/java/app/maya/agent/task/RideFlow.kt`
  - `app/src/main/java/app/maya/agent/task/TaskRunner.kt`
  - `app/src/test/java/app/maya/agent/task/RideFlowTest.kt`
- **Forbidden files:** `ActionExecutor.kt`, `ScreenTree.kt`, `MayaPlannerRunner.kt`, `Playbooks.kt`, `Action.kt`.
- **Exact steps:**
  1. `RideFlow.kt`:
     - Update `PAYMENT_IDS` (line 273) to `arrayOf("fe_payment_method_btn", "payment_mode", "payment_method")`.
     - Update `VEHICLE` (line 279) to include `scooty`.
     - Update `VEHICLE_NAME` (line 280) to put multi-word names BEFORE single-word names: `bike rated by women|bike lite|bike|scooty|auto lite|auto|e-?rickshaw|cab economy|cab premium|cab xl|cab|taxi|mini|sedan|prime \w+|prime|suv|xl|moto`.
     - Update `rowTexts(tree)` (lines 204-206) so it accepts EITHER `it.clickable && it.enabled` OR `it.enabled && ScreenQuery.idOf(it).startsWith("fe_list_item_")` (ComposeView rows have `clickable == false`).
       Gather child labels using `parentId == row.id` OR bounds containment (handles both pre- and post-Packet 1.2 trees).
     - Update `bookButton(tree)` (line 234) and `paymentRow(tree)` (line 237) to accept `id` matches even when `clickable == false`.
     - Swap order in `enterDrop` (lines 55-57): enter **drop first**, then if `pickupWanted != null && pickupWanted.lowercase() !in CURRENT_WORDS`, set pickup (so Rapido jumps straight to Fare Estimate once pickup is selected after drop).
     - In `run()` and `enterDrop`, use `runtime.captureRawTree()` via a helper `captureRaw()` on `TaskRunner` and call `runtime.executeRaw(...)` via `TaskRunner.tap/type`.
     - Compile after Packet 1.2 merges (uses `captureRawTree`, `executeRaw`, and `parentId`).
  2. `TaskRunner.kt`:
     - In `dismissBlockers` (lines 107-117), add parameter `preferKeepLocationOff: Boolean = false`.
       When `LOCATION_PROMPT` matches: if `preferKeepLocationOff` is true, tap `NO_THANKS` (`Regex("(?i)no,? thanks")`); if false, tap `TURN_ON`.
     - In `RideFlow.run()`, pass `preferKeepLocationOff = true` when `task.slot("only_fares") == "true"` or `task.slot("from") != null` (manual pickup/drop works with location off).
     - Add `NO_THANKS` matching inside `dismissBlockers` even when `node.clickable == false` if `idOf(node) == "button2"`.
  3. Keep all 6 existing `RideFlowTest` tests passing and add 5 new tests:
     - `readsNonClickableComposeFareRowsAndStopsBeforeBook` (models `fe_list_item_Scooty`, `fe_list_item_Auto Lite`, `fe_list_item_Auto`, `fe_payment_method_btn`, `fe_book_now_btn` all `clickable = false`)
     - `distinguishesAutoLiteFromAutoAndIncludesScooty`
     - `setsDropBeforePickupSoRapidoOpensFares`
     - `tapsNoThanksOnLocationDialogForFareQuery`
     - `tapsNoThanksOnLocationDialogWhenManualPickupIsGiven`
- **Done criteria:** all 11 tests in `RideFlowTest` pass.

### Packet 1.5: YouTube package resolution, Maps location-off abort, playbooks, and `startsWithPlay`

- **Inputs:** `app/src/main/java/app/maya/agent/core/DeepLinks.kt` (lines 105-135); `app/src/main/java/app/maya/agent/service/MayaService.kt` (line 146 only); `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt` (lines 349-365, 507-513, 590-596); `app/src/main/java/app/maya/agent/core/Playbooks.kt` (lines 69-105); `app/src/main/java/app/maya/agent/core/Action.kt` (lines 145-175); `app/src/main/assets/playbooks/*.txt`; `app/src/test/java/app/maya/agent/core/PlaybooksTest.kt`.
- **Owned files (edit):**
  - `app/src/main/java/app/maya/agent/core/DeepLinks.kt` (add `resolveEnabledPackage(preferred: String, isEnabled: (String) -> Boolean): String?` checking `preferred` then `EQUIVALENT_PACKAGES[preferred]`)
  - `app/src/main/java/app/maya/agent/service/MayaService.kt` (line 146 only: add helper `internal fun MayaService.resolveYouTubePackage(): String?` calling `DeepLinks.resolveEnabledPackage(YOUTUBE_PKG)` with `packageManager.getLaunchIntentForPackage(it) != null`)
  - `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt` (lines 350-360, 507-513, 593 only)
  - `app/src/main/java/app/maya/agent/core/Action.kt` (lines 161-175 only: remove `startsWithPlay` heuristic that treats `"Play video"` on miniplayer as matching a searched song; require `matchesGoal` OR explicit song-row view ID not in `MUSIC_NON_TRACK_VIEW_ID_SUFFIXES` and not `"play video"`)
  - `app/src/main/java/app/maya/agent/core/Playbooks.kt` (update `BUILT_IN` lines 69-105 to stay synced with the fixed `youtube_music.txt` and `rapido.txt` playbooks so `PlaybooksTest.builtInDefaultsCoverTargetAppsAndPreferLongestNameMatch` passes)
  - `app/src/main/assets/playbooks/youtube.txt`
  - `app/src/main/assets/playbooks/youtube_music.txt`
  - `app/src/main/assets/playbooks/google_maps.txt`
  - `app/src/main/assets/playbooks/rapido.txt`
  - `app/src/main/assets/playbooks/whatsapp.txt`
  - `app/src/main/assets/playbooks/google_location.txt`
  - `app/src/test/java/app/maya/agent/core/PlaybooksTest.kt`
  - `app/src/test/java/app/maya/agent/core/DeepLinksTest.kt`
  - `app/src/test/java/app/maya/agent/core/ActionTest.kt`
- **Forbidden files:** `ActionExecutor.kt`, `ScreenTree.kt`, `RideFlow.kt`, `TaskRunner.kt`, `QuickIntents.kt`, `Planner.kt`.
- **Exact steps:**
  1. `DeepLinks.kt`: add `resolveEnabledPackage(preferred, isEnabled)` returning `preferred` if `isEnabled(preferred)`, else first `equiv` in `EQUIVALENT_PACKAGES[preferred]` where `isEnabled(equiv)`, else `null`.
  2. `MayaPlannerRunner.kt:593`: replace `YOUTUBE_PKG` with `resolveYouTubePackage() ?: YOUTUBE_PKG` (and if `resolveYouTubePackage() == null`, fall through directly to the `ACTION_VIEW` web/link intent).
  3. `MayaPlannerRunner.kt:350-360`: narrow `needsLocation` so it does NOT abort to `ACTION_LOCATION_SOURCE_SETTINGS` for:
     - `step.app == DeepLinks.RAPIDO` (manual drop/pickup works with location off);
     - `step.app == DeepLinks.MAPS` unless `step.goal` explicitly asks for live current-location navigation (`\b(from here|my location|current location|live traffic|near me)\b`);
     - goals matching only `fare` or `ride` without `my location` / `current location`.
  4. `Action.kt:161-175`: ignore `"play video"` and `"pause video"` labels in `musicAutoCompleteSummary` and require `matchesGoal` when `musicActiveBeforeTap` is false or true (never auto-complete solely because a label starts with `"Play "`).
  5. Update the 6 playbooks:
     - `youtube.txt`: remove "by its numeric id"; say tap Search (`menu_item_view` described `"Search"`), avoid `edit_suggestion`, handle Watch vs minimised `floaty_bar_controls_view` miniplayer.
     - `youtube_music.txt`: remove `"Play <song name>"` and remove the instruction to re-type `#search_edit_text` when results are already visible; note `search_edit_text` keeps the query on results, pivot labels have zero bounds, and `player_page` appears inside other screens.
     - `google_maps.txt`: remove `"Finding best route..."`; note location-off search and manual-start route planning work (`"Choose start location"`).
     - `rapido.txt`: change location dialog rule to tap `"No, thanks"` (`#button2`) for manual entry unless the user asked for GPS; note `fe_payment_method_btn`, `Scooty`, `Auto Lite`, and drop-before-pickup order.
     - `whatsapp.txt`: remove unverified backup-popup claim; add OnePlus clone chooser rule (pick `"WhatsApp"`, never `"WhatsApp (Clone)"`), Archived header trap, and Send replacing voice note only after text lands.
     - `google_location.txt`: make the advice conditional: tap `"No, thanks"` (`#button2`) when doing manual search/fare lookup with location off, and `"Turn on"` (`#button1`) only when the task needs GPS (`my location`, `near me`, turn-by-turn navigation).
  6. Sync `Playbooks.BUILT_IN` (`Playbooks.kt:69-105`) with the updated `youtube_music.txt` and `rapido.txt` notes.
  7. Update the assertions in `PlaybooksTest.kt` (`loadsLocationAccuracyYoutubeMusicGoogleTasksAndRapidoPlaybooks` and `googleLocationDoesNotLeakIntoCameraOrTasks`) to assert both `"No, thanks"` and `"Turn on"` appear in `google_location.txt` (conditional rule), and add tests in `DeepLinksTest.kt` (`resolveEnabledPackageFallsBackToMorpheWhenStockDisabled`) and `ActionTest.kt` (`musicAutoCompleteIgnoresMiniplayerPlayVideoLabel`).
- **Done criteria:** `PlaybooksTest`, `DeepLinksTest`, `ActionTest`, and full unit suite green.

### Packet 1.6: no-UI registry seed (Settings and Clock)

- **Inputs:** `docs/app-model-schema.md` section 3 (`NoUiHandler`); `docs/wave0-probe.md` (Check B); `app/src/main/java/app/maya/agent/core/QuickIntents.kt`; `app/src/main/java/app/maya/agent/core/DeepLinks.kt` (read-only); `app/src/test/java/app/maya/agent/core/QuickIntentsTest.kt`.
- **Owned files (create/edit):**
  - `app/src/main/java/app/maya/agent/core/apps/NoUiRegistry.kt` (create)
  - `app/src/main/java/app/maya/agent/core/QuickIntents.kt` (edit ONLY if Check B resolved a DeskClock action)
  - `app/src/test/java/app/maya/agent/core/apps/NoUiRegistryTest.kt` (create)
  - `app/src/test/java/app/maya/agent/core/QuickIntentsTest.kt` (add tests if `QuickIntents.kt` changed)
- **Forbidden files:** `MayaPlannerRunner.kt` (wired in Wave 3 Packet 3.1), `ActionExecutor.kt`, `Playbooks.kt`, `RideFlow.kt`, `Action.kt`.
- **Exact steps:**
  1. In `NoUiRegistry.kt`, define:
     - `data class PreflightState(val enabledPackages: Set<String>, val resolvableActions: Set<String>, val hasNotificationAccess: Boolean, val locationEnabled: Boolean, val hasActiveMediaSession: Boolean)`
     - `fun selectHandler(handlers: List<NoUiHandler>, capability: String, modelPackages: List<String>, state: PreflightState): NoUiHandler?` (returns first handler matching `capability` whose `preflight` checks all pass against `state`).
     - `val SYSTEM_HANDLERS: List<NoUiHandler>` covering:
       - `settings`: `wifi`, `bluetooth`, `display`, `sound`, `battery`, `location`, `apps`, `notifications`, `internet`, `nfc`, `settings` mapped to exact `android.settings.*` / `Settings.Panel.*` actions already used in `MayaPlannerRunner.kt:640-653`.
       - `clock`: `set_alarm` (`android.intent.action.SET_ALARM`), `set_timer` (`android.intent.action.SET_TIMER`), plus ONLY those DeskClock actions recorded as resolved in `docs/wave0-probe.md` Check B.
  2. Read `docs/wave0-probe.md` Check B:
     - If `ACTION_DISMISS_ALARM` resolved: add `QuickCommand.DismissAlarm` in `QuickIntents.kt`, match anchored phrases (`^(?:dismiss|stop|cancel|turn off) (?:the |my )?alarm$`), and do NOT remove `cancel`/`stop`/`delete` from the global `BLOCK_QUICK_REGEX` (check anchored alarm/timer patterns before `BLOCK_QUICK_REGEX`, matching how `MEDIA_PATTERNS` already works at `QuickIntents.kt:121`).
     - Apply the same rule for `ACTION_SNOOZE_ALARM` (`snooze alarm`) and `ACTION_DISMISS_TIMER` (`dismiss/stop/cancel timer`) if resolved.
     - If none resolved: leave `QuickIntents.kt` unchanged and record `"ui_flow_only"` in `NoUiRegistry.kt`.
  3. Write `NoUiRegistryTest.kt` testing preflight gating (`enabled_package`, `resolve_activity`, `notification_access`, `location_enabled`, `active_media_session`), fallback order (`api` -> `intent` -> `deep_link` -> `notification_action` -> `qs_tile`), and every Settings/Clock entry.
- **Done criteria:** `NoUiRegistryTest` and `QuickIntentsTest` pass with zero regressions on all 28 existing `QuickIntentsTest` tests.

## Wave 2: flow runtime and first 3 compiled models (parallel, 4 packets)

Start Wave 2 only after all 6 Wave 1 packets pass unit tests, merge cleanly, and pass one independent review pass.

### Packet 2.1: flow runtime (`agent/flow/`)

- **Inputs:** `docs/app-model-schema.md` section 4; `core/apps/{AppModel,Selector,StateMatcher,NoUiRegistry}.kt`.
- **Owned files (create):**
  - `app/src/main/java/app/maya/agent/flow/FlowContext.kt`
  - `app/src/main/java/app/maya/agent/flow/FlowStep.kt`
  - `app/src/main/java/app/maya/agent/flow/FlowRunner.kt`
  - `app/src/test/java/app/maya/agent/flow/FlowRunnerTest.kt`
- **Forbidden files:** `AgentLoop.kt`, `ActionExecutor.kt`, `Planner.kt`, `MayaPlannerRunner.kt`, `assets/apps/*.json`.
- **Exact steps:**
  1. Implement `FlowContext`, `FlowOutcome`, and `FlowRunner` following all 15 numbered execution rules in `docs/app-model-schema.md` section 4.
  2. Never pass a `rawTree` node to `runtime.execute`; always call `runtime.executeRaw(action, node)`.
  3. Write `FlowRunnerTest.kt` using a fake `AgentRuntime` and the Wave 1 fixtures covering: trap auto-dismiss, `forbidWhen` blocking trap dismiss, `skipIfState`, `skipIfMissingSlot`, `blockedSelectors` returning `Denied`, `confirmBeforeSelectors` denying when user says no, `irreversibleSteps` requiring confirmation, 2 failed steps returning `FallbackToAgent` with `attemptHistory`, missing postcondition returning `Failed("postcondition_failed")`, and stop/stale-epoch returning `Stopped`.
- **Done criteria:** `FlowRunnerTest` green.

### Packet 2.2: WhatsApp model (`whatsapp.json`)

- **Inputs:** `docs/app-model-schema.md`; `a11y-study/whatsapp/REQUIREMENTS.md`; `app/src/test/resources/fixtures/whatsapp_chat_with_draft.json`; `MayaContactsAndMemory.kt:286` (read-only).
- **Owned files (create):**
  - `app/src/main/assets/apps/whatsapp.json`
  - `app/src/test/java/app/maya/agent/flow/WhatsAppModelTest.kt`
- **Forbidden files:** `FlowRunner.kt`, `MayaContactsAndMemory.kt`, `MessageListener.kt`, `ActionExecutor.kt`.
- **Exact steps:**
  1. Define states: `chooser` (`id:resolver_item_name`), `chat_list` (`id:contact_row_container` or `id:conversations_archive_header`), `search` (`id:search_src_text`), `chat_empty` (`id:conversation_contact_name` + `id:voice_note_btn`), `chat_draft` (`id:conversation_contact_name` + `id:send`).
  2. Define trap: `pick_main_whatsapp` (when `state == chooser`, tap `id:resolver_item_name text:"WhatsApp"` - never `"WhatsApp (Clone)"`).
  3. Define `noUiHandlers`: `reply_message` (`kind: "notification_action"`, `action: "message_listener_reply"`, preflight `["notification_access"]`) and `send_message` (`kind: "deep_link"`, `uriTemplate: "https://api.whatsapp.com/send?phone={phone}&text={text}"`, preflight `["enabled_package"]`).
  4. Define flows: `send_message` (delegate to no-UI handler first, confirm before `@send_btn`, verify sent bubble / empty entry) and `reply_message` (delegate to notification reply first).
  5. Mark `@send_btn` in `safety.confirmBeforeSelectors` and `id:menuitem_payment_rupee_icon` in `safety.blockedSelectors`.
  6. Test against `whatsapp_chat_with_draft.json` plus synthetic chooser, chat-list (with `conversations_archive_header`), and empty-compose trees.
- **Done criteria:** `WhatsAppModelTest` green; `AppModelLoader.parse` accepts `whatsapp.json`.

### Packet 2.3: YouTube and YouTube Music models

- **Inputs:** `docs/app-model-schema.md`; `a11y-study/youtube/REQUIREMENTS.md`; `a11y-study/youtube-music/REQUIREMENTS.md`; `app/src/test/resources/fixtures/youtube_music_search_results.json`.
- **Owned files (create):**
  - `app/src/main/assets/apps/youtube.json`
  - `app/src/main/assets/apps/youtube_music.json`
  - `app/src/test/java/app/maya/agent/flow/YouTubeModelsTest.kt`
- **Forbidden files:** `FlowRunner.kt`, `ActionExecutor.kt`, `DeepLinks.kt`.
- **Exact steps:**
  1. `youtube.json`: `packages: ["app.morphe.android.youtube", "com.google.android.youtube"]`; states: `home` (`id:menu_item_view desc:"Search"`), `search_results` (`id:search_query`), `miniplayer` (`id:floaty_bar_controls_view`), `watch` (`id:player_control_play_pause_replay_button` or `id:player_collapse_button`), `qs_media` (`id:qs_media_controls`); `noUiHandlers`: `search` (`https://www.youtube.com/results?search_query={query}`), `qs_pause`, `qs_next` (selector by description, never `action0`/`action1` alone).
  2. `youtube_music.json`: `packages: ["app.morphe.android.apps.youtube.music", "com.google.android.apps.youtube.music"]`; states: `home` (`id:pivot_bar`), `search_results` (`id:search_edit_text` + song row), `miniplayer` (`id:mini_player_play_pause_replay_button`), `player` (`id:player_page_draggable_area`), `qs_media` (`id:qs_media_controls`); `noUiHandlers`: `search` (`https://music.youtube.com/search?q={query}`), `qs_pause`, `qs_next` (by description).
  3. Flows: `search_and_play` and `qs_transport` on both apps.
  4. Test against `youtube_music_search_results.json` plus synthetic YouTube watch, miniplayer, results, and QS media card trees.
- **Done criteria:** `YouTubeModelsTest` green; both JSONs pass `AppModelLoader.parse`.

### Packet 2.4: Rapido model (`rapido.json`)

- **Inputs:** `docs/app-model-schema.md`; `a11y-study/rapido/REQUIREMENTS.md`; `app/src/test/resources/fixtures/rapido_fare_estimate.json`; `RideFlow.kt` (read-only).
- **Owned files (create):**
  - `app/src/main/assets/apps/rapido.json`
  - `app/src/test/java/app/maya/agent/flow/RapidoModelTest.kt`
- **Forbidden files:** `RideFlow.kt` (kept until parity + live check pass), `MetroFlow.kt`, `FlowRunner.kt`.
- **Exact steps:**
  1. Define states: `location_dialog`, `home`, `trip_search`, `fare_estimate` (matching `docs/app-model-schema.md` section 3 example plus autocomplete suggestions state using `id:address_list`).
  2. Define trap: `dismiss_location_accuracy` (`whenState: "location_dialog"`, `match: {"selector": "@loc_no_thanks"}`, `action: "tap"`, `target: "@loc_no_thanks"`, with no `onlyWhenSlot` guard because manual location entry is the default for Rapido flows).
  3. Define `safety`: `confirmBeforeSelectors: ["@book_now_btn"]`, `blockedSelectors: ["id:fe_bargain_book_btn"]`.
  4. Define flow `read_fares`: `open_app` -> `open_trip` -> `enter_drop` (drop FIRST) -> pick suggestion -> optional `enter_pickup` (if `from` set) -> `read_rows` (`@fare_row`) -> `read_text` (`@payment_btn`) -> `stop`.
  5. Test against `rapido_fare_estimate.json` plus synthetic home/location-dialog/trip-search trees; confirm zero taps on `fe_book_now_btn` or `fe_bargain_book_btn`.
- **Done criteria:** `RapidoModelTest` green; `rapido.json` passes `AppModelLoader.parse`.

Wave 2 exit check on the OnePlus 7T (orchestrator): run WhatsApp send/reply, YouTube/YTM search+play+QS pause/next, and Rapido fare read (stopping before Book Now), recording **flow execution ms** and **total command-to-speech ms** separately (cold launches take 1.5-2.5 s per `AgentLoop.kt:949`; silence wait takes 1.0-1.2 s per `research/18-direction.md`).

## Wave 3: planner, agent, safety, and e2e wiring (parallel, 4 packets)

Start Wave 3 only after Wave 2 merges and passes live OnePlus 7T checks + review.

### Packet 3.1: planner integration and `NoUiRegistry` wiring

- **Inputs:** `docs/app-model-schema.md` section 7; `core/Planner.kt`; `service/MayaPlannerRunner.kt`; `core/apps/NoUiRegistry.kt`; `research/20-planner-designs.md`.
- **Owned files (create/edit):**
  - `app/src/main/java/app/maya/agent/core/apps/AppModelRegistry.kt` (create: loads all `assets/apps/*.json` once, formats compact capability block for planner)
  - `app/src/main/java/app/maya/agent/core/Planner.kt` (add `PlanStep.AppFlow`, parse `"app_flow"` tool, inject capability block in `buildUserPrompt`; keep under 1,000 lines by putting prompt capability text in `AppModelRegistry.kt`)
  - `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt` (wire `NoUiRegistry.selectHandler` before `FlowRunner.run`, keep under 1,000 lines by putting dispatch in a new `service/AppFlowDispatcher.kt`)
  - `app/src/main/java/app/maya/agent/service/AppFlowDispatcher.kt` (create)
  - `app/src/test/java/app/maya/agent/core/PlannerAppFlowTest.kt` (create)
- **Forbidden files:** `AgentLoop.kt`, `SafetyGate.kt`, `assets/apps/*.json`.
- **Exact steps:**
  1. Add `PlanStep.AppFlow(modelId, flowId, slots)` per `docs/app-model-schema.md` section 7.
  2. Reject unknown `modelId`/`flowId`; convert missing required slots to `PlanStep.Ask`.
  3. Only trim per-app prose in `Planner.SYSTEM_PROMPT` AFTER recording baseline score on `research/evals/` and re-running after the edit; revert prompt trimming if score drops below 91.4% (keep `AppFlow` support).
  4. In `AppFlowDispatcher.kt`, run `NoUiRegistry.selectHandler` first, then `FlowRunner.run`; on `FlowOutcome.FallbackToAgent`, return `PlanOutcome(null, goal)` with capped steps.
- **Done criteria:** unit tests green; planner eval `>= 91.4%` when Sarvam key is provided (otherwise note eval deferred); `Planner.kt` and `MayaPlannerRunner.kt` remain `<= 1000` lines.

### Packet 3.2: agent state injection and postcondition checks

- **Inputs:** `core/AgentLoop.kt` (lines 145-165, 436-490); `service/MayaScreenBridge.kt`; `core/apps/StateMatcher.kt`.
- **Owned files (create/edit):**
  - `app/src/main/java/app/maya/agent/core/AgentPromptNotes.kt` (create: holds state + model note formatting and done-postcondition check so `AgentLoop.kt` stays under 1,000 lines)
  - `app/src/main/java/app/maya/agent/core/AgentLoop.kt` (minimal hook in `buildUserPrompt` and `Action.Done` calling `AgentPromptNotes`)
  - `app/src/main/java/app/maya/agent/service/MayaScreenBridge.kt` (pass loaded `AppModelRegistry` models into `AgentLoop`)
  - `app/src/test/java/app/maya/agent/core/AgentPromptNotesTest.kt` (create)
- **Forbidden files:** `Planner.kt`, `MayaPlannerRunner.kt`, `SafetyGate.kt`.
- **Exact steps:**
  1. On each step for a modeled package, compute `StateMatcher.match(runtime.captureRawTree(), model)` and include state ID plus relevant trap/safety notes in `buildUserPrompt` alongside any remaining fallback tips.
  2. On `Action.Done`, if an active flow postcondition exists for the package, verify it on `captureRawTree()`; if it fails once, inject a note naming the missing postcondition and continue (do not return `done`).
- **Done criteria:** `AgentPromptNotesTest` and `AgentLoopTest` pass; `AgentLoop.kt` stays `<= 1000` lines.

### Packet 3.3: E2E scenarios and stub fixtures

- **Inputs:** `testing/e2e/scenarios/apps.json`; `testing/e2e/maya_e2e/logcheck.py`; Wave 2 flow IDs.
- **Owned files (create/edit):**
  - `testing/e2e/scenarios/app_flows.json` (create)
  - `testing/e2e/test_app_flows.py` (create: validates scenario JSON structure)
- **Forbidden files:** all Kotlin files.
- **Exact steps:**
  1. Add scenarios for WhatsApp send (with clone chooser), WhatsApp reply (notification inline reply), YouTube search/play (Morphe), YouTube Music search/play + QS transport, and Rapido fare read (stopping before Book Now).
  2. Mark zero-LLM assertions cleanly and verify `logcheck.py` passes (gate or revert `ISSUES.md` section 4 raw logs before expecting privacy checks to pass in CI).
- **Done criteria:** `python3 -I testing/run_tests.py unit` (includes harness tests) passes.

### Packet 3.4: safety consolidation tests

- **Inputs:** `core/SafetyGate.kt`; `ROOT_CAUSES.md`; `assets/apps/{whatsapp,youtube,youtube_music,rapido}.json`.
- **Owned files (create/edit):**
  - `app/src/test/java/app/maya/agent/core/ModelSafetyTest.kt` (create)
  - `app/src/main/java/app/maya/agent/core/SafetyGate.kt` (add helper `fun isBlockedByModel(node: ScreenNode, tree: ScreenTree, model: AppModel): Boolean` only if needed; zero breaking changes to existing APIs)
- **Forbidden files:** `Planner.kt`, `AgentLoop.kt`, `FlowRunner.kt`.
- **Exact steps:**
  1. Verify every irreversible/payment/booking selector across the Wave 2 models (`fe_book_now_btn`, `fe_bargain_book_btn`, WhatsApp `menuitem_payment_rupee_icon`, WhatsApp `send`) is blocked or confirmed by `SafetyGate` + model `safety` blocks.
  2. Add negative test ensuring a non-matching contact header in WhatsApp still fails closed.
- **Done criteria:** `ModelSafetyTest` and `SafetyGateTest` pass.

## Wave 4: remaining apps, selector linter, and telemetry (parallel, 9 packets)

Start Wave 4 after Wave 3 merges and passes review.
Capture open study gaps on the OnePlus 7T first for any screen marked unverified in `a11y-study/*/REQUIREMENTS.md` (WhatsApp calls/chooser/chat search; Rapido input overlay/post-book; Swiggy customization/WebView; Settings toggles/panels; Clock edit save; OnePlus in-call UI; QS non-Switch tile state).

1. `assets/apps/settings.json` + test
2. `assets/apps/clock.json` + test
3. `assets/apps/google_tasks.json` + test
4. `assets/apps/instagram.json` + test
5. `assets/apps/swiggy.json` + test (stop at cart; never tap GRANT)
6. `assets/apps/google_maps.json` + test (location-off manual-start planning included)
7. `assets/apps/shade_phone.json` + test (QS tiles by label, dynamic Wi-Fi note, dialer recents)
8. `a11y-study/tools/lint_selectors.py` + `test_lint_selectors.py` (exact CLI and checks in `docs/app-model-schema.md` section 6)
9. Metadata-only telemetry counter helper (`app/src/main/java/app/maya/agent/flow/FlowTelemetry.kt`): counts `hit`, `miss`, `unknown_state`, `fallback` per `(modelId, flowId, stateId)` with zero screen text or labels.
   Keep `PageFingerprint` + `MayaMemoryStore` replay behind a flag until measured (`research/14-fast-intelligence-survey.md` saw 17% replay failures on timing).

## Decisions (settled 2026-12-28)

1. Full compiled app-model architecture and 4-wave parallel execution are kept, governed by `docs/app-model-schema.md`.
2. `rawTree` (up to 360 nodes, with `parentId`, `depth`, `text`, `contentDesc`, `selected`, `focused`) feeds deterministic selectors and state matchers; `AgentLoop` keeps the 120-node formatted tree, and `Action.kt` stays strictly the LLM wire format.
3. Reuse `ActionExecutor.kt:513-523` bounds-center tap, `sendWhatsApp`, `MessageListener.reply`, and `DeepLinks.EQUIVALENT_PACKAGES` without rewriting them.
4. Priority Wave 2 flows: WhatsApp send and reply, YouTube and Music play plus QS transport, Rapido fare read stopping before `fe_book_now_btn`.
5. Unknown-screen policy: fall back to `AgentLoop` under a 4-step cap with state ID and attempt history.
6. `RideFlow.kt` stays until `rapido.json` passes parity tests and a live phone check; `MetroFlow.kt` stays until a Chennai One model covers it.
7. Fixtures live under `app/src/test/resources/fixtures/` and must pass `fixture.py` redaction checks.
8. Measure flow step latency and end-to-end command-to-speech latency separately on the OnePlus 7T; do not assume a 4 s cap.
9. `Planner.SYSTEM_PROMPT` edits require a before/after `research/evals/` run staying at or above 91.4%.

## Not covered here

- Cloned voice (`CLONED_VOICE_REQUIREMENTS.md`) is a separate workstream due 2026-12-30 and touches voice and settings only.
- Turn-taking and end-of-turn work in `research/18-direction.md` is independent.
- Grounding gate, message frames, and capability policy from `ROOT_CAUSES.md` remain separate work; `AppFlow` plugs into them.
- `ISSUES.md` section 4 (raw payload logging and WAV saving) is debug-only and must be reverted or gated before CI privacy checks or release.
