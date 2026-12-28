# Plan: compiled app models for Maya

Status: draft for review, 2026-12-28.
Inputs: the 11 accessibility studies under `a11y-study/` (about 2,900 lines), `a11y-study/NO_UI_PATHS.md`, the current code in `app/src/main/java/app/maya/agent/`, and the decisions in `ROOT_CAUSES.md`, `research/18-direction.md`, `research/20-planner-designs.md`.

## Why Maya fails on apps today

Maya's app knowledge is a handful of flat tips plus a stateless screen agent.
The studies show what the apps actually look like and how they move between screens.
The code audit shows why almost none of that reaches the runtime.

1. **App knowledge is tiny and prose-only.** The only per-app data the runtime reads is 12 playbook files in `app/src/main/assets/playbooks/` (5.6 KB total, at most 7 bullets each). The 925-line WhatsApp study is represented by 4 bullets. `a11y-study/` has no consumer in app code, build, or tests.
2. **`ui_task` is a blind text handoff.** The planner knows package names and aliases, never screens or playbooks. It writes a goal and a hint of at most 300 chars (`Planner.kt:806-808`). `AgentLoop` then starts a fresh 10-step loop with only that sentence.
3. **Every step loses screen identity.** `ScreenTree.format()` renumbers nodes 1..N on every capture (`ScreenTree.kt:100-126, 175-187`). The last 8 history entries point at elements that no longer exist. There is no state name, no screen fingerprint, no flow step.
4. **No selector vocabulary.** Actions bind to ephemeral integer ids or blind points (`Action.kt:3-15`). `#viewId` lookups exist only as a fallback for unique ids (`AgentLoop.kt:543-577`). The studies give exact resource-ids, content descriptions, and structural cues, and none of them are compiled into selectors.
5. **Knowledge placement is inverted.** Rich rules sit in the 12.4 KB planner system prompt (`Planner.kt:122-209`) and in regexes, while the runtime that touches screens gets at most 2 short playbooks (`AgentLoop.kt:470`).
6. **Success is the model saying `done`.** A few heuristics exist (toggle check, playback probe, camera shutter). There are no per-flow postconditions, so a wrong screen or a missed tap ends with a confident spoken claim.
7. **Hand-coded flows are one-off and already wrong.** `RideFlow.kt` filters rows on `clickable`, and Rapido marks fare rows, the payment row, and Book Now as `clickable="false"`, so it reads zero choices. Its payment id is `fe_payment_method_btn` (not in `PAYMENT_IDS`), it misses `Scooty` and collapses `Auto Lite` into `Auto`, and it picks pickup first while Rapido jumps to Fare Estimate when pickup is chosen after drop. Several playbooks also carry claims the studies contradict: YouTube's "search by its numeric id", YouTube Music's "Play <song name>" row text, WhatsApp's backup popup advice, Rapido's "Turn on" advice for the location dialog.
8. **Safety is app-special-cased.** WhatsApp header checks, payment regexes, and call-screen package lists live in scattered Kotlin. A new app with a send, book, or pay button gets no guard unless someone adds code.

## What the studies give us

Each study is a screen inventory with exact markers and ids, a set of task flows, traps, and a "without opening the app" section.

| App | Deterministic flows the study supports | Traps proven against current code | No-UI path |
|---|---|---|---|
| WhatsApp | chooser pick, chat list, open chat by name, send text, reply, notification inline reply | Send button exists only after text lands; empty right slot is a voice note; archive header is the first row-like node; clone chooser; selection buttons reflow and are desc-only; dialogs reverse button order | notification Reply action (proven); `api.whatsapp.com/send` (already used) |
| YouTube | deep-link search, results, play from row, watch vs miniplayer detection, QS pause/next | Morphe package is the enabled one; Search has no numeric id; suggestion vs `edit_suggestion`; channel card and Mix rows; overlays fade; opening a video often lands in miniplayer | `results?search_query=` link; QS media card transport by desc |
| YouTube Music | deep-link search results, play a row, QS transport, player vs miniplayer | Results already show with the query still in `search_edit_text`, so "type once to submit" fires wrongly; pivot labels have zero bounds; "Play <song>" does not exist; `player_page` appears inside other screens | `music.youtube.com/search?q=` link; QS media card by desc |
| Google Maps | place search, location-off planner, routes and modes, start and exit navigation | Location-off search and manual-start planning work; current runner opens Location settings and aborts; "Finding best route..." never appears in captures; unnamed rows; NBSP in labels | `geo:`, `google.navigation:`, Maps URLs (route preview unverified) |
| Rapido | dismiss location dialog with "No, thanks", home, trip fields, drop suggestion, fare list and category selection, payment read, stop before book | Non-clickable rows; `fe_payment_method_btn`; vehicle names; pickup-first order; "No, thanks" keeps manual entry while "Turn on" leaves the app | saved-destination shortcuts only through launcher; no DeepLinks support |
| Instagram | inbox, thread send, swipe reply, new message and group, reel share, reactions, comments | Dump fails on playing video; Send appears only after typing; account title check; request banner blocks composer; "Send separately (N)" is not a group send; delete comment has no confirm | none verified; no public API |
| Settings | open pages by intent and verify markers, world-readable rows, app search, toggle with state check (unverified) | Study was read-only, so no toggle was exercised; home search animates and dumps fail; text taps return NOT FOUND; full pages and `Settings.Panel` sheets are different UIs; `OplusSubSettings` foreground | standard `android.settings.*` intents; QS tiles |
| Swiggy | location sheet, Food vs Instamart, search, ADD, stepper removal, cart guard | Instamart is default at launch; multi-cart is normal; cart page is a WebView with no child nodes; never tap GRANT; one-time tooltips dim the page | search URL only (landing unverified) |
| Google Tasks | read lists, add task, complete, delete, switch list | Dumps sometimes show SystemUI; header bounds shift after scroll; completed rows hidden; delete has no confirm; deadline and due date are two fields | Google Tasks API needs OAuth; shortcut not exported |
| Clock | alarm/timer creation via intents (already done), toggle, edit, delete, tabs | No playbook at all; `BLOCK_QUICK_REGEX` blocks cancel/delete/snooze into an unguided LLM task; delete has no confirm; time-picker OK creates immediately | `AlarmClock.ACTION_SET_ALARM` / `ACTION_SET_TIMER` (already used) |
| Shade and phone | shade read, QS tile by label, brightness, dialpad, recents | Tile order is user-editable; tile labels are dynamic (Wi-Fi shows the network name); some tabs have zero bounds; in-call UI was never captured | accessibility globals, torch/volume/media APIs, notification actions |

Two gaps run through all studies. The notes are prose, with only 4 of 11 containing numbered requirements. The studies also flag unverified areas (WhatsApp calls, Rapido post-book, Swiggy customization, Settings toggles, Clock edit save, in-call UI, QS tile state). The plan treats those as open capture work, not as implementation input.

## Target design

The goal is a declarative app model that code executes, with the LLM kept for what models cannot cover.

1. **App model asset per app.** A JSON file in `app/src/main/assets/apps/<app>.json` holds:
   - packages and variant resolution (for example, pick the enabled YouTube package at runtime);
   - states: id plus a predicate over the captured tree (node id, desc, text, class, zero-bounds check);
   - selectors: named targets using the selector grammar below;
   - flows: id, spoken capability and slots, preconditions, ordered steps with action and target selector, expected next state, success check, failure branches;
   - traps and dismissers: popups with their close action, forbidden nodes, guard conditions;
   - no-UI handlers: intent, deep link, notification action, QS tile, or API, with preflight and verification;
   - safety: confirm-before actions, blocked targets, irreversible steps.
2. **Selector and state layer.** A small pure-Kotlin library resolves selectors against `ScreenTree` nodes and evaluates state predicates. The selector grammar: `id:<resource-id>`, `desc:<text/regex>`, `text:<text/regex>`, `class:<name>`, with combinators `parent>`, `child`, `has:<selector>`, and `visible` (reject zero-bounds). State identity comes from predicates, not from activity names alone.
3. **Flow runtime.** A new `agent/flow/` package generalizes the `TaskRunner` pattern. Each step: assert precondition, resolve the target on a fresh tree, run the guard and confirm gate, execute through `ActionExecutor`, then wait for and verify the expected state or success predicate. Two failed steps or an unknown state end the flow and hand off to `AgentLoop` with the state and attempt history, or ask the user.
4. **Planner bridge.** The planner gets a compact capability list generated from the models (flow id, app, slots, sample utterances). It can emit a typed `AppFlow` step. `ui_task` stays for commands no model covers. Per-app prose rules in `Planner.SYSTEM_PROMPT` shrink as flows move into models.
5. **No-UI-first routing.** Every capability lists ordered handlers: direct API, intent or deep link, notification action, QS tile, then UI flow. Each handler declares preflight checks and a state-based verification. Existing `DeepLinks` and `QuickIntents` entries become registry entries over time.
6. **Capture and verification pipeline.** `a11y-study/tools/` gains a fixture step: parse capture XML, redact private text, emit synthetic `ScreenTree` fixtures for tests. A lint step checks that every selector in an app model exists, is unique, and has non-zero bounds in a fresh capture. A device verification run asserts each flow's transitions on the study phone.

Constraints this design keeps: Sarvam-only (models are deterministic, no new model), no new dependencies, metadata-only logs, raw captures never committed (fixtures only), the 1,000-line file cap, and the existing seams (`Playbooks.load`, `AgentLoop.kt:470`, `ActionExecutor.execute`, `MayaService.runTurn`, `TaskRunner`, `MayaMemoryStore`).

## Stages

### Stage 0: foundations and proven fixes (about 1 week)

Goal: the schema, selector resolver, fixtures, and the bugs the studies already proved.

- Define the app model schema and write the loader and validator for it (`core/apps/AppModel.kt`, `AppModelLoader.kt`, `Selector.kt`, `StateMatcher.kt`).
- Add selector actions to `Action.kt` and `ActionExecutor.kt`, including a bounds tap for nodes reported non-clickable and a type path for non-EditText fields.
- Add a redacted capture-to-fixture tool and three fixture trees (WhatsApp conversation with compose text, YouTube Music results, Rapido fare screen).
- Fix what the studies proved wrong, in parallel with the above: `RideFlow` (clickable filter, payment id, vehicle names, pickup order), YouTube and YouTube Music playbooks and package resolution, Maps location-off abort and playbook, `google_location` advice where the study contradicts it.
- Start the no-UI registry with the Settings page intents and Clock alarm/timer handlers, including the `BLOCK_QUICK_REGEX` fix.

Exit: unit tests green, one fixture screen resolves to the right state and selector, each fix has a test.

### Stage 1: first three flows end to end (about 2 weeks)

Goal: prove the model, runtime, and verification path on three flows that matter.

- WhatsApp: send a message to a named contact, and reply to a message. This uses the existing confirmation flow and exercises chooser handling, recipient check, send-state guard, and bubble verification.
- YouTube and YouTube Music: search and play, detect watch vs miniplayer, pause and next from QS. This exercises variant package resolution, two state machines, and a no-UI transport handler.
- Rapido: home, drop suggestion, read categories and fares, payment read, stop at booking confirmation. This replaces the broken parts of `RideFlow` and proves the flow runtime on non-clickable nodes.
- Add JVM tests driven by fixtures and stub-app e2e scenarios for each flow.

Exit: each flow runs with zero model calls for its steps, verifies its success predicate, stops at the existing confirm gates, and meets the 4 second command-to-speech target or records why not.

### Stage 2: wire into planner, agent, and no-UI routing (about 1 week)

Goal: new commands reach the models and the LLM sees less app prose.

- Add `AppFlow` to `Planner.kt` and `MayaPlannerRunner.kt`, and generate the planner capability list from the models.
- Move per-app rules out of `Planner.SYSTEM_PROMPT` into models; rerun the planner eval after the prompt change.
- Inject current state and model notes into `AgentLoop.buildUserPrompt` instead of the flat playbook tip.
- Add a postcondition check before accepting `done` for modeled apps.
- Finish no-UI registry preflight and verification for every handler, and add QS media transport as the next handler.

Exit: modeled commands skip `ui_task`; existing e2e scenarios keep passing; planner prompt token count does not grow.

### Stage 3: breadth and capture gaps (about 2 to 3 weeks)

Goal: cover the remaining studied apps and close the study unknowns.

- Models and tests for Settings toggles, Clock UI flows, Google Tasks, Instagram, Swiggy (stop at cart), Maps route planning, and shade/phone (QS tiles, dialer recents).
- Targeted capture sessions for the open questions each study lists: WhatsApp calls, chooser and chat search; Rapido input overlay and post-book screens; Swiggy customization and WebView; Settings toggles and panels; Clock edit save; in-call UI on the OnePlus dialer; QS tile state for non-Switch tiles.
- Lint selectors against fresh captures on every model change.
- Move app-specific guards from Kotlin into model safety blocks under the capability policy from `ROOT_CAUSES.md`.

Exit: each modeled app has at least one verified flow, a fixture test, and an emulator scenario.

### Stage 4: telemetry and learning (later)

- Record metadata-only outcomes per flow and state: hit, miss, unknown screen, fallback used. No screen text or labels.
- Optionally store learned notes keyed by `PageFingerprint` for unknown screens, which the `MayaMemoryStore` tables already support. Replay stays behind a flag until measured; `research/14` saw 17% replay failures on timing.

## Subagent delegation

The work splits into packets with disjoint files. One orchestrator owns shared interfaces (schema, selector grammar, runtime API) and integrates. Each packet names its files, tests, and acceptance; subagents do not touch raw captures, do not add dependencies, and keep files under 1,000 lines.

### Wave 1, parallel after the schema contract is fixed

1. **Model and selector core.** Owns `core/apps/AppModel.kt`, `AppModelLoader.kt`, `Selector.kt`, `StateMatcher.kt` and their tests. Delivers the schema contract and loader validation.
2. **Executor selector support.** Owns `core/Action.kt` selector parsing and `service/ActionExecutor.kt` selector resolution, bounds tap, and non-EditText typing. Depends only on the selector grammar above.
3. **Fixture pipeline.** Owns `a11y-study/tools/fixture*.py` and 3 redacted fixture JSONs in the test resources. Defines the redaction rule and documents it.
4. **Rapido fixes.** Owns `task/RideFlow.kt`, `RideFlowTest.kt`, and the Rapido-related parts of `TaskRunner.kt`. Fixes the six bugs listed above.
5. **YouTube, Music, and Maps playbook fixes.** Owns the three playbook assets, package resolution in `DeepLinks.kt`, and the Maps location-off abort in `MayaPlannerRunner.kt`. Coordination point: this packet touches `MayaPlannerRunner.kt`, so the integrator lands it first or after Packet 2.
6. **Settings and Clock no-UI handlers.** Owns registry entries, intent preflight, verification, and the `BLOCK_QUICK_REGEX` fix.

### Wave 2, parallel after Wave 1

1. **Flow runtime.** Owns `flow/FlowRunner.kt`, `FlowStep.kt`, and tests with a fake agent runtime and fixtures. Implements the step loop, failure branches, and capped fallback to `AgentLoop`.
2. **WhatsApp model.** Owns `assets/apps/whatsapp.json` and its state and flow tests driven by fixtures.
3. **YouTube and Music models.** Owns both assets, QS transport handler, and tests.
4. **Rapido model.** Owns `assets/apps/rapido.json`, ports the fixed RideFlow logic onto the model, and retires the duplicated Kotlin path once the model passes the `RideFlow` tests. `MetroFlow` stays beside the runtime until a model covers it.

### Wave 3, parallel after Wave 2

1. **Planner integration.** Owns `Planner.kt`, `MayaPlannerRunner.kt`, capability list generation, and the planner eval run.
2. **Agent integration.** Owns `AgentLoop.kt`, `MayaScreenBridge.kt`, state and model note injection, and done verification.
3. **E2E scenarios.** Owns `testing/e2e/scenarios/` additions and stub-app fixtures per flow.
4. **Safety consolidation.** Owns guard blocks in models and the capability policy tests.

### Wave 4, parallel

One packet per remaining app model (Settings, Clock, Tasks, Instagram, Swiggy, Maps, shade/phone), one packet for the selector lint tool, one for telemetry. Each packet re-reads its study digest and the schema contract before starting.

Packet definition for every subagent: inputs (schema contract, relevant study or code files), outputs (files, tests, short notes), acceptance (tests green, flow criteria met), and forbidden edits (shared files owned by another packet).

## Decisions (settled 2026-12-28)

1. Stage 1 flows confirmed: WhatsApp send and reply, YouTube and Music play with QS transport, Rapido fare read with a booking stop. Clock and Settings no-UI handlers join Stage 0 (Wave 1 packet 6).
2. Unknown-screen policy: fall back to `AgentLoop` under a step cap in Stage 2, then tighten from telemetry.
3. `RideFlow` and `MetroFlow` stay beside the runtime until the Rapido model passes the same tests, then retire. `MetroFlow` stays until a model covers it.
4. The fixture packet owns the redaction rule. Fixtures live under `app/src/test/resources/fixtures/`.
5. Latency target: at most 4 seconds from command to spoken result for a 4 to 6 step flow, with no waits beyond UI settle.
6. Capture time for the Stage 3 gap sessions is booked at the start of Stage 3, with the owner assigned then.

## Not covered here

- Cloned voice (`CLONED_VOICE_REQUIREMENTS.md`) is a separate workstream due 2026-12-30 and touches voice and settings only.
- Turn-taking and end-of-turn work in `research/18-direction.md` is independent.
- Grounding gate, message frames, and capability policy from `ROOT_CAUSES.md` remain separate work; models plug into them at the executor step.
- ISSUES.md section 4 (raw payload logging and WAV saving) is debug-only and must be reverted or gated before release; nothing in this plan depends on it.
