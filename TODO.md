# TODO

Tracked feature checklist for Maya.
Flip `- [ ]` to `- [x]` only after the step is built and verified.

## App-aware capabilities and missing-app guidance

Plan: `app-capabilities-plan.md` (conversation `3a520926-636b-4dfb-b69d-46f9169989aa`).
Reference doc: [docs/CAPABILITIES.md](docs/CAPABILITIES.md) (keep synced with `AppCapabilities.kt` and `maya-pages`).

- [x] Lock decisions: Option A (registry + planner `missing_app` tool), voice + button card Play Store UX, ride alternatives grouped separately, spoken reply capped at 4 categories.
- [x] Add `app/src/main/java/app/maya/agent/core/AppCapabilities.kt` as the single registry for supported apps, capabilities, categories, Morphe equivalents (reusing `DeepLinks`), Play Store package ids, and built-in actions (excluding payment apps).
- [x] Add unit tests in `app/src/test/java/app/maya/agent/core/AppCapabilitiesTest.kt` for installed vs missing partitioning, Morphe equivalence, ride/metro category resolution, and `market://details?id=...` URI generation.
- [x] Add deterministic capability-list intent matching (`"what can you do"`, `"enna panna mudiyum"`, `"which apps work"`) returning concise Ready now + Unlock highlights.
- [x] Add `PlanStep.MissingApp` / `{"tool":"missing_app",...}` in `Planner.kt` and pass a compact supported-but-missing app list inside `Planner.buildUserPrompt`.
- [x] Add localized missing-app + install-prompt phrases (`en`, `ta`, `hi`, with Mayura fallback via `speakBlocking` for remaining languages).
- [x] Wire `MayaPlannerRunner.kt` and `TaskRunner.kt` so missing apps speak what Maya needs and offer to open the Play Store listing (`market://details?id=<pkg>`) on user confirmation or tap (never auto-install).
- [x] Add a "What Maya can do" section in `MainActivity.kt` grouped into Works without extra apps, Ready now (installed), Unlock by installing (with `Get app` buttons), and Other supported ride apps.
- [x] Maintain `docs/CAPABILITIES.md` and mirror capabilities on `maya-pages`.
- [x] Run unit tests and `tools/lint/run_lint.py` (zero comments, size guard); planner evals still open when live API run is desired.
- [ ] Verify end-to-end on a device: ask `"what can you do"`, ask for a task whose app is missing (e.g. Google Tasks or Swiggy), confirm Play Store opens the right listing, and verify Morphe YouTube/YT Music is never flagged as missing.

## Gemini Live setup prompt

- [x] Draft tightened, language-agnostic Gemini Live setup prompt (APK check, Play Protect pause, Android 13+ trigger-first restricted settings, Accessibility, in-app setup, Default Assistant last).
- [x] Add copy-to-clipboard prompt block inside `#sideload-guide` on `maya-pages` (`243d490`) and fix `box-sizing` inside `<details>` (`ee40e09`), visually verified on desktop and mobile.
- [ ] Test the Gemini Live prompt end-to-end on a real Android phone, including a Tamil/Tanglish UI and at least one non-Pixel skin (Samsung, Xiaomi, OnePlus, or Vivo).
- [ ] Push `gh-pages` branch in `maya-pages` when ready to publish.
- [ ] Optionally mirror a "Copy Gemini setup prompt" button inside Maya's Android setup guide (`SetupGuide.kt` / `MainActivity.kt`).

## Spike: music playback without MCP (`MEDIA_PLAY_FROM_SEARCH`)

No Android device was attached over `adb` during the initial spike, so live behavior is still unverified.
Skip MCP servers for YouTube, YouTube Music, and Spotify (runtime mismatch, token bloat, Spotify Dev Mode 5-user cap + Premium requirement, no official YouTube Music API).

Findings so far:
- `MEDIA_PLAY_FROM_SEARCH` is not yet used or declared in `AndroidManifest.xml` `<queries>`.
- Raw Activity intents on Spotify and YouTube Music often open search results instead of starting playback without Assistant extras.
- Alternative worth testing in the same pass: `MediaController.transportControls.playFromSearch(query, extras)` via Maya's existing `MessageListener` (`NotificationListenerService` + `MediaSessionManager.getActiveSessions`), when a session is active.
- Keep `DeepLinks` + `PostTapRules` as the fallback (already supports stock and Morphe builds with zero login).

Commands to run when a device is plugged in:
- Spotify: `adb shell am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -p com.spotify.music --es query "Ilaiyaraaja" --es android.intent.extra.focus "vnd.android.cursor.item/*"`
- YT Music: `adb shell am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -p com.google.android.apps.youtube.music --es query "AR Rahman" --es android.intent.extra.focus "vnd.android.cursor.item/*"`
- YT Music (Morphe): `adb shell am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -p app.morphe.android.apps.youtube.music --es query "AR Rahman" --es android.intent.extra.focus "vnd.android.cursor.item/*"`

- [x] Research `MEDIA_PLAY_FROM_SEARCH` vs MCP servers, Spotify Web API limits, and YouTube Music API availability.
- [ ] Plug in Android phone and run the `adb` checks above on Spotify, YouTube Music, YouTube, and Morphe builds; record whether each auto-plays or lands on search.
- [ ] Test `MediaController.transportControls.playFromSearch()` when the player already has an active `MediaSession` (requires existing `MessageListener` permission).
- [ ] If any target auto-plays cleanly, add `<intent><action android:name="android.media.action.MEDIA_PLAY_FROM_SEARCH" /></intent>` to `AndroidManifest.xml` and wire it ahead of `DeepLinks` with fallback.
- [ ] Only if YouTube still needs 0-tap direct video playback, add a small `YouTube Data API v3` OkHttp helper returning the top `videoId` and open `https://www.youtube.com/watch?v=<id>`.

## RawLog cleanup follow-ups

- [x] Update Debug logging toggle caption in `MainActivity.kt` to disclose auto-upload and vision screenshots on debug builds.
- [ ] Add `X-Upload-Id` / server-side dedupe when touching the upload server (defer per-device tokens until beyond trusted friends).
- [ ] Decide whether quick intents (`logResult = false` in `MayaService.kt`) should trigger `RawLog.scheduleUpload` immediately or keep riding the next normal turn.

## Backlog from brainstorming (2027-01-01)

### High priority

- [ ] **~1 Call and Bluetooth mic quality:** Check on a real phone whether `WakeWordDetector` keeps holding `AudioRecord(MIC)` during incoming/outgoing calls (no call-state listener exists in `WakeWordDetector.kt` yet), and verify `AudioIO.kt` releases Bluetooth SCO (`MODE_IN_COMMUNICATION` -> `MODE_NORMAL`) promptly so A2DP/headset audio does not stay degraded.
- [ ] **~2 Silent handoff after playing media:** Skip trailing TTS summary and the 6-second follow-up listen window in `MayaService.finishTurn()` when a video or song starts playing (`PostTapRules.musicAutoCompleteSummary`, `QuickCommand.Media`, YouTube playback) so Maya does not talk over media.
- [ ] **~3 Triple-tap feedback when Accessibility is off:** `AssistTriggerActivity.kt` shows a Toast and opens `MainActivity`, which is easy to miss. Pass an intent extra so `MainActivity` displays a clear banner/prompt with an **Enable Accessibility** button and a short haptic buzz.
- [ ] **~4 Headphone mic after triple-tap:** `AssistTriggerActivity.kt` calls `service.listenIfIdle()` before `warmBtMic()`, which can race and record from the phone mic before BT SCO connects. Inspect `bt=... scoWaitMs=...` in logs on a real phone and verify SCO-before-record ordering.

### Medium priority

- [ ] **~5 Family members & contact aliases in memory:** Extend `PersonalFacts.kt` (already supports `person:<name> -> relation` like `amma`, `appa`, `anna`, `wife`, `best friend`) with a Settings editor and clearer voice-teaching patterns (e.g. mapping "Amma" to saved contact name "Mom New").
- [ ] **~6 Dictate and note down a phone number ("oru number soldran note panniko"):** Parse spoken digits (English/Tamil number words), read them back to confirm, and offer to open Dialer pre-filled (`ACTION_DIAL`, never auto-call), copy to clipboard, or save as a note in memory/Google Tasks (avoid `WRITE_CONTACTS`).
- [ ] **~7 Request a feature (form or voice):** Add a lightweight Settings form and/or voice command that confirms before POSTing a structured feature request to a server or GitHub Issues webhook (needs basic rate limiting/token).

### Research / won't do

- [ ] **~8 Built-in Android intents for search, fare, and checkout price:** Android has no universal intent for fares or checkout totals (only search/open/navigation/dial/media). Do a quick spike on Android 16+ `AppFunctions` (`androidx.appfunctions`) for future app integrations.
- [ ] **~9 Vision change: Chennai One metro payment via Cumta UPI (scoped exception only):** Propose a narrow `VISION.md` exception solely for `in.mobility.cumta` metro tickets (no other app, no generic UPI/transfers/bills). Requires strict guardrails before coding: verify whether Cumta UPI uses wallet/one-tap vs a `FLAG_SECURE` PIN screen; hard per-ticket/daily fare cap; mandatory confirmation speaking exact stations, ticket count, single/return, and exact fare; never store or type a UPI PIN (hand off if a PIN screen appears); feature-flagged off by default until tested live.
