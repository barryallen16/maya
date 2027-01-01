# Issues tracker

Living list of bugs found from tester logs, real audio clips, and live device tests.
Mark an issue `[x]` only after tests pass and the fix is verified on a phone.
For how each solved issue was fixed, see [FIXES.md](FIXES.md).

## Solved and verified on device

- [x] I-001: `MainActivity` reset `RawLog.debugLoggingEnabled` to `false` on launch.
  Found in code inspection before `v0.3.7`.
  Root cause: `MainActivity.kt:184` called `RawLog.init(this)` with default `debugEnabled = false`.
  Commit: `9204892`.
- [x] I-002: `MayaSpeech` printed raw STT transcripts to logcat even in release builds.
  Found in code inspection before `v0.3.7`.
  Root cause: `MayaSpeech.kt:475` called `Log.d(TAG, ...)` directly instead of going through `RawLog`.
  Commit: `9204892`.
- [x] I-003: `rebuild` timer `DURATION` trap hijacked every turn after a timer command.
  Device: `HD1901_04cdd0e1`, clips `20261230_095049_196_cmd.wav`, `20261230_095055_006_cmd.wav`, `20261231_133336_844_cmd.wav`, `20261231_133350_325_cmd.wav`, `20261231_133401_660_cmd.wav`, `20261231_133418_114_cmd.wav`, `20261231_133500_563_cmd.wav`, `20261231_133528_807_cmd.wav`.
  Symptom: asking for a timer prompted for `DURATION`, failed to parse `"15 minutes"` or `"10 nimisham"`, ignored `"Sari adhai vidu"`, and trapped unrelated Instagram reel requests.
  Root cause: `MayaService.kt:605` checked `rebuildBridge.hasPending()` before cancel handling; `RebuildTurnEngine.kt` kept pending `DURATION` state when `RuleTier` missed the slot; `AlarmTimerRules.kt` lacked several number and Tamil unit words.
  Commit: `d384077`.
  Verified live on OnePlus 7T (`c94f6691`): Tamil 10-min timer (`set_timer seconds=600`), English 15-min timer (`set_timer seconds=900`), and Instagram reels with `fresh=false` all passed.
- [x] I-004: Short replies (`"Yes."`, `"சரி."`) were rejected while `rebuild` held a pending question.
  Device: `HD1901_04cdd0e1`, clips `20261230_095102_573_cmd.wav`, `20261231_133324_247_cmd.wav`.
  Root cause: `MayaConfirmAndVoice.kt:184` (`flowPending()`) checked `flowState` only and ignored `rebuildBridge.hasPending()`.
  Commit: `d384077`.
- [x] I-005: WhatsApp read-only group looped `tap 3` on the chat header until `max_steps`.
  Device: `HD1901_04cdd0e1`, clip `20261231_132940_786_cmd.wav` (`Work4freshers 30`).
  Symptom: no `#entry` box existed because only admins can post, so the agent hit `chat_header_blocked` seven times in a row.
  Root cause: `AgentLoop.kt` had no early exit for `#read_only_chat_info` when `#entry` is absent.
  Commit: `d384077`.
  Verified live on OnePlus 7T: exited at `step=4 readonly_group_abort`.
- [x] I-006: Streamed TTS replies were missing from `tts_logs/*.wav`.
  Device: `HD1901_04cdd0e1`, all streaming turns (`tts_logs=0` in initial pull).
  Root cause: `MayaSpeech.kt:869` returned early after `StreamingTts` succeeded before reaching `RawLog.saveTtsAudio` on line 910.
  Commit: `d384077`.
  Verified live on OnePlus 7T: saved 3 streamed WAV files (`63K`, `76K`, `628K`) into `files/tts_logs/`.
- [x] I-009: Instagram `"who sent reels"` mixed feed posts and non-reel chats into the summary.
  Device: `HD1901_04cdd0e1`, clip `20261231_133528_807_cmd.wav`.
  Root cause: `app/src/main/assets/playbooks/instagram.txt` did not restrict answers to `"Sent a reel to you"` rows inside Messages.
  Commit: `1e1b526`.
  Verified live on OnePlus 7T: returned only `Sanjai`, `Dinesh`, and `mr__official__444`, cleanly dropping `barry.alen16`, `Karthikeyan`, `Trip atti`, `Hashhhhhhh`, and `madesh_._`, and spoke natural Tamil `"ரீலை"` (`status=done steps=5`).
- [x] I-010: Common app feature words were missing from base `STT_KEYTERMS`.
  Device: `HD1901_04cdd0e1`, clips `20261231_132940_786_cmd.wav`, `20261231_133528_807_cmd.wav`.
  Commit: `1e1b526` added universal feature terms (`Reminder`, `Poll`, `Reel`, `Reels`, `Unread`, `WhatsApp`, `Instagram`) with no personal words.
  Verified live on OnePlus 7T: WhatsApp poll clip opened `Munnar porom` and Instagram reels clip transcribed cleanly.

## Fixed in code, pending live re-test

- [ ] I-007: Rapido `#drop_text` input ignores `Tap`, `Point`, and `Type` (`edit=false`) on the `"Pickup and Drop Screen"`.
  Device: `HD1901_04cdd0e1`, clip `20261231_133238_375_cmd.wav`.
  Live replay confirmed blind `point 500 500` and wrong restaurant selection are gone; it now exits cleanly with `ride stuck=drop_input` and speaks `"Rapido-ல இதை முடிக்க முடியல."` instead of `"புரியல"`.
  Still open: opening `#drop_text` reliably when `click=false` and `edit=false`.
- [ ] I-008: Failure messages spoke with a trailing `", முடிஞ்சிடுச்சு."` suffix.
  Device: `HD1901_04cdd0e1`, observed in earlier Test 4 replay (`2026-12-31 13:58:34`).
  Root cause: `Phrases.kt:58` appended `", முடிஞ்சிடுச்சு."` regardless of `result.status`.
  Commit: `1e1b526` (needs a fresh read-only group replay to verify live; latest replay opened writable `Munnar porom`).

## Open issues

- [ ] I-011: Sarvam STT mishears Tamil and Tanglish words non-deterministically.
  Evidence from listening to all 42 clips:
  `"மூணார்"` -> `"3-வது"` and `"poll"` -> `"call"` (`20261231_131527_985_cmd.wav`, `20261231_132940_786_cmd.wav`).
  `"கோயம்பேடு"` -> `"Coimbatore"` (`20261231_133017_538_cmd.wav`).
  `"அஷிதா"` or `"ஹர்ஷிதா"` -> `"Harsha-tha"` / `"Adhi Na Self"` (`20261231_133418_114_cmd.wav`, `20261231_133500_563_cmd.wav`).
  Note: do not fix this by hardcoding personal places or names.
  Explore general approaches (better dynamic keyterms from recent screens and notifications, STT model/mode evaluation, or confirmation/clarification using fuzzy contact and group matching).
- [ ] I-012: Sarvam translate mangles domain terms and direction.
  Evidence: `"reels"` -> `"சுழற்பந்தின்"` (`2026-12-31 13:57:30`), and `"வீட்ல இருந்து CMBT-க்கு"` -> `"from CMBT for my home"` (`2026-12-31 13:32:40`).
- [ ] I-013: Google Tasks drops due time when the full Tamil sentence becomes the task title.
  Evidence: `20261230_212122_321_cmd.wav` (`"நாளைக்கு 10 மணிக்கு படம் இருக்கு ரோகிணில"` created a title with no 10 AM due time).
- [ ] I-014: `stt_stream` occasionally opens slowly (`4.8s-6.3s`) or throws `IOException` on Bluetooth SCO.
  Evidence: `2026-12-31 13:33:25`, `13:33:38`, `13:33:58` (REST STT fallback recovered them).
- [ ] I-015: Follow-up listening is skipped whenever `am.isMusicActive == true`.
  Evidence: `2026-12-30 20:55:55`, `21:20:52`, `21:21:32`, `2026-12-31 13:31:55`, `13:32:25`.
- [ ] I-016: Pending log uploads only retry on the next turn or manual button tap, not via WorkManager when the app is killed.
- [ ] I-017: Android provides no public deep link to Google Play Protect, and Accessibility sub-screen targeting works only as a best-effort extra on Pixel/AOSP.
- [ ] I-018: When `READ_CONTACTS` permission is off, Maya asks `"யாருக்கு அனுப்பணும்?"` or falsely speaks `"சரி, message அனுப்பிட்டேன்."` instead of telling the user to enable Contacts.
  Device: `23128PC33I_94198452` (Xiaomi, Android 15, `v0.3.8`), clips `20270101_222935_123_cmd.wav` and `20270101_222954_973_cmd.wav`.
  Symptom: before Contacts was granted at `22:32:28`, `contacts=0` caused the planner to emit `contact="ask"` for WhatsApp messages (`"சன்னுக்கு வணக்கம்"` and `"சன்னுக்கு Hi"`).
  Turn `22:29:35` ran `open_app("com.whatsapp")`, skipped the unresolvable `whatsapp_message` step, spoke `"சரி, message அனுப்பிட்டேன்."`, and exited `status=done steps=1`.
  Turn `22:29:55` asked `"யாருக்கு அனுப்பணும்?"` instead of asking the user to enable Contacts permission.
  Root cause: `loadContacts()` returns `emptyList()` when `READ_CONTACTS` is denied, and callers in `MayaPlannerRunner.kt` and `MayaService.kt` never check whether the permission is actually missing.
- [ ] I-019: `rebuild` treats Tamil and Tanglish utterances containing `"app"` and `"open"` as `open_app` and says `"App is not installed."` / `"app நிறுவப்படவில்லை."`.
  Devices: `23128PC33I_94198452` (`2027-01-01 22:29:12`, `"App open pannanuma?"`) and `A059_5ac08797` (Nothing, Android 17, `v0.3.7`, `2026-12-31 15:24:08`, `15:24:31`, `15:25:08`, `"நம்ம Yatri app open பண்ணிட்டு..."` even though `in.juspay.nammayatri` was installed).
  All four turns returned `status=denied path=rebuild`.
- [ ] I-020: Planner speaks its optimistic `say` string even when a later step is `contact="ask"` or did not execute.
  Device: `23128PC33I_94198452` (`2027-01-01 22:29:38`).
  Symptom: `plan_res` returned `open_app` plus `whatsapp_message(contact="ask")`, and Maya spoke `"சரி, message அனுப்பிட்டேன்."` with no message sent.
- [ ] I-021: Single-word `"Maya."` transcriptions are rejected with `"புரியல, திரும்ப சொல்லுங்க."`, and `"Hello Maya."` loops through generic `"என்ன பண்ணணும்? திரும்ப சொல்லுங்க."` replies until `clarify_budget`.
  Device: `23128PC33I_94198452` (`2027-01-01 22:28:32` to `22:28:50`, `22:32:33`, `22:35:37`, `22:35:54`, `22:36:14`, `22:39:12`, `22:40:18`).
- [ ] I-022: YouTube Music search screens with unlabeled `"Action menu"` rows trap the agent in `recycler_tap_blocked`, `truncate_retry`, and `music_chrome_blocked` loops.
  Devices: `23128PC33I_94198452` (`2027-01-01 22:36:31` to `22:36:39`, `com.google.android.apps.youtube.music`, `status=stuck steps=8`) and `HD1901_04cdd0e1` (`2027-01-01 05:08:10` to `05:08:14` and `05:08:57`, `app.morphe.android.apps.youtube.music`).
- [ ] I-023: WhatsApp direct send times out (`sawSend=false sawEntry=false`) on Xiaomi Android 15 when the target chat does not open in time.
  Device: `23128PC33I_94198452` (`2027-01-01 22:39:59` for `Son`, `22:40:51` for `Shrikha`).
  A later send at `22:41:27` succeeded (`sent=true`) once the chat was already open on screen.
- [ ] I-024: Uber ride flow gets stuck (`ride stuck=drop_type` and `ride stuck=home`) and loops `tap 10` and empty `type 10 ` when `#edit_text` already holds the destination.
  Device: `A059_5ac08797` (`2026-12-31 15:26:34`, `15:27:02` to `15:27:06`).
- [ ] I-025: Turning Do Not Disturb off scrolls five times and ends `status=stuck steps=5`.
  Device: `HD1901_04cdd0e1` (`2027-01-01 07:13:29`).
- [ ] I-026: Wrong-contact selection, chat-header tap, and garbled translation on `23128PC33I_94198452`.
  At `22:34:17`, `"Shrikha-க்கு call பண்ணுங்க <phone-number>."` matched three `Shrikha` contacts and dialed without confirming which one.
  At `22:41:35`, `"அக்கா அவன் இன்னும் reply பண்ணலம்மா."` planned `Selvi Sister Coll`, tapped the open `Shrikha` chat header (`chat_header_blocked`), and summarized `Shrikha` instead.
  At `22:36:57`, Sarvam translate returned `"Youcan'tbeeldthat,Mayawithoutyou,boys."` with no spaces.
- [ ] I-027: Synchronous `loadContacts()` delays voice mic start by over a second on first turn after permission grant.
  Device: `23128PC33I_94198452` (`2027-01-01 22:32:28` took `811ms`, `22:38:58` took `1247ms`).
- [ ] I-028: Stop action gave no audible tone and skipped vibration when Maya was only speaking or confirming.
  Device: `23128PC33I_94198452` (`2027-01-01 22:37:05`, `22:37:14`, `22:34:00`).
  Root cause: `MayaService.stopTask()` checked only `running || recording || transcribing` and omitted `audioIO.isPlaying() || activeStreamTts != null || overlay?.isConfirmPending()`, and never played a stop tone.
  Also related: `needs_input` (`22:28:50`) and rejected `"Maya."` / `no_audio` replies speak `"திரும்ப சொல்லுங்க."` without reopening the mic.
