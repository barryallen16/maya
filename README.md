# Maya

Voice and screen agent for Android built for the Sarvam Year-End Hackathon (Resolution 05: Stop Procrastinating).
Say an everyday task in Telugu, Hindi, English, or code-mixed speech.
Maya reads the Android screen, plans the next action, checks safety before irreversible taps, and speaks the result back using Sarvam AI products only.

## How it uses Sarvam AI

- `saaras:v4` (`/speech-to-text`): speech recognition across Indian languages and code-mixed input.
- `sarvam-105b` (`/v2/chat/completions`): main agent loop over the accessibility tree.
- `qwen38-27b` (`/v2/chat/completions`): screenshot fallback only when the accessibility tree is empty, unreadable, or the model asks to look.
- `sarvam-prism` (`/v2/systemone`): fast intent routing and tap risk probabilities alongside local safety checks.
- `sarvam-105b-conversations` (`/v2/chat/completions`): bounded single-turn follow-up after a user-initiated task finishes.
- `bulbul:v4-flash` (`/text-to-speech`): spoken replies and confirmation prompts.
- Mayura / Sarvam Translate (`/translate`): language normalization for prompts and screen labels.

No competing model provider is used.

## Architecture

Everything runs inside one Android `AccessibilityService` (`app.maya.agent.service.MayaService`).
See [VISION.md](VISION.md) for the acceptance policy, safety boundaries, and scope rules.

1. Input arrives from the floating push-to-talk trigger (on-device `openwakeword-android` "Hey Maya" runs on a parallel track).
2. Common commands take direct Android intents and APIs without calling a model.
3. Unmatched requests run a see, think, act loop over numbered accessibility elements, calling `qwen38-27b` with a screenshot only when needed.
4. `sarvam-prism` and local label checks gate risky taps behind a physical Allow press, except WhatsApp messages to user-selected trusted contacts.
5. `bulbul:v4-flash` speaks the outcome and may open one short follow-up turn before returning to idle.

## Requirements

- Android 11 (API 30) or newer
- JDK 17 and Android SDK (API 35)
- A Sarvam AI API key from Indus (`indus.sarvam.ai`)

## Setup

1. Clone this repository and open it in Android Studio, or build from the command line.
2. Run unit tests: `./gradlew testDebugUnitTest`
3. Build and install: `./gradlew installDebug`
4. Enable Maya under Settings -> Accessibility -> Maya, grant microphone permission, and paste your Sarvam API key in the app.

API keys, personal contacts, and private transcripts are never committed.

## Status

Day 1 scaffold (Dec 25, 2026): vision policy, Gradle project, `SarvamClient` API bindings, `AccessibilityService` entry point, and unit tests.
Real-device loop, voice pipeline, and wake-word integration follow on Dec 26-29.

## License

MIT
