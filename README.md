<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="56" alt="Maya logo" />

# Maya

Android voice and screen agent that runs everyday phone chores from Telugu, Hindi, Tamil, English, or code-mixed speech using Sarvam AI only. Spoken replies follow the language you spoke by default (Auto), or you can pin Tamil, Hindi, Telugu, or English in Settings.

`v0.1.0` · `Android 11+ (API 30) arm64-v8a` · `25.81 MB APK` · `MIT`

Built for the Sarvam Year-End Hackathon (Resolution 05: Stop Procrastinating).
See [VISION.md](VISION.md) for acceptance rules and safety boundaries.

## Install

Download `maya-v0.1.0-arm64-v8a.apk` from Releases and sideload it onto an Android 11+ `arm64-v8a` phone, or build from source:

```bash
git clone https://github.com/barryallen16/maya.git
cd maya
./gradlew testDebugUnitTest assembleDebug
./gradlew installDebug
```

Open Maya, turn it on under Settings -> Accessibility -> Maya, paste your Sarvam AI key from `indus.sarvam.ai`, and allow microphone access.
You can also turn on the `"Hey Maya"` wake word and add exact comma-separated WhatsApp contact names whose sends can auto-send after a short voice grace (yes or silence sends; no cancels). Untrusted and non-WhatsApp sends always require a physical Allow tap.

Note: release APKs in this repo are currently debug-signed, so they install directly without Play Store setup.

## How it works

```text
Say "Hey Maya" (on-device openWakeWord ONNX on phone mic) or tap floating mascot
  -> AudioIO (16 kHz PCM, BT headset mic routing, 1.4s RMS silence auto-stop)
  -> saaras:v4 (codemix STT)
  -> mayura:v1 (translates non-ASCII speech to en-IN)
  -> QuickIntents (timers, alarms, Wi-Fi, Bluetooth, Display, Settings in <100ms)
     OR 10-step AgentLoop (numbered screen tree with #viewId hints + NO_CHANGE stuck guard)
       -> sarvam-105b-conversations (action planning; reasoning-off flag not passed)
       -> qwen38-27b (720px JPEG fallback when screen tree is empty or model replies look)
  -> SafetyGate (local risky-word rules + sarvam-prism noul risk check + confirm card)
  -> bulbul:v4-flash (reply language, 24 kHz spoken reply)
```

Everything runs inside one `AccessibilityService` (`app.maya.agent.service.MayaService`).
Pressing Volume Down stops active recording, playback, confirmation prompts, and in-flight HTTP requests immediately.

## Sarvam AI models used

| Model | Endpoint | Role |
|---|---|---|
| `saaras:v4` | `/speech-to-text` | Speech recognition in `codemix` mode across Indian languages |
| `mayura:v1` | `/translate` | Translates non-ASCII transcripts to `en-IN` before planning |
| `sarvam-105b-conversations` | `/v2/chat/completions` | Main screen-tree action loop (reasoning-off flag is not passed) |
| `sarvam-105b` | `/v2/chat/completions` | Kept in `SarvamClient` for reasoning calls; not used on the hot loop |
| `qwen38-27b` | `/v2/chat/completions` | Vision fallback using downscaled JPEGs (max 720px wide, quality 75) |
| `sarvam-prism` | `/v2/systemone` | Calibrated `noul` risk probabilities for ambiguous taps |
| `bulbul:v4-flash` | `/text-to-speech` | Spoken replies in the reply language (Auto or pinned Tamil/Hindi/Telugu/English) at 24 kHz |

No other model provider is called.

## Receipts and honest limits

Measured on a OnePlus 7T (Android 12, API 31):

| Path | Observed result |
|---|---|
| `QuickIntents` (timers, settings) | 55-74ms end to end, zero model calls |
| `sarvam-105b-conversations` loop | 221-494ms per step, 2.33s full WhatsApp send |
| `sarvam-prism` (`noul`) | ~100-300ms risk check, fails closed when missing |
| Trusted WhatsApp auto-send | voice grace window (2.8 s max), skips Prism, stops after `Send` succeeds |
| `"Hey Maya"` wake word | `wake_score=0.993` and `0.992` -> `wake_triggered` (2.83 MB ONNX) |
| `qwen38-27b` vision fallback | `vision_call bytes=88810` |
| APK size (`arm64-v8a` only) | 25.81 MB (down from 78.77 MB) |

### Works with

- Android 11+ `arm64-v8a` devices with a Sarvam AI API key.
- On-device `"Hey Maya"` wake word on the phone mic while keeping Bluetooth music audio clear.
- Bluetooth headset mic routing for voice commands (`setCommunicationDevice` on API 31+, `startBluetoothSco` on API 30).
- One bounded ~5 s follow-up turn after a completed task, so you can chain the next chore hands-free.
- Reminder-only scheduled tasks: say or type `message Amma at 9 pm` and Maya posts a notification at that time; tapping it runs the task live with normal confirmations. Nothing runs unsupervised in the background.
- 12 cut-paper mascot expressions with a white-border toggle and a separate blushing bow launcher icon.
- Tonal card and pill UI with cobalt and lavender palette.

### Does not work with yet

- Always-on wake word over a Bluetooth headset mic (stays on the phone mic to avoid forcing call-mode audio).
- Verified live playback test of `gokul_ta_narration` (`bulbul:v4-flash`) over phone speaker and Bluetooth headset.
- Live playback of the Hindi, Telugu, and English Bulbul speaker names (unverified until checked against Sarvam TTS docs).
- Final demo-video run of an untrusted WhatsApp confirm card.
- `armeabi-v7a` or emulator x86_64 builds (`abiFilters` targets `arm64-v8a`).
- Shortcut replay caching.

## Privacy and data boundaries

Your Sarvam API key, trusted contact names, and private transcripts stay in local Android `SharedPreferences` (`maya_prefs`).
Maya has no analytics, no telemetry, no backend relay, and no committed secrets.
Audio and compact screen trees are sent only to Sarvam AI endpoints when you trigger a command.
Debug builds write a local `maya_raw.log` (2 MB, rotated to `maya_raw.prev.log`) containing transcripts and goals only; screen content, element labels, contact names, and typed text are never logged. Release builds write no file log.

## Requirements

- Android 11 (API 30) or newer, `arm64-v8a`
- JDK 17 and Android SDK (API 35) to build from source
- A Sarvam AI API key from `indus.sarvam.ai`

## Test and feedback

If Maya misreads a screen or fails on a device, open an issue with your phone model, Android version, and output from:

```bash
adb logcat -d -s Maya
```

Debug builds write `files/maya_raw.log` (2 MB, rotated to `maya_raw.prev.log`) with transcripts and goals only; screen content, element labels, contact names, and typed text are never logged. Release builds write no file log, only logcat output.

Privacy warning: logs and `adb logcat` output can still contain spoken transcripts, goals, and spoken replies. Review and redact them before posting publicly.

## License

MIT - [github.com/barryallen16/maya](https://github.com/barryallen16/maya)
