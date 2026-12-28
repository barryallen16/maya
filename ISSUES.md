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

## 11. Assessment of live test run (`maya_raw_7.log`, `20:29 - 20:42`, 2026-12-27)

- Status: Open (diagnosed from `maya_raw_7.log` and all 6 WAV clips in `voice_logs_7/`; no code edits made yet)
- Build note: Runs at `20:38 - 20:42` ran on `b565f39` (`OnePlus Nord Buds 3 Pro`, `bt_a2dp`).
Runs at `20:29 - 20:31` ran before `b565f39`.

### Turn-by-turn evidence (`20:38 - 20:42`)

- `20:38:28` (no WAV): `wake_cue` chime finished in `520 ms` over A2DP, then `recordWav()` waited `596 ms` for BT SCO.
Captured `audioMs=0` (`reason=no_speech`, `elapsedMs=4040`), then spoke `"கேக்கல, திரும்ப சொல்லுங்க."`.
- `20:39:49` (`7.2s` WAV): User asked `"YouTube open பண்ணி Imajo Romance Ophelia பாட்டு play பண்ணு"`.
STT wrote `"Imago Romance Okayya"`, matching the spoken pronunciation.
Planner emitted `open_app(app.morphe.android.youtube)` and `youtube_search` with no `ui_task`, spoke `"சரி, play பண்ணிட்டேன்."`, cached the incomplete plan (`plan_cache learned=true`), and skipped follow-up (`reason=music_active`).
- `20:40:10` (`6.3s` WAV): User said `"Play-வே பண்ணல. எனக்கு எதுவுமே கேக்கல. ஒழுங்கா பாட்டு play பண்ணு. YouTube Music app-ல போய் play பண்ணு."`.
Planner dropped the song name and sent `ui_task(goal="play a song")`.
YouTube Music opened on `"Cinderella Gana"` with `#player_control_play_pause_replay_button` visible.
The agent ran `scroll up` (failed), then tapped `#title`, which opened the `Related` sheet.
After that, `PostTapRules.isBlockedMusicChromeTap` blocked `#mini_player_metadata` and `#mini_player_play_pause_replay_button` three times, ending in `status=stuck` (`"Screen மாறல."`).
- `20:40:39` (`10.1s` WAV): User asked to go back to the home screen, search Google, and play `"Imajo Romance Ophelia"`.
Planner issued `global(home)`, `open_app(googlequicksearchbox)`, `app_search`, and `ui_task`.
The agent received the YouTube Music playbook while on Google Search, tapped `Predictions` (`NO_CHANGE`), tapped `"imagino romance philia meaning"`, emitted `open youtube music | done ...`, reopened YouTube Music onto the stale `Related` sheet, and hit `max_steps` after two more `music_chrome_blocked` rejections.
- `20:41:29` (`14.8s` WAV): User was speaking to the coding assistant (`"நீ raw log-ஐ pull பண்ணி பார்த்தா..."`), hitting the 15s cap.
STT turned `"raw log"` into `"Rapido"`, and translation turned `"pull பண்ணி பாரு"` into `"try to pull my leg again"`.
Planner returned `Ask`, which reopened the mic at `20:41:41`.
- `20:41:58` (`14.8s` WAV): User continued speaking to the coding assistant (`"நீயா இருந்தா என்ன பண்ணுவ... அந்த log-க்குள்ள..."`), hitting the 15s cap.
STT turned `"log-க்குள்ள"` into `"law-க்குள்ள"`, and translation turned `"நீயா இருந்தா"` into `"If you were a child"`.
Maya unlocked the screen (`locked=true` -> `ok=true`) and returned `Ask`, reopening the mic at `20:42:07`.
- `20:42:09` (`0.76s` WAV): Room noise (`rms=101`, `gain=16.00`) returned empty STT and spoke `"புரியல, திரும்ப சொல்லுங்க."`.

### Root causes to fix

1. Start-of-listening cue timing (`MayaSpeech.kt:221-232`, `AudioIO.kt:340-405`): `playWakeCue()` plays on A2DP (`508-568 ms`) before `acquireBtForRecord()` opens SCO (`577-748 ms`).
`onReady` only vibrates (`20 ms`) with no audio cue in the earbuds when SCO capture is ready.
Users speaking right after wake or waiting on slow BT wake-up miss the cue and hit `NoSpeech`.
2. Incomplete `youtube_search` play plans (`Planner.kt:717`, `MayaPlannerRunner.kt:584`): `Planner.parse()` does not require a trailing `ui_task` when a play command uses `youtube_search`, nor does it clear premature `"play பண்ணிட்டேன்"` speech.
`PlanCache` then stores the broken search-only plan as `learned=true`.
3. Over-broad mini-player block (`Action.kt:140-145`, `MayaScreenBridge.kt:238`): `isBlockedMusicChromeTap` blocks `#mini_player_play_pause_replay_button` and `#mini_player_metadata` even for generic goals like `"play a song"`, and `TRANSPORT_GOAL` only allows `pause|resume|next|previous|skip|stop|shuffle|repeat`.
When YouTube Music sits on the `Related` sheet, the agent has no allowed play target and `youtube_music.txt` does not mention dismissing `#close_button` or opening Search.
4. Cross-app playbook leak (`Playbooks.kt:33`, `AgentLoop.kt:470`): `Playbooks.pick()` ranks goal mentions ahead of `foregroundPackage`.
In `20:40:46`, Google Search received the YouTube Music playbook; in `20:31:11`, Google Search received the Instagram playbook.
5. Premature YouTube search-results hint (`AgentLoop.kt:475-478`, `20:30:03`): Checking only `tree.nodes.size >= 10` plus `:id/search_query` injects `"Search results are already shown below... do NOT tap element 4"` before any video rows have loaded.
6. False wake triggers and accidental `Ask` loops (`20:41:12`, `20:42:16`): Background speech to the coding assistant passed wake scoring (`20:42:16` triggered with `vad=0.08` on `streak=2`), and `Ask` responses auto-reopened the mic into another 15s capture.
7. STT, translation, and contact-candidate noise: Sarvam turned `"raw log"` into `"Rapido"` and `"log-க்குள்ள"` into `"law-க்குள்ள"`.
Translation distorted Tamil idioms.
`Planner.contactCandidates` matched `"2 side back"` to `Sid` and `"Okay-வா?"` to 6 unrelated contacts (`Sir`, `Ahmed Sir`, `Anthony Sir Dr Mgr Clg`, `Arun Sir`, `Don't Know`, `Cnp Whatsapp`).
8. Follow-up skipped after failed play (`MayaService.kt:798`, `20:39:56`): `isMusicActive == true` suppressed the follow-up window right after Maya stopped on YouTube search results without playing the requested song.
9. LLM pipe-chain outputs (`20:40:19-21`, `20:40:53`, `20:40:56`): `Action.parse()` already strips everything from `|` onward, so pipe tails did not break parsing.
The model still emitted `open youtube music | done ...` from Google Search and repeated `tap 26 | done ...` after blocked taps.

### Notes on earlier `b565f39` fixes

- Pre-`b565f39` `20:29:32` hit a false `PAYMENT_REQUEST` refusal on `"YouTube open பண்ணி imagine targets pay பண்ணு."` (patched by `isBarePayWithMedia` in `b565f39`).
- Pre-`b565f39` `20:31:11` opened a non-WhatsApp confirmation card with `voiceGrace=false` (patched in `b565f39`).
- Neither fix ran during `20:38 - 20:42`, so both still need a live check.
- Screen unlock (`20:42:00`, `locked=true` -> `ok=true`) worked as designed, though it fired on a false wake turn.

## 12. Stranger test on father's phone (`v0.3.2`, `22:11 - 22:16`, 2026-12-27)

- Status: Open (logged from screen recording `257a68296955db78-120363423969948185_g_us-AC24F6DEA7A7E1288CBB3FF0CC85983C.mp4`; local device logs were wiped when the app was uninstalled)
- Worked on the first try: Sending `"hi"` to `Surya Jio` on WhatsApp (`00:10 - 00:28`), closing WhatsApp (`00:31 - 00:37`), and opening Camera to take a photo (`00:41 - 00:53`).

### Issues observed

1. False `"The screen did not change."` on Blinkit product pages (`01:28 - 01:37`, `02:03 - 02:09`): After saying `"Allow"` to tap a Cornetto in search results, the product detail page opened with `Add to cart` visible.
Maya stopped anyway and said `"The screen did not change."` both times.
2. `"Add this to the cart"` navigated back instead of tapping `Add to cart` (`01:46 - 01:58`): While already on the Oreo product page, asking Maya to add it to the cart sent her back to search results and prompted to tap a different ice cream (Butterscotch).
3. Extra confirmation loop after item was already added (`02:22 - 02:46`): After adding 1 item (`View cart 1 item`), Maya kept trying to tap `Double Chocolate Frozen`.
Saying `"Open cart"` while the prompt was up re-triggered the same confirmation card, and the user had to say `"Cancel"` three times before it cleared.
4. No clear listening window after TTS finishes (`00:55`, `01:39`, `01:59`, `02:10`, `02:41`): The user repeated `"Hey Maya"`, `"Allow"`, and `"Cancel"` multiple times because the mic was not accepting speech while the previous prompt was finishing.
5. STT misheard `"view cart"` as `"view vault"` (`02:51 - 02:57`): The misunderstood command opened Google Gemini onboarding instead of Blinkit cart.
6. Checkout total not read aloud before auto-cancel (`03:17 - 03:20`): Maya opened Checkout showing `₹101` and stopped before tapping `Place Order` (good safety gate), but said `"Cancelled"` almost immediately without reading the total out loud.
7. Odd close-camera phrasing (`01:02`): Closing Camera worked, but Maya said `"Okay, I have covered the camera."` instead of saying it closed the camera.
8. First turn cut off early (`00:00 - 00:04`): Listening stopped mid-command (`"Send to..."`) and returned `"I did not understand. Please say it again."`.
9. Logs lost on uninstall: Uninstalling Maya from the test phone deleted all `RawLog` files and voice clips stored in `filesDir`, leaving no trace for post-test debugging (export/toggle requirement logged in `REQUIREMENTS.md` Section 8).

## 13. Full stranger test recording - code and UI/UX issues (`v0.3.2`, `00:00 - 12:55`, 2026-12-27)

- Status: Open (logged from full screen recording `84e89cf7a7ff1dc0-919380072144_s_whatsapp_net-AC575BF81834CAEE6973B31D99DC4458.mp4`; complements Section 12, which covered only the last 3m27s).
- Security note: A live Sarvam API key was visible inside a WhatsApp chat during this recording (`part_2` `01:42`); rotate it and never upload the untrimmed video.
- What worked: First-run setup (`00:00 - 00:45`), opening Camera and taking a photo on the coached turn (`09:35`), sending `"hi"` / `"call me"` on WhatsApp after clearing the chooser, and gating `Place Order` on Blinkit.

### Code issues

1. Android app chooser breaks dual-WhatsApp phones (`04:08`, `04:40`, `05:20`): When both `WhatsApp` and `virgo WhatsApp` are installed, launching WhatsApp shows an `Open with` chooser.
Maya does not auto-select `WhatsApp` (or ask which clone to use), so three consecutive sends timed out with `"I could not send the message. That did not work."`.
2. Non-app / unsupported request routes into Maps and returns `"App not found."` (`01:29 - 02:39`): Asking for an `"Aluminium composite panel quote"` fell into a destination prompt (`"location or the destination you want to go to?"`), accepted `"Chennai"`, asked `"What command do you want me to give?"`, and failed with `"App not found."`.
Unsupported tasks need a clear fallback instead of being forced into navigation or `open_app`.
3. Valid camera request returned `"App not found."` (`02:44 - 02:55`): Right after the broken quote turn, `"Please take a photo of me"` failed with `"Okay, on it. App not found."` instead of opening Camera.
4. Contact name `"Surya"` translated as `"the Sun"` (`03:06 - 03:20`): On `"Message to Surya has to call me"`, translation turned the proper name into `"the Sun"` (`"What is the message that needs to be delivered to the Sun?"`).
On retry, Maya lost the drafting context completely and asked `"Which app do you want to open?"`.
5. False `"The screen did not change."` on valid navigation (`06:50`, `07:35`, `10:40`, `11:20`): On both YouTube and Blinkit, taps that expanded a mini-player or opened a product detail page changed the screen cleanly, but Maya aborted with `"The screen did not change."`.
6. YouTube search rewrote query and PiP state check lied (`05:50 - 07:40`): Asking for `"Ilaiyaraaja hits"` caused Maya to search twice, pick a different suggestion (`ilaiyaraaja melody songs tamil`), and land on a sponsored ad.
While YouTube was playing in PiP, Maya said in Tamil that YouTube was not open and needed no action.
One `"Close YouTube"` turn also reported `"I have closed it"` while YouTube stayed visible.
7. Confirm-card voice reply missed `"Send"` (`04:03`): On `"Shall I send it?"`, saying `"Send"` triggered a redundant `"Yes or no?"` prompt before accepting `"Yes"`.
8. STT misheard contact and cart commands (`08:40`, `12:05`): `"Surya Jio"` was transcribed as `"Coria Jio"` (dropped the draft after two failed retries), and `"view cart"` was transcribed as `"view vault"` (launched Google Gemini onboarding).
9. Checkout total not read aloud before auto-cancel (`12:40`): Maya stopped before `Place Order` on `₹101`, but spoke `"Cancelled"` immediately without telling the user the total.
10. Close-camera TTS phrasing (`09:50`): Closing Camera spoke `"Okay, I have covered the camera."` instead of saying it closed Camera.

### UI/UX issues

1. No guidance after opening an app (`00:58 - 01:07`): When Maya opened Virgo's login screen and asked `"What should I do now?"`, a first-time user froze and had no hint of what Maya can actually do inside the app (or what it cannot do, like creating business quotes).
2. Unclear mic readiness during TTS playback (`04:03`, `05:10`, `08:35`, `11:10`, `11:55`): Both users repeated `"Hey Maya"`, `"Yes"`, `"Allow"`, and `"Cancel"` because the pill changed before the mic actually started listening, and there is no crisp cue telling eyes-free users when to speak.
3. No recovery or explanation when a task is unsupported (`01:29 - 02:39`): Maya kept asking follow-up questions (`which quote?`, `location?`, `what command?`) for a task it cannot perform instead of stating its limit in one sentence.
4. No chooser prompt or feedback for dual apps (`04:08 - 05:25`): On the `Open with` sheet, Maya sat silently and then reported a generic `"That did not work."` without telling the user it got stuck on app selection.
5. Status pill truncates live transcripts and stays noisy (`00:58 - 12:55`): Long commands show only the tail (`"...d take a photo."`), and internal routing labels (`bulbul:v4 cached`, `105b-conv`, `prism 0.04 72ms`, `saaras:v4-stream`) clutter the user-facing pill during normal use.
6. Confirmation modal uses raw bracketed package label (`[customerapp] Allow tap on ...`): The dialog header leaks `[customerapp]` and truncates product names mid-word (`"Frozen Dess?"`).
7. Redundant wake taps and mixed-language replies (`06:20`, `06:50`): Switching unexpectedly into Tamil (`"YouTube செயலி தற்போது திறக்கப்படவில்லை..."`) right after English commands confuses users who spoke English.
8. First-run Settings leaves wake word off by default (`00:36`): After setup completes, `Wake off` is shown on the Ready screen without explaining that users must either turn it on or tap the floating pill to talk.

## 14. Additional small and visual issues from full stranger test (`00:00 - 12:55`, 2026-12-27)

- Status: Open (every smaller code, routing, timing, copy, and UI/UX flaw spotted in `84e89cf7...mp4` beyond Sections 12 and 13).

### Setup and Settings

1. Soft keyboard stays open over Settings (`00:38 - 00:45`): Navigating from the Ready screen into Settings does not dismiss the keyboard, leaving only about a third of the screen visible.
2. `Key saved` toast appears late (`00:05`): The toast shows up after the Android Accessibility screen has already opened.
3. Mascot bubble overlaps Android `Shortcut` dialog (`00:25`): Maya's overlay appears while the user is still completing Accessibility setup.
4. Ready screen pills do not look interactive (`00:36`): `Wake off`, `Auto lang`, and `Pay blocked` lack any cue that they are tappable toggles.
5. Inconsistent `Off` badge colors (`00:44`): `Screen-off listening (Battery)` uses a red `Off` pill while other optional permissions use muted blue `Off` pills.
6. `All 3 active` looks like a pending action button (`07:10`): Granted permissions keep the same large button style as `Allow ...` buttons.
7. Right-edge text clipping in Settings (`07:10 - 07:15`): The `Sarvam API key` status pill clips to `Acti`, and placeholders truncate mid-word (`comma s`, `Anna Na`, `Naga, Vikrar`, `com.example.b`).

### Floating pill, mascot, and overlays

8. Two floating Maya icons appear at once (`01:02` onward): A large mascot face and a smaller secondary badge on the right edge both stay visible, creating visual clutter.
9. Rough white border on mascot (`00:36 - 12:55`): The white outline looks harsh over dark screens (Gemini, Android Settings) and blends awkwardly on white screens (Blinkit).
10. Pill truncates its own labels (`01:02`, `01:36`, `02:25`, `08:30`): Short statuses clip to `Opened V...`, `Opened I...`, `Speaking · T...`, and `Waiting f...`.
11. Pill leaks internal/Tamil draft text before English TTS (`05:55`, `06:45`, `09:50`): Shows `bulbul:v4 cached`, `105b-conv`, `prism 0.04 72ms`, `saaras:v4-stream`, `சரி, முடி...`, and `சரி, cam...` during normal use.
12. Stale prompt text lingers on pill (`04:08`, `10:28`, `11:15`, `12:50`): `Yes or no?` stays up on Android's `Open with` chooser, `Say allow or cancel` stays up after the Blinkit product page opens, and `Speaking... Cancelled.` remains visible on the home screen at the end.
13. Mascot stays pinned over system dialogs (`08:05`): Covers WhatsApp's `Delete message` dialog while the user interacts manually.

### Voice, routing, and wording

14. Background speech triggers accidental turns (`02:31 - 02:35`, `03:35`): Tamil chatter in the room was captured as `Pinna prachna...` and opened Android `Device & app notifications` (`03:39`) without being asked.
15. Repeated clarifying questions (`01:43 - 01:58`): On the quote request, Maya asked `"Which type of quotation?"` and then immediately asked `"Which quote would you like to create?"` instead of detecting repetition.
16. Misheard words fail silently or jump apps (`02:02`, `02:22`, `08:40`, `08:48`): `"ACP quote"` -> `ACP code...`, `"Chennai"` -> `Ochene.`, `"Surya Jio"` -> `Coria Jio.` and `Endha co...` with no clear `"I couldn't find X"` message.
17. Premature `"Okay, on it."` before validation (`02:49`): Maya said `"Okay, on it. App not found."` instead of checking first, and never named which app was missing.
18. No pause grace on mid-sentence hesitation (`09:12`): Pausing after `"Send to..."` immediately aborted with `"I did not understand. Please say it again."`.
19. Redundant failure wording (`04:15`, `04:45`, `05:25`): `"I could not send the message. That did not work."` repeats the same point twice.
20. App drawer flash on failure (`05:27`): After the 3rd WhatsApp chooser timeout, Maya flashed `Step failed` and left the user on the app drawer instead of home.
21. Compound command dropped contact name (`08:35`): In `"Open WhatsApp and message Surya Jio to send me a message when he is available"`, Maya dropped `Surya Jio` and asked `"Who should I send it to?"`.
22. No visual confirmation card for WhatsApp (`04:01`): Unlike Blinkit, WhatsApp confirmation only used TTS and the pill, leaving no on-screen `Cancel` / `Send` buttons.
23. Background click during coaching cut speech (`03:09`): Tapping while someone was already speaking captured only the tail (`"...urya has to call me"`).

### YouTube and Blinkit details

24. YouTube ad overlay not dismissed (`06:08`): `"Turn on accessibility controls for the video player?"` covered the bottom third of the screen while the sponsored ad played.
25. `"Watch list"` request never navigated to You tab (`06:55`): Maya stayed on the currently playing video instead of opening Library / Watch Later.
26. Closing YouTube restored an earlier search page (`07:20`): After `"Close YouTube"`, the screen landed on the `Ilaiyaraaja` channel screen instead of home.
27. Blinkit switched flavors silently (`10:45`): After `"Add this cart to..."` on Oreo (`₹64`), Maya backed out and selected Butterscotch (`₹40`) without warning the user.
28. Confirmation dialog truncates product and task text (`10:20`, `11:05`, `12:25`): Product names cut off at `"Frozen Dess?"`, and the leaked task string cut off at `"Strate"`.
29. Checkout confirmation shows raw middle dots (`12:25`): `"₹101 · TOTAL · Place Order"` reads awkwardly aloud as raw UI button text.
30. Out-of-stock cart item not mentioned (`12:15`): Checkout showed `"1 item is not in stock: Sweet Potato"`, and Maya did not mention it before cancelling.
31. Live notification shade shows recording banner during test (`01:41`): Minor test-only observation; Maya said `"I did not hear that"` immediately after the shade closed.







