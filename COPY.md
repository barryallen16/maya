# Maya copy

## Header
- Brand: Maya
- Nav: Demo, Film, Install, Models
- Link: GitHub

## Hero (5-second clarity)
- Headline: Voice control for Android across 11 Indian languages.
- Subhead: Built for Android 11+ users who want hands-free timers, app searches, and WhatsApp drafts without touching the screen.
- Outcome: Payments stay blocked on the device, and no message sends until you approve it.
- Primary CTA: Download v0.3.5 APK
- Secondary action: Inside the phone demo right beside the copy, visitors tap a command or press the mic button to test Maya immediately.

## Interactive phone demo
- Section heading: Live phone demo (embedded beside hero copy)
- Mode label: Offline demo (no key needed) / Sarvam bridge active
- One-click presets:
  - Timer: Set a timer for 25 minutes
  - Maps: Navigate to Chennai Central
  - Safety block: Pay 500 to Ravi
  - WhatsApp draft: Send hi to Amma
  - Math: What is 25 times 4
  - Hardware: Turn on torch
  - Settings: Open Wi-Fi settings
  - Search: Open YouTube and search system design tamil
- Hint: Type any command, or reply send, cancel, or a new draft when Maya asks to confirm.
- Demo contacts: Amma, Appa, Priya, Arjun.
- Trace toggle label: Plan and safety trace

## Browser mic bridge dialog
- Title: Browser mic and Sarvam key
- Body: Capture audio in this tab, send it to Sarvam speech-to-text, route the transcript through Maya's local rules, and play the voice reply.
- Privacy note: Your API key stays in sessionStorage for this tab only and clears when the tab closes.
- Fallback note: Leave the key blank to use instant offline audio clips and local routing rules.
- Actions: Save key, Clear key, Close

## Compatibility panel (tinydroid)
- Heading: Browser vs Android APK
- Browser works here: Interactive UI, mascot mood states, local routing and safety gates, bundled voice replies, browser mic capture, and BYO Sarvam STT/TTS calls.
- Requires Android APK: System-wide AccessibilityService tapping, Bluetooth SCO mic routing, on-device "Hey Maya" wake word, and notification listener.
- Note on tinydroid: Running the APK in tinydroid (Android 11, 21-30 MB RAM) covers the launcher icon, mascot, Settings, photo setup guide, and typed commands, not hardware mic, AccessibilityService, WhatsApp, or YouTube.

## Phone capture and launch film
- Heading: Running on Android
- Copy: Real phone capture and the 20-second launch film. Press play for sound.
- Benchmarks (from existing repo):
  - WS STT after mic stop: 0-1 ms
  - Streaming TTS first audio: 290-332 ms
  - Quick intents: 3-53 ms
  - YouTube deep link: 2.1 s (0 steps)
- Link: Launch post on X

## Install
- Heading: Get the Android app
- APK card: v0.3.5 (33.0 MB, debug-signed) installs straight onto an arm64-v8a phone running Android 11 or newer.
- APK details: Includes Sarvam Content Studio custom voice support, 11-language auto replies, native Telugu/Kannada/Malayalam task phrases, WhatsApp poll-only group flow, Rapido Compose coordinate tapping, Chennai One discounted fare parsing, Google Tasks read-only list guard, and YouTube Music playable row hints.
- tinydroid card: Boot the APK inside tinydroid (v0.11.5, ~30 MB RAM, 0.17s launch) to inspect Maya's real Android UI and photo setup guide with no full VM.
- Sideload help: Play Protect pause steps, Android 13+ restricted settings unlock, and optional default assistant setup with bundled screenshots.

## Models and limits
- Heading: Models and limits
- Lead: Model calls on Android go to Sarvam AI. Contact matching and wake-word detection stay on the phone.
- Table: Existing verified Sarvam model rows (`saaras:v4`, `mayura:v1`, `sarvam-105b-conversations`, `qwen38-27b`, `sarvam-prism`, `bulbul:v4-flash`, Sarvam Content Studio).
- Works today / Not yet lists: Existing verified project capabilities and known limits.

## Footer
- Text: Maya - MIT License - Sarvam Year-End Hackathon
- Links: Repository, VISION.md, README.md
