# Capability gaps and Sarvam platform updates

## Top capability gaps for a hands-free user

Context: Google Voice Access supports English, Spanish, German, Italian, French, Portuguese and
Japanese only, with no Tamil or Hindi ([Google](https://support.google.com/accessibility/android/answer/6151848)),
so a Tamil-first hands-free assistant fills a real gap.

| # | Gap | Value | Android APIs | Effort | Where it plugs in |
|---|---|---|---|---|---|
| 1 | "Show numbers" then "tap 5" / "anju" / "paanch" (Voice Access style, Set-of-Mark labels, [arXiv 2310.11441](https://arxiv.org/abs/2310.11441)) | Very high: dependable fallback when the screen agent fails | `getWindows()`, `getBoundsInScreen`, `TYPE_ACCESSIBILITY_OVERLAY` badges, `ACTION_CLICK` / `dispatchGesture` | M | Instant rule with overlay state |
| 2 | Grid overlay for unlabelled targets | High for WebViews, games, icons | `dispatchGesture` at cell centres, nested grids | S–M | Builds on #1 |
| 3 | Barge-in "stop" and continuous conversation | High | `AcousticEchoCanceler`, `NoiseSuppressor`, Silero VAD, `AudioTrack.stop()` | M | Service; match "stop" in streaming partials |
| 4 | Emergency SOS with location ("help", "udhavi", "bachao") | Critical | `LocationManager.getCurrentLocation`, `SmsManager` / WhatsApp, `ACTION_CALL` to caregivers | M | Instant rule + `sos` tool |
| 5 | Dictation and editing in any focused field | High | `findFocus(FOCUS_INPUT)`, `ACTION_SET_SELECTION`, cut/copy/paste, `ACTION_IME_ENTER` | M | `dictate` tool + editing rules |
| 6 | Status queries (battery, network, Bluetooth, ringer, missed calls) | Medium-high | `BatteryManager`, `ConnectivityManager`, `AudioManager`, `CallLog` | S | Instant rules |
| 7 | Routines ("good morning") | Medium-high | Stored tool lists, `AlarmManager.setExactAndAllowWhileIdle` | M | Planner macro + memory |
| 8 | Read long text aloud across scrolls | Medium-high | Node text walk + `ACTION_SCROLL_FORWARD`, streamed TTS | M | Extend `read_screen` |
| 9 | Long-press, drag, pinch-zoom by voice | Medium | Multi-stroke `GestureDescription` | S | Planner tool + rules |
| 10 | Offline fallback (call caregiver, SOS, torch with no network) | High | `SpeechRecognizer.createOnDeviceSpeechRecognizer` (API 31; Tamil support unverified) | M | Service fallback path |

Secure unlock cannot be bypassed (`requestDismissKeyguard` still needs authentication); guide the
user to Extend Unlock or face unlock.

## Sarvam platform notes (checked 2026-12-26)

1. Models used here (`saaras:v4`, `bulbul:v4-flash`, `sarvam-105b(-conversations)`, `sarvam-prism`)
   are current; none deprecated ([deprecations](https://docs.sarvam.ai/api/getting-started/deprecations)).
2. **Decisions API** returns calibrated yes/no probabilities, input-only pricing – a fit for the
   spoken yes/no before calls and sends: act at ≥ 0.9, otherwise ask again
   ([Decisions API](https://docs.sarvam.ai/api/token-factory/decisions-api)).
3. **Native `tools` / `tool_choice` on /v2** – could replace JSON-mode parsing in the planner.
4. **sarvam-105b reasoning is on by default and counts toward `max_tokens`**
   ([sarvam-105b](https://docs.sarvam.ai/api/api-guides-tutorials/models/sarvam-105b)). Maya's hot
   path uses `sarvam-105b-conversations`, where reasoning is off, and also sends an explicit
   `max_tokens`. It sends `reasoning_effort: "none"`; the docs show only the Python value `None`,
   so the JSON string form is not confirmed by the docs (replies arrive with no reasoning content
   in practice).
5. 39 new Bulbul v4 Flash voices (6 Tamil); `pace` is now relative to each voice
   ([changelog](https://docs.sarvam.ai/api-reference-docs/changelog)).
6. A Dictate API (clip and live WebSocket) turns speech into finished text – a fit for gap #5.
