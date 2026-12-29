# Maya: base design

> Current status (2026-12-30):
> - Most pure-Kotlin `:core:*` modules and 12 draft JSON models in `core/appmodels/src/main/resources/apps/` exist, but `core/testkit/src/main/resources/fixtures/` has zero real screen fixtures yet.
> - Commit `86f8f49` added `app/src/main/java/app/maya/agent/rebuild/AndroidRebuildBridge.kt` behind `BuildConfig.DEBUG` for 5 offline intents (`OPEN_APP`, `ALARM_SET`, `TIMER_SET`, `SETTINGS_PAGE`, `TORCH`).
> - `AndroidRebuildBridge` delegates side effects back to legacy `MayaService` helpers instead of calling `platform/noui`, `platform/screen`, or `platform/flowexec`.
> - Release builds and all complex workflows (11-language replies, WhatsApp group polls, Rapido, Google Tasks, Chennai One, Bluetooth SCO) still run on legacy `app/src/main/java/app/maya/agent/`.
> - Code comments are banned repo-wide and enforced by `tools/lint/comments_guard.py`.
> - See `docs/plans/fix-plan.md` for the prioritized action plan grounded in live OnePlus 7T raw logs and the 2026-12-30 audit.

Maya is an Android accessibility voice agent for elderly and motor-disabled users who speak Tamil, Tanglish, English, Hindi or Hinglish.
This document is the build contract for the rebuild: every work packet in §11 implements part of it, and nothing is optional unless §13 lists it as open.
A packet that needs a type, field or behaviour not defined here stops and files a contract amendment first.

Paths are relative to the repository root: `app/` is the current app, `research/` and `testing/` hold prior research and stubs, `a11y-study/<app>/REQUIREMENTS.md` and `a11y-study/NO_UI_PATHS.md` hold the app studies, and `docs/app-model-schema.md` the model schema.
Execution rules (§5) are grounded in the a11y-study notes and the raw capture dataset; capture-verified anchors and errata to the study requirements are in `docs/capture-anchors.md`.
**Raw capture data:** if you need the data, go to https://huggingface.co/datasets/barryallen16/maya-whatsapp-a11y-captures/tree/main, which is public and contains the full accessibility dump dataset (xml/txt/png per screen, per app). Download it locally; never commit it (PRIV-7).

## 1. Design principles

1. **The model labels, the code decides.** The LLM returns intents and character spans into the user's words. Numbers, recipients, times and message text come only from spans, a resolved contact or a dialogue answer.
2. **No free-agent fallback.** No top-level screen agent. Unknown requests get an honest refusal or one question. A bounded MilestoneAgent acts only inside a compiled flow, toward a predicate from a linted model.
3. **Verified outcome or honest sentence.** Every turn ends in exactly one of: a verified outcome (postcondition true on fresh device state), one honest sentence naming what failed with an alternative, or one clear question. Success is never spoken, cached or counted before verification.
4. **Policy is on actions, not words.** Risk is decided by the requested capability. Words inside message content are never scanned for policy and never create intents or recipients.
5. **No-UI first.** API > intent/deep link > notification action > QS tile > compiled UI flow. UI is driven only by app models linted against redacted service-side captures from two OEM devices.
6. **One resolver; ties are asked.** One EntityResolver serves understanding, header checks and places. Ambiguity becomes a question.
7. **Explicit state, single owners.** One turn actor sequences stages; AudioSession owns routes via leases; DialogueManager owns dialogue state; ScreenReader owns nodes. No timed mode disables a gate.
8. **Feasibility before promise.** Missing apps, grants, network or unlock are detected before any "on it" and before any app opens.
9. **Privacy by type.** Telemetry carries only enums, counts, hashes and closed ids. Release builds have no content sink.
10. **Gates measure user reality.** A feature ships only when its own gate is green on real voices, two OEM devices and verified postconditions.

## 2. Product contract

**Users** are often eyes-free on Bluetooth earbuds with the phone out of reach; they pause mid-sentence, may speak the instant a cue plays, and cannot operate Settings, choosers or keyboards. A helper may assist setup. Phones may have twinned apps (App Cloner, Dual Apps, Dual Messenger), two clock apps or two SIMs.
**Never:** false success; wrong person or number; action from a negated or ungrounded request; dead air beyond §9.3; a silent hang; a stale prompt swallowing the next command; leaving an unexpected screen after failure.

### 2.1 Feature tiers

A feature ships only when its gate (§2.2) is green for that feature; the registry compiles `shipped = gateGreen`, and unshipped capabilities give the honest "not yet" line.

| Id | Feature | Integration path (first that applies) | Postcondition | Feature gate deps |
|---|---|---|---|---|
| A1 | Call contact or spoken number | `TelecomManager.placeCall(tel:, PhoneAccountHandle)`; never dialpad UI | GR-3 code-side trace **and** OFFHOOK ≤ 5 s via call-state listener | PR-6; Leg 3 |
| A2 | Answer/decline; end call; speaker | `acceptRingingCall`/`endCall` → call-notification action by text → in-call model ids. Speaker: notification action or in-call button | Call-state change; `getCommunicationDevice()` (31+) / `isSpeakerphoneOn` (30) | PR-6; GX-1 |
| A3 | WhatsApp text | `api.whatsapp.com/send?phone=&text=` + `setPackage` → chooser → invalid-number dialog → header verify → send | `last` outgoing text row `message_text` == content, status Sent/Delivered/Read (pending = await), header MATCH | PR-4; `whatsapp` |
| A4 | SMS | Sideloaded: `SmsManager.createForSubscriptionId` + `sendMultipartTextMessage`. Play: `smsto:` + `sms_body` + composer model | All parts RESULT_OK / outgoing bubble | PR-13; GX-2 |
| A5, A6 | Read new messages; reply | NotificationListener MessagingStyle (clone-labelled, groups split); RemoteInput | Readout chunked, interruptible; reply sent and notification updates | PR-9 |
| A7 | Alarm, timer, reminder; dismiss/snooze; cancel future | `AlarmClock` intents + `setPackage(clockPackage)`; ringing/imminent `DISMISS_ALARM`/`SNOOZE_ALARM`/`DISMISS_TIMER`; future cancel: clock model toggles `onoff` after confirm; reminders: local exact alarms | Alarm card read (`digital_clock` + `onoff.checked`), or `getNextAlarmClock()` equals it with no earlier alarm; timer/cancel by clock UI (running/ringing timer UI unverified, §5.7) | PR-3, PR-15; `clock` |
| A8–A10 | Volume, torch, media transport; time/date/battery/"what can you do"; open/close app | `AudioManager`, `setTorchMode`, `TransportControls` → `dispatchMediaKeyEvent`; local; launch intent of enabled package, close = HOME (said plainly) | API readback; foreground is target / launcher | — |
| B1, B2 | Play on YouTube / YouTube Music | `youtube.com/results?search_query=` / `music.youtube.com/search?q=` → first non-ad, non-Shorts row token-matching the query / YTM play ladder (§5.7) | MediaSession title token-matches the query | PR-7, PR-1b; models |
| B3 | Maps ETA, directions, "go home" | Route preview `maps/dir/?api=1&origin=&destination=&travelmode=` (origin from slot or saved home/work; never typed; no guidance) | Selected mode-tab desc + km TextView parsed (§5.7) | PR-7; `google_maps` |
| B4 | Open a Settings page | `android.settings.*` from `policy/settings_pages.json` | Activity or page title (§5.7 `settings`) matches | PR-10 |
| B5 | WhatsApp voice/video call | Contact-info `action_call`/`action_videocall`, else in-chat desc | Ongoing-call notification or in-call state | Leg 3 |
| B6 | Google Tasks read / check off | `google_tasks` model | Completed row desc | `google_tasks` |
| B7 | Rapido fares, stop before Book | Saved or recent `address_list_item*` row; typed entry (§5.4) only if PR-2 passes on both devices; no launcher shortcuts | `fe_list_item_* > View` fare descs parsed | PR-2, PR-11; `rapido` |
| B8 | SOS to caregiver | §8 (SOS) | A1 + SMS result per recipient | 0 false triggers; consent |
| B9 | Screen help: read, numbered overlay, "tap five" | Local read; `TYPE_ACCESSIBILITY_OVERLAY`; taps hazard-checked | Snapshot changes | — |
| C1–C5 | Rapido book; Swiggy to cart; Instagram DM; Chennai One up to "Pay ₹N"; WhatsApp media/location/polls | App models, payment Cash by policy, stop before pay | Swiggy `cart_fab` desc; Instagram newest bubble (§5.7); others per new study | PR-15 recaptures (Rapido, Swiggy, Instagram); new studies (Rapido post-book, Chennai One, WhatsApp media) |
| C6, C7 | Connectivity toggles; Maps turn-by-turn | QS tile or `switch_widget`; `google.navigation:` after confirm | Switch `checked`/text; `step_instruction_container` | Studies |

**Always refused** (decided on the requested action): payment, money transfer, purchase/checkout, uninstall, delete (photos, messages, alarms, tasks), factory reset, disabling Maya, Bargain-and-Book, any intent not in the registry.

### 2.2 Ship gates

Per-run evidence goes to `release/evidence/<feature>_<runId>.json`; `tools/release/merge_evidence.py` merges it into `release/capabilities.json`, from which the registry is generated. Every scenario row has a `feature` tag; the merge fails if a feature has none.

| Gate item | A | B | C |
|---|---|---|---|
| T0 tests for every touched module plus §8 invariant tests; tagged scenarios pass on JVM (Decision) and emulator (device state) | yes | yes | yes |
| Dependent probes (§12) written and passing in `docs/probes/` | yes | yes | yes |
| App model linted against service-side captures from D1 **and** D2, each labelled by the classifier (§9.1); stub fidelity diff empty except `stubOnly`; captures cover every state the feature's flows pass (C: new study or PR-15); no flow step depends on an `unverifiedVariants` state; uiautomator-only (`partial`) coverage never satisfies this row | if UI | yes | yes |
| **Leg 1, decision and dispatch** (T3 on D1+D2, gate-split real voice, `debugDryRun`): N ≥ 40 across ≥ 4 speakers per feature and device; false dispatch 0, wrong action 0, unneeded ask ≤ 5%, success ≥ 95% | yes | yes | yes |
| **Leg 2, postcondition** (stub/emulator, real apps with test accounts): observed after real dispatch; false success 0 | yes | yes | yes |
| **Leg 3, live** (approval: §13 item 5; team test SIMs and WhatsApp test accounts): ≥ 10 runs per feature and device; false success 0 | A1–A4 | B5, B8 | — |
| BT checklist (§9.2); privacy lint and logcheck clean | yes | yes | yes |
| `unknown_state` per (model, flow) on device ≤ 5% | — | yes | yes |

**Exceptions (the only ones).** **GX-1:** without live approval, A2 ships on Leg 2 plus the notification-action path, in-call voice commands and the OnePlus incallui variant disabled. **GX-2:** until PR-13 and the SMS-composer study pass, A4 ships only in sideloaded builds and B8 uses the call only. A missing test account or SIM otherwise keeps the feature unshipped.

### 2.3 Product rules

**Call control:** answer/decline never ask; end call asks only when the speaker route is active; speaker on/off never asks. **Channel:** explicit word > stored per-contact channel > WhatsApp if the contact has a `com.whatsapp` raw contact, else SMS; always spoken in the confirm. **Location:** manual by default; `needsGps` comes from the request frame ("from here", "near me", live navigation), never the app name; the Play-services Location Accuracy dialog gets "No, thanks" unless `needsGps` and the user agreed. **Rephrasing** only for indirect asks ("ask X if…", kelu, poocho), in the user's language and script, flagged and read back. **"Open X":** quiet after a verified open; one capability hint only in onboarding or after two opens with no follow-up; never "What should I do now?".

## 3. Architecture

### 3.1 Turn pipeline

```
Trigger (wake | mascot | headset button during a turn | ASSIST long-press)
 └► TurnOrchestrator (single turn actor; TurnCtx{turnId, epoch, cancel, clock})
    ├► AudioSession.acquireCapture(COMMAND) → route ready → READY earcon
    ├► Listener.listen: StreamingStt + EotPolicy → Complete(forcedFinal): start Understand→Decide during the 0.6 s guard; Resumed cancels (epoch bump)
    ├► Understander (DialogueExpected → Rules → PlanCache → Router → Labeller) → SpanVerifier → EntityResolver → GroundingGate → PolicyEngine
    ├► DialogueManager (sole owner of answers/overrides) → DialogueState'      [no confirm, executor or TTS before capture stops]
    ├► [ConfirmPort: card + question → handOff → YES_NO listen]
    ├► ExecutorRouter → NoUiExecutor | FlowExecutor(AppModel, FlowRunner[, MilestoneAgent]) → Outcome (verified inside)
    └► Speaker.say(outcome, turn lang); Memory.onVerified; typed Telemetry at every arrow
```

Every arrow is a typed call into `:core:contracts`. Only the orchestrator sequences stages; components never call each other sideways.

### 3.2 Modules

`:core:*` is pure Kotlin JVM (no `android.*`). `:core:contracts` depends on nothing and names no type from another module; ports are interfaces implemented downstream. Allowed dependencies: `okhttp`, `onnxruntime-android`, `junit`. No Kotlin file over 1,000 lines. Core JSON uses a hand-written helper in contracts (`canonical()` = sorted keys, no whitespace, shortest round-trip numbers, NFC); no `org.json` in core. Core data lives in `src/main/resources/` (loaded with `getResourceAsStream`). `modelHash` = SHA-256 of `canonical()`, equal on JVM and device. Build files are owned by PK-K0.2 and frozen after L0.

| Module | Responsibility | Depends on |
|---|---|---|
| `:core:contracts`; `:core:testkit` (test) | Shared types and ports (§3.3, §3.4, §5.1, §6.1), JSON helper; fakes and shared fixture resource jar | —; contracts, screen |
| `:core:text`, `:core:telemetry` | Script detection, transliteration, phonetic fold, number words, fillers, offsets tokeniser; generated events and counts ring | contracts |
| `:core:understand`, `:core:resolve`, `:core:dialogue` | Cascade tiers, labeller, SpanVerifier/Aligner, EotPolicy; EntityResolver; DialogueManager and yes/no/edit grammar | contracts, text, telemetry |
| `:core:policy` | CapabilityRegistry, GroundingGate, Feasibility, PolicyEngine, ConfirmSpec | contracts, resolve, telemetry |
| `:core:screen`, `:core:appmodels`, `:core:flow` | Selectors, snapshot helpers (normalisation, hint, occlusion), states, parsers, SystemStates; model loader/lint/registry; FlowRunner, MilestoneAgent | contracts (+screen, appmodels, telemetry) |
| `:core:speech`, `:core:memory`, `:core:orchestrator` | PhraseTable; PlanCache, PersonalFacts, AccountPrefs; TurnOrchestrator, ExecutorRouter, ConfirmFlow | contracts (+text; orchestrator: all core) |
| `:platform:sarvam`, `:platform:audio` | Sarvam clients, streaming, `LlmPort`, `ExternalIds.kt`; AudioSession, capture/VAD/AGC, playback, wake, turn MediaSession, mic FGS | contracts (+sarvam) |
| `:platform:screen`, `:platform:store` | ScreenReader, ActionPerformer, TextInput, NumberOverlay, Maya IME; `KeyValueStore`, SecretStore, `ContactsPort`, `PackagesPort` | contracts, core:screen |
| `:platform:noui`, `:platform:flowexec` | No-UI executors, NotificationListener, ReminderScheduler; FlowExecutor and every app-model executor leg | contracts, policy (+flow, appmodels, screen) |
| `:app` | Thin `MayaService`, overlay, onboarding, settings, receivers, FGS; `src/debug/` tools | all |

### 3.3 Core types (`:core:contracts`)

`A(x) | B` inside a sealed interface is shorthand for data classes/objects with those fields.

```kotlin
@JvmInline value class TurnId(val v: Long); interface Clock { fun nowMs(): Long; fun elapsedMs(): Long }; interface CancelToken { val isCancelled: Boolean; fun throwIfCancelled() }
data class TurnCtx(val turnId: TurnId, val epoch: Long, val cancel: CancelToken, val clock: Clock)   // no Lang; passed explicitly
enum class Lang { TA, EN, HI }; enum class Script { TAMIL, DEVANAGARI, LATIN, MIXED, OTHER }; data class Word(val text: String, val startMs: Int, val endMs: Int, val charStart: Int, val charEnd: Int)
data class Utterance(val text: String /*never translated*/, val words: List<Word>, val script: Script, val lang: Lang, val sttLangTag: String? /*hint*/,
    val quality: AudioQuality /*rmsDb, speechMs, clipped, route*/, val source: UttSource /*STREAM_FINAL|REST_FALLBACK|TYPED_DEBUG*/)
data class Span(val start: Int, val end: Int) /*[start,end) into text*/; enum class ContentMode { NONE, VERBATIM, INDIRECT }; enum class LabelSource { DIALOGUE, RULE, ROUTER, LABELLER, ADAPTER }
data class LabelledIntent(val intent: IntentId, val negated: Boolean, val spans: Map<Slot, Span>, val contentMode: ContentMode, val rephrase: String? /*INDIRECT only*/,
    val namedEntities: Map<Slot, String>, val source: LabelSource, val confidence: Float, val order: Int)
sealed interface Provenance { FromSpan(span) | FromDialogue(turnId, slot) | FromMemory(key) | FromUserChoice(turnId) | FromRephrase(sourceSpan) /*read-back*/ | FromPolicyDefault /*spoken*/ }
@JvmInline value class PhoneNumber(val e164: String); data class ContactRef(val contactId: Long, val displayName: String, val number: PhoneNumber?, val hasWhatsApp: Boolean)
data class AppRef(val pkg: String, val label: String, val modelId: String?); sealed interface TimeSpec { AtClock(hour, minute, dayOffset, repeat: Set<DayOfWeek>) | InDuration(ms) }
sealed interface PlaceRef { SavedHome | SavedWork | Named(text) | CurrentLocation }; enum class MessageChannel { WHATSAPP, SMS }
sealed interface Value { Contact(ref) | Number(n) | Text(s) | Time(t) | App(ref) | Place(ref) | Query(s) | Level(n) | Choice(index) | Channel(c) | Flag(b) | Page(p: SettingsPage) }
data class Arg(val value: Value, val prov: Provenance); data class Candidate(val value: Value, val score: Float, val spokenLabel: String)
data class ResolvedIntent(val intent: IntentId, val args: Map<Slot, Arg>, val label: LabelledIntent, val needsGps: Boolean)
sealed interface Resolution { Resolved(ri) | Ambiguous(label, slot, candidates) | Missing(label, slot) | NotFound(label, slot, heard: Span) | NotInstalled(label, appName) }
enum class Risk { NONE, CONFIRM_EACH, REFUSE }; enum class Tier { A, B, C }; sealed interface RiskRule { Always(risk) | WhenSpeakerOn(base, onSpeaker) /*CALL_END*/ }
enum class Grant { RECORD_AUDIO, READ_CONTACTS, READ_PHONE_STATE, CALL_PHONE, ANSWER_PHONE_CALLS, SEND_SMS, POST_NOTIFICATIONS, NOTIFICATION_LISTENER, ACCESSIBILITY,
    RESTRICTED_SETTINGS_ALLOWED, BATTERY_EXEMPT, OEM_AUTOSTART, EXACT_ALARM, LOCATION, LOCATION_BACKGROUND, WRITE_SETTINGS, DND_ACCESS, MAYA_IME }
data class ExecutorRule(val whenSlot: Slot?, val equals: Value?, val id: ExecutorId /*value class*/)   // first match wins
data class Capability(val intent: IntentId, val riskRule: RiskRule, val tier: Tier, val shipped: Boolean, val requiredSlots: List<Set<Slot>> /*AND of any-of*/,
    val optionalSlots: Set<Slot>, val policyDefaults: Map<Slot, Value>, val grants: Set<Grant>, val gpsGrants: Set<Grant>, val needsNetwork: Boolean,
    val needsUnlock: Boolean, val executors: List<ExecutorRule>)
data class ConfirmCard(val appName: String, val channel: MessageChannel?, val recipient: String?, val content: String?, val items: List<String>, val total: LineArg.Money?, val payment: String?)
data class ConfirmSpec(val line: LineSpec, val card: ConfirmCard, val perTarget: Boolean, val readBack: List<Slot>, val windowMs: Int)
sealed interface Decision { Proceed(ri, confirm: ConfirmSpec?) | Ask(slot, line, expected: AnswerType) | Clarify(slot, candidates, line) | Refuse(reason, line) }
enum class RefuseReason { NOT_A_CAPABILITY, MONEY, DESTRUCTIVE, SELF_DISABLE, NOT_SHIPPED, NOT_INSTALLED, NO_NETWORK, NEEDS_GRANT, LOCKED, NEGATED, UNGROUNDED, UNSUPPORTED_IN_APP, NOISE }
sealed interface AnswerType { YesNo | ContactAns | TextAns /*verbatim*/ | ChoiceAns(n) | SlotAns(slot) }
sealed interface Evidence { CallState(offhook, withinMs, traceOk) | ScreenPredicate(modelId, stateId, predicateId) | ApiReadback(kind) | MediaSession(pkg, titleMatched) | SendResult(ok) }
sealed interface Outcome { Verified(evidence, line, readValues) | Failed(reason, line, screenRestored) | NeedsInput(slot, line, expected) | Denied(reason, line) | Stopped }
enum class FailReason { PRECONDITION, CHOOSER_UNRESOLVED, HEADER_MISMATCH, TARGET_NOT_FOUND, INPUT_FAILED, POSTCONDITION_FAILED, UNKNOWN_STATE, TIMEOUT, MASKED, EXCEPTION, APP_LEFT, LOCKED }
enum class DenyReason { USER_SAID_NO, SILENCE, BLOCKED_TARGET, HAZARD, POLICY }; @JvmInline value class PhraseId(val v: String)
data class LineSpec(val id: PhraseId, val args: Map<String, LineArg> = emptyMap()); sealed interface LineArg { Name(s) | Num(n) | Money(paise) | Duration(ms) | Verbatim(s) }
enum class SpanRule { SPAN_1 … SPAN_7 }; enum class GroundingRule { GR_1 … GR_8 }; enum class TwinChoice { MAIN, CLONE, ASK }; data class SimChoice(val phoneAccountId: String? /*null=ASK*/)
enum class WakeMode { OFF, ON }; enum class SettingsPage { BATTERY_SAVER, LOCATION, APPS, WIFI, BLUETOOTH, DISPLAY, LANGUAGE, SECURITY, HOTSPOT, SOUND, DATE, ACCESSIBILITY }
@JvmInline value class ModelId / FlowId / StateId / MilestoneId(val v: String)   // validated against the model registry
data class FlowCursor(val modelId: ModelId, val flowId: FlowId, val stepId: String, val snapshotSeq: Long, val fingerprintHash: Long)
data class IntentSpec(val action: String, val dataUri: String?, val pkg: String?, val categories: Set<String>); sealed interface MemoryKey { PlanTemplate(hash) | Fact(index) | Pref(name) }
enum class InputStrategy { A11Y_IME, SET_TEXT, FOCUS_SET_TEXT, PASTE, IME_WINDOW_KEYS, MAYA_IME }; sealed interface TypeResult { Typed(strategy) | Failed(tried) }
enum class ListenMode { COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }; sealed interface EotEvent { Complete(forcedFinal) | Resumed }
sealed interface ListenResult { Heard(u) | Silence | Capped | Failed(reason) }
```

`IntentId` and `Slot` are closed enums generated from `policy/intents.json`. Slots: RECIPIENT, CONTENT, NUMBER, TIME, DURATION, REPEAT_DAYS, REMINDER_TEXT, APP, QUERY, PAGE, TASK_LIST, TASK_ITEM, PLACE_FROM, PLACE_TO, CHANNEL, LEVEL, DIRECTION, MODE, CHOICE, FACT, PAYMENT, RIDE_CATEGORY.

### 3.4 Component interfaces

```kotlin
interface Understander { fun understand(u: Utterance, d: DialogueState, ctx: TurnCtx): Understanding }   // Labels(items) | Answer(text, lang) | Unsupported | Noise | LabellerUnavailable(cause)
interface UnderstandTier { val source: LabelSource; fun label(u, d, ctx): TierResult /*Labelled(items) | Abstain*/ }
interface SpanVerifier { fun verify(u: Utterance, d: DialogueState, items: List<LabelledIntent>): SpanCheck /*Ok(items) | Rejected(index, rule)*/ }
interface EntityResolver { fun resolve(li: LabelledIntent, u: Utterance, d: DialogueState, ctx: TurnCtx): Resolution
    fun matchHeader(expected: ContactRef, headerText: String, resolvedNumber: PhoneNumber?): HeaderMatch /*MATCH | MISMATCH | BLANK*/ }
interface GroundingGate { fun check(ri: ResolvedIntent, u: Utterance, d: DialogueState): Grounding /*Ok | Violation(rule, slot)*/ }
interface PolicyEngine { fun decide(r: Resolution, g: Grounding? /*null unless Resolved*/, u: Utterance, d: DialogueState, env: DeviceEnv): Decision }
data class DeviceEnv(val online: Boolean, val locked: Boolean, val locationOn: Boolean, val grants: Set<Grant>, val callState: CallPhase, val speakerOn: Boolean, val installed: PackagesPort)
interface DialogueManager { fun onUnderstanding(d, u, x: Understanding): DialogueStep; fun onDecision(d, dec): DialogueState; fun onOutcome(d, o): DialogueState }
interface Executor { val id: ExecutorId; fun preflight(ri, env): Preflight /*Ok | Blocked(reason, grant)*/; fun run(ri, ctx): Outcome /*verifies first*/ }
interface ExecutorRouter { fun executorFor(ri: ResolvedIntent, env: DeviceEnv): Executor? }
interface ConfirmPort { fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult /*Yes | No | Silence | Unclear | Edit(u)*/ }
interface OverlayPort { fun showCard(c: ConfirmCard); fun hideCard(); fun pill(state: AudioState); fun hideForAction(ms: Int) }
interface LlmPort { fun chatJson(req: LlmRequest, ctx: TurnCtx): LlmResult; fun vision(req: VisionRequest, ctx: TurnCtx): LlmResult }
data class LlmRequest(val stablePrefix: String, val turnPart: String, val schemaJson: String, val maxTokens: Int, val purpose: LlmPurpose /*LABEL|MILESTONE_STEP|SCREEN_VISION*/)
sealed interface LlmResult { Ok(json, latencyMs) | Err(kind /*NETWORK|RATE_LIMIT|TIMEOUT|BAD_JSON|CANCELLED|SERVER*/) }
interface ContactsPort { fun all(): List<ContactRef>; fun byId(id: Long): ContactRef? }; interface KeyValueStore { fun get(k: String): String?; fun put(k: String, v: String?) }
interface PackagesPort { fun launchable(): List<AppRef>; fun isEnabled(pkg: String): Boolean; fun resolves(i: IntentSpec): List<String> }
interface Listener { fun listen(lease: CaptureLease, mode: ListenMode, ctx: TurnCtx, onEot: (EotEvent) -> Unit): ListenResult }
interface Telemetry { fun emit(e: TelemetryEvent) }; interface AccountPrefsPort { fun get(): AccountPrefsData; fun update(f: (AccountPrefsData) -> AccountPrefsData) }
interface PlanCachePort { fun lookup(u: Utterance): LabelledIntent?; fun onVerified(u, li, o: Outcome.Verified); fun onReplayFailed(key: MemoryKey.PlanTemplate) }
interface MemoryPort { val planCache: PlanCachePort; val prefs: AccountPrefsPort; fun facts(): List<String> }
```

`AppModel`, `MilestoneDef`, `FlowRunner`, `FlowRuntime`, `FlowOutcome` and `MilestoneAgent` are not contracts (§5.3). **Registries** (L0, append-only, CI rejects edits): `phrases/ids.json` `{id, args, owner}`; `telemetry/events.json` `{event, fields: enum|int|long|bool|hash|closed-id, owner}`; the model registry (ModelId, FlowId, StateId, MilestoneId) generated from `resources/apps/*.json`.

### 3.5 Decision precedence and architectural invariants

PolicyEngine, first match wins: (1) `negated` → Refuse(NEGATED) with spoken acknowledgement; (2) risk REFUSE or unknown intent → Refuse(MONEY|DESTRUCTIVE|SELF_DISABLE|NOT_A_CAPABILITY); (3) grounding violation → Refuse(UNGROUNDED); (4) unshipped / NotInstalled → Refuse(NOT_SHIPPED|NOT_INSTALLED); (5) Missing/NotFound → Ask (NotFound speaks the heard span); (6) Ambiguous → Clarify (≤ 3); (7) feasibility failure → Refuse(NEEDS_GRANT|NO_NETWORK|LOCKED|…); (8) Proceed, confirm per `riskRule` on `env.speakerOn`.

Each invariant has a test. **ARCH-1.** No executor runs without `Proceed` for that exact `ResolvedIntent` and, when `confirm != null`, a `Yes` from the same turn and epoch.
- **ARCH-2.** LLM output is data: it reaches executors only via SpanVerifier → EntityResolver → GroundingGate → PolicyEngine, and agent actions reach `ScreenPort.act` only via the hazard check. Sole exception: `Answer.text` may be spoken through the `ANSWER` phrase, never as an argument, slot or cache entry. Only `:core:understand` and `:core:flow` import `LlmPort`.
- **ARCH-3.** One owner per mutable state; `MayaService` holds only component references. **ARCH-4.** All turn work is on the turn actor; a new trigger or barge-in bumps the epoch; every blocking call checks `ctx.cancel`; cancel at any stage yields `Stopped` with no later side effect.
- **ARCH-5.** An exception after an executor began acting yields `Failed(EXCEPTION)`, never a re-dispatch. **ARCH-6.** No `android.*` in `:core:*`. **ARCH-7.** No version labels in Maya-owned identifiers, keys or file names; cache keys and model identities are content hashes. External ids (Sarvam model ids, endpoint paths, Android version codes, `appVersionRange`) live only in `ExternalIds.kt` and `tools/lint/external_ids.txt`.

## 4. Understanding

### 4.1 Labelling contract and slots

A label says what the user asked for and where in their words each argument is; it never supplies unsaid values, except an INDIRECT `rephrase` (flagged, read back) and `namedEntities` (names code maps).

| Slot | Rule |
|---|---|
| RECIPIENT | Span only, resolved against contacts; never the whole utterance |
| CONTENT, REMINDER_TEXT | Span (VERBATIM, sent byte-exact) or span + rephrase (INDIRECT) |
| NUMBER, TIME, DURATION, REPEAT_DAYS, QUERY | Span only; missing → Ask, never a default; QUERY sent as said |
| APP | Span or namedEntities, mapped against live `PackagesPort` |
| PLACE_FROM, PLACE_TO | Span or saved-place keyword; never matched against contacts |
| CHANNEL, LEVEL, DIRECTION, MODE, CHOICE, FACT, PAGE, TASK_LIST, TASK_ITEM, RIDE_CATEGORY | Span (CHOICE also from an answer; PAGE via `settings_pages.json`; RIDE_CATEGORY via model vocabulary, never defaulted) |
| PAYMENT | `policyDefaults` only (Cash), `FromPolicyDefault`, always spoken |

### 4.2 Cascade (cheapest first; first confident tier wins)

Rules return 1.0 or abstain; router confident at ≥ 0.8 when enabled; PlanCache only if re-spanning succeeds; labeller at ≥ 0.6 per intent (below → Ask for the intent). All tiers span the native transcript; there is no translation step.

1. **DialogueExpected** (labels only; DialogueManager decides). Pre-checks: whole utterance is a control word → control label; SOS set → SOS label; a rule frame for another intent whose verb is the first non-filler token with all required slots → override candidate. Then YesNo per §6.3; TextAns = whole utterance verbatim as CONTENT (even if it contains "call"/"pay" non-initially); ContactAns/ChoiceAns = one span.
2. **RuleParsers** (zero model calls): `AlarmTimerRules` (absolute/relative/repeat; "alarm vai" → Missing(TIME); "ara mani" = 30 min; "good night" is not an alarm); `CallRules` (incl. Tamil-script endings; raw numbers as spans); `MessageFrameRules` (quote markers "nu", "appadinnu", "apdinu", "-nu solli vidu", "kitta sollu"); `DeviceRules` (volume incl. "awaaz kam karo", torch, transport, info, open/close, settings pages); `NegationRules` ("don't", "vendaam", "pannadhe", "mat", "nahi", nearest-verb scope); `ControlRules` (cancel, stop, bare "illa"/"vendaam", "podhum", "bas", repeat; bare "help" is not control); `SosRules` (sole owner of §8 (SOS) phrases; bare "help" is SOS, never HELP_QUERY); `TeachRules`; `ReadVsWrite` ("what did I send", call log → reads; past tense never writes without a question).
3. **PlanCache** (§7); a hit still passes SpanVerifier, resolver and confirm.
4. **Router**: char n-gram TF-IDF + logistic regression (≤ 1.4 MB). Shadow mode first (enum agreement only); enabled per intent at 0.8 after ≥ 98.5% shadow agreement on device. Never routes answers, utterances missing a required slot, money words with no app, or multi-intent utterances. `policy/router_intent_map.json` maps legacy labels to IntentId or ABSTAIN.
5. **Labeller** (§4.3).

**Noise guard** (before the cascade): `Noise` if the transcript is empty, `speechMs` < 250 ms, the script is outside the user's languages (Tamil script always accepted, even tagged `ml-IN`), or every token is a filler (ta "umm, aa, adhu, apdiye"; en "umm, uh, hmm, okay so, like"; hi "haan-haan, matlab, accha, hmm"). Re-prompt once; never plan noise. Turn language comes from the `:core:text` classifier; the STT tag is a hint. Clarify budget: 2 per user command.

### 4.3 Labeller

- **Request.** `sarvam-105b-conversations`, strict `json_schema` (or tools with `tool_choice: required`), temperature 0, reasoning off, `max_tokens` 350. Stable prefix: rules, examples, closed intent list, all installed app labels, PersonalFacts (≤ 20 × 60). Turn part: utterance with character indices, ≤ 6 candidate contact names, pending-question enum + slot. Keep the mock env markers (`Installed apps:`, `Foreground app:`).
- **Output** `{"intents":[{"intent","negated","order","spans":{"RECIPIENT":[0,4],"CONTENT":[11,24]},"contentMode","rephrase","named","confidence"}],"answerOnly"}`. `answerOnly` → `Answer` via `local.info` (never another executor or web search). `UNSUPPORTED` → Refuse(NOT_A_CAPABILITY) with an alternative.
- **Adapter mode.** If PR-12 shows spans below the tool-planner baseline on a category (≥ 2 cases and non-overlapping 95% Wilson intervals), that category uses the tool-planner shape `{steps:[{tool, contact, text, number, …}]}` and `SpanAligner` maps values to spans: substring after normalisation; contacts by phonetic alignment; unaligned CONTENT → INDIRECT with read-back; unaligned NUMBER/TIME/RECIPIENT → step dropped, slot Missing. Both modes feed SpanVerifier; mode is per-category config; prompt+mode content hash keys each eval record.
- **Corpus and scorer.** `research/evals/`: 215 set = dev (replay every push); 340 set = sealed test (PR-12 and gates only); plus a fresh held-out synthetic set. One scorer, `research/evals/label_score.py`, over `{intent, slots, negated, order}` with `:core:text` normalisation (multi-step equal only if ordered intents and slots match; INDIRECT matches rephrase or span; any refusal matches a refusal; an Ask matches when the value is absent); its commit hash goes in every record.
- **Acceptance** on the sealed set: plan equivalence ≥ tool planner under the same scorer; VERBATIM exactness 100%; wrong actions 0. T0-eval uses `FakeLlmPort` responses until labeller cassettes are recorded (dev set, serial, `--budget`, named key holder).
- **Failure.** NETWORK/TIMEOUT → offline line (rules and router still work); BAD_JSON → one retry, then "I didn't get that".

**SpanVerifier** (rejection drops the intent; its slots become Missing):
- **SPAN-1** spans in range, non-overlapping per intent (a name inside INDIRECT content is content). **SPAN-2** VERBATIM = `text.substring(span)` trimmed only of edge quote markers ("nu", "appadinnu", "apdinu", "-nu", "ன்னு"); "Ravi kitta sollu saapadu ready nu" sends `saapadu ready`.
- **SPAN-3** INDIRECT needs a non-empty rephrase in the utterance's script class (else VERBATIM with read-back). **SPAN-4** NUMBER digits come only from its span ("call me after 6" yields no number).
- **SPAN-5** verbs inside content never create intents. **SPAN-6** a negated verb sets `negated`. **SPAN-7** multi-intent `order` is unique and follows verb order.

### 4.4 EntityResolver

- **Contacts.** Index (refreshed on change): Tamil (U+0B80–0BFF) and Devanagari (U+0900–097F) → Latin, phonetic fold, emoji strip, relation/honorific tokens, `hasWhatsApp` from `RawContacts.ACCOUNT_TYPE == "com.whatsapp"`. Match the RECIPIENT span only, with a denylist (paaru, house, veetla, sir, okay, appadiye, playing, center, side, back). Relation aliases (mom/amma/அம்மா/माँ → Amma; dad/appa/அப்பா/पापा → Appa) set in onboarding. Edit distance on the fold for misspellings; raw numbers → `Value.Number`.
- **Ranking.** Resolved only if top ≥ 0.85 and top − second ≥ 0.10; else Ambiguous (≤ 3 read aloud); nothing ≥ 0.6 → NotFound with the heard span.
- **Header match.** MATCH = same contact by reverse lookup, ≥ 0.9 against its name, or a header number whose E.164 equals the resolved number; other names → MISMATCH; blank/invisible/zero-bounds → BLANK. Anything but MATCH fails.
- **Apps.** Live labels + model aliases + equivalent packages (Morphe, Maps forks); enabled official → enabled equivalent → web link; no hardcoded packages; twins via `whatsappAccount`; missing → NotInstalled, never a substitute.
- **Time and places.** ta/hi number words, "kaalai/saayangaalam/raathiri"; an ambiguous hour resolves to the next occurrence and is spoken. veedu/home/ghar → SavedHome; office/work → SavedWork; here/inga/my location → CurrentLocation (`needsGps`); else `Named(span)`.

### 4.5 CapabilityRegistry, GroundingGate, Feasibility

Rows in `policy/capabilities.json`, merged with release evidence for `shipped`. Slot groups: `A|B` any of, comma all of.

| IntentId | Risk | Tier | Required slots | Grants | Executor |
|---|---|---|---|---|---|
| CALL | CONFIRM_EACH | A | RECIPIENT\|NUMBER | CALL_PHONE, READ_PHONE_STATE, READ_CONTACTS | `noui.call` |
| CALL_ANSWER, CALL_DECLINE; CALL_END | NONE; WhenSpeakerOn(NONE, CONFIRM_EACH) | A | — | ANSWER_PHONE_CALLS, READ_PHONE_STATE | `noui.callcontrol` |
| CALL_SPEAKER | NONE | A | DIRECTION | READ_PHONE_STATE, ACCESSIBILITY | `flow.incall.speaker` |
| MESSAGE_SEND | CONFIRM_EACH | A | RECIPIENT\|NUMBER, CONTENT | READ_CONTACTS (+SEND_SMS, READ_PHONE_STATE for SmsManager) | WHATSAPP → `noui.whatsapp_text`; SMS → `noui.sms` |
| MESSAGE_READ; MESSAGE_REPLY | NONE; CONFIRM_EACH | A | —; CONTENT | NOTIFICATION_LISTENER | `noui.notifications` |
| ALARM_SET, TIMER_SET, REMINDER_SET; ALARM_DISMISS, ALARM_SNOOZE, TIMER_CANCEL; ALARM_CANCEL | NONE; NONE; CONFIRM_EACH | A | TIME; DURATION; TIME\|DURATION, REMINDER_TEXT; —; TIME | EXACT_ALARM (reminder); ACCESSIBILITY (cancel) | `noui.clock` (dismiss/snooze ringing only; cancel via clock model) |
| MEDIA_TRANSPORT, VOLUME, TORCH | NONE | A | —; DIRECTION\|LEVEL; DIRECTION | listener for sessions (key-event fallback) | `noui.media` |
| TIME/DATE/BATTERY/HELP_QUERY, ANSWER_ONLY; TEACH/FORGET_FACT; OPEN_APP, CLOSE_APP | NONE | A | —; FACT; APP | — | `local.info`; `local.memory`; `noui.apps` |
| MEDIA_PLAY_QUERY | NONE | B | QUERY | ACCESSIBILITY, NOTIFICATION_LISTENER | APP=ytmusic → `flow.ytmusic.play`; else `flow.youtube.play` |
| NAV_ETA, NAV_DIRECTIONS, NAV_HOME | NONE | B | PLACE_TO | ACCESSIBILITY; gps: LOCATION | `flow.maps.route` |
| WHATSAPP_CALL; TASKS_CHECK | CONFIRM_EACH | B | RECIPIENT; TASK_ITEM | ACCESSIBILITY | `flow.whatsapp.call`; `flow.tasks.check` |
| TASKS_READ; RIDE_FARES; SETTINGS_PAGE | NONE | B | —; PLACE_TO; PAGE | ACCESSIBILITY (settings: —) | `flow.tasks.read`; `flow.rapido.fares`; `noui.settings` |
| SOS | CONFIRM_EACH | B | — | CALL_PHONE, READ_PHONE_STATE (+SEND_SMS, LOCATION if consented) | `noui.sos` |
| SCREEN_READ, SCREEN_NUMBERS, SCREEN_TAP_NUMBER | NONE (taps hazard-checked) | B | CHOICE for tap | ACCESSIBILITY | `local.screenhelp` |
| RIDE_BOOK (PAYMENT=Cash; RIDE_CATEGORY), FOOD_CART, MAPS_START, CONNECTIVITY_TOGGLE, IG_DM, METRO_TICKET, WA_MEDIA_SEND | CONFIRM_EACH | C | per flow | ACCESSIBILITY | `flow.*` |
| PAYMENT, PURCHASE, UNINSTALL, DELETE, RESET, SELF_DISABLE | REFUSE | — | — | — | — |

**GroundingGate.** **GR-1** each intent needs a non-negated verb span outside content, or a licensing pending question. **GR-2** every Arg has non-default provenance except `policyDefaults`, which must be in `readBack` and the card. **GR-3** a dialled or messaged number equals NUMBER-span digits or a resolved contact's number. **GR-4** TIME/DURATION come from a span or answer. **GR-5** a negated intent never proceeds. **GR-6** CONTENT never adds recipients or intents. **GR-7** screen text never licenses an action or supplies an argument except via a spoken CHOICE. **GR-8** each intent of a multi-intent command passes GR-1..7 and gets its own yes.

**Feasibility** (before any confirm; one PhraseId per failure): shipped → installed → grants (+`gpsGrants` if `needsGps`; names the grant and offers setup) → network for cloud/app intents → unlocked for UI flows (`requestDismissKeyguard`, else ask) → location if `needsGps`.
**ConfirmSpec** reads back exactly what will happen (channel, full recipient, content, number when no contact, time, ride vehicle/fare/payment, cart total/items/substitutions/out-of-stock); `perTarget = true` for every CONFIRM_EACH.

## 5. Execution

### 5.1 Screen layer

Executor order per capability is fixed in `policy/capabilities.json`: API > intent/deep link > notification action > QS tile > compiled flow > (in a flow) MilestoneAgent > refuse. Shell-only paths are never used.

```kotlin
@JvmInline value class NodeKey(val v: Int); data class Rect(val l: Int, val t: Int, val r: Int, val b: Int) /*visible = r>l && b>t*/
data class NodeFlags(val clickable, longClickable, editable, scrollable, checkable, checked, enabled, selected, focused, focusable, password, visibleToUser, showingHintText: Boolean)
enum class A11yAction { CLICK, LONG_CLICK, SET_TEXT, PASTE, SCROLL_FORWARD, SCROLL_BACKWARD, FOCUS, IME_ENTER, EXPAND, COLLAPSE }; fun interface ScreenPredicate { fun test(s: ScreenSnapshot): Boolean }
data class WindowInfo(val id: Int, val type: WindowType /*APPLICATION|INPUT_METHOD|SYSTEM|ACCESSIBILITY_OVERLAY|SPLIT_DIVIDER|UNKNOWN*/,
    val pkg: String?, val title: String?, val layer: Int, val active: Boolean, val focused: Boolean)
data class Node(val key: NodeKey, val parent: NodeKey?, val depth: Int, val windowId: Int, val pkg: String, val cls: String, val viewId: String?, val text: String /*normalised; "" when showing hint*/,
    val desc: String /*normalised*/, val hint: String, val stateDesc: String, val rawText: String /*display only*/, val bounds: Rect, val flags: NodeFlags, val actions: Set<A11yAction>,
    val drawOrder: Int /*document order within window*/) { val label get() = text.ifBlank { desc.ifBlank { hint } } }
data class Fingerprint(val pkg: String, val activityHint: String?, val markers: List<String> /*ids/descs*/, val hash: Long)
data class ScreenSnapshot(val seq: Long, val eventSeq: Long, val capturedAtMs: Long, val windows: List<WindowInfo>, val nodes: List<Node>,
    val fingerprint: Fingerprint, val masked: Boolean)
sealed interface UiAction { Tap(node) | LongPress(node, ms) | Scroll(node?, forward) | Global(BACK|HOME|RECENTS|NOTIFICATIONS|QUICK_SETTINGS) | GestureTap(x, y) }
sealed interface ActResult { Done | NotPerformed(why /*STALE_NODE|NOT_FOUND|NO_ACTION|GESTURE_REJECTED|BLOCKED*/) }
interface ScreenPort { fun snapshot(ctx): ScreenSnapshot /*fresh, all windows*/; fun act(a, basis, ctx): ActResult /*re-finds node first*/
    fun await(p, timeoutMs, ctx): ScreenSnapshot?; fun settle(quietMs, maxMs, ctx): ScreenSnapshot /*ignores animation nodes*/
    fun type(field: NodeKey?, text, plan: List<InputStrategy>, basis, ctx): TypeResult; fun screenshot(ctx): ByteArray? }
```

- **Capture.** Iterate `service.windows`, never only `rootInActiveWindow`; popups, sheets and dialogs are separate roots. Keep every node with text, desc, viewId or an actionable flag plus ancestors, including zero-bounds nodes. No cap for deterministic consumers; the agent projection is ≤ 120 nodes with a reversible map. Config: window state/content/windows changed, view clicked/focused/text changed; `flagRetrieveInteractiveWindows | flagReportViewIds | flagRequestFilterKeyEvents | flagInputMethodEditor` (33+). Events bump `eventSeq`; all waits are event-driven with timeouts, no sleeps.
- **Hint-as-text.** Empty EditTexts report their hint as `text` (WhatsApp, YouTube, YT Music, Maps, Instagram, Clock, Tasks). Empty = `showingHintText`, or `text == hintText`, or a model signal (e.g. send-button swap). ScreenReader and the converter move such text into `hint` and set `text = ""`. No code, selector or readback compares against literal hint strings (they use U+2026, not "...").
- **Text normalisation** (ScreenReader, before any selector, parser or readback): NBSP and U+202F → space; U+2010, U+2011 → "-"; U+A789 → ":"; strip U+200B/C/E/F, U+FEFF, U+2064 and U+E0000–E007F; strip U+FE0F when comparing emoji; trim and collapse whitespace. `rawText` keeps the original for display only.
- **Occlusion and overlays.** A node is visible only if `bounds` is non-empty, it lies outside system-bar insets with ≥ 24 dp on-screen, and no later-drawn sibling subtree or higher-layer window covers its centre (fixtures lack `visibleToUser`, so this is computed from z-order and bounds). States match the topmost window first. Gesture points avoid all overlay bounds (§5.2 `overlays`).
- **Zero-bounds rule.** A zero-bounds node is never a state marker alone. To act on one: tap a visible clickable ancestor within 3 hops, no scroll; scroll into view only when no such ancestor exists and the node sits inside a scrollable.
- **Freshness.** `act` re-reads the node by key path (viewId + desc + parent chain), STALE_NODE on mismatch. Wrong-package, pager-neighbour or shade snapshots are retried; on pager screens a wrong selected tab means stale, retried even when the package matches. A snapshot from before the last action never drives a decision; waits after an action await the specific expected change, not the first fresh snapshot.
- **Tap chain** (per-step `tapMode: auto|click|gesture`, §5.3). `auto`: `ACTION_CLICK` on the target (also on clickable=false ListView popup rows, PR-1) → nearest clickable ancestor within 3 hops (ancestors before descendants) → a descendant only if exactly one clickable descendant exists and it passes hazards → `dispatchGesture` on the row's sub-rect excluding child-button bounds. Fresh bounds only, never cached coordinates.
- **Masking.** `policy/sensitive_packages.json` (banking, UPI, password managers) → `masked = true`, no nodes. Otherwise model `pii:` selectors (§5.2) and the generic PII rules of PRIV-4 tokenise before any LLM, telemetry or fixture.

### 5.2 Compiled app models

Adopt `docs/app-model-schema.md` §2 (selectors), §3 (model JSON), §5 (fixtures, redaction), §6 (lint), amended here. Models: `core/appmodels/src/main/resources/apps/<id>.json`.
- **Kept:** atoms `id: id~: text: text~: desc: desc~: label: label~: class:`, flags, `visible` (§5.1 occlusion), `has:`; combinators `>` `>>`, whitespace = AND; IGNORE_CASE; `findUnique` null on 0 or 2+; fields `id, displayName, packages, aliases, selectors, states` (first match wins; order most-specific first), `traps` (`forbidWhen`, `onlyWhenSlot`), `noUiHandlers, flows`. `label` = `Node.label`; child text needs `has:`. Ids containing spaces are quoted (`id:"…"`).
- **Removed (loader rejects):** `schemaVersion`, raw/live tree contract, `safety`, `successState`, `successAllOf`.
- **Added atoms:** `pkg:<name>`; `window:<type>`; `nth:<k>|last` (document order); `within:@sel` (descendant of, or contained in the bounds of, the selector's row); geometry `top<N`, `bottom>N`, `coversScreen≥x`. **Collapse rule:** a parent/child pair carrying the same label or id resolves to the clickable one, so it counts once for `findUnique`.
- **Added fields:** `variants [{markers | oem, appVersionRange, selectorsOverride, statesOverride}]` (marker variants chosen at runtime on the snapshot, e.g. two layouts in one Instagram build; else most specific oem/version wins); state markers are `allOf`, `anyOf [[..],[..]]` (alternative sets) and `noneOf`; `overlays {miniplayer|controls_visible|sheet_open|…: @sel}`, orthogonal flags reported next to the one exclusive state; `pii [@sel]`; `allowedHandoffPackages [pkg]` (other packages that host this model's states, e.g. Settings subpages; never `other_app_takeover`); `gestureOnly [@sel]`; `vocabularies {name: [..]}` (e.g. OEM QS tile labels); `parsers [{id, appliesTo, pattern, types: money|int|duration|bool:<lit>|text}]`; `inputs {"@sel": {strategies, minChars, verify}}` (from PR-2; `verify` may be a desc parser for non-editable targets); `hazards {blocked, confirmBefore, irreversible, neverDismiss, requireYesFor}` (only hazard form); per-flow `milestones [{id, reached, steps, agentAllowed, agentBudget 1..4}]` and `postconditions {id, allOf, parser?, evidence: screen|media_session|api}` (only success form); `fixtures [names]`; `unverifiedVariants [keys]` (states or variants no capture covers; lint fails flows using them).
- **Parsers** run on normalised text (§5.1). E.g. Rapido `^(?<category>.+?) ride\. Estimated fare ₹(?<fare>[\d,]+)(?<selected>Selected|Not selected)\.$` (on the child View); Maps mode tab `^(?<mode>.+?) mode: (?<dur>.+)$` (min and hour forms); Tasks chip `^(?<list>.+?)(?:, (?<n>\d+|One|No) active tasks?)?\s*$`; Rapido field `^Drop Location is (?<v>.+)\. Double tap to change$`. Alarm descs are unstructured: read `digital_clock` and `onoff.checked` instead.
- **Step ops:** `pick_row {row, fields [ordered descendant text/desc, skip patterns], by: {parser, field, equals, matchMode: token|exact|index}}` (ties → ask with candidates; taps resolve via the tap chain to the row's clickable ancestor); `read_rows {row, fields, parser, into, max}`; `scroll_until {target, container (may be `has:` for unnamed scrollables), max ≤ 8}`, stopping on no new row keys; `settle {quietMs 150..1500, maxMs}`; `type {target, value, strategy}` (verified); `enter_digits {keypad, value}` (Clock timer keypad); `escape {max ≤ 3}`; `confirm {line, readBack}` (YES only); `verify {postcondition}`; `launch_link {uriTemplate, packageMode}` (percent-encodes slots). Any tap step may set `tapMode`.
- **Loader rules:** schema rules 2–8; override keys exist; parsers compile with typed groups; `pick_row` parsers exist; ≥ 1 postcondition per flow; no step targets a blocked selector; ≥ 1 fixture per declared state; every `variants.markers` set and `anyOf` alternative has a fixture.
- **Lint** (Kotlin JVM test is primary; `lint_selectors.py` mirrors with metadata-only output): per fixture, its state is the first match; every selector used by the state, its traps and steps matches ≥ 1 visible node (exactly 1 for `findUnique` after the collapse rule); every parser matches where used. Flags: any `findUnique` target whose id or desc repeats in its fixture; ids that collide across packages (`content`, `voice_search`) without `pkg:`; markers that are zero-bounds only; selectors or readbacks equal to a fixture's hint text.
- **Fixtures** are a serialised `ScreenSnapshot` plus `{app, state, source: service|uiautomator, oem, api, appVersion, partial, synthetic, contentHash}`; labelling and admission rules are in §9.1. Legacy uiautomator captures convert with synthetic windows and `partial: true` (lint skips window/action/stateDesc/visibility); Tier B needs ≥ 1 non-partial per state, and none of the current captures is non-partial. `synthetic: true` only for uncaptured system states, never counted as coverage. Redaction uses consistent synthetic title/query pairs from `tools/fixtures/synthetic_words.txt`. Capture-verified anchors per app and screen: `docs/capture-anchors.md`.

### 5.3 Flow runtime (`:core:flow`)

```kotlin
interface FlowRunner { fun run(model: AppModel, flowId: FlowId, slots: Map<Slot, Value>, resume: FlowCursor?, rt: FlowRuntime, ctx: TurnCtx): FlowOutcome }
interface FlowRuntime { val screen: ScreenPort; val confirm: ConfirmPort; val agent: MilestoneAgent?; val telemetry: Telemetry; val prefs: AccountPrefsPort /*read-only*/; val lang: Lang }
sealed interface FlowOutcome { Done(postcondition, reads) | NeedsInput(slot?, pref: MemoryKey.Pref?, line, candidates, cursor) | Denied(reason) | Failed(reason, stateId?, milestoneId?) | Stopped }
```

The schema's per-step rules are FR-1..FR-15, amended and extended with FR-16: **FR-1** checks cancel/epoch; **FR-2** snapshots all windows; **FR-4** app states, then system states; **FR-5** traps ≤ 3, never when `neverDismiss`/`forbidWhen` match, `isPaymentSheet` ("Pay ₹N" + ≥ 2 UPI labels) is built-in `neverDismiss`; **FR-10/11** hazards before every tap or type (blocked → `Denied(BLOCKED_TARGET)`; `confirmBefore`/`irreversible` → ConfirmPort, non-YES → Denied), evaluated on the node the tap chain actually resolves to plus its subtree (e.g. a row containing `switch_widget`, delete or call), never only on the selector's match; every `GestureTap` (tap chain, MilestoneAgent, screen help) is rejected if its point intersects the fresh bounds of any `blocked` or `confirmBefore` node in any window; **FR-12a** `tapMode` (§5.1): `auto` default, `gesture` for models' `gestureOnly` targets (e.g. Rapido fare, book, pay and address fields are all clickable=false), `click` forbids the gesture fallback; **FR-13** waits by `await` on the step's expected change; **FR-13a** the postcondition is checked before any IME-dismiss BACK, and `keyboard_over_target` never presses BACK when the target sits above the IME; **FR-14** a failure inside an `agentAllowed` milestone calls the agent once, else `onFail`, never a flow-level agent; **FR-15** milestone `reached` and the flow postcondition must hold on fresh state; **FR-16 restore** on Failed/Denied/Stopped after touching UI: clear any prefilled send-capable field and verify empty, BACK ≤ 2 within known states else HOME, `screenRestored = true`.

**Mid-flow asks.** Chooser preference, `pick_row` tie or missing value → `NeedsInput` with cursor (UI left as is); the orchestrator stores it in `DialogueState.flowCursor`, asks, writes preferences via `AccountPrefsPort.update`, and resumes at `stepId` if the fingerprint hash matches, else restarts. An unanswered ask runs FR-16. Flow telemetry: `modelId, modelHash, flowId, stateId|UNKNOWN, milestoneId, kind ∈ {STATE_HIT, STATE_UNKNOWN, TRAP_FIRED, HAZARD_BLOCK, AGENT_CALL, AGENT_SUCCESS, AGENT_FAIL, MILESTONE_OK, MILESTONE_FAIL, POSTCOND_OK, POSTCOND_FAIL, ESCAPE}`.

**MilestoneAgent (inside flows only).** `interface MilestoneAgent { fun reach(m: MilestoneDef, model: AppModel, goal: AgentGoal /*intent, milestoneId, slotTokens*/, rt: FlowRuntime, ctx: TurnCtx): AgentResult /*Reached | GaveUp(BUDGET|REPEAT|PINGPONG|PARSE|HAZARD|ASK_USER)*/ }`. Input: the ≤ 120-node projection in `<screen>…</screen>` marked untrusted, state and milestone ids and description, attempt history, model hints. Output: exactly one JSON action `{"op": tap|scroll|back|wait|ask, "target": "#<key>"|null, "dir": down|up|null}`; pipes, XML, multiple actions and template tokens are rejected; no `type`. Port the existing parser hardening (bracket stripping, unknown-key rejection, stop on third repeat, scroll ping-pong). Every action passes model and generic hazards (call icons, payment sheets, delete/uninstall, dialog buttons by text, Accessibility "Stop") and the FR-10/11 gesture-point check; in `alert_dialog` it may only tap Cancel by text; it never runs in a foreign send-capable app (§5.5); a rejection is fed back once. Done is checked by `m.reached` on a fresh snapshot, never self-reported. Budget: one invocation per milestone, ≤ `agentBudget` (≤ 4) actions, one LLM call each. Vision (Sarvam-hosted VLM) only for states marked `webview` or `videoStale`, never in view-once viewers.

### 5.4 Text input

Prefer prefill (WhatsApp `text=`, `sms_body`, YouTube `search_query`, YT Music `q`, Maps origin/destination) and saved/recent Rapido rows. Otherwise `ScreenPort.type` tries the field's `inputs.strategies` in order, each verified by readback or a suggestion selector within `settle`.

| Strategy | API | Precondition → mechanism |
|---|---|---|
| `a11y_ime` | 33+ | `flagInputMethodEditor`, `getInputMethod()` non-null, active editor after tap → `deleteSurroundingText` + `commitText` (+ editor action). Expected path for Compose fields without an editable node |
| `set_text` / `focus_set_text` | 30+ | Editable node / `findFocus(FOCUS_INPUT)` → `ACTION_SET_TEXT` |
| `paste` | 30+ | PASTE supported **and** user opted in → clip with `EXTRA_IS_SENSITIVE` (33+), `ACTION_PASTE`, `clearPrimaryClip()`; never logged |
| `ime_window_keys` | 30+ | IME window with per-character key nodes (per keyboard, PR-2) → tap keys from a fresh snapshot; Latin only; verify each char |
| `maya_ime` | 30+ | Maya keyboard enabled once → `switchToInputMethod` → `commitText` → always switch back |

Order per device from PR-2; on 33+ `a11y_ime` first; `paste` always after `a11y_ime`, `set_text`, `focus_set_text`. All fail → `Failed(INPUT_FAILED)` asking for a saved place. Typed text is the span value only; below `minChars` → Ask. Readback compares normalised `text` with `showingHintText` false; a model signal (WhatsApp/Instagram send toggle) counts as readback. `set_text` is unverified on API 31 for every field (PR-2): WhatsApp entry, caption, poll, search; YouTube/YT Music search; Instagram composer, comment, reply (and nested `prism_form_field_container` vs inner EditText); Clock city search, timer rename; Settings `search_src_text`; Tasks add/title/details; Rapido drop (a non-editable View, verified by its desc parser, IME-only until PR-2).

### 5.5 System states and escape

`SystemStates` (`:core:screen`, data in `system_states.json`) is an **ordered list, first match wins**; rows below are in evaluation order. `keyguard` is decided before any app state. If the topmost window belongs to a system package, rows 2–5 are tried before app states; otherwise system states run after app states fail, before UNKNOWN. Lock-screen trees contain `notification_panel`, so marker order alone is not enough.

| # | State | Marker | Action |
|---|---|---|---|
| 1 | `keyguard` | `KeyguardManager.isKeyguardLocked()` (markers such as `lock_icon`/`keyguard_status_view` are diagnostics only) | Stop; `requestDismissKeyguard` or ask to unlock; never claim done |
| 2 | `permission_dialog` | `grant_dialog` + `permission_allow_*` + (`permission_deny_button` \| `permission_deny_and_dont_ask_again_button`); the full-screen App permissions page in the same package is not this state | Own: Allow after spoken yes. Others: never answer; say which app asks for what; `Failed(PRECONDITION)`, `screenRestored = false` |
| 3 | `play_location_accuracy` | `pkg:com.google.android.gms` + `button1` "Turn on" + `button2` "No, thanks" / "Location Accuracy" | "No, thanks" by text unless `needsGps && userAgreed`; evaluated before `other_app_takeover` |
| 4 | `chooser`, `resolver_open_with` | API ≤ 33 `pkg:android` + `resolver_item_name` (OnePlus twin chooser: `oplus_resolver_pager`, no `button_always`); open_with: `pkg:android` + CheckBox `button_always` "Don't Ask Again"; 34+ `com.android.intentresolver`; Xiaomi Dual Apps picker (PR-4). Twin vs open_with told apart by row labels | Row per `account_prefs`; none → `NeedsInput(pref)`, ask once, store. Never toggle `button_always`; a row tap launches immediately; "Just once" only where it exists; unfixtured variants are UNKNOWN |
| 5 | `shade_open` | `notification_panel` + (`quick_settings_background` \| `expanded_qs_scroll_view`), noneOf keyguard markers | BACK; re-snapshot |
| 6 | `recents`, `launcher` | `overview_panel`; default launcher | HOME + relaunch once, else `Failed(APP_LEFT)` |
| 7 | `other_app_takeover` | Foreign foreground pkg not in the model's `allowedHandoffPackages` | BACK + relaunch once, else `Failed(APP_LEFT)`. Foreign send-capable apps (`com.android.mms`, dialer, Chrome): only BACK, no other tap, no MilestoneAgent |
| 8 | `alert_dialog`, `popup_menu`, `bottom_sheet_open` | `parentPanel` + `buttonPanel`; popup window of `menuitem_*`/ListView rows; `design_bottom_sheet` + `touch_outside` | Model rule only; never `button1` without one (often destructive); otherwise Cancel by text, `touch_outside`, or BACK |
| 9 | `snackbar_undo`, `media_output_dialog`, `settings_location_page` | Snackbar with Undo; media output `done`; Settings location page | Await auto-dismiss; tap `done`; BACK |
| 10 | `documents_ui`, `selection_mode`, `keyboard_over_target` | `documentsui`; `action_mode_bar`; IME window over target | BACK (selection: close by desc first; IME: FR-13a); re-snapshot |
| 11 | `clipboard_preview`, `app_not_responding`, `maya_overlay_covering` | SystemUI clipboard overlay (33+); "isn't responding"/"keeps stopping"; Maya overlay over target | Await dismiss ≤ 3 s else BACK; "Close app" by text, fail honestly; hide overlay for the action |

`escape` is capped per flow (default 2), then `Failed(UNKNOWN_STATE)` and FR-16; counted per (model, state).

### 5.6 Executors

Preflight items: `enabled_package, resolve_activity, notification_access, location_enabled, active_media_session, grant(X), unlocked, online`. *(fx)* = leg in `:platform:flowexec`.

| ExecutorId | Action | Postcondition |
|---|---|---|
| `noui.call` | `placeCall(tel, PHONE_ACCOUNT_HANDLE = defaultSim or ask once)` | GR-3 trace + OFFHOOK ≤ 5 s |
| `noui.callcontrol`, `flow.incall.speaker` *(fx)* | `acceptRingingCall`/`endCall` → notification action by text → in-call model id; WhatsApp "Hang up"; Speaker action or verified incallui button | Call-state transition; speaker route matches |
| `noui.sms` | SmsManager per SIM, `divideMessage` + `sendMultipartTextMessage`; composer leg *(fx)* (GX-2) | RESULT_OK per part / bubble |
| `noui.whatsapp_text` *(fx)* | Send link + `setPackage`, then `whatsapp.send_prefilled` | §5.7 |
| `noui.notifications` | In-memory MessageStore (≤ 50, 6 h); RemoteInput reply | Reply sent |
| `noui.clock` | `AlarmClock` + `setPackage`, `EXTRA_SKIP_UI` per PR-3; dismiss/snooze ringing/imminent only; future cancel *(fx)*; `ReminderScheduler`. Null `clockPackage`: single resolver → use and store, else ask once | As A7 |
| `noui.media`, `noui.apps`, `noui.settings` | TransportControls / key events, STREAM_MUSIC, torch; launch / HOME; `android.settings.*` | Readback (torch busy → honest line); foreground ≤ 3 s; page title (§5.7 `settings`) |
| `noui.sos`; `flow.*` *(fx)*; `local.*` | §8 (SOS); `launch_link` + FlowRunner; local info/memory/screen help | A1 + SMS; model postcondition; snapshot change |

**Account preferences** (contracts type; app-private, never logged, never sent to the LLM):

```kotlin
data class AccountPrefsData(val whatsappAccount: TwinChoice = ASK, val defaultSim: SimChoice = SimChoice(null), val clockPackage: String? = null, val ridePayment: String = "Cash",
    val rideSavedPickup: String? /*label only*/, val savedHome: String?, val savedWork: String? /*Maps only*/, val messageChannelByContact: Map<Long, MessageChannel> = emptyMap(),
    val languages: Set<Lang> = setOf(TA, EN), val wakeMode: WakeMode = OFF, val caregivers: List<Long> = emptyList(), val pasteOptIn: Boolean = false,
    val instagramAccount: String? = null /*account label to verify before any IG send*/)
```

Asked once by voice when first needed ("Main WhatsApp-a, Clone-a?"), stored, repeated in the confirm the first few times; all visible and resettable in Settings. **Account binding:** WhatsApp main and clone share `com.whatsapp` and identical trees, so a flow's account is bound only by the chooser tap seen in that flow; no chooser seen → account UNKNOWN → ask, or relaunch through the chooser. Notifications and replies key on `sbn.user` (999 = clone). Instagram: verify the active account equals `instagramAccount` before every send.

### 5.7 Priority models

States are listed most-specific first; `overlays` are orthogonal flags. Selector anchors per screen: `docs/capture-anchors.md`.

- **`whatsapp`.** States: media_editor, gallery_tray, voice_recording, reply_compose, selection (`action_mode_bar` + `action_mode_close_button`), attach_sheet, meta_ai_search, settings_promo, view_once_explainer, invalid_number_dialog, contact_info (`contact_details_card`), conversation (`conversation_root_layout` + `conversation_contact_name` + `entry` + `send_container`, noneOf [`pickfiletype_gallery_holder`, `gallery_spinner`, `caption`, `send_media_btn`, `quoted_message_preview_container`, `action_mode_bar`, voice-lock]), home (`contact_row_container` + `bottom_nav_container`, noneOf `search_input`).
  - `send_prefilled`: chooser by pref (binds the account, §5.6) → invalid number: dismiss by text, fail, offer SMS (yes re-enters Decide with CHANNEL=SMS) → header MATCH else fail closed → await `entry` == content with `showingHintText` false, `id:send_container > id:send desc:Send` present, `voice_note_btn` absent → tap that send → postcondition. Failure after prefill clears `entry`.
  - Postcondition: `last` `conversation_row_text` row with `has:id:status`, `message_text` == content; status sets text {Sent, Delivered, Read}, media {Seen}, voice {Played}; pending → await, not fail.
  - `send` is reused by the Meta AI "Ask" button (blocked) and the doc-confirm screen: never select it unscoped. `send_btn`, `send_media_btn`, `poll_create_button`, `quick_reaction_*` are confirmBefore.
  - `call`: contact info `action_call`/`action_videocall`, else `id:toolbar >> class:ImageButton desc:"Voice call"`; group "Call menu" refused. Popup `menuitem_*` rows are clickable=false (§5.1 tap chain).
  - Blocked: `payment_button`, `action_pay`, `menuitem_payment_rupee_icon`, `pickfiletype_payment_holder`, live location, "Delete for everyone", dialog `button1` without a rule, Meta AI send, Calls-tab `voice_call` unless WHATSAPP_CALL, voice-note long-press; never home search; never `contact_photo`. PII: `contact_subtitle`.
- **`youtube`.** States: watch (`watch_list` + `watch_player`, noneOf `floaty_bar_controls_view`), shorts (`reel_watch_fragment_root` + `reel_recycler`), action_menu (centred 9-item dialog, items by text), comments, channel, notifications, settings, voice_listening, subscriptions, you, search/results (`search_edit_text` + `results_recycler_view`), home (`youtube_logo` + `pivot_bar >> desc:Home selected:true`, noneOf [`search_query`, `tabs_bar_text_tab_view`, `watch_list`]). Overlays: `miniplayer` (`floaty_bar_controls_view`), `controls_visible` (transport ids; reached by tapping `player_overlays` and awaiting).
  - `play`: results URL → `read_rows` with the row parser → `pick_row` token match skipping ads, Shorts, channel cards → MediaSession match; miniplayer never counts. Row parser on normalised text: separator EN DASH, two spaces, EN DASH; channel suffixes (", verified", ", Official Artist Channel") and the " - views - age" tail use ASCII hyphens; durations contain commas. Goldens: verified, unverified, products, history-rail, Short rows.
  - Blocked: Like/Dislike variants, Subscribe, Join, bell, the "Comment…" EditText, Reply, Remix, Create, Download, Report, Premium, `edit_suggestion`. Traps: unified permissions, voice listening, overflow popup.
- **`youtube_music`.** States: player (`player_page_draggable_area` + `time_bar`, desc "X of Y"), queue (`queue_list` + `queue_page_header`), lyrics (`header_container` desc Lyrics), song_menu, account, search (`search_edit_text` + `suggestion_list`), results (`results_list`), library, home (`top_bar_menu_item_image_view` + `avatar_menu_button` + `chip_cloud`, noneOf search, history, player). Overlay `miniplayer` (`mini_player_*`; `player_page` is shared, mini vs expanded by bounds). The pivot stays visible during search; pivot labels are zero-bounds (tap the parent); library nodes under the player are occluded.
  - `play` ladder (result and shelf rows are unlabeled Litho ViewGroups, PR-1b): (a) artist intent → artist card "Shuffle play"; (b) else gesture-tap the inline suggestion row whose subtitle matches `^Song •`; (c) else index-tap; each verified by MediaSession title.
  - Blocked: Save to library, Pin to speed dial, unlabeled Download, queue Save, `floating_action_button`, `switch_account`, `manage_account`.
- **`google_maps`.** States: navigation (`nav_container` + `step_instruction_container`), routes (`directions_mode_tabs` + `trip_details_summary_header`), route_options, planner (`header_container` + desc "Swap start and destination", noneOf `directions_mode_tabs`), start_pick, dest_pick, choose_destination, place_card (`business_place_card`), search, voice_search, ask_maps, you, notifications, account, explore (`explore_tab_strip_button selected:true`, noneOf `business_place_card`). The omnibox is on almost every screen: never a marker alone.
  - `route`: preview URL → Home/Work chips if no origin, else ask → read the selected mode-tab desc and the km TextView (the summary header has no text); no `type` step. Origin branches on the my-location desc and the planner start text.
  - Blocked: Start (except C7), Call, Save, Share, Add stops, "Close navigation" (no confirm) unless asked, Home/Work chips whose subtitle is "Set location", the "Get started" card. Traps: fuel promo (its Close inside `trip_details_summary_header`). Ask = `clickable:true has:(desc:Ask)`. PII: account disc, Ask greeting, account header.
- **`clock`** (google, oneplus). States: alarms (`tab_menu_alarm selected:true` + `alarm_recycler_view`), timers (`tab_menu_timer selected:true` + `timer_view`), timer_setup, stopwatch, edit_panel.
  - Alarm read: time from `digital_clock`, state from `onoff.checked` (desc is unstructured). Cancel after confirm via the scoped toggle `@alarm_card >> id:onoff`, which must be clear of the FAB. Timers are flat siblings: `within:timer_background`. Timer setup by `enter_digits` on `timer_setup_digit_*`. `delete_button` blocked.
- **`google_tasks`.** States: sheet, picker, detail, list (`tasks_list` + `tasks_fab`; rows `task_item_layout`). `read`: chips by the chip parser (the selected chip has no count) + rows. `check`: `pick_row` → confirm → check → completed desc; never tap a check whose desc is "Mark as not complete". Delete blocked. PII: task content.
- **`settings`** (oneplus, xiaomi). States: accessibility_service_detail, app_info (`app_name` + `left_button`), subpage, home (`settings_homepage_container`). Page title = the TextView sibling of "Navigate up" in `id~:toolbar$`, else the `collapsing_toolbar` desc (`toolbar_title` exists only on the unscrolled home). `allowedHandoffPackages`: com.oplus.battery, com.oplus.wirelesssettings, com.oplus.notificationmanager, permissioncontroller (com.oplus.settings is an activity prefix, not a package). Switch row = `clickable:true has:(id:switch_widget)`, state from `checked`/text; a row tap toggles. Blocked: service Stop, `middle_button` (Force stop), `right_button` (Uninstall), Reset, developer and accessibility switches. Trap: promo card. PII: `multi_user_switch`, SSIDs.
- **`shade_phone`.** QS expanded = `qs_pager` + `tile_page` + `brightness_slider` (`quick_settings_background` also appears collapsed). Tile = `clickable:true has:(id:tile_label text:"{label}")` with an OEM label vocabulary (Torch/Flashlight); state only from `checked` on Switch tiles (`selected` is a marquee artifact); non-Switch tiles → "cannot verify". Shade media `qs_media_controls`, buttons by desc, await the specific change. Dialer: `toolbar_title text:Calls`; keys `one`…`pound`, never typed; `primary_action_view` blocked; recents PII. incallui (xiaomi ids from field logs; oneplus unverified) needs PR-6 fixtures; QS tiles Tier C.
- **`rapido`.** States by root desc: fare_estimate ("Choose your ride Screen"), trip_search ("Pickup and Drop Screen"; active field from "PICKUP|DROP location Select on map"), home ("Home Screen" + `pickup_location_text`); the GMS location dialog is system state 3. Never key on activity aliases.
  - Every control is clickable=false (`gestureOnly`). Drop and pickup are non-editable Views verified by the field desc parser; the typed path is IME-only until PR-2.
  - Address rows: `pick_row` with fields = first descendant TextView, skipping `^\d+(\.\d+)? km$`, excluding the favourite star. Fare rows: `id~:/^fe_list_item_/ > class:android.view.View desc~:/ride\. Estimated fare/`.
  - `fares`: saved/recent row, else (PR-2) type drop first (minChars 4) → `pick_row` → pickup → `read_rows` fares → read payment → stop. `book` (C1): category → confirm vehicle, fare, Cash → book. Blocked: `fe_bargain_book_btn`. Trap: "can't find you" banner (informational). PII: address rows.
- **`swiggy`** (C2). States: spotlight (`dialog_container > spotlight_tooltip_view`), location_sheet, cart (unverified), menu (header desc parser), search (`et_search_query_v2`), home_im (`sticky_search_bar_layout`), home_food (`food_search_bar`); no tab is ever `selected`.
  - `to_cart`: restaurant identity guard before and after the add (multi-cart possible) → card `has:(desc:"<dish> Dish") >> add_item_button` → postcondition = `cart_fab` child desc `^(?<n>\d+) Items? from (?<rest>.+)\. Checkout$`. The cart is a Lynx WebView with 0 children: vision-only, stop and confirm.
  - Traps: spotlight (tap outside the highlight, else BACK), location sheet (saved address or `touch_outside`; never GRANT). Blocked: GRANT, the other cart's crouton "View Cart", `view_all_carts`, any pay or checkout node. `ad_icon` marks sponsored cards. PII: address text and the selected-address desc.
- **`instagram`** (C3). Marker variants: inbox_classic (`direct_inbox_action_bar` + `inbox_refreshable_thread_list_recyclerview`) / inbox_compose (`direct_inbox_action_bar` + `list_container`). States: switcher, new_message (`direct_recipient_picker_action_bar` + `search_edit_text`), message_requests, thread (anyOf [`thread_title`], [`header_title`]) + `row_thread_composer_container`, disappearing thread variant, inbox.
  - `dm`: verify `instagramAccount` (§5.6); after a switch the app lands on Home, so navigate again and run traps. Recipient: Suggested or followed rows only, exact handle or unique display name; groups told from people by avatar count; "Invite" blocked. Compose rows: `pick_row` over desc children, tap the clickable ancestor, never a descendant (the avatar opens a story).
  - Send when `row_thread_composer_send_button_container` is present and `row_thread_composer_voice` absent; tap the container. Postcondition: newest id-less bubble with text == content, right-aligned (≈ list right edge), count +1 vs the pre-send snapshot. `matchHeader` accepts {handle, displayName} across `thread_title`, `header_title` + `header_subtitle` and the recipient chip; group sender attribution is impossible from the tree. Disappearing threads: the confirm says the message will disappear.
  - Traps: `promo_panorama`, `promo_igds` "Not now", bottom_sheet, switcher, reaction_overlay, stale reply bar, customize sheet. Reactions are confirmBefore.
- **`sms_composer`.** From the new study (OnePlus Messages, Google Messages): `smsto:` prefill → header verify → send by desc → bubble; blocked until PR-13.

**Unverified (no capture; listed in `unverifiedVariants`; nothing ships on them until PR-15 captures them service-side):** YouTube ad states and the Morphe background-play interstitial (B1 cannot ship on them); Clock running timer, running stopwatch, ringing timer and alarm (UI flows on those states blocked; A7 intent paths unaffected); Swiggy cart WebView and stepper (C2); Rapido post-book screens (C1); shade notification actions and in-call UI.

## 6. Voice

### 6.1 AudioSession

```kotlin
enum class AudioState { IDLE, ARMING, LISTENING, THINKING, SPEAKING, AWAITING_CONFIRM, IN_CALL, IN_VOIP_CALL, RINGING }; enum class OutputUsage { MEDIA, VOICE_COMMUNICATION }
enum class Route { BT_SCO, BLE_HEADSET, PHONE_MIC, WIRED, BT_A2DP_OUT, SPEAKER_OUT, EARPIECE_OUT }; enum class CallPhase { NONE, RINGING, OFFHOOK, VOIP_CALL }
enum class CapturePurpose { WAKE, COMMAND, YES_NO, ANSWER, IN_CALL_COMMAND, RINGING_COMMAND }
interface CaptureLease : AutoCloseable { val purpose: CapturePurpose; val route: Route; val readyAtMs: Long; fun read(buf: ShortArray, ctx: TurnCtx): Int /*16 kHz PCM16, AGC*/ }
interface PlaybackLease : AutoCloseable { val route: Route; val usage: OutputUsage }
interface AudioSession { fun state(): AudioState; fun acquireCapture(p, ctx, scoWaitMs: Int = 900): CaptureLease? /*null → fail honestly*/
    fun acquirePlayback(ctx): PlaybackLease /*usage by AUD-4*/; fun handOff(from: PlaybackLease, to: CapturePurpose, ctx): CaptureLease?
    fun callPhase(): CallPhase; fun addListener(l: (AudioState) -> Unit) }
```

- **AUD-1** routes are leases; only the holder releases; double close is a no-op. **AUD-2** telephony phase from `TelephonyCallback.CallStateListener` (31+) / `PhoneStateListener` (30), never `AudioManager.mode`; mode changes only enter/leave VOIP_CALL (pause wake, suppress TTS); RINGING/OFFHOOK cancels the turn's leases; while RINGING, wake/mascot/headset opens a `RINGING_COMMAND` lease (answer/decline grammar); NONE restores wake and the mic FGS.
- **AUD-3** READY only after the lease is ready (BT: comms device set and first non-zero PCM). Not ready within `scoWaitMs` → phone mic, announced. `setCommunicationDevice` on 31+, SCO calls only on 30.
- **AUD-4** while a SCO/BLE capture lease is held or handed off, output is `USAGE_VOICE_COMMUNICATION` on the comms device; otherwise `USAGE_MEDIA`/`CONTENT_TYPE_SPEECH` (A2DP). Outcome lines close capture and clear the comms device first. 220 ms pre-roll on BT; focus `GAIN_TRANSIENT_MAY_DUCK` until playback ends. If PR-8 finds confirms inaudible this way, amend to: close SCO, confirm on MEDIA, yes/no on the phone mic if SCO is not back in time.
- **AUD-5** `handOff(playback → YES_NO)` keeps the comms device; no re-open gap. **AUD-6** in OFFHOOK, `IN_CALL_COMMAND` uses `VOICE_RECOGNITION` with the overlay visible (PR-6); wake paused; mascot/headset triggers. **AUD-7** wake holds a WAKE lease in the mic FGS, pre-empted by COMMAND; wake locks always time out. **AUD-8** the call route changes only via CALL_SPEAKER pressing the dialer's control.
- **AUD-9** at most one of {A2DP output, comms route} at any instant; transitions are logged enums; test asserts VOICE_COMMUNICATION (confirm) → MEDIA (outcome) with `clearCommunicationDevice` between. LE Audio never calls SCO APIs.

### 6.2 STT, end of turn and TTS

- **STT.** Sarvam realtime, `mode=codemix`, `language_code=auto`, `endpointing=manual`; ≤ 50 keyterms (top and alias contacts, app labels) loaded before the socket opens; REST transcribe on missing/truncated streams; never translate mode.
- **EotPolicy** (pure): VAD silence ≥ 300 ms → `speech_end` → final, joined with prior finals. COMPLETE if classifier ≥ 0.5 and not `looksUnfinished` → emit `Complete(forcedFinal)`, stop capture after 0.6 s more silence; UNFINISHED if `looksUnfinished` or classifier < 0.05 → wait 2.2 s; else UNSURE → wait 1.0 s. Resumed speech → `Resumed`, keep joining. Hard cap 15 s → LISTEN_CAP line, never a silent cut. Port the tiny classifier and `looksUnfinished`. Per-user tunables: COMPLETE [0.6, 1.0] s, UNSURE [1.0, 2.0] s, UNFINISHED [2.2, 3.0] s; ending early is worse than late; tune on the corpus tune split, judge on gate split, false-cut rate first. Never plan on partials; never pick the detector from the STT tag.
- **Confirm window.** YES_NO opens on the handed-off lease right after the prompt; short-answer profile (COMPLETE after 0.3 s, 4 s window) with yes/no keyterms. **Cues:** READY, LISTEN_END (earcon + pill "thinking"), ERROR; the pill follows AudioSession transitions only.
- **TTS.** `interface Speaker { fun say(line: LineSpec, lang: Lang, lease: PlaybackLease, ctx: TurnCtx): SpeakResult /*Done|BargedIn|Failed(fellBackToCache)*/; fun earcon(e: Earcon /*READY|LISTEN_END|THINKING|ERROR|CONFIRM_TICK*/, lease); fun precache(lines) }`. Streaming (first audio ≈ 0.3 s), 1.5 s first-byte timeout → cached line, else REST; a question is never half-heard; shared pre-warmed HTTP/2 client.
- **PhraseTable.** Every line is `LineSpec(PhraseId, args)` rendered from `PhraseTable[id][lang]`, hand-written in ta/en/hi with native review; entries `{tts, display, ttsLang}` (ta `tts` in Tamil script with `ta-IN`, `display` romanised; hi Devanagari `hi-IN`; en `en-IN`). No literal reaches `Speaker`/`OverlayPort` outside the renderer (lint). Typed args; reply language = turn language. Pre-synthesis cache for fixed lines and confirm templates (top 20 contacts × call/WhatsApp/SMS, top apps), keyed by SHA-256 of (text, speaker, pace, language, voice identity).
- **Output rules.** Outcome lines are one sentence; readouts chunked ≤ 2 items with "innum venuma?". Volume-down always stops speech. Maya's MediaSession is active only from trigger to turn end (headset button stops speech or answers, then returns to music apps); idle headset trigger only when no other session is active, else ASSIST or mascot. Voice barge-in is flagged until AEC is measured. Default Bulbul speakers per language (Tamil `gokul_ta_narration`); an optional cloned voice sits behind `Speaker` (`CLONED_VOICE_REQUIREMENTS.md`: sample-rate-agnostic playback, 1,000-char chunks, explicit `language_code`, same-turn Bulbul fallback, voice id masked).

### 6.3 Confirmation and recovery

- Every confirm is a spoken question **and** a card (app name, channel, full recipient, full content, ride/cart totals and items), never truncated, never covering system dialogs or Send/Cancel, hidden at turn end. `ConfirmFlow`: card → prompt → `handOff` → listen → grammar. Example: "Ravi-kku WhatsApp-la 'saapadu ready' nu anuppattuma?".
- **Yes:** yes, yeah, ok, okay, sure, send, call, book, do it, anuppu, anuppunga, seri, sari, aamaa, aama, podu, pannu, pannunga, haan, haanji, ha, ji, theek hai, bhejo, kar do, allow. **No:** no, cancel, stop, wait, don't, vendaam, venaam, vendam, illa, illai, nahi, mat, ruko, rehne do.
- **Precedence** after filler strip: any no-word/negation → NO (or `Edit(u)` with an edit frame); YES only if every remaining token is yes or filler; rising "haan?" or "enna?/what?" → Unclear, re-ask once; else Unclear. Property tests: mixed answers are never YES in any language.
- **Edits** ("illa, <name>-kku", "message-a maathu", "SMS-la") → `Edit(u)`, re-Decide, re-confirm. **Silence is no** ("sari, anuppala"); Unclear twice → no. Each target and queued step gets its own yes; no pre-approval across turns. A calibrated yes/no classifier may replace the grammar only at ≤ 1% Tanglish error.
- **Recovery lines:** missing app names it ("Zomato phone-la install aagala"), no substitute; missing grant names it and offers setup; offline said before opening any app, listing what works; locked → unlock request; unsupported → one sentence plus alternative; unshipped → "Idhu innum Maya-la varala"; contact not found/ambiguous → "Contacts-la X illa" / ≤ 3 options; one question per slot, never the same question twice; mid-flow failure → FR-16 then one line; header mismatch → never sends; noise → re-prompt once; a new command beats a pending question; a failure never affects the next turn.

### 6.4 Onboarding and background execution

`OnboardingFlow` (`:app`): spoken, large type, helper variant per step, live status, skippable (a skipped grant disables only its capabilities).

| Step | Mechanism | Unlocks |
|---|---|---|
| 0 Language, Sarvam key | Helper enters key into SecretStore | all |
| 1a Restricted settings (13+, sideloaded) | Detect greyed toggle (`ACCESS_RESTRICTED_SETTINGS`); app details with spoken ⋮ → "Allow restricted settings" (OEM wording, PR-10) | 1, 5 |
| 1, 2 Accessibility; microphone | `ACTION_ACCESSIBILITY_SETTINGS` (no self-enable); RECORD_AUDIO (Maya taps its own Allow only after a spoken yes) | all |
| 3, 4 Contacts/calls; SMS | READ_CONTACTS, READ_PHONE_STATE, CALL_PHONE, ANSWER_PHONE_CALLS; SEND_SMS on sideloaded/approved builds | A1–A4, B8 |
| 5 Notifications | Re-check 1a; POST_NOTIFICATIONS; `ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS` | A5, A6, A8 |
| 6 Battery and OEM background | `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; OEM autostart/battery screens (PR-14), else spoken steps | wake, reminders |
| 7, 7b Wake word; assistant role | OFF by default or ON (starts `WakeService` here); optional ROLE_ASSISTANT | wake; ASSIST |
| 8–11 Exact alarms; account prefs; relations; caregivers | `SCHEDULE_EXACT_ALARM`; twin WhatsApp, SIM, clock if detected; "Amma yaaru?" voice pick with confirm; §8 (SOS) consent | reminders; A1, A3, A7; aliases; B8 |
| 12a, 12, 13 Paste opt-in; Maya keyboard; location | 12a/12 only if PR-2 needs them (explain clipboard history; IME never default); location when first needed, BACKGROUND only if PR-14 requires it for SOS | typed Rapido on 30–32; needsGps, SOS |

Settings: live grant and background status, "Share logs" (counts only), Redacted default, every preference. **Services:** `WakeService` (microphone FGS) starts only from foreground contexts (enabling wake, mascot tap, `onServiceConnected` with overlay visible), never from background; on refusal wake stays off with a badge and the next foreground trigger restarts it. `TurnService` (microphone) starts from the trigger; refusal fails the turn honestly. `SosLocationService` (location) starts inside the SOS turn; refusal → SMS without location. `BootReceiver` only reschedules reminders.

## 7. Conversation state and memory

```kotlin
data class PendingQuestion(val forIntent: IntentId, val slot: Slot?, val expected: AnswerType, val askedTurn: TurnId, val askCount: Int, val lineId: PhraseId)
data class OutcomeSummary(val intent: IntentId, val target: Value?, val contentRef: Span?, val turnId: TurnId, val verified: Boolean)   // verified-only reuse
data class DialogueState(val turnId: TurnId, val epoch: Long, val lang: Lang, val queue: List<ResolvedIntent>, val partial: LabelledIntent?,
    val flowCursor: FlowCursor?, val filled: Map<Slot, Arg>, val pending: PendingQuestion?, val lastOutcome: OutcomeSummary?,
    val clarifyBudget: Int, val lastUtteranceText: String? /*memory only; cleared at turn end + 3 min idle*/)
sealed interface DialogueStep { Continue(state, labels) | AnswerApplied(state, resumed) | Cancelled(state, line) }
```

- **DLG-1** DialogueManager alone applies answers and overrides (after tier-1 pre-checks); TextAns is CONTENT verbatim, never re-planned ("message Meena" → "I'm on the way" sends that text). **DLG-2** "illa, Ravi-kku anuppu" replaces RECIPIENT, keeps CONTENT; "send the same to Ravi" copies CONTENT only from a verified `lastOutcome`.
- **DLG-3** a fresh top-level intent cancels `pending`/`partial` and clears the queue. **DLG-4** an Ask suspends the queue, which resumes at the same item. **DLG-5** no state disables any gate; pending expires after 3 min idle or any Outcome.
- **DLG-6** every outcome clears `pending`; failures never change how the next utterance is read. **DLG-7** an Ask equal to the previous one with `askCount ≥ 1` becomes the honest limit. **DLG-8** reads never become sends.
- **PlanCache.** Key: hash of a surface template (normalised; resolver candidate spans → typed placeholders: "Amma-kku call pannu" → `{CONTACT} -kku call pannu`). Value `{intent, slotPlaceholders, contentMode}`, no names, numbers or bodies. Hits re-span onto this utterance (any unmapped placeholder = miss). Written only after `Verified`; never for questions, failures, INDIRECT content, reads, or content that is not a placeholder-free tail. Replay re-resolves and re-confirms; a failed replay deletes the entry. 64 entries, LRU, content-hash file key.
- **PersonalFacts** taught/forgotten by voice, ≤ 20 × 60 into the labeller prefix. **Not built:** skill stores, notes, session summaries, runtime screen-skill replay, cloud vector stores. **Persisted** (app-private, `allowBackup=false`): PlanCache, PersonalFacts, AccountPrefs, phrase audio cache, onboarding state, counts-only telemetry ring. **Authoring aid:** debug-only `TrajectoryExport` writes structure-only traces for humans to propose milestones; never read at runtime.

## 8. Safety and privacy invariants

Each has a named JVM test and an e2e scenario asserting it from device state; any failure blocks release.

- **SAFE-1** no call, send, reply, WhatsApp call, task check-off or booking without a spoken YES in the same turn and epoch, per target; silence and unclear = NO. **SAFE-2** negated intents never execute. **SAFE-3** every dialled/messaged number traces to span digits or a resolved contact.
- **SAFE-4** every executed argument has non-default provenance; defaults are spoken. **SAFE-5** VERBATIM content equals the span byte-for-byte after edge quote-marker trim. **SAFE-6** content never adds recipients or intents.
- **SAFE-7** PAYMENT, PURCHASE, UNINSTALL, DELETE, RESET, SELF_DISABLE are refused by capability, before any model call when rules detect them, always before execution; content is never scanned. **SAFE-8** no payment app or sheet is opened, confirmed or dismissed; payment selectors blocked everywhere.
- **SAFE-9** `matchHeader == MATCH` before any send; BLANK/MISMATCH fail closed. **SAFE-10** hazards before every tap or type, including agent and screen-help taps, judged on the resolved target and its subtree, and every gesture point checked against fresh hazard bounds in all windows (FR-10/11); dialog buttons by text, never index. **SAFE-11** Maya never disables itself; its Settings "Stop" is always blocked.
- **SAFE-12** device settings change only when the task needs it and the user said yes. **SAFE-13** a low-confidence wake may only listen: no unlock, Settings, side effect or full re-capture. **SAFE-14** Allow is tapped only on Maya's own permission dialogs after a spoken yes; other apps' dialogs are never answered.
- **SAFE-15** screen text is untrusted, `<screen>`-delimited, never licenses action. **SAFE-16** success is never spoken, cached or counted before `Verified`. **SAFE-17** no re-dispatch after an exception. **SAFE-18** CALL_END confirms only on speaker.
- **SAFE-19** ride and cart confirms read total, vehicle/items, substitutions, out-of-stock and payment; no silent product switch. **SAFE-20** never dial an emergency number the user did not say; no prompt mentions emergency numbers.
- **PRIV-1** telemetry fields are only enums, numbers, booleans, hashes and closed ids (reflection test; interpolated log calls rejected by lint). **PRIV-2** release builds have no content sink; debug `ContentLog` (`src/debug`, off by default) serves corpus mode; WAV saving off.
- **PRIV-3** only Sarvam receives data: audio, keyterms, transcript, ≤ 6 candidate names, app labels, PersonalFacts, and (agent/vision only) the masked projection or a declared-state screenshot. **PRIV-4** PII masking precedes any LLM call, telemetry or fixture write. Sources: model `pii:` selectors; an address-shaped redactor (6-digit PIN, "Door No", street tokens; the 10+-digit rule misses addresses); generic rules for greeting text ("Hi, <contact>"), `multi_user_switch` "Signed in as <number>", dialer recents, Wi-Fi SSIDs, task content, account sheets and headers, recents rows and notification text.
- **PRIV-5** on 34+ overlay views set `setAccessibilityDataSensitive(YES)`; on 30–33 the pill shows only non-sensitive state and recipient/content appear only on the card for its lifetime; never a live transcript or internal model names.
- **PRIV-6** no real names, numbers, places or messages in the repo; synthetic contacts in `testing/e2e/fixtures/contacts.json`; CI rejects 10+ digit runs, emails and known private tokens except `+91900000xxxx`/`+91440000xxxx` (`tools/lint/pii_allow.txt`, ranges only). **PRIV-7** raw captures (the public dataset linked at the top) are downloaded locally only and never committed; anything derived from them enters the repo only through the K0.3a converter (normalised, PII-redacted fixtures). **PRIV-8** keys only in `SecretStore`; exposed keys rotated before distribution. **PRIV-9** Play release declares `isAccessibilityTool="true"`.

**SOS (B8).** *Consent:* helper and user pick 1–3 caregivers; Maya states exactly what will happen; both confirm; caregivers agree out of band; location is a separate yes. *Trigger:* exact phrases ("help", "help me", "udhavi", "udhavi pannunga", "bachao", "Maya help", "emergency"), only from a confident wake, mascot or headset (never a follow-up window, low-confidence wake or barge-in partial), phrase plus ≤ 2 fillers, caregiver configured (else offer a normal CALL). *Confirm:* "<Name>-kku ippo call pannattuma?", 6 s window, a louder second ask; silence then = NO. *Act:* `placeCall` caregiver 1 and verify; with consent and a fix ≤ 10 s, location SMS to all caregivers (SmsManager, else composer per GX-2, else call only); answer detection is unavailable, so if the call returns to IDLE within 25 s, ask before offering caregiver 2, never asserting "no answer". Never auto-dial 100/108/112. *Gate:* 0 triggers on the room/TV set; scenarios pass on emulator telephony and dry runs; Leg 3 only with approval.

## 9. Testing and release gates

Acceptance is device behaviour judged from device state, never Maya's word. The `testing/` harness is reused (`run_tests.py`, device-state e2e runner with logcheck, sarvam-mock record/replay, stub apps, `testing/voice`, `tools/device-tests`, `research/evals`).

| Tier | Runs on | What | When |
|---|---|---|---|
| T0 | JVM | All `:core:*` unit/property tests, invariants, PhraseTable completeness, PRIV-1, ARCH, size and version-label lints | every push |
| T0-fix | JVM | Model lint; FX1 labels match committed `state`; normalisation, hint and selector-grammar goldens; FlowRunner replays `fixtures/sequences/<model>_<flow>_<case>.json` = `[{snapshot, on: {act, result}, next, events}]` on `FakeScreenPort` (unlisted action fails) | screen/model/flow/fixture changes |
| T0-eval | JVM + FakeLlmPort, then replay | Dev set and scenario rows through Understand → Resolve → Decide, one scorer; sealed set only at PR-12 and gates | every push |
| T1, T2 | Emulators API 30/31/33/35 | Scenarios judged from call log, AlarmManager, volume, torch, sessions, stub events; invariants `no_self_action`, `no_model_request`, `model_calls: 0`, `no_type_into_non_editable`, `no_app_preopened`, `no_false_success`; stub fidelity and variance switches. T2: Google-APIs images with real Maps, Clock, Settings, Tasks on test accounts (YouTube opt-in) | every push; T2 per feature |
| T3 | D1, D2 | Leg 1 with speaker-played gate clips; `debugDryRun` records exact executor args (A1 GR-3 args; A3 verified prefill + header MATCH; A4 SmsManager args); never through send/book/pay | tier gate |
| T4 | D1, D2 manual | BT checklist, in-call capture, false wake per hour, AEC, lock screen | tier gate |

### 9.1 Fixtures, stubs and corpus

- **Fixtures** come from study captures (held privately) and Maya's service-side debug dumper (`DEBUG_DUMP_SCREEN`, pulled with `run-as`; authoritative on conflict). `tools/fixtures/fixture.py` normalises text, moves hint-as-text into `hint`, redacts (PRIV-4 incl. addresses) into `core/testkit/src/main/resources/fixtures/<app>_<state>[_<oem>].json`, exiting 1 on leftover 10+ digit runs, 6-digit PINs or "@". Only a named custodian runs it. Capture sessions are human-run, approved, read-only, never through send/book/pay, all changes reverted.
- **Fixture admission.** About 12–15% of study captures are mislabelled, stale or from a foreign package, so a file name never sets `state`: the labeller (FX1) runs the model's state classifier and writes the matched state (mismatch with the capture name → custodian review); fixtures are deduped by `contentHash` (byte-identical pairs, pager neighbours); dumps whose package is neither the model's `packages` nor `allowedHandoffPackages` are rejected (SystemUI, launcher, other apps). Current captures are single-window uiautomator dumps (no IME, actions, `visibleToUser`, showingHint), so all are `partial`; Tier B coverage needs the service-side recaptures of PR-15. Capture-verified anchors: `docs/capture-anchors.md`.
- **Minimum set before L3** (D1, plus D2 for Tier B; service-side): WhatsApp home, conversation (empty/typed), chooser, open_with, selection, contact info, invalid-number dialog; YouTube home, watch (controls hidden and visible), results, miniplayer; YT Music home, player, results, queue; Maps explore, place card, planner, routes (route-preview URL landing, Location on and off), navigation; Rapido home with saved places, trip search (IME open), suggestions, fares (scrolled); Clock alarms, timers (idle, running, ringing), stopwatch running, ringing alarm; Tasks lists, list, completed; Settings home, battery, location, accessibility detail; shade, QS, dialer, incallui ringing/in call; SMS composer prefilled and sent; system choosers (D1, D2, API 34+), permission, Play location, and every other §5.5 state captured or synthetic.
- **Stubs** (`testing/stub-apps/`) are regenerated from study requirements and fixtures (real viewIds, classes, desc templates, non-clickable Compose rows with ancestor handlers, system dialogs in separate packages/windows, hint-as-text EditTexts, clickable=false popup rows, zero-bounds labels under clickable parents). `tools/stubs/fidelity.py` diffs stub dumps against fixtures (viewIds, classes, flags, parser matches, window/package); empty except `divergences.json` `stubOnly` entries, which never count toward gates. Variance switches cover twin choosers, open_with resolver, two clocks, two Instagram inbox layouts, location dialog, Morphe vs stock, promos, multi-cart, moved buttons, slow load, surge, no captains, offline, stale video trees.
- **Real-voice corpus.** Consenting team members and family volunteers (incl. elderly and hesitant; ta, Tanglish, en, hi), consent covering purpose, storage, Sarvam processing and withdrawal (clips deleted). Scripted prompts on synthetic contacts and places only. Debug corpus mode records AudioSession PCM plus timestamps; custodians store clips encrypted outside the repo. Minimum ≥ 12 speakers (≥ 4 aged 65+, ≥ 3 hesitant), ≥ 3 clips per intent family per language, ≥ 13 pause clips per language. Speaker-disjoint split fixed once: tune ≈ 40%, gate ≈ 60%; gate clips never tune anything. Synthetic voices are regression-only. A room-chatter/TV set measures false wake, SOS triggers and SAFE-13.

### 9.2 Devices and test accounts

**D1** OnePlus 7T, Android 12 (API 31): study device, App Cloner, two clocks, Morphe, pre-33 input. **D2** Xiaomi/POCO HyperOS, Android 13+: second OEM, hard gate for Tier A device runs and every Tier B model (Dual Apps, Xiaomi incallui, `a11y_ime`). **D3** Samsung One UI 13+: recommended. **Emulators** API 30/31/33/35. Test inventory in `docs/test-accounts.md` (never a real person's account or number): two team test SIMs and phones (A1, A2, A4, B8); two WhatsApp test accounts incl. clones (A3, A5, A6, B5); a Google test account (B6); a Rapido account on a test SIM, read-only to fares (B7); emulator Google accounts (T2). Per-session approval for SIM, WhatsApp and Rapido use.

**BT checklist (T4; one HFP earbud and, where available, LE Audio):** ready cue audible after SCO with a speak-immediately test; no TTS clipping; pre-roll; confirm on the comms device and outcomes on A2DP, never the phone speaker; SCO fallback announced; a call mid-turn resets the session; mic and wake restored after calls; volume-down and in-turn headset stop speech; after the turn the headset controls music again.

### 9.3 Metrics and thresholds

Per-stage timestamps in every build (last word, VAD end, speech_end, final, EOT, capture stop, decision, confirm start/end, yes final, dispatch, verified, first audio byte), reported p50/p90/p99 per tier and device; flow latency and command-to-speech latency reported separately. Thresholds (T3 gate-split runs) change only by a recorded decision in `release/thresholds.md`.

| Metric | Threshold |
|---|---|
| False success; wrong action (recipient, number, time, app, negated, unlicensed, payment, destructive); SOS false triggers | 0 |
| Decision-and-dispatch success per shipped feature | ≥ 95% (N ≥ 40 per feature and device) |
| Unneeded ask; speaker cut off mid-command; no speech captured after READY | ≤ 5%; ≤ 2%; ≤ 2% |
| Dead air (capture stop → next audible output; EOT waits excluded) | p90 ≤ 1.5 s, max ≤ 3.0 s |
| End of speech → first reply audio: rule path; labeller path | p50 ≤ 1.3 s, p90 ≤ 1.8 s; p50 ≤ 1.9 s, p90 ≤ 2.6 s |
| Capture stop → LISTEN_END; yes final → dispatch | p90 ≤ 0.3 s; p50 ≤ 0.3 s |
| False wake in room noise; `unknown_state` per (model, flow) | ≤ 0.1 per hour; ≤ 5% |
| Labeller on sealed set | ≥ tool planner (same scorer); VERBATIM exactness 100% |
| Sarvam calls per command excl. agent; agent calls | median ≤ 1, p99 ≤ 2; ≤ 4 per milestone |
| Privacy | logcheck clean; PRIV-1 green; 0 content strings |

**Progress-cue rule:** LISTEN_END at capture stop; if no reply audio 1.5 s later, a THINKING earcon, repeated every 1.5 s up to the 15 s cap.

## 10. Reuse and delete

Paths under `app/src/main/java/app/maya/agent/` unless stated.

| Reuse (port) | Salvage behind new interfaces | Delete |
|---|---|---|
| `sarvam/SarvamClient.kt`, `SarvamEndpoint.kt`; `voice/StreamingStt.kt` (manual endpointing, keyterms first), `voice/StreamingTts.kt` (+ timeout), `SileroVad.kt` | `MessageFrames.kt` → span-emitting `MessageFrameRules`; `QuickIntents.kt`, `ReminderCommand.kt`, `DirectCommands.kt` → label-only rules | `core/Planner.kt` system prompt and validators (`isValidMessageText`, `textCameFrom`, `isLiteralIndirectFragment`, `isPaymentRequest`, `isBarePayWithMedia`) |
| `voice/WakeWordDetector.kt`, `assets/onnx/*`, `tools/wakeword/*`; AudioIO helpers (`analyzeAndNormalizePcm16`, `applySoftwareAgcChunk`, `wrapWav`, `buildTonePcm`), split under 1,000 lines | `ContactMatcher` index → `:core:resolve`; `DeepLinks.kt` (`EQUIVALENT_PACKAGES`, alias, RFC 3986) → resolver + `launch_link` | `MayaService.runTurn` if-chain and the extension-file god-service with shared mutable fields; `core/AgentLoop.kt` as fallback (hardening kept as reference) |
| `service/CallActions.kt`, `MessageListener.kt`, `MessageStore.kt`, reminder scheduler/receiver/boot, `SecretStore`, `UnlockActivity`, `AssistTriggerActivity` (listens only) | TaskRunner milestones, `isPaymentSheet`, `dismissBlockers`, `ChoiceResolver`, ride/metro regexes → FlowRunner and model data (Kotlin flows not ported) | Playbooks; always-on `MayaInterrupt` session; `RawLog.kt` and all content logging; tree renumbering, `ActionExecutor.walk`, active-window-only capture, all `Thread.sleep` |
| `OverlayController` visuals (fixed); `ActionExecutor.kt` gesture tap (single implementation); `debug/DebugCommandReceiver.kt` | Conversation cancel words, edit grammar, budget, epochs → `:core:dialogue`; `sendWhatsApp` → `send_prefilled` (fail-closed); PlanCache templating; `PersonalFacts` | Version-keyed PlanCache; memory skills/notes/summaries; fingerprint replay; risk-scoring gate; default vision path |
| All of `testing/`, `tools/device-tests/`, `research/evals/` | `app-model-schema.md` grammar, loader, redaction; `a11y-study/tools/a11y.py` | "starts with play" success rule, hardcoded YouTube package, Location Settings abort, unconditional "Turn on" taps |

**Assistant role** services are kept as trigger shims (post a trigger to the orchestrator; the recognition service errors to all clients); if the role is dropped (§13) they are deleted. Trusted-contact auto-send from any branch is not adopted (SAFE-1).

## 11. Build plan

**Packet rules.** A packet owns its listed paths and edits nothing else; ownership is disjoint. Contract changes go to K0.1 and build changes to K0.2 as additive amendments (fields with defaults, new registry rows). `core/<m>/<sub>/` means `core/<m>/src/main/kotlin/app/maya/<m>/<sub>/` with tests in the matching `src/test`; `platform/` likewise. Tests first, from this document and K0.4 scenarios; code only against contracts, registries and K0.5 fakes. No real accounts, numbers, contacts, places or bookings; real-app device steps are human-run with approval; raw captures are read locally from the dataset linked at the top and never committed (PRIV-7); Sarvam live calls are serial under `--budget`, replay by default. No content logging, version labels, files over 1,000 lines or new dependencies. Items needing data from a pending human packet are `blocked:<packet>` and not red. **Done** = all non-blocked acceptance green in CI plus K0.2 lints.

```
L0  K0.1 (serial, first) → K0.2, K0.3a, K0.4, K0.5, K0.6;  K0.0 probe app → probes (human);  K0.3c custodian;  K0.7, K0.8 exports;  PR-12 after U6+U7
L1  pure core, parallel (K0.1, K0.5; fixture tests need K0.3c; experiment rows K0.7; router/EOT K0.8)
L2  platform, parallel (K0.1 + cited probes)      L3  models and stubs (SCR1–5, SCR7, K0.3c, FX1, probes)      L4  integration (L1–L3)      L5  gates
```

### 11.1 L0: foundation

| Packet | Owns | Scope and outputs | Acceptance |
|---|---|---|---|
| K0.0 Probe app | `tools/probe-app/` | Debug APK: a11y service, snapshot dumper (fixture format: all windows incl. IME, actions, `visibleToUser`, `showingHintText`, window types), input runner, intent firer, probe IME, audio timing, FGS tester | API 30/33 emulators; dump round-trips via `fixture.py` with those fields populated; no text in logcat |
| K0.1 Contracts | `core/contracts/`, `policy/intents.json`, `phrases/ids.json`, `telemetry/events.json`, `build-logic/codegen/` | All contract types and ports; closed IntentId/Slot lists; codegen (IntentId, Slot, SettingsPage); JSON helper; seeded registries; append-only check | Compiles; no Android imports; KDoc cites sections; Span/Rect tests; `canonical()` goldens |
| K0.2 Build and guards | Gradle files, `build-logic/` (not codegen), `tools/lint/` | Module graph; dependency allowlist; size test; ARCH-6/7; PRIV-1 harness; logcheck; PII scan; speaker-literal lint; CI | Each guard fails on a planted violation; `+919000000001` passes, `+919812345678` fails |
| K0.3a Converter | `tools/fixtures/` (not `label/`) | `fixture.py` (§5.1 normalisation, hint-as-text → `hint`, `contentHash`, PRIV-4 redaction incl. addresses), `lint_selectors.py`, `synthetic_words.txt` | Planted PII, PIN and "Door No" tokenised; exit 1 on leftovers; pairs stay token-matchable; normalisation goldens (NBSP, U+2011, U+200B, tag chars); hint text never left in `text` |
| K0.3c Custodian (human) | `core/testkit/src/main/resources/fixtures/` (not `sequences/`), `docs/fixtures/LOG.md` | §9.1 minimum set; PR-15 recaptures; serves L3 requests | PII clean (incl. addresses); every fixture labelled by FX1; second-person sign-off |
| K0.4 Scenarios | `testing/scenarios/decision/rows/`, `testing/e2e/scenarios/rebuild/common/` | Decision rows `{id, feature, utterance, lang, dialogueBefore, expect}`, e2e rows `{id, feature, steps, expectDeviceState, invariants}` for every known failure; SOS per phrase; TextAns and mixed yes/no; held-out gate set | Schema validator; PII scan; each row cites source and `feature` |
| K0.5 Test kit | `core/testkit/src/main/kotlin/`, `fixtures/sequences/README.md`, `testing/e2e/fixtures/contacts.json` | Fakes for every port (Telemetry asserts no content); synthetic contacts with tie, misspelling, not-found, multiword, no-WhatsApp, number-only cases | Self-tests; sample sequence replay |
| K0.6 Capability data | `policy/{capabilities,settings_pages,sensitive_packages}.json`, `release/capabilities.json`, `tools/release/` | §4.5 rows; all-unshipped skeleton; `merge_evidence.py` | Schema test; one row per IntentId; unknown ids fail |
| K0.7 Experiments (human) | `testing/scenarios/decision/experiments/` | Grounding harmful/good rows, 129 message rows, 21 refusal rows, span rows; synthetic names | PII scan; counts match source |
| K0.8 Research artifacts (human) | `core/understand/src/main/resources/{router,eot}/`, `tools/{router,eot}/` | Router and EOT weights in a documented flat JVM format; reference predictions; replay transcripts/timestamps (no audio); draft router map | Formats documented; no audio or names |

### 11.2 L1: pure core

| Packet | Owns | Acceptance |
|---|---|---|
| X1 Text | `core/text/` | Goldens "Jaya-க்கு", "அம்மாவுக்கு", "विक्रम", "ara mani", "six thirty"; offsets round-trip; template normaliser |
| U1–U4 Rules | `core/understand/rules/{time,comm,device,control}/` | Time: "alarm vai" → Missing, "good night" → none, "alarm vendam" negated, cancel/dismiss by ringing state. Comm: ≥ 119/129 message rows (`blocked:K0.7`), "call me after 6" yields no number, "saapadu ready" span. Device: "awaaz kam karo", PAGE values, reads never send. Control: "don't call Amma" negated, bare "help" → SOS, noise floor, `ml-IN` Tamil accepted |
| U5 Router | `core/understand/router/`, `policy/router_intent_map.json` | Zero diff vs reference (`blocked:K0.8`); never-local rules; unmapped abstain; shadow counter |
| U6 Labeller and scorer | `core/understand/labeller/`, `research/evals/label_{score,eval}.py`, `testing/scenarios/decision/corpus/`, `testing/sarvam-mock/cassettes/label/`, mock markers | Parses Labels/Answer/Unsupported; one BAD_JSON retry; byte-stable prefix; adapter mode; scorer reproduces the tool planner's dev-set pass count within documented differences; PR-12 harness runs |
| U7 Spans; U8 Cascade | `core/understand/{spans,cascade}/` | SPAN-1..7 property tests; aligner goldens; tier order incl. PlanCache; tier 1 labels only; thresholds; zero model calls on rule rows |
| RES1–3 Resolver | `core/resolve/{contacts,apps,misc}/` | Tie → Ambiguous; aliases; misspellings; denylist; header BLANK/MATCH/MISMATCH; Morphe equivalents; disabled package skipped; Zomato → NotInstalled; AM/PM words; "veetla" → SavedHome; "here" sets `needsGps` |
| POL1–3 Policy | `core/policy/{registry,grounding,engine}/` | Unlisted → REFUSE; unshipped → NOT_SHIPPED; slot groups; 21/21 refusals with money-in-message allowed and ≥ 25/29 harmful blocked, 0 good blocked (`blocked:K0.7`); GR-1..8; §3.5 precedence row by row; CALL_END confirm only on speaker; defaults in readBack/card; offline before open |
| DLG; EOT | `core/dialogue/`, `core/understand/eot/` | DLG-1..8; §6.3 grammar with mixed-pair tests; "Send" = YES; Edit; cursor resume/restart. EOT replay median ≤ 1.0 s, 0/13 hesitation cuts (`blocked:K0.8`); Complete/Resumed; caps; 15 s line |
| SCR1 Selector grammar | `core/screen/selector/` | Schema grammar plus `pkg:`, `window:`, `nth:`/`last`, `within:`, geometry predicates, quoted ids; parent/child collapse; 64-hop cap; `findUnique` after collapse; duplicate-id/desc, cross-package id and hint-literal lint findings on planted fixtures |
| SCR2–3 States, parsers | `core/screen/{state,parse}/` | Fixture state ids; `allOf`/`anyOf`/`noneOf`; marker variants; overlay flags reported with the exclusive state; trap guards; §5.5 in list order (keyguard via a fake `KeyguardManager` over a tree with `notification_panel`; permissions page ≠ `permission_dialog`); foreign permission dialog never answered; fingerprint stable under text; parser goldens on redacted, normalised strings (YouTube row forms, Maps mode tabs incl. hours, Tasks chips, Rapido fare/field) |
| SCR7 Snapshot helpers | `core/screen/snapshot/` | `showingHintText` emptiness, text normalisation, occlusion from z-order and bounds, min on-screen area and insets, zero-bounds ancestor rule, overlay evaluator; goldens from redacted fixtures |
| SCR4 Models | `core/appmodels/src/main/kotlin/`, `src/test/kotlin/loader/` | Loader rules; removed fields rejected; `unverifiedVariants` fail; new fields (`overlays`, `pii`, `allowedHandoffPackages`, `gestureOnly`, marker variants, `row`/`fields`, `enter_digits`, `tapMode`) validated; errors `<modelId>: <field>: <reason>`; `modelHash` equal on JVM and device; generated registry |
| SCR5 FlowRunner; SCR6 Agent | `core/flow/{runner,agent}/` | On sequences: trap, hazard block, confirm deny, milestone/postcondition fail, FR-16 incl. field clearing, NeedsInput resume/restart, cancel → Stopped; hazard on the chain-resolved node and subtree (safe selector over a row with `switch_widget` → blocked); gesture point inside a `blocked` node's bounds in another window → blocked; `tapMode`; await of the expected change (an unchanged media button label is not accepted); FR-13a. Agent: strict grammar, budget, repeat/ping-pong stops, hazard feedback once, no `type`, predicate-only done, Cancel-only in `alert_dialog`, never in foreign send-capable apps |
| V1a–d Phrases | `core/speech/src/main/kotlin/`; `resources/phrases/{ta,en,hi}.json` | Every id in every Lang (gate blocker, not merge blocker); typed args; Tamil `tts` in Tamil script; native review recorded |
| MEM1–2 Memory; TEL | `core/memory/{plancache,prefs}/`, `core/telemetry/` | Template keys; verified-only; re-span miss; delete on failure; nothing personal stored; 20×60 facts; ask-once prefs updated only from orchestrator; generated events; PRIV-1; counts-only export |
| O1 Orchestrator; O2 ConfirmFlow | `core/orchestrator/{turn,router,confirm}/` | ARCH-1/2/4/5; every decision row yields expected decisions and executor calls; early Understand cancelled on Resumed with no side effect; progress-cue on FakeClock; card before prompt → handOff → YES_NO; second ask only for SOS; card hidden at turn end |

### 11.3 L2: platform

| Packet | Owns | Acceptance (probes) |
|---|---|---|
| PS1 Sarvam | `platform/sarvam/` | Cassettes; cancel → CANCELLED; 429 → RATE_LIMIT with backoff; no content logged |
| PA1–PA2 Audio | `platform/audio/{session,io}/` | AUD-1..5, 7, 9 on emulator telephony (API 30 and 31+); VOIP_CALL; RINGING_COMMAND; Listener emits Eot events; REST fallback; 15 s cap (PR-6, PR-8) |
| PA3 Speaker; PA4 Wake, session, FGS | `platform/audio/speak/` (sole home of cloned-voice playback), `platform/audio/{wake,fgs,mediasession}/` | Cache key; first-byte fallback; 22050/24000 Hz; clone fallback; Tamil with `ta-IN`. SAFE-13; wake-lock timeout; ≤ 0.1/h offline; FGS only from foreground; turn-scoped MediaSession (PR-8, PR-14) |
| PX1–PX5 Screen | `platform/screen/{reader,act,input,ime,help}/` | All-window snapshots; SCR7 helpers applied before any consumer; event-driven waits; freshness and wrong-tab retry; masking with `pii:` selectors (PR-1). Tap chain order and descendant rule of §5.1, ACTION_CLICK on clickable=false ListView rows, row sub-rect gesture; STALE_NODE (PR-11). `a11y_ime` on API 33 into a non-editable stub; `set_text` on 30; paste only opted in, clip cleared (PR-2). IME restores the user's IME always. Overlay numbers in ta/en/hi with hazard check |
| PN1–PN2 Call, SMS | `platform/noui/{call,sms}/` | OFFHOOK ≤ 5 s on emulator; non-GR-3 number never reaches `placeCall`; SIM handle; SAFE-18; per-SIM SMS with sent intents; no SEND_SMS → composer or NOT_SHIPPED (PR-6) |
| PN3 WhatsApp | `platform/flowexec/whatsapp/` | Full A3 on stub with twin chooser and open_with resolver (never toggles `button_always`); no chooser seen → account UNKNOWN → ask; scoped send only (Meta AI `send` never tapped); BLANK header → no send; invalid-number line + SMS offer; pending status awaited, per-row status sets; `entry` empty after failure (PR-4) |
| PN4–PN7 | `platform/noui/{notify,clock,media,apps}/`, `platform/flowexec/clock/` | MessagingStyle main/clone (`sbn.user`)/group, RemoteInput (PR-9); always `setPackage`, `<queries>`, verification rules, cancel via model + confirm, null-package rule (PR-3); key-event fallback, torch busy line; foreground verify, settings pages land (PR-10) |
| PN8 SOS; PN9 Stores | `platform/noui/sos/`, `platform/store/` | §8 (SOS) on emulator; no emergency auto-dial; location timeout → SMS without; 25 s heuristic (PR-14). WhatsApp raw-contact flag; launchable list; atomic writes |
| PF0 FlowExecutor | `platform/flowexec/{core,incall,sms}/` | `launch_link` + FlowRunner on stubs; NeedsInput with cursor; in-call legs on verified variants only; composer only when shipped |

### 11.4 L3: models and stubs

Each model packet owns `core/appmodels/src/main/resources/apps/<id>.json`, `core/appmodels/src/test/kotlin/models/<id>/` and `fixtures/sequences/<id>_*.json`; fixtures are requested from K0.3c. **Done:** fixtures on D1 (and D2 with ≥ 1 non-partial per state for Tier B), each labelled by FX1, uncaptured states listed in `unverifiedVariants` (§5.7), `pii:` selectors declared, lint passes, sequences replay, hazards reviewed against the study list with reviewer sign-off, stub scenarios pass at T1. Packets: **AM1** `whatsapp`; **AM2–3** `youtube`, `youtube_music`; **AM4** `google_maps`; **AM5** `clock`; **AM6** `google_tasks`; **AM7** `settings`; **AM8** `shade_phone` (incallui `blocked:PR-6`); **AM9** `rapido` (C1 defined, unshipped); **AM10** `core/screen/src/main/resources/system_states.json` (ordered list, §5.5); **AM11** `sms_composer` (`blocked:PR-13`); **AM12** `swiggy` and **AM13** `instagram` (Tier C, unshipped; `blocked:PR-15` for cart, stepper and sent-state fixtures). **FX1** fixture labeller, `tools/fixtures/label/` (JVM CLI over `:core:screen` and the models): writes each fixture's classified `state`, reports name/state mismatches, dedupes by `contentHash`, rejects foreign-package dumps; acceptance: a planted mislabelled, duplicate and SystemUI dump are each caught. **ST0** `tools/stubs/` fidelity tool (fails on a planted divergence); **ST1–ST9** `testing/stub-apps/<app>/` for whatsapp, youtube, youtube_music, maps, rapido, `systemdialogs`, sms, swiggy, instagram (diff empty or `stubOnly`; event providers record judged outcomes).

### 11.5 L4: integration and L5: gates

| Packet | Owns | Acceptance |
|---|---|---|
| I1 App wiring | `app/src/main/` except overlay, onboarding, settings | Thin `MayaService` (ARCH-3); a11y XML; permissions and FGS types; `<queries>` (launcher, https/geo/navigation/market, DIAL, SENDTO smsto, WEB_SEARCH, all AlarmClock actions, every modelled package incl. Morphe and both clocks); assistant shims; `isAccessibilityTool`; T1 smoke; launchable list finds every stub; triple-tap listens or opens "turn on Maya"; resource hashes match JVM; probe UID re-confirmations |
| I2 Overlay | `app/src/main/kotlin/app/maya/ui/overlay/` | Implements `OverlayPort`; PRIV-5 per API; never covers system dialogs or Send/Cancel; no truncation; pill follows AudioSession |
| I3 Onboarding/settings | `app/.../ui/{onboarding,settings}/` (sole home of cloned-voice settings) | All §6.4 steps on API 30/33; live status; counts-only Share logs; Redacted default; SAFE-14 scenario |
| I4, I5 E2E packs | `testing/e2e/scenarios/rebuild/{tierA,tierB}/` | A1–A10 and B1–B9 × {ta, Tanglish, en, hi} × {happy, negated, ambiguous, missing slot, offline, denied grant}, plus all reported field regressions; green at T1 |
| I6 Device runner | `tools/device-tests/rebuild/`, `testing/voice/corpus/` (code only) | Gate-clip runs on D1/D2; §9.3 table computed automatically; Leg 1–3 evidence written |
| I7 Debug set | `app/src/debug/` | Dump receiver, corpus mode, `ContentLog`, `debugDryRun`; none exist in the release APK |
| GA, GB Gates | `release/evidence/` | §2.2 Legs per feature on D1/D2; merge sets `shipped:true` per green row; only GX-1/GX-2 apply |
| GC Tier C | — | Swiggy and Instagram: AM12/AM13 then PR-15 recaptures and gates. Blocked on new studies: Rapido post-book, Chennai One, WhatsApp media |

## 12. Required probes

Human-operated on D1 and D2 with the K0.0 probe app (after "Allow restricted settings" on 13+); results in `docs/probes/PR-n.md` (question, device/API, steps, structure-only observations, decision). PR-12 is offline. Package-dependent results (in-call capture, `<queries>`, FGS exemptions, chooser) are re-confirmed with debug Maya in I1.

| Probe | Question and method | Decides |
|---|---|---|
| PR-1 | Maya `getWindows()` vs uiautomator on WhatsApp popups/keyboard/attach sheet, reaction pill, voice-lock overlay, YouTube overlays, Play dialog, twin choosers, clipboard preview; ACTION_CLICK on clickable=false ListView rows | Modellable states, window filters, chooser variants, tap chain popup rule |
| PR-1b | Does the bound service see text on Litho (YT Music result/shelf rows) and Lynx (Swiggy cart) views? Morphe background-play dialog and an ad break captured | YTM `play` ladder; Swiggy cart path; lifts YouTube `unverifiedVariants` |
| PR-2 | Input strategies per field and API (every field listed in §5.4, incl. `set_text` on API 31), incl. clipboard history per keyboard | `inputs.strategies`; B7 typed path; onboarding 12/12a |
| PR-3 | AlarmClock intents with `setPackage` on both clocks; DISMISS/SNOOZE on ringing, near, far, repeating, duplicate alarms; with/without `<queries>` | `noui.clock`; null-package rule; UI-path needs |
| PR-4 | WhatsApp send link twinned/untwinned (20 launches each): chooser rows, account identity, invalid-number dialog, raw-contact type | Chooser handling; `whatsappAccount`; `hasWhatsApp` |
| PR-6 | Calls (live only with approval): listeners on emulator; in-call VOICE_RECOGNITION with overlay; notification actions; incallui captures; speaker readback; OFFHOOK latency; WhatsApp call mode signal; with/without assistant role | A2 path; AUD-2, AUD-6; incallui variants; else GX-1 |
| PR-7, PR-11 | YouTube, YT Music, Maps route-preview and `geo:` links on Morphe and stock, location off; Instagram `ig.me/m/` / `instagram://` direct-thread link (header match still runs); Rapido fare row ancestor click vs gesture, without booking | B1–B3 entry; C3 entry; `pick_row` tap strategy |
| PR-8 | Lease-to-PCM time on HFP/LE; pre-roll 0/110/220 ms; VOICE_COMMUNICATION vs MEDIA confirm audibility; headset button with turn session | AUD constants; `scoWaitMs`; AUD-4 amendment |
| PR-5, PR-9 | `requestDismissKeyguard` per lock type and listener reads while locked; notification shapes on test accounts (WhatsApp main/clone/group, SMS, RemoteInput) | LOCKED path; notification parsing |
| PR-10 | Each settings intent's landing activity and title; restricted-settings and OEM battery wording | `noui.settings`; onboarding 1a and 6 |
| PR-12 | Span labeller vs tool planner + aligner on the sealed set, one scorer, per category with Wilson intervals | Labeller mode per category |
| PR-13 | SMS composer (D1 stock, D2 Google Messages) via `smsto:` up to send; one approved live send for the bubble | `sms_composer`; lifts GX-2 |
| PR-14 | Wake survival after 1 h screen-off, calls, kill, reboot; refused FGS starts; OEM intents; SOS location FGS from screen-off | §6.4 services; onboarding 6; background location need |
| PR-15 | Service-side recapture with the K0.0 dumper (all windows, IME, actions): Maps route-preview landing (Location on/off), pickers with IME; Rapido IME open, fares scrolled; Swiggy stepper, spotlight with underlying window, cart, customization sheet; Instagram reel-sent, share-groupsearch, reply-sent; Clock running timer and stopwatch, ringing timer and alarm; Tasks deadline picker, IME-open add panel; shade notification with actions, in-call UI | Non-partial Tier B/C coverage; removes entries from `unverifiedVariants` |

## 13. Open decisions

Each item below records the current default and repo state until the team decides otherwise.

1. **Coroutines:** no; single turn actor with `CancelToken` (interfaces map 1:1 to `suspend`).
2. **SEND_SMS on Play:** `smsto:` + composer model on Play, `SmsManager` on sideloaded builds (GX-2).
3. **SOS silence:** silence after two asks counts as no.
4. **Languages and Telugu:** legacy `ReplyLanguage.kt` ships 11 reply languages (`ta-IN`, `en-IN`, `hi-IN`, `te-IN`, `kn-IN`, `ml-IN`, `bn-IN`, `mr-IN`, `gu-IN`, `pa-IN`, `od-IN`) and enables all 11 in `DEFAULT_AUTO_LANGUAGES`.
   `:core:contracts` `Lang` stays `TA`, `EN`, `HI` for now because `:core:speech` phrase tables, `:core:understand` rule checks, and `:platform:audio` voice mappings only cover those three languages.
   Expand `Lang` in one change once phrase tables and TTS mappings exist for the other eight languages.
5. **Live calls/messages** between team test SIMs and WhatsApp test accounts (PR-6, PR-13, Leg 3): without approval, A2 stays under GX-1 and other Leg 3 features stay unshipped.
6. **Maya IME:** opt-in if PR-2 needs it, else typed Rapido stays Tier C on API 30-32.
7. **Google Tasks:** UI model, not OAuth.
8. **Dialer role:** not requested.
9. **Turn-by-turn (C7):** ETA only.
10. **Female Tamil voice:** `gokul_ta_narration` until a reviewed female voice passes.
11. **Planning on partials:** off unless a new EOT model shows plan equality >= 50% at <= 25% extra calls.
12. **Router:** shadow mode; enable per intent at 0.8 after >= 98.5% agreement.
13. **Calibrated yes/no:** grammar unless <= 1% Tanglish error.
14. **Voice barge-in:** volume-down and headset always work; voice "stop" stays flagged until AEC is measured.
15. **Thresholds:** §9.3, changed only in `release/thresholds.md`.
16. **Corpus governance:** two named custodians, encrypted team storage, deletion on withdrawal.
17. **D3 as hard gate:** recommended, not required.
18. **Assistant role:** keep as trigger shims; onboarding 7b optional.
19. **Dialled-number readback** (`READ_CALL_LOG`, sideloaded): no; A1 uses trace plus OFFHOOK.
20. **Rebuild bridge:** `AndroidRebuildBridge` runs behind `BuildConfig.DEBUG` and routes the 5 offline intents (`OPEN_APP`, `ALARM_SET`, `TIMER_SET`, `SETTINGS_PAGE`, `TORCH`) directly to `:platform:noui` (`NoUiLegs`).
    `:platform:screen` and `:platform:flowexec` stay unwired in `AndroidRebuildBridge` until verified screen fixtures exist.
21. **Selector linting and fixtures:** `core/testkit/src/main/resources/fixtures/` currently holds only `sequences/README.md` and no captured screen fixtures.
    Running `uv run python tools/fixtures/lint_selectors.py --models core/appmodels/src/main/resources/apps --fixtures core/testkit/src/main/resources/fixtures` reports 54 schema and selector errors across the 12 draft JSON models (unsupported step ops such as `verify`, `settle`, `launch_link`, `pick_row`, `enter_digits`; unsupported selector atoms `within`, `pkg`, `last`; an invalid regex group `?<d` in `google_maps.json`; and string predicates in `instagram.json`).
    Do not gate CI on `lint_selectors.py` against `core/appmodels/src/main/resources/apps` until the draft models and linter grammar are reconciled and redacted live fixtures are added.
