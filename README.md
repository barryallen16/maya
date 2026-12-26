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
Say "Hey Maya" (openWakeWord + Silero VAD on phone mic, foreground mic service) or tap mascot
  -> Cached wake cue before BT SCO switch
  -> AudioIO (16 kHz PCM, BT headset mic routing, 16x gain cap, peak-limited to 28000 above 8x, Silero VAD)
  -> saaras:v4 (translit STT, keeps Tanglish/Hinglish/Tenglish in romanized letters)
  -> QuickIntents (0ms exact English timers, alarms, Wi-Fi, Bluetooth, Display, Settings)
     OR MayaPlanner (sarvam-105b-conversations JSON turn + ConversationSession with turnEpoch)
       -> reply (speaks directly)
       -> ask (speaks question, overlay Cancel/Reply card, listens, re-plans)
       -> tasks[] (sequential quick intents and interactive AgentLoop runs)
          -> AgentLoop (Action.Ask, fresh tree re-capture, wrong WA chat row guard)
          -> qwen38-27b (720px JPEG fallback when screen tree is empty or model replies look)
  -> SafetyGate (local rules + sarvam-prism noul risk check + Approve/Deny/Revise confirm card)
  -> bulbul:v4-flash (gokul_ta_narration, ta-IN, 24 kHz spoken reply)
  -> 6s silent follow-up listening window (no wake word needed for next turn)
```

Everything runs inside one `AccessibilityService` (`app.maya.agent.service.MayaService`).
Pressing Volume Down bumps `turnEpoch` and stops active recording, playback, confirmation prompts, and in-flight HTTP requests.

## Sarvam AI models used

| Model | Endpoint | Role |
|---|---|---|
| `saaras:v4` | `/speech-to-text` | Speech recognition in `translit` mode |
| `mayura:v1` | `/translate` | Checks Indic-script confirm words with `source_language_code: "auto"` without overwriting drafts |
| `sarvam-105b-conversations` | `/v2/chat/completions` | `MayaPlanner` JSON turn and screen-tree action loop with `reasoning_effort: "none"` |
| `sarvam-105b` | `/v2/chat/completions` | Available in `SarvamClient`; not called on the hot loop |
| `qwen38-27b` | `/v2/chat/completions` | Vision fallback using downscaled JPEGs (max 720px wide, quality 75) |
| `sarvam-prism` | `/v2/systemone` | `noul` risk probabilities for taps not covered by local rules |
| `bulbul:v4-flash` | `/text-to-speech` | Spoken replies with `gokul_ta_narration` (`ta-IN`) at 24 kHz |

No other model provider is called.

## Current status and honest limits

Checked on a OnePlus 7T (`HD1901`, Android 12, API 31, `arm64-v8a`):

- Exact English quick intents match before calling `MayaPlanner` and check `resolveActivity` first.
When two clock apps handle `SET_ALARM` or `SET_TIMER` (OnePlus Clock and Google Clock on this phone), Android opens the picker and Maya asks you to finish choosing instead of claiming the alarm or timer was set.
- `ConversationSession` keeps recent turns, active contact/draft context, queued tasks, and monotonic `turnEpoch` across a 90-second idle window.
- WhatsApp sends read the recipient and draft aloud and accept `send`, `cancel`, or a spoken or tapped `Reply` edit that updates the draft or contact and re-confirms.
Silence or mic failure waits for a manual tap and cancels on timeout.
All other sends, replies, payments, purchases, subscriptions, deletes, and removals require a manual tap.
- Sensitive apps are blocked across all visible windows and inside `openApp`, including Paytm, PhonePe, Google Pay, SBI YONO, HDFC, IDBI, Axis, Kotak, Groww, Zerodha, MobiKwik, MetaMask, DigiLocker, password managers, and authenticators.
- Wake word uses openWakeWord ONNX plus Silero VAD inside a foreground microphone service, speaks a cached Tamil cue before switching to BT SCO, and uses a 16x gain cap (peak-limited to 28,000 when gain exceeds 8x) for quiet Bluetooth headset mics.
- Classic Bluetooth `bt_sco` routing works on this phone; LE Audio (`TYPE_BLE_HEADSET`) headsets are untested.

### Does not work with yet

- Non-Tamil spoken replies and voice prompts (TTS currently uses `gokul_ta_narration` / `ta-IN` and Tanglish phrases).
- Always-on wake word over a Bluetooth headset mic (stays on the phone mic to avoid forcing call-mode audio).
- Full-duplex streaming voice with mid-sentence acoustic echo cancellation.
- Encrypted Keystore storage for the Sarvam API key (currently in `MODE_PRIVATE` `SharedPreferences`).
- `armeabi-v7a` or emulator x86_64 builds (`abiFilters` targets `arm64-v8a`).
- Shortcut replay caching and a second vision model.
- Instrumented Android tests covering `MayaService`, `ActionExecutor`, `OverlayController`, and `WakeWordDetector`.

## Privacy and data boundaries

Your Sarvam API key, extra sensitive apps, and trusted contact names stay in local Android `SharedPreferences` (`maya_prefs`).
Optional `READ_CONTACTS` is used only on-device for fuzzy local contact matching (up to 5,000 entries).
Voice requests send only static app keyterms (`STT_KEYTERMS`) and user-saved trusted contact names to Sarvam `keyterms`, never your full phonebook or installed app list.
Logs in `maya_raw.log` and logcat record only timings, sizes, status codes, action verbs, and package names, never transcripts, prompts, contacts, questions, answers, drafts, or screen text.
Audio and compact screen trees wrapped in `<screen_content>` are sent only to Sarvam AI endpoints when you trigger a command.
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
