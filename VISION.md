# Vision

`maya` lets a person hand everyday Android tasks to a voice agent that operates apps on their phone.
It targets Indian smartphone users who speak naturally across English and regional languages, including Tamil, Hindi, Telugu, Kannada, Malayalam, and code-mixed speech.
It turns a spoken or typed conversation into verified actions inside Android apps through a single `AccessibilityService`.

## Sarvam only, end to end

Every intelligence, speech, decision, and translation step runs on Sarvam AI products with no competing model provider.
Saaras (`saaras:v4`) streams speech-to-text over WebSocket (`/speech-to-text-realtime/ws`, with REST fallback) in `codemix` mode so English words, contact names, digits, and Indic-script endings stay intact.
`sarvam-105b-conversations` runs the one-call tool planner in JSON mode with reasoning turned off, and the screen action loop.
`qwen38-27b` handles JPEG screenshot fallback.
Sarvam Prism (`sarvam-prism`) scores risky taps via `noul`.
Bulbul (`bulbul:v4-flash`, with `gokul_ta_narration` for Tamil when no custom voice ID is saved) streams 24 kHz `linear16` replies over `/text-to-speech/stream` with REST fallback.
Users can optionally paste their own Sarvam Instant Voice Cloning voice ID (tied to their own API key) in Settings to speak through `/voices/clone/stream` with automatic Bulbul fallback.
Mayura (`mayura:v1`) translates Indic-script commands to English for the planner, checks confirm control words with `source_language_code: "auto"`, and translates replies for languages without hand-written phrase tables without overwriting message drafts.
On rate limits or API errors, the app backs off, retries up to three attempts, or tells the user plainly instead of falling back to another vendor.

## Interactive session, planner, and executor

`ConversationSession` tracks recent dialogue turns, the active app, contact and draft, the clarify budget, and a monotonic `turnEpoch`, and forgets them after 3 idle minutes.
`QuickIntents` runs before contact scanning and handles timers, alarms, relative alarms, time/date, media keys, volume, torch, Maps navigation, arithmetic, and settings with zero model calls.
Pure search requests open straight to in-app search results via `DeepLinks` in zero agent steps so users skip home feeds.
Other requests go through one `Planner` call that returns direct tool steps, a question before guessing an ambiguous contact or missing message body, or a concrete screen task.
The answer to a question about a message goes to `ConversationFlow`, which completes the message without a second model call.
`AgentLoop` supports `Action.Ask` (capped at two clarify turns, re-capturing the screen tree after the user speaks) and stops stale actions whenever `turnEpoch` changes.
`PlanCache` stores slot-based templates of successful commands so repeated flows replay without a model call, while blocking partial or mismatched templates.
After a spoken task completes, Maya listens for a 6-second hands-free follow-up window and goes back to idle silently if nothing is said.
The app refuses open-ended background loops that act without a user request.

## Accessibility tree first, vision on fallback

The agent reads the Android accessibility tree first on every step because it is fast, low-credit, and exposes less screen data than raw pixels.
It prioritizes interactive nodes ahead of the 120-node cap and wraps screen text in `<screen_content>` delimiters treated as untrusted data.
It captures a screenshot and sends it to `qwen38-27b` (with `reasoning_effort: "none"`) only when the tree is empty or the model asks to look.

## Explicit approval and sensitive masking

Actions that spend money, order, subscribe, post publicly, delete or remove data, book services, or change account security stop for a manual tap on Allow.
WhatsApp messages are read back with the recipient and need a spoken yes.
At the screen agent's send card Maya accepts `send`, `cancel`, or a spoken or tapped `Reply` edit that re-runs and re-confirms before sending.
Silence or mic failure never approves a send.
All other sends and replies require a manual tap.
When a target contact is known, `AgentLoop` refuses to tap a non-matching WhatsApp chat row.
Sarvam Prism evaluates ambiguous taps alongside local word checks and fails closed when unavailable.
The agent re-checks the live node package, snapshot, and WhatsApp active contact before tapping, typing, or scrolling.
A hardware kill switch (Volume Down) bumps `turnEpoch` and stops active recording, playback, prompts, HTTP calls, and the loop.
Sensitive apps including banking, payments, crypto wallets, DigiLocker, password managers, authenticators, and health apps are masked across visible windows and blocked in `openApp`.

## Languages, contacts, and wake word

Voice input uses `saaras:v4` in `codemix` mode over realtime WebSocket (REST fallback), and `VoiceConfirm` understands allow and deny words across English, Tamil, Hindi, Telugu, and the other supported languages.
`ReplyLanguage` enables all 11 supported Indian languages in auto mode.
Tamil, English, and Hindi have hand-written phrase tables; the other 8 languages translate through Mayura and cache on device.
End-to-end live demo verification across Hindi, Telugu, Kannada, and Malayalam is still in progress, so those flows are not claimed as fully verified yet.
Optional `READ_CONTACTS` runs on-device only for fuzzy local contact matching (up to 5,000 entries).
Sarvam `keyterms` sends installed app names, trusted contact names, starred contacts, and recently used contact names, never the full phonebook or phone numbers.
Hands-free wake word runs on-device using openWakeWord ONNX models (`melspectrogram.onnx`, `embedding_model.onnx`, `hey_maya.onnx`) with Silero VAD (`silero_vad.onnx`) inside a microphone foreground service on the phone mic, firing on a high-score spike with a 2-second hangover and speaking a cached wake cue before switching to Bluetooth SCO.

## Engineering rules

Source code contains zero comments across Kotlin, Java, Gradle Kotlin scripts, and Python.
`tools/lint/comments_guard.py` enforces this rule in `tools/lint/run_lint.py` and CI.
Python shebang lines on line 1 (`#!/...`) stay allowed because the OS requires them.
New code explains itself through clear names, small functions, and tests.
Core rebuild modules (`core/`, `platform/`) stay under the 1,000-line file cap enforced by `tools/lint/size_guard.py`.
No API keys, account-specific voice IDs, personal contacts, or private captures enter git.

## Logging and privacy status

Debug builds currently write raw diagnostic traces (including transcripts, prompts, and up to 60 `voice_logs/*.wav` clips) to `files/maya_raw.log` inside app-private storage to diagnose device failures.
Before any public release, `RawLog` must be gated behind debug-only mode or redacted to closed metadata ids so `AppLogTemplatesTest` can be re-enabled in CI.

## Scope

`maya` is not a general-purpose chat assistant, not an iOS app, not a web dashboard, and not a multi-provider model wrapper.
API keys, personal contacts, and private transcripts stay out of the public repository.

A change aligns when it makes an everyday task finish faster, safer, or more reliably using Sarvam products inside the Android service, with zero code comments and verified test evidence.
A change should be resisted when it adds a non-Sarvam model, adds code comments, sends screenshots on every step without need, skips confirmation for risky actions or sends, guesses a recipient instead of asking, ships raw logging in release builds, or claims untested languages as verified.
