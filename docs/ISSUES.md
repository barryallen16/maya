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
- [ ] I-018: When `READ_CONTACTS` permission is off, Maya asked `"யாருக்கு அனுப்பணும்?"` or falsely spoke `"சரி, message அனுப்பிட்டேன்."` instead of telling the user to enable Contacts.
  Device: `23128PC33I_94198452` (Xiaomi, Android 15, `v0.3.8`), clips `20270101_222935_123_cmd.wav` and `20270101_222954_973_cmd.wav`.
  Root cause: `loadContacts()` returned `emptyList()` when `READ_CONTACTS` was denied without checking permission in `MayaContactsAndMemory.kt` and `MayaPlannerRunner.kt`.
  Commit: `31713dc` (fixed in code, pending live re-test on phone).
- [ ] I-028: Stop action gave no audible tone and skipped vibration when Maya was only speaking or confirming.
  Device: `23128PC33I_94198452` (`2027-01-01 22:37:05`, `22:37:14`, `22:34:00`) and `HD1901_04cdd0e1` (`2027-01-01 05:07:23`, `05:09:00`, `05:22:02`, `09:52:36`).
  Root cause: `MayaService.stopTask()` omitted `audioIO.isPlaying()`, `activeStreamTts != null`, and `overlay?.isConfirmPending()`, and never played a stop tone.
  Commit: `f1c0ee3` (stop feedback fixed in code, pending live re-test; mic auto-reopen after `needs_input` and rejected `"Maya."` replies remains open under `I-021`).
- [ ] I-020: Planner spoke its optimistic `say` string even when a later step was `contact="ask"`, dropped, or pending.
  Device: `23128PC33I_94198452` (`2027-01-01 22:29:38`, `20270101_222942_530_clone.wav`) and `HD1901_04cdd0e1` (`2027-01-01 05:08:30`, `"play pannitten"`).
  Root cause: `Planner.kt:1037-1040` dropped `whatsapp_message(contact="ask")` while keeping `open_app`; `Planner.kt:678-683` cleared `PREMATURE_PAST_SAY` only for `UiTask`.
  Commit: `76a4c84` (fixed in code, pending live re-test on phone).
- [ ] I-029: Critical safety bug - confused `"ஹன்?"` (`"Huh?"`) parsed as `ALLOW` on WhatsApp send confirmation.
  Device: `23128PC33I_94198452` (`2027-01-01 22:39:59`, clip `20270101_223959_525_yesno.wav`).
  Root cause: `SafetyGate.kt:375,391-397` included bare `"han"` in `ALLOW_WORDS` and `tokenize()` stripped `"?"`.
  Commit: `d558751` (fixed in code, pending live re-test on phone).
- [ ] I-030: Critical STT keyterm dump triggered false payment refusals on non-payment commands.
  Device: `HD1901_04cdd0e1` (`2027-01-01 07:12:22` clip `20270101_071222_222_cmd.wav`, `09:52:44` clip `20270101_095244_351_cmd.wav`).
  Root cause: `MayaSpeech.kt:248-259` included sensitive/payment apps in `STT_KEYTERMS` and accepted verbatim keyterm dumps before `isPaymentRequest`.
  Commit: `d558751` (fixed in code, pending live re-test on phone).
- [ ] I-031: WhatsApp confirmation TTS sounded like sending money (`"ஆயிரம் ருபீஸ் அனுப்பட்டுமா?"`) and double-punctuation caused run-on reads.
  Device: `23128PC33I_94198452` (`2027-01-01 22:41:24`, clip `20270101_224124_767_clone.wav`).
  Root cause: `MayaPlannerRunner.kt:351,353` omitted `"message"` before `அனுப்பட்டுமா?` and appended `, ` blindly after `step.text`; `Planner.kt:739` kept trailing Tamil wrapper tails.
  Commit: `76a4c84` (fixed in code, pending live re-test on phone).
- [ ] I-032: WhatsApp send failure spoke two redundant TTS lines back to back (`"Message அனுப்ப முடியல."` then `"அது முடியல."`).
  Device: `23128PC33I_94198452` (`2027-01-01 22:40:06` + `22:40:09`, `22:40:59` + `22:41:01`).
  Root cause: `MayaContactsAndMemory.kt:377` spoke failure before returning `execute_failed`, and `MayaPlannerRunner.kt:551-564` spoke `step_failed` again.
  Commit: `76a4c84` (fixed in code, pending live re-test on phone).
- [ ] I-033: `MayaScreenBridge.kt:388` omitted `mode = PHRASE_TRANSLATE_MODE`, producing formal literary Tamil in spoken screen summaries.
  Device: `23128PC33I_94198452` (`2027-01-01 22:41:39.294`) and `HD1901_04cdd0e1` (`20270101_050648_985_clone.wav`).
  Commit: `02c1781` (fixed in code, pending live re-test on phone).
- [ ] I-051: Google Tasks accessibility dumps inside `maya_raw.log` included the tester's Gmail address in `#selected_account_disc`.
  Device: `HD1901_04cdd0e1`.
  Commit: `d558751` (`RawLog.log` now redacts emails to `[email]` before logcat chunking and disk write; pending live check).
- [ ] I-026: Direct call ignores dictated digits and asks identical disambiguation prompts; wrong-chat summary ignores target mismatch.
  Device: `23128PC33I_94198452`.
  At `22:34:17` (`20270101_223417_707_cmd.wav`), `DirectCommands.kt:193-196,230-241` captured `"Shrikha on <phone-number>"` as the name, ignored the spoken digits, matched three `Shrikha` contacts (`ambiguous:0.95,0.95,0.95`), and `MayaContactsAndMemory.kt:211-218,229-239` asked the identical prompt before dialing a saved contact.
  At `22:41:35` (`20270101_224135_055_followup.wav`), planner picked `Selvi Sister Coll`, `AgentLoop.kt:907-912` blocked tapping the open `Shrikha` chat header, and `AgentLoop.kt:174-182` accepted `Done` summarizing `Shrikha`'s outgoing message as if it were `Selvi Sister Coll`'s reply.
  Commits: `2fcf0cf`, `f0a1aca`, `3affaec` (fixed in code with digit parsing, multi-match disambiguation, and wrong-chat `Done` guard; pending live re-test on phone).
- [ ] I-034: `SafetyGate` false-positives on `"Post"` in street addresses and truncates confirmation labels mid-word.
  Device: `A059_5ac08797` (`2026-12-31 15:24:47`, `15:25:42`, clip `20261231_152529_401_cmd.wav`).
  Root cause: `SafetyGate.kt:55` matches `"Post"` in `Wonderla Chennai Quarters · Post, Illalur...`, and `SafetyGate.kt:339` uses `.take(48)` which cuts words off (`"Contain?"`, `"Post, ?"`).
  Also `TaskRunner.kt:115-124` omits `onEvent` on `AgentLoop`, and `15:25:48.191` aborted confirm TTS without logging `[confirm] end`.
  Commits: `2fcf0cf`, `3affaec` (fixed in code with tightened postal regexes, word-boundary truncation, and `TaskRunner` `onEvent`; `[confirm] end` TTS abort logging remains separate in `MayaConfirmAndVoice.kt`; pending live re-test).
- [ ] I-036: `contactCandidates` matches English verbs and common words (`"called"`, `"sent"`, `"year"`, `"off"`), injecting wrong contacts into prompts.
  Device: `HD1901_04cdd0e1` (`2027-01-01 05:07:01`, `05:07:17`, `05:07:59`, `07:12:42`, `09:52:28`, clips `20270101_050716_897_cmd.wav`, `20270101_095228_380_cmd.wav`).
  Root cause: `MayaPlannerRunner.kt:155` and `Planner.kt:1130-1179` (`STOP_WORDS` misses common English verbs/words).
  Commit: `b9b64a5` (fixed in code; pending live re-test on phone).
- [ ] I-037: Timer cancel-and-replace mistranslated `"off"` away, set both timers, falsely said `"timer-a maathitten"`, and got cached in `PlanCache`.
  Device: `HD1901_04cdd0e1` (`2027-01-01 07:12:41`, clip `20270101_071241_030_cmd.wav`, TTS `20270101_071246_090_clone.wav`).
  Root cause: translate dropped `"off"` and reversed order; `PlanCache.kt:28-29` cached the wrong plan.
  Commits: `b9b64a5`, `3affaec` (fixed in code with clause-scoped timer cancel matching, unit boundary fix, and `PlanCache` guard; pending live re-test on phone).
- [ ] I-038: `isChatHeaderMisfire` misses group/poll goals, opening Group Info and Rename dialog on WhatsApp.
  Device: `HD1901_04cdd0e1` (`2026-12-31 14:12:27`, clip `20261231_141220_947_cmd.wav`).
  Root cause: `AgentLoop.kt:907-912` relies on `looksLikePersonMessageGoal` (`:895-905`), which lacks poll and group cues.
  Commits: `f0a1aca`, `3affaec` (fixed in code; `CHAT_INFO_GOAL` without pinned draft bypasses the guard; pending live re-test on phone).
- [ ] I-039: Valid Tamil indirect `whatsapp_message` drafts are downgraded to `Ask("என்ன message அனுப்பணும்?")`.
  Device: `HD1901_04cdd0e1` (`2026-12-31 21:02:36`, clip `20261231_210234_021_cmd.wav`).
  Root cause: `Planner.kt:388-392,935-939,974-982` (`INDIRECT_REQUEST` requires a standalone pronoun and misses Tamil fused third-person suffixes like `"வந்துட்டான்னு"`).
  Commits: `b9b64a5`, `3affaec` (fixed in code with fused third-person suffixes including `ட்டாங்கன்னு`, `னாங்கனு`, `னாங்கன்னு`; pending live re-test on phone).
- [ ] I-042: `MayaSpeech` has no NFKC, emoji, or underscore handle sanitizer, so TTS garbles handles and stylized Unicode names.
  Device: `HD1901_04cdd0e1` (`20261231_135746_207_clone.wav`, `20261231_141536_270_clone.wav`, `20261231_210218_516_clone.wav`).
  Observed: `mr__official__444` read as repeated `"அண்டர்ஸ்கோர் ஆர்டர்ஸ்கோர்..."`, `"Trip"` transliterated as `"ட்ரைப்"`, and stylized Unicode/emoji mangled.
  Root cause: `MayaSpeech.kt:668-680,780-788`.
  Commits: `c1269f3`, `3affaec` (fixed in code with NFKC normalization, handle/underscore cleanup, protected abbreviations/domains, and Indic ZWNJ/ZWJ preservation; pending live re-test on phone).

## Open issues

- [ ] I-011: Sarvam STT mishears Tamil and Tanglish words non-deterministically.
  Evidence from listening to all 122 voice clips:
  `"மூணாவது"` -> `"3-வது"` and `"poll"` -> `"call"` (`20261231_131527_985_cmd.wav`, `20261231_132940_786_cmd.wav`).
  `"கோயம்பேடு"` -> `"Coimbatore"` (`20261231_133017_538_cmd.wav`, `20261231_152625_682_cmd.wav`).
  `"அஷிதா"` or `"ஹர்ஷிதா"` -> `"Harsha-tha"` / `"Adhi Na Self"` (`20261231_133418_114_cmd.wav`, `20261231_133500_563_cmd.wav`).
  `"சன்னு"` -> `"No."` (`20270101_223000_948_cmd.wav`), which silently cancelled a WhatsApp draft.
  `"...ட்டானான்னு கேளு"` -> `"Settings."` (`20261231_210244`, escaped `DraftingMessage` and opened Settings).
  Side-talk `"...சன்னா மனுஷங்க மாதிரி..."` -> `"Settings-னா..."` (`20270101_223926_463_cmd.wav`).
  Imperative Tamil verbs (`"sollu"`, `"pannu"`) are biased toward past tense (`"solluren"`, `"pannen"`) on `HD1901_04cdd0e1` (`20270101_050627`, `050734`, `050830`, `050912`, `071322`, `095228`, `211426`) and `23128PC33I_94198452` (`20270101_222954_973_cmd.wav`).
  Note: do not hardcode personal places or names; use session/dynamic keyterms and STT/prompt tuning.
- [ ] I-012: Sarvam translate mangles domain terms, pronouns, and direction.
  Evidence: `"reels"` -> `"சுழற்பந்தின்"` (`2026-12-31 13:57:30`), `"வீட்ல இருந்து CMBT-க்கு"` -> `"from CMBT for my home"` (`2026-12-31 13:32:40`), pronoun flips (`"my"` -> `"your"`, `"I"` -> `"You"`) on `A059_5ac08797` (`15:24:10` to `15:26:54`), and `"Youcan'tbeeldthat,Mayawithoutyou,boys."` with no spaces on `23128PC33I_94198452` (`2027-01-01 22:36:57`).
- [ ] I-013: Google Tasks drops due time when the full Tamil sentence becomes the task title.
  Evidence: `20261230_212122_321_cmd.wav` (`"நாளைக்கு 10 மணிக்கு படம் இருக்கு ரோகிணில"` created a title with no 10 AM due time).
- [ ] I-014: `stt_stream` occasionally opens slowly (`4.8s-6.3s`) or throws `IOException` on Bluetooth SCO.
  Evidence: `2026-12-31 13:33:25`, `13:33:38`, `13:33:58` (REST STT fallback recovered them).
- [ ] I-015: Follow-up listening is skipped whenever `am.isMusicActive == true`, including non-music turns.
  Evidence: `HD1901_04cdd0e1` (15+ turns across Dec 30, Dec 31, Jan 1), `A059_5ac08797` (`15:26:05`), `23128PC33I_94198452` (`22:29:42`, `22:33:03`).
  Root cause: `MayaService.kt:915`.
- [ ] I-016: Pending log uploads only retry on the next turn or manual button tap, not via WorkManager when the app is killed.
- [ ] I-017: Android provides no public deep link to Google Play Protect, and Accessibility sub-screen targeting works only as a best-effort extra on Pixel/AOSP.
- [ ] I-019: `rebuild` treats Tamil and Tanglish utterances containing `"app"` and `"open"` as `open_app` and speaks `"App is not installed."` / `"app நிறுவப்படவில்லை."`.
  Devices: `23128PC33I_94198452` (`2027-01-01 22:29:12`, `20270101_222912_333_cmd.wav`, `"App open pannanuma?"`) and `A059_5ac08797` (`2026-12-31 15:24:08`, `15:24:31`, `15:25:08`, `"நம்ம Yatri app open பண்ணிட்டு..."` while `in.juspay.nammayatri` was installed).
  Root cause: `DeviceRules.kt:24-29,136-148` matches bare `"app"`/`"appu"` and sets `Slot.APP = "app"`; `DefaultEntityResolver.kt:108-118` returns `NotInstalled`; `RebuildTurnEngine.kt:169-185` refuses.
  Also `ReplyLanguage.kt:122` lacks `"pannanuma"`, so Tanglish `"App open pannanuma?"` answered in English (`20270101_222914_851_clone.wav`).
- [ ] I-021: Single-word `"Maya."` transcriptions are rejected with `"புரியல, திரும்ப சொல்லுங்க."` without reopening the mic, and `needs_input` loops skip listening too.
  Device: `23128PC33I_94198452` (`2027-01-01 22:28:32` to `22:28:50`, `22:32:33`, `22:35:37`, `22:35:54`, `22:36:14`, `22:39:12`, `22:40:18`).
  Root cause: `QuickIntents.kt:273-280` rejects bare `"Maya."`; `MayaService.kt:910` skips follow-up on `status_needs_input_depth_0`; `MayaSpeech.kt:380,461,471` do not reopen the mic after `"திரும்ப சொல்லுங்க."`.
- [ ] I-022: YouTube Music search screens with unlabeled `"Action menu"` rows trap the agent in `recycler_tap_blocked`, `truncate_retry`, and `music_chrome_blocked` loops.
  Devices: `23128PC33I_94198452` (`2027-01-01 22:36:31` to `22:36:39`, `com.google.android.apps.youtube.music`, `status=stuck steps=8`) and `HD1901_04cdd0e1` (`2027-01-01 05:08:10` to `05:08:14` and `05:08:57`, `app.morphe.android.apps.youtube.music`).
  Root cause: `AgentLoop.kt:239-244` (`recycler_tap_blocked`), `AgentLoop.kt:105,136` (160-tok truncation), `AgentLoop.kt:353-366` / `MayaScreenBridge.kt:258` (`music_chrome_blocked`), and `AgentLoop.kt:1103-1125` (`findPlayableMusicRow` null).
- [ ] I-023: WhatsApp direct send times out (`sawSend=false sawEntry=false`) on Xiaomi Android 15 when the target chat does not open in time.
  Device: `23128PC33I_94198452` (`2027-01-01 22:39:59` for `Son`, `22:40:51` for `Shrikha`).
  Root cause: `MayaContactsAndMemory.kt:308-378` 7s timeout; succeeded at `22:41:27` once the chat was already open.
- [ ] I-024: Uber ride flow gets stuck (`drop_type` and `home`), loops `tap 10` and empty `type 10 `, and injects Namma Yatri and Rapido playbooks into Uber.
  Device: `A059_5ac08797` (`2026-12-31 15:26:34`, `15:27:02` to `15:27:06`, clips `20261231_152625_682_cmd.wav`, `20261231_152653_166_cmd.wav`).
  Root cause: `RideFlow.kt:71-75` aborts on `editable=true` `Button` `Type` failure; `RideFlow.kt:275-276,348` misses Uber `#edit_text` and `"Plan your trip"`; `Playbooks.kt:16-35` injects other ride app playbooks via generic word `"ride"` and no `uber.txt` exists.
- [ ] I-025: 15s mic cutoff on Tasks dictation triggered a hallucinated DND request that opened Volume panel instead of DND settings.
  Device: `HD1901_04cdd0e1` (`2027-01-01 07:13:22` to `07:13:29`, clip `20270101_071322_425_cmd.wav`).
  Root cause: user hit `maxMs=15000` while dictating a Tasks bug note; translate mangled it; `Planner.kt:55` maps `dnd` to `"sound"` and `MayaPlannerRunner.kt:967` opens `ACTION_VOLUME` with no DND switch (`status=stuck steps=5`).
- [ ] I-027: Synchronous `loadContacts()` delays voice mic start by over a second on first turn after permission grant.
  Device: `23128PC33I_94198452` (`2027-01-01 22:32:28` took `811ms`, `22:38:58` took `1247ms`).
  Root cause: `MayaContactsAndMemory.kt:135-184`.
- [ ] I-035: `DeepLinks.mentionedPackages` misses mixed-script `"நம்ம Yatri"` / `"நம்ம யாத்திரி"`, causing Play Store to pick an unrelated Mumbai app.
  Device: `A059_5ac08797` (`2026-12-31 15:24:45`, `15:25:31`, clips `20261231_152443_637_cmd.wav`, `20261231_152529_401_cmd.wav`).
  Root cause: `DeepLinks.kt:130-145` (note: `Planner.kt:1202-1203` fixed missing `NAMMA_YATRI` in `CORE_APP_PACKAGES` after `v0.3.7`).
- [ ] I-040: Maps follow-up drops read-back `UiTask` after `Navigate` or clobbers Maps with `WebSearch`.
  Device: `HD1901_04cdd0e1` (`2026-12-31 13:31:19` clip `20261231_133117_460_cmd.wav`, `13:31:36` clip `20261231_133133_055_followup.wav`).
  Root cause: `Planner.kt:671-684,902` (`MAPS_SEARCH_GOAL`) and `MayaPlannerRunner.kt:401-418`.
- [ ] I-041: Instagram DM read-only check wastes steps tapping `#direct_tab` when Messages is already open.
  Device: `HD1901_04cdd0e1` (`2026-12-31 13:57:27`, `14:15:18`, clips `20261231_135720_364_cmd.wav`, `20261231_141512_208_cmd.wav`).
  Root cause: `AgentLoop.kt:744-750,1239` (`isReadOnlyGoal` is English-only and `isTabSwitch` blocks active tabs).
- [ ] I-043: Custom clone TTS artifacts and missing fixed-phrase cache entries across Xiaomi and OnePlus clips.
  Evidence: leading `"ம்..."` hum (`223422_849`, `224041_187`, `224101_734`), ~2x loudness spike (`223253_343` vs `223247_570`), abrupt tails (`trail<=10ms` on 18/23 Xiaomi clips), `"Shrikha"` pronounced `"ஷிகா"`, `"மன்னிக்கவும்"` clipped as `"மன்னிக்கோ"` (`223940_880`), `"Vibe Venuma"` mangled and truncated at `|` (`050842_071`), and 6 uncached calls to `"என்ன பண்ணணும்? திரும்ப சொல்லுங்க."` (slow `firstMs=1545`, missing from `FIXED_PHRASES` in `MayaService.kt:153-164`).
- [ ] I-044: `mem_summary_put` saves unsaid `plan.say` text instead of the actual spoken `PlanStep.Say` text.
  Device: `HD1901_04cdd0e1` (`2026-12-30 20:56:15`, clip `20261230_205612_258_cmd.wav`).
  Root cause: `MayaPlannerRunner.kt:232-236,574`.
- [ ] I-045: Offline turns hit `cacheHit=false` on `offline_mic`, play an error beep instead of voice, and blame the mic.
  Device: `HD1901_04cdd0e1` (10 offline turns, clips 7-10 and 21-26).
  Root cause: `MayaSpeech.kt:438`.
- [ ] I-046: `MessageListener` loses existing notifications on service reconnect.
  Device: `HD1901_04cdd0e1` (`2026-12-31 13:31:52` reported 0 messages after `13:29:23` reconnect).
  Root cause: `MessageListener.kt:26-28,114` does not seed from `activeNotifications` on connect.
- [ ] I-047: Piped multi-action LLM replies execute the wrong first step and leak `</antml>` tags.
  Device: `HD1901_04cdd0e1` (`2026-12-31 13:29:53` through `21:02:12`).
  Root cause: `AgentLoop.kt:1269`.
- [ ] I-048: Wake word false-triggers on low VAD (`0.02-0.06`), including while `doze=true`.
  Device: `HD1901_04cdd0e1` (`2026-12-30 10:23:54`, `2026-12-31 13:14:43`, `21:01:55`).
  Root cause: `WakeWordDetector.kt:231-249`.
- [ ] I-049: Google Tasks read-back drops items (`"Call Naga"`) and exits on Starred tab with 0 items read.
  Device: `HD1901_04cdd0e1` (`2026-12-31 13:32:13`, `21:02:12`).
- [ ] I-050: YT Music `"add to queue"` plays the song instead of opening the Action menu, and foreground-app bias routes `"YouTube-la ..."` to YT Music.
  Device: `HD1901_04cdd0e1` (`2027-01-01 05:21:45` clip `20270101_052145_487_cmd.wav`, `05:08:30` clip `20270101_050830_890_cmd.wav`).
  Also `05:08:58` hit `scroll_abort reason=fg_sensitive` (`ActionExecutor.kt:90-106`) without logging the triggering package.
- [ ] I-052: Low Bluetooth mic gain (`rms=56-264`) clips or drops leading words on `HD1901_04cdd0e1` (`2027-01-01 05:06:59`, `05:07:16`, `05:07:45`, `07:11:48`, `09:52:55`, `09:53:02`, `21:14:02`, `21:14:15`).
