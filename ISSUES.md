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


