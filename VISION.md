# Vision

`maya` exists so a person can hand everyday Android tasks to a voice agent that operates apps on their phone.
It targets Indian smartphone users who speak naturally across English and regional languages, including Tamil, Telugu, Hindi, and code-mixed speech.
It owns one thing: turning a spoken or typed request into verified actions inside Android apps through a single `AccessibilityService`.

## Sarvam only, end to end

Every intelligence, speech, decision, and translation step runs on Sarvam AI products with no competing model provider.
Saaras (`saaras:v4`) handles speech-to-text, `sarvam-105b-conversations` runs the action loop with reasoning turned off (with `sarvam-105b` available in `SarvamClient`), `qwen38-27b` handles JPEG screenshot fallback, Sarvam Prism (`sarvam-prism`) scores risky taps via `noul`, Bulbul (`bulbul:v4-flash` with `gokul_ta_narration`, `ta-IN`) speaks replies, and Mayura (`mayura:v1`) translates non-ASCII text with `source_language_code: "auto"`.
On rate limits or API errors, the app backs off, retries up to three attempts, or tells the user plainly instead of falling back to another vendor.

## Accessibility tree first, vision on fallback

The agent reads the Android accessibility tree first on every step because it is fast, low-credit, and exposes less screen data than raw pixels.
It prioritizes interactive nodes ahead of the 120-node cap and wraps screen text in `<screen_content>` delimiters treated as untrusted data.
It captures a screenshot and sends it to `qwen38-27b` (with `reasoning_effort: "none"`) only when the tree is empty or the model asks to look.

## Everyday tasks

The project competes in Resolution 05 (Stop Procrastinating) and focuses on concrete everyday chores: sending messages, setting timers and alarms, opening settings, and navigating small app flows.
Common English commands skip the model through direct Android intents (`QuickIntents`), checking `resolveActivity` before claiming success.
The app refuses open-ended background loops that act while the user did not ask.

Future work (not wired today):
- Bounded follow-up turns after a completed task (`SarvamClient.followUpTurn` exists but is unused).
- Shortcut replay caching for repeated flows.
- A second vision model fallback.

## Explicit approval and sensitive masking

Actions that spend money, order, subscribe, post publicly, delete or remove data, book services, or change account security stop for a manual tap on Allow.
WhatsApp sends with a resolved contact read the draft aloud and ask the user to say send or cancel (or tap below), and silence or mic failure never approves the send.
All other sends and replies require a manual tap.
Sarvam Prism evaluates ambiguous taps alongside local word checks and fails closed when unavailable.
The agent re-checks the live node package, snapshot, and WhatsApp active contact before tapping, typing, or scrolling.
A hardware kill switch (Volume Down) stops active recording, playback, prompts, HTTP calls, and the loop.
Sensitive apps including banking, payments, crypto wallets, DigiLocker, password managers, authenticators, and health apps are masked across visible windows and blocked in `openApp`.

## Languages and wake word

Voice input uses `saaras:v4` in `translate` mode, and `VoiceConfirm` understands English, Tamil, Hindi, and Telugu allow/deny words.
Spoken replies currently use Tamil/Tanglish (`gokul_ta_narration`, `ta-IN`), and message bodies follow the language requested by the user (English if unspecified).
End-to-end multilingual testing for Hindi and Telugu spoken replies is not finished yet, so those replies are not claimed as verified.
Hands-free wake word runs on-device using openWakeWord ONNX models (`melspectrogram.onnx`, `embedding_model.onnx`, `hey_maya.onnx`) on the phone mic with a 2-frame streak threshold.

## Scope

`maya` is not a general-purpose chat assistant, not an iOS app, not a web dashboard, and not a multi-provider model wrapper.
It does not store transcripts, prompts, contacts, or screen contents in activity logs (`maya_raw.log` or logcat).
API keys, personal contacts, and private transcripts stay out of the public repository.

A change aligns when it makes an everyday task finish faster, safer, or more reliably using only Sarvam products inside the single Android service.
A change should be resisted when it adds a non-Sarvam model, sends screenshots on every step without need, skips confirmation for risky actions or sends, logs private screen content, or claims untested languages as verified.
