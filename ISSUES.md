# Maya Issues Log

Issues found during live testing on device.
We will log them here first and resolve them one by one later.

## 1. No feedback when the microphone stops listening

- **Status:** Fixed (installed on OnePlus 7T, pending live check)
- **Observed:** While speaking, Maya sometimes stops listening suddenly and cuts off the mic.
- **Problem:** There is no audio or haptic feedback to tell the user when listening stopped.
When the user is not looking at the phone screen, they have no way to know Maya stopped hearing them.

## 2. Wake word and mic do not listen when the screen is off

- **Status:** Fixed (installed on OnePlus 7T, tap battery button once to whitelist)
- **Observed:** When the phone screen is completely off, saying "Hey Maya" does not trigger Maya.
- **Problem:** The user has to wake the screen once first before "Hey Maya" works.

## 3. Asking to open the screen opens Settings instead

- **Status:** Monitoring (added `plain_open` log + excluded bare `"screen"` from `plainOpenTarget` bypass)
- **Observed:** After waking the screen and saying "Hey Maya" to open the screen, Maya opened the Settings screen instead.
- **Problem:** Needs investigation of how that spoken command was transcribed and routed.

## 4. Enable full raw logging and voice audio saving for hackathon debugging

- **Status:** Done (installed on OnePlus 7T)
- **Observed:** Logs were redacted to metadata only and truncated to 240 characters, making it hard to see what STT heard, what models returned, and what Prism scored.
- **Change:** Removed 240-character truncation in `RawLog`, raised log cap to 10 MB, logged raw STT/TTS/translation/planner/agent/Prism payloads, and saved recorded voice input WAV files under `files/voice_logs/` (capped at 60 clips).
- **Note:** Revert or gate behind a debug toggle before any public release.

## 5. Findings from live raw log (`19:10:19` - `19:14:18`, 2026-12-27)

- **Status:** Fixed (installed on OnePlus 7T, pending live check)
- **CMBT misheard + wrong app (`19:10:27`):** `saaras:v4` transcribed `CMBT` as `CNBT`, and the planner searched Play Store (`com.android.vending`) for `"CNBT cost"` instead of Rapido/Uber/Maps, then tried tapping an ad (`Money Tracker`).
- **Check-message confused with send-message (`19:11:00`):** Asking *"Vikram-க்கு கடைசியா என்ன message அனுப்பிச்சிருக்கேன்னு பாக்க சொல்லு"* caused the planner to emit `whatsapp_message` with the instruction as the body, then `Ask` trapped Maya in `flow=DraftingMessage`.
- **Trapped in `DraftingMessage` (`19:11:29`, `19:11:38`):** Two unrelated new commands (*"Chrome open..."* and *"YouTube music open pannu"*) were swallowed by the stale `DraftingMessage` flow and failed on `clarify_budget`.
- **Unnecessary `ReadMessages` + slow TTS (`19:11:56`):** *"Naan yaarukku call pannirukkenu paarthu sollu"* worked (found Vikram at 18:29), but ran `ReadMessages` first and spoke for 12.25s with mixed English/Tamil (`", முடிஞ்சிடுச்சு."`).
- **Odia false language detection (`19:12:32`):** `saaras:v4` with `languageCode="auto"` misheard a notification command as Odia (`or-IN`), so Maya translated, read the home widgets in Odia, and learned the broken plan in `plan_cache`.
- **Notification shade read wrong area + 260-char cut (`19:13:08`):** `ReadScreen` on the shade read quick settings (brightness, Wi-Fi, Jio, battery 87%, literal `"untrusted data"`) instead of notifications and cut off mid-word at 260 chars (`"இதி"`).
- **`YouTube Music` misheard + missing from prompt (`19:13:52`):** STT heard `"YouTube messages."` and the planner only saw ~36 apps (omitting `YouTube Music`) and opened `app.morphe.android.youtube` instead.
- **Quiet BT audio + `NoSpeech` (`19:11:11`, `19:12:16`, `19:13:07`, `19:13:45`):** BT clips hit `rms=204-436` clamped at `gain=8.00` (`followup` hit `rms=107, gain=16.00`, STT returned `""`), and two turns ended with `NoSpeech` after ~4s.
- **No premature `byFlag=true` cutoffs:** Zero early flag stops occurred in this log.
- **Voice clips saved on device:** 10 WAV files (1.07 MB total) in `/data/user/0/app.maya.agent/files/voice_logs/`.

## 6. Settings screen gives no clear status of active vs missing permissions

- **Status:** Fixed (installed on OnePlus 7T, pending live check)
- **Observed:** On the Settings screen, all permission buttons look the same (`Allow ...`), with no live indicator showing which permissions are granted/active and which are missing.
- **Problem:** Users have to tap each button one by one just to find out whether it is already allowed (Toast `"Already allowed"`) or still needs setup.

## 7. TTS clipping, inconsistent overlay, slow wake cue, and no hands-free stop (`maya_raw_2.log`, 19:16 - 19:29)

- **Status:** Fixed (installed on OnePlus 7T, pending live check)
- **TTS starts mid-word or sounds silent:** After BT SCO capture ends, A2DP profile switching swallows the start of `StreamingTts` audio (no brief settle / pre-roll silence pad before speech).
- **No hands-free interrupt while speaking:** User's Volume Down button is broken (uses headphone triple-tap), and `WakeWordDetector` stays paused during TTS so saying `"Hey Maya"` / `"stop"` cannot interrupt a long 19-second readout.
- **Inconsistent bottom popup / listening state:** Status overlay (`modelTrace`) clears/flickers inconsistently across turns, so eyes-free/glancing users cannot tell when Maya is actually listening, thinking, or speaking.
- **Slow wake cue (~2.0s):** `playWakeCue()` took `1935-2015 ms` on every wake (`19:25:43`, `19:27:22`, `19:27:57`, `19:28:36`, `19:28:47`), making startup feel sluggish (especially while gaming).
- **Notifications read Rapido underneath (`19:28:52`):** `Global("notifications")` had zero settle delay before `ReadScreen`, so Maya read the Rapido screen for 19 seconds instead of the notification shade.
- **Location Accuracy dialog tapped `"No, thanks"` (`19:27:33`, `19:28:07`):** Agent dismissed Google's Location Accuracy prompt on both Maps and Rapido (ignoring Rapido's playbook tip to tap `"Turn on"`), causing Maps ETA and Rapido pickup to fail (`status=stuck`).
- **False contact matches in `Planner.kt`:** `"paaru"` matched contact `Paaru`, and `"வீட்ல"` -> `"house"` matched contact `Rani Viji New House` (causing Maps to navigate to that contact instead of the user's home).

## 8. Earphones-first audio routing (`OnePlus Nord Buds 3 Pro` / `bt_a2dp`)

- **Status:** Fixed (installed on OnePlus 7T)
- **Observed:** User sits at desk with phone on bed wearing BT earphones. Vibrations and overlays are unreachable; chimes and TTS must play clearly into BT earphones.
- **Root causes (`dumpsys audio`):**
  1. `playTone`, `playAudio`, `StreamingTts`, and `requestSpeechFocus` all used `USAGE_ASSISTANT` (`STREAM_ASSISTANT` at 10/15, `STREAM_TTS` routed to `speaker`!) instead of `USAGE_MEDIA` (`STREAM_MUSIC` at 19/30, `bt_a2dp`).
  2. `playTone` had no BT A2DP pre-roll silence pad, so 110-140 ms earcons got swallowed while the buds woke up.
  3. Async `speakAsync` (`wait=false`) abandoned `AudioFocus` in `finally` immediately (~50 ms) after starting playback.
- **Fix:** Switched all Maya tones, TTS, and focus requests to `USAGE_MEDIA`, added `220 ms` A2DP pre-roll and louder/crisper chimes inside `playTone`, and transferred `AudioFocus` release to `MediaPlayer`'s `onComplete` callback for `wait=false`.

## 9. Full audio + accessibility-tree forensic findings (`maya_raw_3.log`, 19:40 - 19:45)

- **Status:** Fixed (installed on OnePlus 7T, pending live check)
- **Voice & STT (`saaras:v4`):** Passed (all 11 WAV clips listened). Real commands transcribed nearly verbatim; user voice is NOT the bottleneck.
- **Forum ETA (`19:40:33`):** Fixed `navigate("Forum from ...")` suffix strip and added automatic Location-settings opening when GPS is off (`Settings.ACTION_LOCATION_SOURCE_SETTINGS`).
- **Camera photo (`19:41:40`):** Allowed `com.oneplus.camera:id/primary_button_touch_receiver` and `switch_camera_button` in `SafetyGate`, updated camera rule/playbook so normal photo never flips to selfie.
- **YouTube Music (`19:42:49`):** Stripped pipe tails and XML tags (`</invoke>`, `</p>`, `</user>`) in `Action.parse()`, updated `youtube_music.txt` playbook, and isolated `MemoryPromptBuilder` from `Playbooks`/`ContactMatcher`.
- **Google Tasks (`19:43:55` - `19:44:54`):**
  - Added `DeepLinks.matchInstalledApp` alias support inside `ActionExecutor.openApp()`.
  - Bumped `ACTION_MAX_TOKENS` from `64` to `160` (eliminates `finish=length` -> `truncate_retry` -> fake `api_error`).
  - Translated English `done` summaries into `turnLanguage` before TTS and trimmed at `240` chars.

## 10. Triple-tap, loops, Planner hallucinations, 10s cutoff, and TTS stalls (`maya_raw_4.log`, 20:00 - 20:04)

- **Status:** In progress
- **Triple-tap opens Maya directly:** `AssistTriggerActivity` lacked `RawLog.init(context)` and launched `MainActivity` whenever `MayaService.instance` was null.
- **Camera photo loops to `stuck`:** After tapping `#primary_button_touch_receiver`, viewfinder stayed similar and `AgentLoop` kept tapping the shutter.
- **YouTube Music mini-player trap:** Search results loaded only after submitting `#search_edit_text`, and step 4 tapped `#player_page` (paused `"Vibe"`) instead of `"Play Cinderella Gana"`.
- **Calculator hallucination:** `"Playing center-ல பண்ணேன்."` matched gaming-center contacts and `Planner.parseStep()` converted invalid `app_open(com.oneplus.calculator, ...)` into a `UiTask`.
- **Tasks 10s cutoff and past-tense mishear:** `maxDurationMs=10000` ended at `rawMs=9856` and `"add பண்ணேன்"` caused Planner to read existing tasks instead of tapping `#tasks_fab`.
- **`home_label` fallback on dropped destination:** Dropping `"Forum Mall"` led Planner to call `navigate("prajwal vaigai")` without any home word.
- **`StreamingTts` stalls:** First audio took `10922 ms` (`"சரி, வழி காட்டுறேன்."`) and `4470 ms` (`"சரி, பாத்து சொல்றேன்."`) with no first-byte timeout or cache entries.







