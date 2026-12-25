# Vision

`maya` exists so that a person can hand everyday Android tasks to a voice agent that understands Indian languages and operates apps on their phone.
It serves Indian smartphone users who speak naturally across English and regional languages, including Telugu, Hindi, and code-mixed speech.
It owns exactly one thing: turning a spoken or typed request into verified actions inside Android apps through a single AccessibilityService.

## Sarvam only, end to end

Every intelligence, speech, decision, and translation step runs on Sarvam AI products with no competing model provider.
Saaras (`saaras:v4`) handles speech-to-text, `sarvam-105b-conversations` runs the low-latency action loop (with `sarvam-105b` available for reasoning calls), Token Factory multimodal models (`qwen38-27b` or `gemma4`) handle JPEG screenshot fallback, Sarvam Prism (`sarvam-prism`) routes intents and scores risky taps via `noul`, Bulbul (`bulbul:v4-flash`) speaks replies, and Mayura or Sarvam Translate bridges language gaps across prompts and screen labels.
On rate limits or API errors, the app backs off, retries, replays a cached shortcut if one matches, or tells the user plainly instead of falling back to Gemini or another vendor.

## Accessibility tree first, vision on fallback

The agent reads the Android accessibility tree first on every step because it is fast, low-credit, and exposes less screen data than raw pixels.
It captures a screenshot and sends it to a Token Factory vision model (`qwen38-27b` with `reasoning_effort: "none"`, or `gemma4`) only when the tree is missing, unreadable, or the model explicitly asks to look.

## Everyday tasks and bounded follow-ups

The project competes in Resolution 05 (Stop Procrastinating) and focuses on concrete everyday chores: sending messages, setting timers, toggling settings, navigating, and clearing small app flows.
Common commands skip the model through direct Android intents and APIs.
Repeated successful flows replay as learned shortcuts without model calls when the screen matches, shipped once the core loop is solid within hackathon constraints.
After finishing a user-initiated task, Maya may open one bounded follow-up turn using `saaras:v4`, `sarvam-105b-conversations`, and `bulbul:v4-flash` with a short timeout so the user can chain the next chore hands-free, then returns to idle.
The app refuses open-ended background loops that act while the user did not ask.

## Explicit approval with trusted contacts

Actions that spend money, post publicly, delete data, book services, or change account security stop for a physical tap on Allow.
Messages to untrusted contacts stop for Allow, while user-selected trusted contacts may skip the confirmation prompt.
Sarvam Prism evaluates ambiguous taps alongside label checks before execution.
The agent re-checks its target element right before acting and refuses to proceed if the target moved or changed.
A hardware kill switch stops the current run before the next input.
Sensitive apps such as banking, payments, password managers, and health apps are masked from model prompts.

## Languages and wake word

Core end-to-end testing prioritizes Telugu, Hindi, and English first so live demos are dependable.
Additional Indian languages supported by Saaras and Mayura are enabled as experimental behind the same pipeline rather than claimed as equally tested.
Push-to-talk from a floating bubble or Quick Settings tile is the baseline trigger.
Hands-free wake word runs on-device using `openwakeword-android` (Apache-2.0, Kotlin, ONNX Runtime) with a custom "Hey Maya" model trained via openWakeWord, keeping the model files around 3.5 MB (plus roughly 5-15 MB per ABI for the ONNX Runtime library) with no vendor lock-in.

## Ship for December 30

Scope favors one dependable Android flow recorded on a real device over half-finished features across platforms.
Every Sarvam product wired into the app performs a real job in the live flow and is verifiable in public commits.
A minimal static landing page may host the APK, demo video, and architecture notes, but no web simulator or dashboard is built.

## Scope

`maya` is not a general-purpose chat assistant, not an iOS app, not a web dashboard, and not a multi-provider model wrapper.
It does not store screen contents or screenshots in activity logs.
API keys, personal contacts, and private transcripts stay out of the public repository.

A change aligns when it makes an everyday task finish faster, safer, or more reliably in Indian languages using only Sarvam products inside the single Android service.
A change should be resisted when it adds a non-Sarvam model, sends screenshots on every step without need, skips Allow for irreversible actions or untrusted contacts, claims untested languages as verified, or delays a real-device demo before Dec 30.
