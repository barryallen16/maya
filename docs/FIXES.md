# Fix approaches

Companion log to [ISSUES.md](ISSUES.md).
Records why each fix was chosen and which workarounds were rejected.

## I-001: `MainActivity` reset debug logging

- Problem: `MainActivity.onCreate` called `RawLog.init(this)` with default `false`, turning off logging even in debug builds until a service re-ran `init`.
- Approach: persist `debug_logging_enabled` in `maya_prefs`, default to `BuildConfig.DEBUG`, and make every entry point (`MainActivity`, `MayaService`, `MayaRecognitionService`, `AssistTriggerActivity`) call `RawLog.init(context, RawLog.isEnabled(context))`.
- Commit: `9204892`.

## I-002: Release logcat transcript leak

- Problem: `MayaSpeech.kt:475` called `Log.d` directly with the full transcript.
- Approach: deleted the redundant line because line 447 already logs `stt ok ... text="..."` through `RawLog` when debug logging is enabled.
- Commit: `9204892`.

## I-003 and I-004: `rebuild` timer `DURATION` trap and rejected short replies

- Problem: debug builds ran `rebuildBridge.handle()` before `ConversationFlow.isCancelOrStop()`, kept `Slot.DURATION` pending even when `RuleTier` missed it, and `flowPending()` ignored `rebuildBridge.hasPending()`.
- Approach:
  1. Check `ConversationFlow.isCancelOrStop()` first and clear `rebuildBridge` pending state on cancel.
  2. Escape `rebuildBridge` when `ConversationFlow.looksLikeFreshCommand()` matches.
  3. Inside `RebuildTurnEngine.handle()`, check `active.state.pending?.slot == Slot.DURATION` before speaking; if missing, clear pending state and return `null` so the normal planner handles it.
  4. Clear pending state and return `null` on `POLICY_ASK_HEARD_NOT_FOUND` so failed slot fills never loop.
  5. Add missing English and Tamil number and unit words in `AlarmTimerRules.kt` (`fifteen`..`sixty`, `mins`, `nimishathukku`, `nimishangal`).
  6. Include `BuildConfig.DEBUG && rebuildBridge.hasPending()` in `flowPending()` so short answers like `"Yes."` or `"சரி."` pass `AppMatcher.isUsableCommand`.
- Rejected: leaving `rebuild` to speak `"DURATION எது?"` and patching individual utterances.
- Commit: `d384077`.

## I-005: WhatsApp read-only group loop

- Problem: when a WhatsApp group shows `#read_only_chat_info` with no `#entry` box, the agent repeatedly emitted `tap 3` on the chat header.
- Approach: add an early return in `AgentLoop.kt` that checks for `read_only_chat_info` and absence of `:id/entry`, logs `readonly_group_abort`, and returns `LoopResult("failed", step, "Only admins can send messages in this WhatsApp group.")`.
- Commit: `d384077`.

## I-006: Missing streamed TTS logs

- Problem: `StreamingTts` returned before `RawLog.saveTtsAudio`, leaving `tts_logs/` empty for normal streamed turns.
- Approach: wrap the streamed PCM bytes with `AudioIO.wrapWav(...)`, save them via `RawLog.saveTtsAudio`, and log `saved=...` on the `tts_play` line.
- Commit: `d384077`.

## I-007: Rapido blind `point 500 500` fallback and bad `needs_input` speech

- Problem: `RideFlow.dropFallback` explicitly suggested using `point` on non-editable fields, causing the LLM to guess screen center `(500, 500)` and pick the wrong location; `speakOutcome` then ignored `result.summary` and spoke `"புரியல, திரும்ப சொல்லுங்க."`.
- Approach: rewrite the fallback instruction to forbid blind `point 500 500` coordinates, and make `speakOutcome` speak `result.summary` when non-blank for `needs_input`.
- Commit: `d384077`.

## I-008: Trailing `", முடிஞ்சிடுச்சு."` on failed messages

- Problem: `Phrases.tamilOutcome` defaulted every unmatched string to `"$s, முடிஞ்சிடுச்சு."`, making failures sound completed.
- Approach: add `appendDone: Boolean = true` to `Phrases.tamilOutcome` and pass `appendDone = result.status == "done"` from `MayaService.speakOutcome`.
- Commit: `1e1b526`.

## I-009: Instagram reel sender list noise

- Problem: the LLM included feed posts and non-reel chats when answering who sent reels.
- Approach: update `app/src/main/assets/playbooks/instagram.txt` to require Messages (`#direct_tab`) and restrict output to rows that explicitly say `"Sent a reel to you"`.
- Commit: `1e1b526`.

## I-010: STT keyterms policy

- Problem: STT misheard `"poll"` as `"call"` and missed common app feature words.
- Approach: add only universal feature words (`Reminder`, `Poll`, `Reel`, `Reels`, `Unread`, `WhatsApp`, `Instagram`) to base `STT_KEYTERMS`.
- Rejected: hardcoding personal names or local place names (`Munnar`, `Koyambedu`, `CMBT`, `Ashitha`), because those fail for every other user.
- Commit: `1e1b526`.

## Log collection backend on `adhi`

- Problem: testers needed full raw logs (text, input WAV, screenshots, TTS WAV) sent to the VPS without putting SSH keys inside the APK or risking a full disk.
- Approach: extend `/home/ubuntu/maya-proxy/server.py` (`https://maya-api.isroot.in/api/logs`) with a token-authenticated streaming upload handler (64 KB chunks to disk, `PK` zip check, per-device directory, 5 GiB `MIN_FREE_BYTES` disk guard returning HTTP `507`).
  On device, manual export zips all files on disk with no cap; auto-upload sends debounced delta zips and advances its offset only after HTTP `200`.
- Rejected: SSH from the Android app to the VPS (exposes shell access inside the APK), buffering whole zips in RAM (exceeds the `64M` systemd memory limit), and capping/evicting local raw logs.
- Commits: `821a8fa`, `961e1c8`.
