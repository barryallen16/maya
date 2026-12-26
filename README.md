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

Maya plans once, acts directly, and only taps through screens when nothing else fits.

```text
Say "Hey Maya" (on-device openWakeWord ONNX) or tap the floating mascot
  -> AudioIO (16 kHz PCM, Silero VAD end-of-speech, longer wait after an unfinished sentence)
     streamed live to saaras:v4 realtime STT (codemix: your own words, names and digits; REST fallback)
  -> 1. Instant rules, no model: timers, alarms (incl. "alarm in 10 minutes"), time and date,
        media keys, volume, torch, navigation, arithmetic, settings screens
  -> 2. Direct calls, no model: "call Jaya" / "Jaya-kku call pannu" / "Jaya ko call karo"
        -> on-phone contact resolver -> spoken yes/no -> call
  -> 3. One planner call: sarvam-105b-conversations (JSON mode) turns the command into tool
        steps (call, WhatsApp message or call, open app, alarm, navigate, YouTube/web search,
        media, volume, torch, settings, read screen, answer, ask) that run directly
  -> 4. Screen agent only for what is left (AgentLoop on the screen tree, qwen38-27b vision
        fallback), started on the right screen with a concrete goal
  -> SafetyGate (local rules + sarvam-prism risk check + confirmation)
  -> bulbul:v4-flash spoken reply (ta-IN)
```

Every call and message needs an explicit spoken "yes" first; silence or anything unclear
cancels. Maya never moves money. If something is missing ("message pannu"), Maya asks and
listens for the answer without the wake word.

| Read more | |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Pipeline, components and safety model, with diagrams |
| [research/](research/README.md) | Evidence behind each design choice: device-log analysis, benchmarks, evaluations, references |
| [tools/device-tests/](tools/device-tests/README.md) | End-to-end phone tests that check real outcomes (dry run; nobody is called or messaged) |
| [testing/](research/13-e2e-test-automation.md) | Emulator test loop for CI: scenarios, stub apps, Sarvam record/replay mock, voice input |

Everything runs inside one `AccessibilityService` (`app.maya.agent.service.MayaService`), plus an
optional notification listener (`MessageListener`) for reading and replying to messages by voice.
Pressing Volume Down stops active recording, playback, confirmation prompts, and in-flight HTTP requests.

## Sarvam AI models used

| Model | Endpoint | Role |
|---|---|---|
| `saaras:v4` | `/speech-to-text-realtime/ws`, `/speech-to-text` | Streaming speech recognition in `codemix` mode with keyterms; REST upload as fallback |
| `mayura:v1` | `/translate` | Translates non-ASCII commands and voice replies with `source_language_code: "auto"` |
| `sarvam-105b-conversations` | `/v2/chat/completions` | One-call planner (JSON mode) and the screen-tree action loop, `reasoning_effort: none` |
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
- Shortcut replay caching and a second vision model.
- Instrumented Android tests covering `MayaService`, `ActionExecutor`, `OverlayController`, and `WakeWordDetector`.

## Privacy and data boundaries

Your Sarvam API key and trusted contact names stay in local Android `SharedPreferences` (`maya_prefs`).
When you give a command, Sarvam AI receives: the audio; speech hints (app names plus the names of
people you call or message through Maya, starred and trusted contacts); and for planning, the
transcript, up to six contact names that match words you said, and your installed app names.
Phone numbers never leave the phone. Recently contacted names are kept in `maya_prefs` to improve
recognition.
Logs in `maya_raw.log` and logcat record only timings, sizes, status codes, action verbs, and package names, never transcripts, prompts, contacts, or screen text.
Audio and compact screen trees wrapped in `<screen_content>` are sent only to Sarvam AI endpoints when you trigger a command.
Permissions: `READ_CONTACTS` (matching names on the phone) and `CALL_PHONE` (placing a call you
confirmed without opening the dialer) are requested from the setup screen and are optional.
Maya has no analytics, no telemetry, no backend relay, and no committed secrets.

## Requirements

- Android 11 (API 30) or newer, `arm64-v8a`
- JDK 17 and Android SDK (API 35) to build from source
- A Sarvam AI API key from `indus.sarvam.ai`

## Test and feedback

Run unit tests locally with `./gradlew testDebugUnitTest`.
Debug builds include a test hook that runs a typed command through the same pipeline without the
microphone; calls and sends are only logged:
`adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent --es goal "call Jaya" --es confirm no --ez dryrun true`
(read results with `adb logcat -s Maya`). The receiver is not part of release builds.
GitHub Actions runs the same suite on every push and pull request.
If Maya fails on a device, open an issue with your phone model, Android version, and what command failed.

## License

MIT - [github.com/barryallen16/maya](https://github.com/barryallen16/maya)
