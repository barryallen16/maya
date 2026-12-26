# Covering real apps and real hardware

The emulator loop ([13](13-e2e-test-automation.md)) is hermetic. WhatsApp, Swiggy and the other
apps are stand-ins, and Sarvam can be replayed. That makes it cheap and repeatable, but blind to
three things:

- real third-party app UIs;
- the real microphone, Bluetooth and wake word;
- phone-specific behaviour (HyperOS dialogs, battery limits, speed).

This note lays out how to cover each, in tiers. Each tier costs more than the one before, so each
runs less often.

## Tiers

| Tier | What runs | Covers | When | Cost |
|---|---|---|---|---|
| **0. Unit** | JVM tests | Logic, grammar, plan repair, safety rules | Every change | Free, ~1 min |
| **1. Hermetic emulator** | Scenario loop + voice, with stub apps and the Sarvam mock in replay mode | Pipeline wiring, routing, intents, sends into a stand-in WhatsApp, spoken input, safety invariants | Every change (`run_tests.py --changed --sarvam replay`) | Free, ~5–10 min |
| **2. Real Google apps on the emulator** | The same loop against the apps that ship in Google APIs images (YouTube, Maps, Chrome, Clock, Contacts, Phone, Messages) | Real UIs for YouTube playback, navigation and web search, with no login needed | When the screen agent, deep links or app handling change; nightly | Model calls only |
| **3. Real third-party apps** | A Play Store emulator image, or a test phone, with test accounts: Swiggy and Zomato browsing, Instagram, Spotify | Real UIs for search, browse, and ordering up to the final button | Weekly, and before a release | Model calls plus test-account upkeep |
| **4. Real phone and hardware** | A dedicated test phone (ideally HyperOS, like the user's) running `tools/device-tests`, plus audio played from a speaker | Real microphone and AGC, Bluetooth headset, wake word, HyperOS quirks, real latency | Before a release; whenever audio or wake-word code changes | One-time phone cost; about 30 min per run |

## Tier 2: real Google apps on the emulator (available now)

Google APIs images include YouTube, Maps and Chrome as system apps. This is also why their stand-ins
cannot be installed there. Each scenario declares what it needs:

- `requires: youtube_stub` runs on an image without Google apps, such as the `default` image, or on
  an AVD with `-writable-system` where the system YouTube is removed once.
- `requires: youtube_real` runs against the real YouTube on a Google APIs image.

Real-app scenarios check the outcome from device state, so they stay free of Maya's own logs:
YouTube's media session reports PLAYING, and Maps reaches the foreground with a navigation
activity.

Measured on the Android 35 Google APIs image:

| App | Result | Why |
|---|---|---|
| Real Maps (`apps.maps.real.navigate`) | passes | Works without signing in |
| Real YouTube | blocked | The bundled YouTube shows a forced "Update your app" screen, and with no Play Store on the image it cannot update |

Real YouTube playback therefore needs a Play Store image, tier 3. Its scenario is opt-in with
`MAYA_E2E_YOUTUBE_PLAYABLE=1`.

## Tier 3: real third-party apps

- **Getting the apps:** a `google_apis_playstore` image signed in with a test Google account
  installs them from Play. Play Store images cannot run `adb root`, so the bootstrap's
  radio-repair step is skipped there.
- **Logins:**
  - WhatsApp needs a real phone number and SMS code, so it belongs on a test phone (tier 4), not
    an emulator.
  - Swiggy and Zomato allow search and browsing without logging in; ordering stops at the final
    button anyway, where Maya asks the user.
  - Instagram needs a test account.
- **Driving the UI as well as Maya:** UiAutomation normally switches off other accessibility
  services, Maya included. Appium's UiAutomator2 driver has the
  `appium:disableSuppressAccessibilityService` option (UiAutomation's
  `FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, API 24+), which keeps Maya running. Real-app setup
  steps (accept a dialog, pick a location) can therefore be scripted next to Maya.
- **Cloud devices:**
  - AWS Device Farm and BrowserStack offer real phones with adb or Appium access, so the same
    runner can go there later.
  - Firebase Test Lab supports only instrumentation and Robo tests.
- **Terms of service:** use test accounts only, never real customer accounts.

## Tier 4: a real phone and hardware

1. **Test phone.** A dedicated Android phone, ideally Xiaomi/HyperOS, with:
   - a test SIM and a test WhatsApp account;
   - a second test account on another phone, as the message recipient;
   - test contacts only.

   Real sends and calls then reach only test accounts. `tools/device-tests` already judges outcomes
   from `[verify]` records and phone state; on this phone it can run with dry run off.
2. **Microphone path.**
   - Play the clips in `testing/voice/clips/` from a speaker next to the phone, in a quiet box,
     plus a noise track. This covers the real AudioRecord, AGC and Silero VAD.
   - On the emulator, the gRPC `injectAudio` call does the same for the real recorder. It needs the
     emulator started with `-grpc <port>`.
3. **Wake word.**
   - Measure false wakes: play an hour of TV or conversation audio and count triggers.
   - Measure misses: play 100 "Hey Maya" clips at different volumes.
4. **Bluetooth headset.** A short manual checklist per release:
   - pair the headset;
   - give a command, answer a yes/no, and make a call;
   - check routing after the call ends.

   Automating this needs a Bluetooth audio loop, which is not worth building yet.
5. **Latency on the phone.** Collect Maya's per-stage timestamps from the metadata log. Report p50
   and p90 for:
   - end of speech to final transcript;
   - final transcript to plan;
   - plan to first audio.

## Spending Sarvam credits only where they matter

- **Replay by default.** `run_tests.py --sarvam replay` runs every model scenario from recorded
  answers, at no cost.
- **Record once per change to the model's inputs.** `--sarvam record` replays what it has and only
  calls Sarvam for requests that are new or changed, for example after a planner prompt edit. Those
  answers are then saved for the next replay.
- **Live sparingly.** Use `--sarvam live` for a short nightly smoke test and before releases, to
  catch model drift on Sarvam's side.
- **Planner suite only on prompt changes.** It always spends credits, so `--changed` leaves it out
  unless it is named.
- **Pick suites from the change.** `--changed` maps changed files to suites. A documentation change
  runs nothing; a `QuickIntents` change runs unit tests and the emulator loop.
