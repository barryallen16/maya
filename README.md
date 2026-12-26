<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="56" alt="Maya logo" />

# Maya

Android voice and screen agent that runs everyday phone chores using Sarvam AI models only.

`v0.1.0` · `Android 11+ (API 30) arm64-v8a` · `MIT`

Built for the Sarvam Year-End Hackathon (Resolution 05: Stop Procrastinating).
See [VISION.md](VISION.md) for scope and safety boundaries.

## Install

Download `maya-v0.1.0-arm64-v8a.apk` from Releases and sideload it onto an Android 11+ `arm64-v8a` phone, or build from source:

```bash
git clone https://github.com/barryallen16/maya.git
cd maya
./gradlew testDebugUnitTest assembleDebug
./gradlew installDebug
```

Open Maya, turn it on under Settings -> Accessibility -> Maya, paste your Sarvam AI key from `indus.sarvam.ai`, and allow microphone access.
You can turn on the `"Hey Maya"` wake word and save comma-separated WhatsApp contact names to bias app routing toward WhatsApp when those names appear.

Note: release APKs in this repo are currently debug-signed with a local gitignored keystore (`maya-debug.keystore`), so they install directly without Play Store setup.

## How it works

```text
Say "Hey Maya" (on-device openWakeWord ONNX on phone mic) or tap floating mascot
  -> AudioIO (16 kHz PCM, BT headset mic routing, 1,400ms RMS silence auto-stop)
  -> saaras:v4 (translate STT, static app keyterms only)
  -> QuickIntents (English timers, alarms, Wi-Fi, Bluetooth, Display, Settings)
     OR mayura:v1 (auto-detects and translates non-ASCII text to en-IN)
     OR 10-step AgentLoop (interactive-first screen tree wrapped in <screen_content>)
       -> sarvam-105b-conversations (action planning, reasoning off)
       -> qwen38-27b (720px JPEG fallback when screen tree is empty or model replies look)
  -> SafetyGate (local risky-word rules + sarvam-prism noul risk check + confirm card)
  -> bulbul:v4-flash (gokul_ta_narration, ta-IN, 24 kHz spoken reply)
```

Everything runs inside one `AccessibilityService` (`app.maya.agent.service.MayaService`).
Pressing Volume Down stops active recording, playback, confirmation prompts, and in-flight HTTP requests.

## Sarvam AI models used

| Model | Endpoint | Role |
|---|---|---|
| `saaras:v4` | `/speech-to-text` | Speech recognition in `translate` mode (default parameter `codemix` unused by voice path) |
| `mayura:v1` | `/translate` | Translates non-ASCII commands and voice replies with `source_language_code: "auto"` |
| `sarvam-105b-conversations` | `/v2/chat/completions` | Main screen-tree action loop with `reasoning_effort: null` and truncation rejection |
| `sarvam-105b` | `/v2/chat/completions` | Available in `SarvamClient`; not called on the hot loop |
| `qwen38-27b` | `/v2/chat/completions` | Vision fallback using downscaled JPEGs (max 720px wide, quality 75) |
| `sarvam-prism` | `/v2/systemone` | `noul` risk probabilities for taps not covered by local rules |
| `bulbul:v4-flash` | `/text-to-speech` | Spoken replies with `gokul_ta_narration` (`ta-IN`) at 24 kHz |

No other model provider is called.

## Current status and honest limits

Checked on a OnePlus 7T (`HD1901`, Android 12, API 31, `arm64-v8a`):

- English quick intents match before translation and check `resolveActivity` first.
When two clock apps handle `SET_ALARM` or `SET_TIMER` (OnePlus Clock and Google Clock on this phone), Android opens the picker and Maya asks you to finish choosing instead of claiming the alarm or timer was set.
- WhatsApp sends with a known contact read the draft aloud and ask you to say send or cancel (or tap below).
Silence or mic failure waits for a manual tap and cancels on timeout.
All other sends, replies, payments, purchases, subscriptions, deletes, and removals require a manual tap.
- Sensitive apps are blocked across all visible windows and inside `openApp`, including Paytm, PhonePe, Google Pay, SBI YONO, HDFC, IDBI, Axis, Kotak, CRED, MetaMask, DigiLocker, password managers, and authenticators.
- Six cached `bulbul:v4-flash` (`gokul_ta_narration`, `ta-IN`) WAV files generated on device.
- Classic Bluetooth `bt_sco` routing works on this phone; LE Audio (`TYPE_BLE_HEADSET`) headsets are untested.

### Does not work with yet

- Non-Tamil spoken replies and voice prompts (TTS currently uses `gokul_ta_narration` / `ta-IN` and Tanglish phrases).
- Always-on wake word over a Bluetooth headset mic (stays on the phone mic to avoid forcing call-mode audio).
- Encrypted Keystore storage for the Sarvam API key (currently in `MODE_PRIVATE` `SharedPreferences`).
- `armeabi-v7a` or emulator x86_64 builds (`abiFilters` targets `arm64-v8a`).
- Bounded follow-up turns (`SarvamClient.followUpTurn` is unwired), shortcut replay caching, and a second vision model.
- Instrumented Android tests covering `MayaService`, `ActionExecutor`, `OverlayController`, and `WakeWordDetector`.

## Privacy and data boundaries

Your Sarvam API key and trusted contact names stay in local Android `SharedPreferences` (`maya_prefs`).
Voice commands send only static app keyterms (`STT_KEYTERMS`), never your installed app list or contact names.
Logs in `maya_raw.log` and logcat record only timings, sizes, status codes, action verbs, and package names, never transcripts, prompts, contacts, or screen text.
Audio and compact screen trees wrapped in `<screen_content>` are sent only to Sarvam AI endpoints when you trigger a command.
`READ_CONTACTS` is not requested.
Maya has no analytics, no telemetry, no backend relay, and no committed secrets.

## Requirements

- Android 11 (API 30) or newer, `arm64-v8a`
- JDK 17 and Android SDK (API 35) to build from source
- A Sarvam AI API key from `indus.sarvam.ai`

## Test and feedback

Run unit tests locally with `./gradlew testDebugUnitTest`.
GitHub Actions runs the same suite on every push and pull request.
If Maya fails on a device, open an issue with your phone model, Android version, and what command failed.

## License

MIT - [github.com/barryallen16/maya](https://github.com/barryallen16/maya)
