<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="56" alt="Maya logo" />

# Maya

A voice-first assistant that runs your Android phone for you: say what you want in Tamil, Tanglish, Hindi, English or another Indian language, and Maya gets it done and answers in your language, using Sarvam AI models only.
It is built first for people who cannot use their hands: every step, including confirmations, can be done by voice.

`v0.3.5` · `Android 11+ (API 30) arm64-v8a` · `MIT`

Built for the Sarvam Year-End Hackathon (Resolution 05: Stop Procrastinating).
Live page and interactive sandbox: [barryallen16.github.io/maya](https://barryallen16.github.io/maya/) (no login or test account needed; the Android APK uses your own Sarvam API key from `indus.sarvam.ai`).
Latest APK: [v0.3.5](https://github.com/barryallen16/maya/releases/tag/v0.3.5).
Watch the [30-second unedited demo](https://drive.google.com/file/d/1B5bzqSXABnp9QdhZg3M-VFNQxoq3UFRv/view?usp=sharing) or the [launch post on X](https://x.com/jayadithyx16/status/2136883494475468970).
See [VISION.md](VISION.md) for scope and safety boundaries.

## In 90 seconds

- **Watch** the [30-second unedited demo](https://drive.google.com/file/d/1B5bzqSXABnp9QdhZg3M-VFNQxoq3UFRv/view?usp=sharing).
- **Try it:** install the APK from [Releases](https://github.com/barryallen16/maya/releases), finish the three setup steps, then say "Hey Maya" and:
  - "Amma-kku call pannu": Maya reads the contact back and calls after your "yes";
  - "Akka-kku message pannu, naan late-aa varen": Maya reads the message back and sends it on WhatsApp after your "yes";
  - "Vikram enna sonnaan?": Maya reads his latest messages aloud;
  - "8 manikku tablet saapda remind pannu": a reminder at 8, spoken and notified;
  - "Appa ko call karo" in Hinglish gets its answer in Hindi;
  - "YouTube-la Ilaiyaraaja songs podu", "10 nimishathukku timer vai", "Wi-Fi settings open pannu", or "cancel" at any point.
- **Sarvam at the core:** Saaras streams speech to text while you talk, one Sarvam 105B call plans the whole command, Bulbul streams the spoken reply (with optional user-provided Sarvam Instant Voice Cloning ID in Settings), Mayura gives the planner the English meaning of Indic-script commands, and Sarvam Prism scores risky taps.
- **Safe by design:** every call and message needs an explicit spoken yes, silence never sends, and Maya never moves money.
- **Evidence:** over 536 unit tests, an emulator suite with stand-in apps and recorded Sarvam answers, and a research note behind each design choice in [research/](research/README.md).

## Install

Download the latest `maya-*-arm64-v8a.apk` from Releases and sideload it onto an Android 11+ `arm64-v8a` phone, or build from source:

```bash
git clone https://github.com/barryallen16/maya.git
cd maya
./gradlew testDebugUnitTest assembleDebug
./gradlew installDebug
```

Open Maya, turn it on under Settings -> Accessibility -> Maya, paste your Sarvam AI key from `indus.sarvam.ai`, and allow microphone access.
These three steps are required, and the setup screen shows when each one is done.
The same screen offers optional access that a caregiver can grant once:

- **Allow contacts & calls**: on-phone name matching (`READ_CONTACTS`), placing a call you confirmed without the dialer screen (`CALL_PHONE`), and answering or ending calls by voice (`ANSWER_PHONE_CALLS`).
- **Allow message access**: opens Maya's row in notification access, so Maya can read and reply to chat notifications.
- **Allow reminder notifications** (Android 13+) and **Allow exact reminder times** (Android 12+; Android 14 does not grant it by default, and without it reminders become labelled Clock alarms).
- **Reply language**: Auto follows the language you speak, or pin one of 11 Indian languages.
- The `"Hey Maya"` wake word, trusted WhatsApp contact names, extra sensitive apps, and **Clear logs**.

Note: release APKs in this repo are currently debug-signed with a local gitignored keystore (`maya-debug.keystore`), so they install directly without Play Store setup.

## How it works

Maya plans once, acts directly, and only taps through screens when nothing else fits.

```text
Say "Hey Maya" (openWakeWord ONNX + Silero VAD in a foreground microphone service) or tap the mascot
  -> Cached wake cue; the realtime STT socket opens and the Sarvam connection is pre-warmed meanwhile
  -> AudioIO (16 kHz PCM, Bluetooth headset mic routing, Silero VAD end of speech,
     a longer wait after an unfinished sentence)
     streamed live to saaras:v4 realtime STT (codemix, speech hints; REST fallback)
  -> Ringing or in a call: only answer, decline, end or speaker (CallControl + CallActions)
  -> Cancel words and the open question first (ConversationFlow): "cancel" ends any task, and the
     answer to "Yaarukku?" or "Enna message?" completes the message with no model call
  -> Reminders, no model (ReminderCommand): "remind me to take tablets at 8"
  -> Requests to move money are refused here, before any model call
  -> 1. Instant rules, no model (QuickIntents): timers, alarms, time and date, media keys,
        volume, torch, Maps navigation, arithmetic, settings screens
  -> 2. Direct calls, no model (DirectCommands): "call Jaya" / "Jaya-kku call pannu" /
        "Jaya ko call karo" -> on-phone contact match -> spoken yes/no -> call
  -> 3. Planning: one call to the tool planner (Planner, sarvam-105b-conversations, JSON mode)
        turns the command into direct steps: call, WhatsApp message or call, app deep link, open
        app, alarm, navigate, YouTube or web search, media, volume, torch, settings, read the
        screen, read or reply to messages, ask; a plan that worked before replays with no model
        call (PlanCache)
  -> 4. Screen agent only for what is left: Playbooks + AgentLoop on the accessibility tree
        (Action.Ask, ToggleCheck, WhatsApp chat-row guard), qwen38-27b vision fallback,
        started on the right screen with a concrete goal
  -> SafetyGate (local rules + call-screen packages + sarvam-prism risk check + Approve/Deny/Revise card)
  -> Reply in the user's language (ReplyLanguages + Phrases; Mayura for languages without written phrases)
  -> bulbul:v4-flash streaming TTS (/text-to-speech/stream, linear16 24 kHz, one voice per language), cached fixed phrases
  -> 6-second follow-up window after a spoken command: the next command needs no wake word
```

Every call and message needs an explicit "yes" first; silence or anything unclear cancels.
Maya never moves money.
If something is missing ("message pannu"), Maya asks and listens for the answer without the wake word.

Everything runs inside one `AccessibilityService` (`app.maya.agent.service.MayaService`), plus an
optional notification listener (`MessageListener`) for reading and replying to messages by voice.
Pressing Volume Down bumps `turnEpoch` and stops active recording, playback, confirmation prompts, and in-flight HTTP requests.

| Read more | |
|---|---|
| [docs/README.md](docs/README.md) | Index of architecture, specs, plans, audits, and probes |
| [docs/plans/fix-plan.md](docs/plans/fix-plan.md) | Prioritized fix plan from live device logs and the 2026-12-30 audit |
| [docs/architecture.md](docs/architecture.md) | Pipeline, components and safety model, with diagrams |
| [docs/DESIGN.md](docs/DESIGN.md) | Design system: spacing, type, color and contrast tokens (`ui/MayaTokens.kt`), responsive layout |
| [research/](research/README.md) | Evidence behind each design choice: device-log analysis, benchmarks, evaluations, references |
| [testing/](testing/README.md) | One test runner: unit tests, emulator scenarios with stub apps, Sarvam record/replay, voice input |
| [tools/device-tests/](tools/device-tests/README.md) | End-to-end phone tests that check real outcomes (dry run; nobody is called or messaged) |

## Features

- **Hands-free start**: an on-device wake word or a mascot tap, and a follow-up window after each task.
- **Instant commands**: timers, alarms (including "alarm in 10 minutes"), time and date, media, volume, torch, navigation, arithmetic and settings screens, with no model call.
  Requests that only mention a keyword ("message amma that my alarm is at 7") never set an alarm.
- **Calls by name**: an on-phone contact resolver handles Indian spelling variants and partial names; Maya reads the match back and calls after a spoken yes.
- **Call control**: answer, decline, end or speaker by voice, through Telecom, then the call notification's buttons, then the in-call screen.
- **WhatsApp**: Maya reads the recipient and the message back and, after a spoken yes, opens the chat by deep link with the text filled in and taps Send. When the screen agent sends, a spoken change or the `Reply` button on its send card edits the draft or contact and confirms again. WhatsApp voice calls are confirmed the same way. Group poll requests prepare the poll only and stop before Send poll until confirmed, without calling anyone unless you ask separately.
- **Shopping, rides, and metro**: Multi-step shopping lists work across Instamart, Blinkit, Swiggy, and Zomato with fallback offers for missing items. Rapido handles Compose non-editable pickup/drop inputs via coordinate tap and IME paste. Chennai One metro reads the discounted fare from `#journey-info-pay-button`, dismisses the GPS sheet, and stops before payment.
- **Google Tasks and YouTube Music**: Read-only Tasks goals stay on existing list tabs instead of opening `Create new list`, and recurring daily reminders route to Google Tasks. YouTube Music blocks premature mini-player taps and steers straight to matching `Play`/`Resume` result rows.
- **Messages**: "read my messages" and "Vikram enna sonnaan" read recent chat notifications aloud; replies go through the notification's own reply action after a spoken yes.
- **App deep links**: searches in YouTube, Swiggy, Zomato, Blinkit, Spotify, Netflix, Maps and other apps open straight on the results, skipping home feeds.
- **Your language**: Maya answers in the language you speak. Tamil, English and Hindi replies are written by hand; Telugu, Kannada, Malayalam, Bengali, Marathi, Gujarati, Punjabi and Odia replies are translated by Mayura and cached. Message text is never translated.
- **Reminders**: "remind me to take tablets at 8" is spoken aloud and notified at the time when exact alarms are allowed, and otherwise becomes a labelled Clock alarm. Reminders survive a restart.
- **Conversation**: `ConversationSession` keeps recent turns, the active contact and draft across a 3-minute idle window; Maya asks instead of guessing a contact or message, at most twice in a row, and a question waits a minute for its answer.
- **Personal facts and learned plans**: facts you teach ("en veedu Anna Nagar") feed the planner, and a plan that worked replays without a model call (`PersonalFacts`, `PlanCache`).
- **Screen agent**: app playbooks, toggle checks, live re-checks before each tap, and a vision fallback for tasks without a direct tool.

## Sarvam AI models used

| Model | Endpoint | Role |
|---|---|---|
| `saaras:v4` | `/speech-to-text-realtime/ws`, `/speech-to-text` | Streaming speech recognition in `codemix` mode with speech hints; REST upload as fallback |
| `mayura:v1` | `/translate` | Gives the planner the English meaning of Indic-script commands, checks Indic-script confirm words without overwriting drafts, and translates Maya's fixed replies for languages without written phrases |
| `sarvam-105b-conversations` | `/v2/chat/completions` | One-call tool planner (JSON mode), the screen-tree action loop, and spoken screen summaries |
| `qwen38-27b` | `/v2/chat/completions` | Vision fallback using downscaled JPEGs (max 720px wide, quality 75) |
| `sarvam-prism` | `/v2/systemone` | `noul` risk probabilities for taps not covered by local rules |
| `bulbul:v4-flash` | `/text-to-speech/stream`, `/text-to-speech` | Streaming `linear16` TTS at 24 kHz in the reply language, with REST fallback. Defaults to built-in voices (`gokul_ta_narration` for Tamil) until the user pastes their own Sarvam Instant Voice Cloning ID in Settings. |
| Sarvam Content Studio | Voice cloning (optional, user-supplied) | Users may paste a voice ID from their own Sarvam account in Settings to stream through `/voices/clone/stream`, with automatic Bulbul fallback on error. |

No other model provider is called.

No voice ID or API key ships in the app.
A cloned voice ID only works with the Sarvam API key from the same account.

## Repository conventions

- Code comments are banned across `.kt`, `.kts`, `.java`, and `.py` files (line-1 shebangs stay allowed).
  `tools/lint/comments_guard.py` enforces this in `tools/lint/run_lint.py` and CI.
- Note: `app/build.gradle.kts` currently sets `versionName = "0.3.4"`; bump it before tagging a `v0.3.5` release APK.

## Current status and honest limits

Checked on a OnePlus 7T (`HD1901`, Android 12, API 31, `arm64-v8a`):

- Live voice logs (`maya_raw.log`) measured `saaras:v4` WebSocket STT (`codemix`) finishing 0-1ms after mic stop once speech already finalized, and `bulbul:v4-flash` streaming TTS reaching first audio in 290-332ms (down from ~1.7s on REST).
- The live UI suite (`testing/ui/run_ui.py`) measured quick intents running before contact scanning in 3-53ms (`OpenSettings` 53ms, `TellTime` 18ms, `Answer` 3ms, `SetTimer` 53ms) and pure YouTube search finishing in 2.1s with 0 agent steps via `DeepLinks` (down from 19.35s / 7 steps).
- `AndroidManifest.xml` `<queries>` declares `SET_TIMER`, `SET_ALARM`, `SHOW_TIMERS`, `SHOW_ALARMS`, `https`, `geo`, `google.navigation`, `market`, `tel`, `smsto`, `mailto`, and `WEB_SEARCH` so `resolveActivity` works on Android 11+.
When multiple clock apps handle `SET_ALARM` or `SET_TIMER`, Android opens the picker and Maya asks you to finish choosing instead of claiming the alarm or timer was set.
- Silence or mic failure never approves a send; Maya waits for a manual tap and cancels on timeout.
Screen-agent taps on payments, purchases, subscriptions, deletes, removals and call screens (`CALL_SCREEN_PACKAGES`, including `com.oplus.incallui`) stop for confirmation.
- Sensitive apps are blocked across all visible windows and inside `openApp`, including Paytm, PhonePe, Google Pay, SBI YONO, HDFC, IDBI, Axis, Kotak, Groww, Zerodha, MobiKwik, MetaMask, DigiLocker, password managers, and authenticators.
- Wake word uses openWakeWord ONNX plus Silero VAD inside a foreground microphone service, speaks a cached Tamil cue before switching to BT SCO, and uses a 16x gain cap (peak-limited to 28,000 when gain exceeds 8x) for quiet Bluetooth headset mics.
- Classic Bluetooth `bt_sco` routing works on this phone; LE Audio (`TYPE_BLE_HEADSET`) headsets are untested.
- Auto reply mode supports all 11 Indian languages, with native `TaskPhrases` strings for English, Tamil, Hindi, Telugu, Kannada, and Malayalam.
- API key storage uses Android Keystore encryption (`AES/GCM/NoPadding`) on device.

### Does not work with yet

- Built-in female Tamil voice models in `bulbul:v4-flash` (none available yet, so Maya uses a friend's voice cloned in Sarvam Content Studio, which only works with our own Sarvam API key; other API keys fall back to built-in voices such as male `gokul_ta_narration`).
- Spoken commands in languages other than Tamil, English and Hindi are not tested yet (typed commands and spoken replies are); Kannada and Bengali replies use a voice built for another language, Marathi replies are unverified, and the first time a fixed phrase is translated it adds about 2 s.
- Always-on wake word over a Bluetooth headset mic (stays on the phone mic to avoid forcing call-mode audio).
- Full-duplex streaming voice with mid-sentence acoustic echo cancellation.
- `armeabi-v7a` builds. Release APKs ship `arm64-v8a` only; emulator test builds add `x86_64` with `-Pmaya.abis=arm64-v8a,x86_64`.
- Shortcut replay caching for repeated screen-agent flows, and a second vision model.
- Instrumented on-device JUnit tests for `MayaService`, `ActionExecutor`, `OverlayController`, and `WakeWordDetector`; the emulator and phone suites exercise them end to end instead.

## Privacy and data boundaries

Your Sarvam API key, trusted contact names, extra sensitive apps and recently contacted names stay in local Android `SharedPreferences` (`maya_prefs`); taught facts, learned plans, reminders (`reminders.json`) and translated fixed phrases (`phrase_translations.json`, no names) stay in app-private files.
App backup is off, so none of these leave the phone through Android backup.
When you give a command, Sarvam AI receives:

- the audio, with speech hints: app names, trusted contact names, and the names of people you call or message through Maya and starred contacts;
- for planning, the transcript, up to six contact names that match words you said, the facts you taught, and the names of installed apps;
- for the screen agent, compact screen trees wrapped in `<screen_content>`, and a downscaled screenshot only when the tree is empty or the model asks to look.

Your full phonebook and phone numbers never leave the phone; contact matching runs on the device (up to 5,000 entries).
Message notifications are held in memory only.
Logs in `maya_raw.log` and logcat record only timings, sizes, counts, status codes, action verbs, and package names, never transcripts, prompts, contacts, questions, answers, drafts, message text, or screen text.
**Clear logs** on the setup screen deletes `maya_raw.log`.
Maya has no analytics, no telemetry, no backend relay, and no committed secrets.

## Requirements

- Android 11 (API 30) or newer, `arm64-v8a`
- JDK 17 and Android SDK (API 35) to build from source
- A Sarvam AI API key from `indus.sarvam.ai`

## Test and feedback

`python3 testing/run_tests.py` runs the unit tests and the emulator scenarios that need no Sarvam credits.
Suites can run one at a time, all together, or only where your changes reach (see [testing/](testing/README.md)).
Model scenarios replay recorded Sarvam answers for free, and `--sarvam record` pays only for new or changed requests.
`./gradlew testDebugUnitTest` runs only the unit tests. GitHub Actions runs them on every push and pull request, and runs the emulator suite on pull requests that touch the app or the tests.

Debug builds add test hooks that release builds do not contain:

- a receiver that runs a typed command, or recorded speech, through the same pipeline without the microphone, with calls and sends only logged:
  `adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent --es goal "call Jaya" --es confirm no --ez dryrun true`
  (read results with `adb logcat -s Maya`);
- a switch that points Sarvam requests at the host's record/replay mock (`testing/sarvam-mock`) from an emulator, sending a placeholder instead of your key.

`python3 testing/run_tests.py ui` runs the live UI-driven suite (`testing/ui/run_ui.py`), and `tools/device-tests/` checks real outcomes on hardware.
If Maya fails on a device, open an issue with your phone model, Android version, and what command failed.

## Acknowledgements

Maya adapts its app playbook loader and several screen-agent techniques from Wani; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## License

MIT - [github.com/barryallen16/maya](https://github.com/barryallen16/maya)
