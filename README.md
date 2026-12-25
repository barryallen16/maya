# Maya

Voice and screen agent for Android built for the Sarvam Year-End Hackathon (Resolution 05: Stop Procrastinating).
Say an everyday task in Telugu, Hindi, Tamil, English, or code-mixed speech.
Maya reads the Android screen, plans the next action, checks safety before risky taps, and speaks the result back using Sarvam AI products only.

## Sarvam AI products used

- `saaras:v4` (`/speech-to-text`): speech recognition in `codemix` mode across Indian languages and code-mixed input.
- `mayura:v1` (`/translate`): translates non-ASCII transcripts to `en-IN` before quick-intent matching and planning.
- `sarvam-105b-conversations` (`/v2/chat/completions`): main screen-tree action loop with reasoning turned off (about 220-500ms per step on device).
- `sarvam-105b` (`/v2/chat/completions`): kept in `SarvamClient` for reasoning-enabled calls; it ignores `reasoning_effort: null` in live tests so it is not used on the hot loop.
- `qwen38-27b` (`/v2/chat/completions`): screenshot fallback using downscaled JPEG frames (max 720px wide, quality 75) only when the tree is empty or the model replies `look`.
- `sarvam-prism` (`/v2/systemone`): calibrated `noul` risk probabilities (~100-300ms) paired with local safety checks.
- `bulbul:v4-flash` (`/text-to-speech`): spoken replies for finished tasks.

No competing model provider is used.

## How it works

Everything runs inside one Android `AccessibilityService` (`app.maya.agent.service.MayaService`).
See [VISION.md](VISION.md) for acceptance rules and safety boundaries.

1. Tap the floating Maya mascot overlay (56dp, draggable, 6 live expressions for idle, listening, thinking, confirm, done, and error).
2. `AudioIO` captures 16kHz PCM audio, stops automatically after 900ms of trailing silence (RMS check), wraps it as WAV, and calls `saaras:v4`.
3. Non-ASCII speech runs once through `mayura:v1` to `en-IN`.
4. Common single-step chores (timers, alarms, Wi-Fi, Bluetooth, Display, Settings) hit `QuickIntents` directly in under 100ms with zero model calls.
5. Other requests run an 8-step `AgentLoop` over compact numbered accessibility nodes with `#viewId` hints (`#entry`, `#send`) and sensitive-app masking.
6. `SafetyGate` skips Prism on known risky words and trusted WhatsApp sends, calls `sarvam-prism` (`noul`) for ambiguous taps, fails closed when risk is missing, verifies the target node and active WhatsApp chat right before tapping, and stops right after a `Send` tap succeeds.
7. Volume Down cancels active recording, playback, confirm prompts, and in-flight Sarvam HTTP requests.
8. `bulbul:v4-flash` speaks the outcome when online.

## Requirements

- Android 11 (API 30) or newer
- JDK 17 and Android SDK (API 35)
- A Sarvam AI API key from Indus (`indus.sarvam.ai`)

## Setup

1. Clone this repository and open it in Android Studio, or build from the command line.
2. Run unit tests: `./gradlew testDebugUnitTest`
3. Build and install: `./gradlew installDebug`
4. Enable Maya under Settings -> Accessibility -> Maya, paste your Sarvam API key, grant mic permission, and optionally add exact comma-separated WhatsApp trusted contact names.

API keys, personal contacts, and private transcripts stay in local `SharedPreferences` and are never logged or committed.

## Status (Dec 26, 2026)

Verified on a OnePlus 7T (Android 12, API 31) with 27 passing JVM unit tests:

- Tap-once voice capture with RMS silence auto-stop and `saaras:v4` codemix STT.
- `mayura:v1` translation for non-English transcripts.
- Zero-credit `QuickIntents` timers and settings (55-74ms end to end).
- `sarvam-105b-conversations` screen-tree loop with `#viewId` hints (221-494ms per step, 2.33s full WhatsApp send).
- Live `sarvam-prism` `noul` risk scoring (~100-300ms) and fail-closed confirmation card.
- Trusted WhatsApp contact bypass (4ms, skips Prism) and deterministic stop after `Send`.
- Volume Down hardware kill switch with in-flight OkHttp cancelation.
- 6 cut-paper geometric mascot states wired to live overlay moods.
- `bulbul:v4-flash` TTS playback.

Still pending before Dec 30:

- On-device test of `qwen38-27b` JPEG screenshot fallback on an empty-tree canvas app.
- Single untrusted WhatsApp contact confirm-card check for the demo video.
- Optional `openwakeword-android` wake word, bounded follow-up turn, and shortcut replay cache.

## License

MIT
