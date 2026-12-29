# Fix plan (2026-12-30)

This plan replaces the removed `PLAN.md` and `REQUIREMENTS.md` documents with one grounded list built from live OnePlus 7T (`c94f6691`) raw logs (`23:19-00:14`, 1,624 lines, 60 WAV clips) and a full audit of the repository at `246bccc`.

## What is already complete

- Multi-module rebuild core exists and passes unit tests: `:core:contracts`, `:core:text`, `:core:telemetry`, `:core:understand` (rules, spans, cascade, labeller, eot), `:core:resolve`, `:core:policy`, `:core:dialogue`, `:core:screen`, `:core:appmodels` (12 draft JSON models), `:core:flow`, `:core:speech`, `:core:memory`, `:core:orchestrator`, `:core:testkit`, and `:tools:probe-app`.
- Commit `86f8f49` merged cleanly (`d02dd72`) and added `:platform:{noui,screen,flowexec}` plus `app/src/main/java/app/maya/agent/rebuild/AndroidRebuildBridge.kt` behind `BuildConfig.DEBUG` for 5 offline intents (`OPEN_APP`, `ALARM_SET`, `TIMER_SET`, `SETTINGS_PAGE`, `TORCH`).
- Commit `8448d99` shipped optional user-entered cloned voice IDs (`SecretStore`, Settings UI, `/voices/clone/stream`, Bulbul fallback, `clone_v2|$speaker` cache isolation).
- Commit `39d30c0` enabled all 11 supported reply languages in `ReplyLanguage.DEFAULT_AUTO_LANGUAGES`.
- `a11y-study/nammayatri/REQUIREMENTS.md` finished `NY-0` post-login captures (5 probe booleans true).
- Commit `246bccc` fixed 5 demo bugs caught in tonight's raw logs: `Action.parse()` inline action leakage and XML artifacts, Chennai One `"To Pay : ₹24"` / `"Payment Options"` payment sheet detection, uninstalled `"Blinkit"` and `"Koyambedu"` in `STT_KEYTERMS`, read-only `Action.Type` blocking on non-search fields, `RideFlow` fallback guidance, and `PlanCache` non-navigation guard.
- Dead/superseded files removed in `afb2613` (`PLAN.md`, `REQUIREMENTS.md`, `docs/wave0-probe.md`, `.freebuff/`).
- Code comments banned repo-wide and enforced by `tools/lint/comments_guard.py` inside `tools/lint/run_lint.py` and CI.

## Where previous planning went wrong

1. Two disconnected pipelines developed in parallel: `:core:*` and `:platform:*` were built under `docs/base-design.md`, while `AndroidRebuildBridge` ignores `platform/{noui,screen,flowexec}` and wraps legacy `MayaService` helpers instead.
   Release builds and every real demo workflow (11-language voice, WhatsApp polls, Rapido, Google Tasks, Chennai One, Bluetooth SCO) still run 100% on legacy `app/src/main/java/app/maya/agent/`.
2. `docs/base-design.md` assumed 3 languages (`TA`, `EN`, `HI`) and excluded Telugu, while the shipping app already exposes 11 languages in `ReplyLanguage.kt` and targets a 5-language demo (`docs/trip-demo-story.md`).
3. `core/appmodels/src/main/resources/apps/` landed 12 draft JSON models with zero real screen fixtures in `core/testkit/src/main/resources/fixtures/`, so `PriorityModelsTest` checks JSON parsing rather than live UI anchors.
4. `PLAN.md` targeted `app/.../core/apps/` and `app/.../assets/apps/` (never created) and capped legacy files at 1,000 lines, while `AgentLoop.kt` (1,308), `Planner.kt` (1,184), `MayaPlannerRunner.kt` (1,193), and `MainActivity.kt` (2,402) grew past 1,000 lines and were allowlisted in `43088a7`.
5. `STT_KEYTERMS` included uninstalled app names (`"Blinkit"`) and location words (`"Koyambedu"`), causing Sarvam STT to hallucinate them on clipped Tamil audio in 4 separate live turns and poison `plan_cache.json`.
6. `README.md` misrepresented shipped behavior (claiming a default custom cloned voice ID and `v0.3.5` while `app/build.gradle.kts` is still `0.3.4`), and `VISION.md` claimed metadata-only logging while `RawLog.kt` records raw text and 60 WAV clips.
7. `NAMMA_YATRI_PLAN.md` stated post-login screens were missing even though the same commit (`e74e7f9`) added full post-login captures to `a11y-study/nammayatri/REQUIREMENTS.md`.

## Prioritized fix plan

### Phase 1: Verify tonight's demo fixes live on OnePlus 7T (`c94f6691`)

1. Run the 4 scenes that failed tonight on the freshly installed debug APK (with `plan_cache.json` cleared):
   - Scene 1 (Tamil): Google Tasks packing list read-only (verify zero taps/edits on `#edit_title` and no hallucinated `"subtask Towel"`).
   - Scene 2 (Tamil): WhatsApp `munnar porom` group poll (verify clean question and `Yes`/`No` options, stopping before Send poll).
   - Scene 5 (Tamil): Rapido fare check `CMBT Metro` to `Chennai Central` with `only_fares: true`.
   - Scene 9 (Malayalam): Chennai One metro ticket `Koyambedu` to `Chennai Central` (verify handover on `scn_paymentpagescreen` showing `"To Pay : ₹24"`).
2. Capture `files/maya_raw.log` before and after each run and verify `"Blinkit"` / `"Koyambedu"` hallucinations are gone.
3. Run Scenes 3 (Hindi repeating reminder), 4 (Telugu train 40161), 6 (Kannada car drop), 7 (Kannada Maps ETA), and 8 (car song) and record exact pass/fail receipts.

### Phase 2: Audio, BT SCO, and STT reliability (from tonight's WAVs)

1. Build `STT_KEYTERMS` dynamically from installed launcher apps instead of hardcoding third-party names, and allow active trip/group names (`Munnar`, `munnar porom`) from local contacts/recent chats so `"Munnar"` stops turning into `"3"`.
2. Fix Bluetooth SCO fallback clipping (`AudioIO.kt`): tonight's log hit `scoWaitMs=1200` fallbacks (`23:46:41`, `23:53:13`) that dropped the start of `"Naga call pannu"`, plus one premature `NoSpeech` (`23:46:17`, `byFlag=true`, `elapsedMs=796`).
3. Harden `CallControl.kt:18` and `AudioIO.kt` so `MODE_IN_COMMUNICATION` set by Maya's own BT SCO is never confused with an active phone call (`RC8`).
4. Add unit coverage for `SarvamException` on followup STT (`23:53:26`) and `tts_stream IOException` fallback (`23:45:42`).
5. Add missing `<queries>` entries in `app/src/main/AndroidManifest.xml` for `DISMISS_ALARM`, `SNOOZE_ALARM`, and `DISMISS_TIMER` (carried over from removed `docs/wave0-probe.md`).

### Phase 3: Legacy safety, privacy, and lint cleanup

1. Fix pre-existing `PRIV-6 pii_number` failures in `testing/stub-apps/core/src/test/java/app/maya/stubs/core/LinksTest.kt` (lines 51-55) so `python3 -I tools/lint/run_lint.py` exits `0`.
2. Redact real contact/place names remaining in `app/src/test/java/app/maya/agent/core/PlannerTest.kt` (`lines 577-578, 1013-1019`) and verify `ISSUES.md` has no real names left.
3. Wrap `MayaPlannerRunner.kt:594-603` screen-summary prompts in `<screen_content>` delimiters with untrusted-data framing (`S13`).
4. Make `DirectCommands.kt:190-200` treat tied contact scores as ambiguous instead of auto-picking `ranked.first()` (`RC5`).
5. Make `MayaContactsAndMemory.kt:338-340` fail closed when the WhatsApp chat header is empty (`S10`).
6. Gate `RawLog.kt` raw transcripts and WAV saving behind a debug toggle (plus optional Settings Export logs button from old `REQUIREMENTS.md` Section 8), and re-enable `AppLogTemplatesTest` in CI for release mode.
7. Add timeout bounds to `WakeWordDetector.kt` `wakeLock.acquire()` calls (`B3`).

### Phase 4: Decide and close the rebuild split

1. Wire `AndroidRebuildBridge` directly to `platform/noui`, `platform/screen`, and `platform/flowexec` instead of legacy `MayaService` helpers, or delete the unused adapter layer until needed.
2. Add redacted screen fixtures for the 12 draft JSON models in `core/testkit/src/main/resources/fixtures/` and run `tools/fixtures/lint_selectors.py` in CI before trusting any compiled flow.
3. Decide whether `core/contracts/Core.kt` `Lang` expands from 3 languages (`TA`, `EN`, `HI`) to match `ReplyLanguage.kt`'s 11 languages, and update `docs/base-design.md` §13 accordingly.
4. Close remaining `CLONED_VOICE_REQUIREMENTS.md` gaps: unsupported-language guard (`R11`), 1,000-char chunking (`R14`), clone pace handling (`I4`), save-time voice ID validation (`Q4`), and clearing old `maya_cue_*` WAVs on voice ID change (`Q9`).
5. Bump `app/build.gradle.kts` `versionName` from `"0.3.4"` to `"0.3.5"` before cutting the next release APK.
6. Update `NAMMA_YATRI_PLAN.md` packets `NY-1..NY-5` to target `:core:appmodels` / `:core:flow` or defer until after Phase 1-3 demo stability.

## Do not flip-flop (git history invariants, 2026-12-30)

Audited across all 20 branches against `vikram-work` (`1346c38`).
Do not undo or reverse these verified rules without a live OnePlus 7T (`c94f6691`) `maya_raw.log` and `dumpsys audio` receipt proving a better outcome:

1. **`playWakeCue()` must run before `audioIO.holdBtMic()` in `MayaSpeech.kt`.**
   This order flipped four times (`f542eb8` -> `2f1b2b5` -> `2169bff` -> `d7b0dfc`).
   Calling `holdBtMic()` first switches OxygenOS 12 into `MODE_IN_COMMUNICATION` before the wake chime plays, which hijacks Bluetooth routing and clips audio.
2. **`AudioIO.disableBtMic()` must reset `am.mode = MODE_NORMAL` before `am.clearCommunicationDevice()` on API 31+ (`1346c38`).**
   Calling `clearCommunicationDevice()` while `MODE_IN_COMMUNICATION` is active left `preferredCommunicationDevice = bt_sco` stuck on OnePlus Nord Buds 3 Pro for 6 seconds, muting `USAGE_MEDIA` TTS replies even though `tts_play` reported `ok=true`.
   With the fix, `bt_sco` clears to `null` in 62 ms.
3. **Wait for `keytermsThread.join(400L)` before constructing `StreamingStt(...)` in `MayaSpeech.kt` (`d7b0dfc`).**
   Static `STT_KEYTERMS` was shrunk to 11 base words in `2169bff`, so passing `sttKeytermsRef.get()` before joining starved streaming STT on turn 1.
   Keep dynamic launcher app labels cached after first load so cold-start turn 1 does not time out at 400 ms.
4. **Do not lower `BT_PRE_ROLL_MS` below `350` or `TONE_BT_PRE_ROLL_MS` below `300` without BT headset testing.**
   `BT_PRE_ROLL_MS` already bounced `320` -> `120` (`a4efc6f`) -> `350` (`2f1b2b5`), and post-mic `btOut` sleep was raised from `80 ms` to `350 ms`.
5. **Do not re-add `Blinkit` or `Koyambedu` to static `STT_KEYTERMS` (`246bccc`).**
   They caused Sarvam STT hallucinations on clipped Tamil audio.
6. **`tools/lint/pii_guard.py` ignores JSON `hash` and `contentHash` fields only (`dcfa8fa`).**
   Do not weaken `redact.py` or `pii_guard.py` globally for fixture hashes.
7. **Old branches have no lost code fixes.**
   All 7 commits on the 6 older `swarm-*` branches are already in `vikram-work` with identical `patch-id`s.
   Only `Vikram` (`3fe333b`) holds unmerged files (`raw_logs/maya_raw1..9.log`), which are intentionally excluded.

## Voice-injected run root causes and permanent fixes (2026-12-30, `c35741a`)

From the 8-clip safe read-only voice-injected run (`extensive_voice_0300.log`, 330 lines, `hi`/`te`/`ta`/`kn`/`ml`/`en` on OnePlus 7T `c94f6691`), `bench_gate.py` passed (`ok=true`, `stuck=0`, `max_steps=0`, `parse_error=0`, `sco_timeout=0`).
Conversation grading was 1 correct, 3 partial, and 4 wrong, with three fixed ~1.2 s latency floors adding ~3.7 s to non-English turns.
Below are the exact code locations, root causes, and permanent fixes.

1. **Empty `steps:[]` discards valid `say` and triggers UI agent (`ext_08`)**
   - Where: `app/src/main/java/app/maya/agent/core/Planner.kt:672-675`, `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt:184-185`.
   - Root cause: When the model returns `{"say":"Today is Wednesday, 30 December 2026.","steps":[]}`, `Planner.parse()` returns `null`.
     `planAndRun()` treats `null` as a planning failure and falls through to `AgentLoop` on the foreground app (`com.android.settings`), which scrolls and replies that the date is not visible on screen.
   - Permanent fix: In `Planner.parse()`, when `steps.isEmpty()`, `missing == null`, `!droppedInvalidAppOpen`, and `say.isNotBlank()`, return `Plan(say, listOf(PlanStep.Say(say)))`.
     Keep `missing` and `droppedInvalidAppOpen` checks first.

2. **`RideFlow` aborts on `point_mismatch` and reads raw `"Item X of 10"` labels (`ext_04`)**
   - Where: `app/src/main/java/app/maya/agent/service/ActionExecutor.kt:605-609`, `app/src/main/java/app/maya/agent/task/RideFlow.kt:85-90,230-233`.
   - Root cause: `ActionExecutor` aborts with `MISMATCH` if an animated or recycled list row shifts at `(px, py)` between capture and tap.
     Separately, `RideFlow.suggestions()` passes `ScreenQuery.bestRows()` output directly into `r.ask(p.whichPlace(names))` without filtering out positional placeholder labels like `"Item 4 of 10"`.
   - Permanent fix: Filter positional labels matching `^Item \d+ of \d+$` out of `RideFlow.suggestions()` and prefer child text aggregation when a row's own label is positional.
     If no human-readable rows remain, re-capture or ask the user to confirm the query text instead of speaking index strings.
     In `ActionExecutor`, retry `point_mismatch` once by re-finding the node by `id` or `label` before aborting, while keeping sensitive and WhatsApp targets fail-closed.

3. **`app_open` silently dropped and wrong `App tip` injected (`ext_07`)**
   - Where: `app/src/main/java/app/maya/agent/core/Planner.kt:1028-1039`.
   - Root cause: `parseStep()` returns `null` for `app_open` whenever `DeepLinks.supports(app, LinkAction.ENTITY)` is `false` (here `com.apnatime`).
     Because the plan also contained a `ui_task` step, `steps` stayed non-empty and the `app_open` drop was silent.
     The UI agent opened on a single blank node of `com.apnatime`, received the `Settings (com.android.settings)` app tip in `llm_req` because the goal text mentioned "Settings", and ran `open settings` to launch Android system Settings.
   - Permanent fix: Never drop `app_open` silently when `DeepLinks.supports(app, ENTITY)` is `false`; downgrade it to `PlanStep.OpenApp(app)` or return a `PlanStep.Ask` when the entity target cannot be resolved.
     Gate `App tip` injection strictly by the foreground `packageName`, not by keyword matching inside the goal string.

4. **Pure time questions emit and cache `open_app deskclock` (`ext_02`)**
   - Where: `app/src/main/java/app/maya/agent/core/Planner.kt:154`, `app/src/main/java/app/maya/agent/core/PlanCache.kt:213`.
   - Root cause: `Planner.SYSTEM_PROMPT` does not state that current time, date, and day questions should be answered with a single `say` step using the `Current time:` field already in the prompt.
     `PlanCache.encode()` refuses to cache `Say` and `AppTask` steps, but caches `OpenApp("com.google.android.deskclock")` when paired with a time `say`.
   - Permanent fix: Add an explicit rule in `Planner.SYSTEM_PROMPT` for time, date, and day queries to emit only `say`.
     Skip caching bare `OpenApp` plans when `plan.say` already answers a time or date question.

5. **1.3 s endpointing floor (`vi_se -> final` = 1275-1434 ms on 8/8 turns)**
   - Where: `app/src/main/java/app/maya/agent/service/MayaService.kt:93`, `app/src/main/java/app/maya/agent/service/MayaSpeech.kt:342,356-360`.
   - Root cause: `StreamingStt` only takes 60-105 ms from `speech_end` to `final`.
     The full ~1.2 s wait comes from `LOCAL_SILENCE_STOP_MS = 1_300L` holding the mic open after speech ends.
   - Permanent fix: Lower `LOCAL_SILENCE_STOP_MS` toward `SHORT_SILENCE_STOP_MS` (850 ms) when the latest transcript does not match `DirectCommands.looksUnfinished(heard)`, keeping `UNFINISHED_SILENCE_STOP_MS = 2_500L` for incomplete clauses.
     Validate on `c94f6691` with real paused speech before changing the default.

6. **1.2 s serial `translate` penalty on `te`/`ta`/`kn`/`ml` turns (1111-1256 ms on 6/6 turns)**
   - Where: `app/src/main/java/app/maya/agent/service/MayaService.kt:633-646`.
   - Root cause: `client.translate(utterance, "auto", "en-IN")` runs synchronously on the main turn path before `ReminderCommand.parse()`, `Planner.isPaymentRequest()`, `QuickIntents.match()`, and `planAndRun()`.
   - Permanent fix: Let `sarvam-105b-conversations` plan directly from the native-script transcript or run `mayura:v1` translation in parallel with contact/memory lookup, reserving serial translation only for English-only fallback checks.

7. **1.2 s blind `PLAN_SETTLE_MS` sleep after app launches (1204-1288 ms on Turns 2, 3, 4, 7)**
   - Where: `app/src/main/java/app/maya/agent/service/MayaService.kt:97`, `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt:427,449,481,509,694,935`, `app/src/main/java/app/maya/agent/service/MayaConfirmAndVoice.kt:101`.
   - Root cause: Those call sites execute `Thread.sleep(PLAN_SETTLE_MS)` unconditionally for 1,200 ms, even when `dryRun` is enabled or the target package is already in the foreground.
   - Permanent fix: Replace blind `Thread.sleep(PLAN_SETTLE_MS)` calls with `waitForPackage(targetPkg, timeoutMs)` polling every 50-100 ms, returning immediately once the foreground package matches, and skip the wait in `dryRun`.

8. **STT final overwrites cleaner partials (`ext_04/05/06`) and cold-start `keyterms=11`**
   - Where: `app/src/main/java/app/maya/agent/voice/StreamingStt.kt:74,77`, `app/src/main/java/app/maya/agent/service/MayaService.kt:344-367`, `app/src/main/java/app/maya/agent/service/MayaSpeech.kt:230-246,294-299`.
   - Root cause: `transcript.final` replaced cleaner partials (`CMBT` -> `CMPT`, `Koyambedu` -> `Coimbatore` in `kn-IN` and `ml-IN`).
     On cold process start, `cachedLauncherLabels` starts `null` and `keytermsThread.join(800L)` times out on turn 1 because `onServiceConnected()` does not pre-warm `readLauncherAppLabels()`.
   - Permanent fix: Call `Thread({ readLauncherAppLabels() }, "maya-keyterms-warm").start()` in `MayaService.onServiceConnected()` after `precachePhrases()`.
     Do not re-add static `"Koyambedu"` or `"Blinkit"` to `STT_KEYTERMS` (invariant 5 above).
     Instead, add a narrow post-STT normalizer for local transit station names only when transit context (`metro`, `auto`, `rapido`, `chennai`) is present and either the final matches a known confusion (`CMPT`) or the partial already matched the station name.
