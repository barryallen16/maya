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
