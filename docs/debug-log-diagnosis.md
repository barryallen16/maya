# Debug log diagnosis workflow

Follow this workflow when pulling tester logs from `adhi`, finding root causes, fixing bugs, and verifying fixes on a plugged-in Android phone.
Never print or commit secrets from `.env`, and never push or publish a GitHub release unless the user asks for it.

## 1. Check and pull logs from `adhi`

Tester devices upload delta `.zip` bundles to `https://maya-api.isroot.in/api/logs`.
The server is `/home/ubuntu/maya-proxy/server.py` (systemd unit `maya-proxy.service`).
It streams uploads to disk in 64 KB chunks with no file size cap and stops accepting uploads with HTTP `507` only if free disk drops below 5 GiB (`MIN_FREE_BYTES`).
Each device gets its own folder under `/home/ubuntu/maya-proxy/logs/<device_id>/`.

List what arrived and check disk and service health:

```powershell
ssh -o BatchMode=yes adhi "ls -lhR /home/ubuntu/maya-proxy/logs/; df -h /; systemctl is-active maya-proxy.service"
```

Pull a device folder into a scratch directory (never into the repo), extract zips in filename order, and stitch `maya_raw.log` together with `meta.json` and the media folders:

```powershell
$dest = "<scratch>\pulled-logs"
scp -o BatchMode=yes -r "adhi:/home/ubuntu/maya-proxy/logs/<device_id>" $dest
```

Inside each zip:
- `meta.json` identifies `deviceId`, `versionName`, `versionCode`, `buildType`, `manufacturer`, `model`, `android`, and `sdk`.
- `maya_raw.log` holds timestamped lines in chronological order.
- `voice_logs/*.wav` holds raw input microphone audio.
- `screen_logs/*.jpg` holds screenshots captured whenever `askVision` runs.
- `tts_logs/*.wav` holds synthesized reply audio (both streaming and non-streaming paths).

Every media file links directly from its log line:
- Input audio: `[mic] end ... wav=.../voice_logs/<file>.wav`
- Vision image: `[vision_req] ... shot=.../screen_logs/<file>.jpg`
- Spoken reply: `[tts_play] ... saved=.../tts_logs/<file>.wav` or `[tts_synth] ... saved=.../tts_logs/<file>.wav`

Check that the media counts match the log lines before diagnosing.
Empty `tts_logs` or `screen_logs` when those features ran signals a capture bug.

## 2. Read the full log and listen to the audio

Read the entire stitched `maya_raw.log` first.
Then listen to the `.wav` files in `voice_logs/` (and `tts_logs/` when checking pronunciation or truncation) alongside the exact `[stt]`, `[translate]`, `[plan_req]`, `[plan_res]`, `[llm_req]`, `[llm_res]`, and `[result]` lines.

Compare what the speaker actually said against what Sarvam STT transcribed before blaming the planner or agent.
Separate each failure by stage:
- Network or DNS (`UnknownHostException`, `IOException`, HTTP status errors)
- Audio capture or wake word (`mic_stats`, `rms`, `peak`, `vadMean`, `scoWaitMs`)
- STT accuracy (heard wrong words, wrong language, or dropped a word)
- Translation accuracy (`[translate]` flipped direction or mangled a term)
- Dialogue state and slot filling (`rebuild` traps, stale pending state, rejected short answers like `"Yes"` or `"சரி"`)
- Planner output (wrong tool, missing slot, dropped part of the request)
- Deterministic flow or UI agent loop (stale nodes, non-editable inputs, read-only chats, blind coordinate guesses)
- Reply speech and UX (`needs_input` or `failed` speaking misleading text)

## 3. Record issues and fix approaches

Record open and solved issues in [ISSUES.md](ISSUES.md).
For each issue, record:
- Timestamp, device ID, and linked `.wav` or `.jpg` filename
- Symptom observed by the user
- Root cause tied to a file and line number
- Fix approach and whether it is verified on device

Mark an item `[x]` in [ISSUES.md](ISSUES.md) only after tests pass and the replay succeeds on the phone.
Record the chosen approach and rejected workarounds in [FIXES.md](FIXES.md) so future agents do not repeat them.

## 4. Fix root causes generally

Prefer fixes that work for every user and every phone.
Do not hardcode personal contact names, local places, or one-off phrases into `STT_KEYTERMS` or prompts.
Universal app feature words (like `Poll`, `Reel`, `Unread`, `Reminder`) belong in base `STT_KEYTERMS`; user-specific names come dynamically from contacts, installed apps, and `MessageListener` notifications.

Before writing code, read every caller around the bug so the fix sits at the single shared seam with the smallest diff.
Never put SSH credentials or server shell access inside the Android app.
Never cap or drop local raw logs when debug logging is enabled.

## 5. Build, test, and install on the phone

Run targeted unit tests and build the debug APK using the shared `maya-debug.keystore` from `..\maya\maya-debug.keystore` so in-place updates preserve device logs and settings:

```powershell
Copy-Item "..\maya\maya-debug.keystore" "maya-debug.keystore" -Force
.\gradlew.bat :core:understand:test :app:testDebugUnitTest --tests app.maya.agent.service.Phase3SafetyTest --tests app.maya.agent.rebuild.RebuildTurnEngineTest :app:assembleDebug
$exit = $LASTEXITCODE
Remove-Item "maya-debug.keystore" -Force -ErrorAction SilentlyContinue
if ($exit -ne 0) { exit $exit }
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Remove the temporary `maya-debug.keystore` copy right after the build finishes.

## 6. Replay failing audio live on the phone

Debug builds include `DebugCommandReceiver` (`app.maya.agent.DEBUG_RUN`), which feeds a real `.wav` file straight through Maya's mic, STT, planner, executor, and TTS pipeline.
Use `dryrun true` so tests do not spam real timers, messages, or calls.
Use `fresh false` when verifying that a previous turn did not leave stuck pending state behind.

```powershell
adb shell "am broadcast -a app.maya.agent.DEBUG_RUN -n app.maya.agent/.debug.DebugCommandReceiver --es audio '/data/user/0/app.maya.agent/files/voice_logs/<clip>.wav' --ez dryrun true --ez fresh true"
```

Wait for the turn to finish, then inspect the live device log and saved audio:

```powershell
adb shell "run-as app.maya.agent tail -n 30 files/maya_raw.log"
adb shell "run-as app.maya.agent ls -lh files/tts_logs/"
```

Verify all three outcomes:
1. The exact prior failure path no longer happens.
2. Unrelated follow-up commands execute cleanly with `fresh false`.
3. Every new turn links its input `voice_logs/*.wav`, any `screen_logs/*.jpg`, and its output `tts_logs/*.wav`.

## 7. Commit cleanly

Commit each verified fix as a small one-line lowercase commit on the working branch with no agent co-author line.
Confirm `.env` and temporary APK or keystore copies are never staged.
Leave pushing and releasing to GitHub until the user asks.
