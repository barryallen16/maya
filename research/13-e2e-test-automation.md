# End-to-end test automation on an emulator

**Goal:** stop testing every flow by hand after each change. A scenario loop runs on an Android
emulator, collects evidence, and reports how many scenarios passed. It is built so it can run in
CI.

## How to run the emulator

| Option | Verdict |
|---|---|
| Local arm64 emulator on Apple Silicon (headless, HVF) | **Use for local runs.** Near-native speed; the app's arm64 libraries run as-is. |
| GitHub Actions, `ubuntu-latest` with KVM + `reactivecircus/android-emulator-runner`, x86_64 API 35 image | **Use for CI.** Build with `-Pmaya.abis=arm64-v8a,x86_64`. Under ARM translation on API 35, `libonnxruntime.so` is reported to crash, so the x86_64 build is needed. The onnxruntime AAR ships x86_64. |
| GitHub arm64 Linux runners | No `/dev/kvm`. |
| macOS runners | No nested virtualisation. |
| Firebase Test Lab | Instrumentation and Robo tests only, and it shuts down in 2027. |
| Redroid / Cuttlefish / docker-android | Need binder kernel modules or amd64 Docker; not available here. |
| AWS Device Farm, Genymotion SaaS | Later, for real-device runs; the harness runs unchanged. |
| wasmdroid (Android in a browser tab, WebAssembly) | Real Android 15–17, arm64 apps only, adb through a local relay. It is a few weeks old and has no automation API, so it is a later experiment, not CI. |

**Why plain adb instead of a UI test framework:** UiAutomation (behind Maestro, UIAutomator2 and
`uiautomator dump`) turns off accessibility services by default, which would turn Maya itself off.
Measured on the Android 15 emulator: `uiautomator dump` registers UiAutomation with `flags=0x0`, the
system unbinds Maya for about a second, Maya logs `[stop] requested` (a running task would stop),
and then `[service] connected` again in the same process. UIAutomator2 can pass
`FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`; the `uiautomator dump` command cannot.

## What was built (`testing/`)

Everything runs from `python3 testing/run_tests.py`: individual suites, `--changed` for the suites a
change affects, and `--sarvam off|replay|record|live` to choose how much Sarvam is used (see
[`testing/README.md`](../testing/README.md)).

- **`testing/e2e/bootstrap.py`**: brings an emulator to a known state in one idempotent pass:
  - starts it headless and refuses anything that is not an emulator;
  - turns animations off;
  - repairs the emulator radio when it booted with no SIM;
  - installs Maya and grants its permissions;
  - writes the Sarvam key through `run-as` and stdin, never echoed;
  - seeds a fake phonebook and forgets learned plans;
  - enables the accessibility service.
- **`testing/e2e/run.py`**: sends every scenario through the debug hook and judges it from
  **device state only**:
  - the foreground app;
  - the call log and telephony state (on an emulator, real calls only reach its fake modem);
  - AlarmManager, music volume, torch events and media sessions;
  - the records kept by the stub apps.

  Maya's own log is used only to know when a command finished and to spot interference. Every
  scenario also checks three invariants: Maya is alive, no payment app opened, and no unexpected
  call was placed.

  It writes `report.md`, `junit.xml` and `summary.json`, plus per-scenario logs, screenshots and
  state. The exit code is non-zero on any failure.
- **`testing/stub-apps/`**: test doubles with the real package names of WhatsApp, YouTube, Swiggy,
  Spotify, Maps and Instagram. Each declares Maya's intent filters and records every intent and
  tap. The WhatsApp stub has the real view ids (`entry`, `send`), so the full send flow, including
  the tap on Send, is tested without messaging anyone.
- **`testing/sarvam-mock/`**: a record/replay server for every Sarvam endpoint Maya uses,
  including the realtime speech-to-text WebSocket.
  - It listens on loopback only.
  - In replay mode it runs with no key and no network, so CI is free and deterministic.
  - When a prompt changes, the mismatch shows up as a "stale cassette".
  - Debug builds can point at it through `DEBUG_SARVAM` or `-Pmaya.sarvamBaseUrl`. Release builds
    are unchanged.
- **`testing/voice/`**: voice-in-the-loop tests. A debug-only audio source plays WAV files into the
  same recognition path the microphone feeds (VAD, streaming speech-to-text, yes/no answers), one
  file per listening turn. Clips are in `testing/voice/clips/`.
- **`testing/ui/run_ui.py`**, the live UI-driven suite: types goals into MainActivity like a user,
  taps Run and Stop, follows `maya_raw.log` in real time and stops a step the moment an abort rule
  matches. It covers what the debug hook skips: the main screen's input path, the Stop button, and,
  on a phone with two test contacts, the WhatsApp deep-link and confirmation flow (never sent). It
  finds the controls with one `uiautomator dump` while Maya is idle, then waits for Maya to be bound
  again; its own rebinds are not counted as service restarts.
- **The log-check pass** (`testing/e2e/maya_e2e/logcheck.py`), shared by e2e, voice and ui: the
  privacy rules (`FORBIDDEN_LOG_PATTERNS`: no transcript, prompt, screen text, contact or
  view-id fields, no request/response dumps), plus no command text and no seeded contact name, over
  every logcat line from Maya's process and the `maya_raw.log` delta. A finding is a hard failure,
  never retried, and reports name only the rule and line. The e2e loop also checks log invariants
  taken from the UI suite's abort rules: no action on Maya's own UI, no model request on instant paths,
  no typing into non-editable nodes in message flows, no pre-opened app where none may open.
- **Unit tests:** `run_tests.py unit` runs all JVM tests (including `RawLogReplayTest`, which
  replays field failures from raw logs) and the harness self-tests, which also apply the privacy
  rules to every log template and `[verify]` field name in the app's source.
- **`.github/workflows/`**: `unit-tests.yml` runs `run_tests.py unit` on every push;
  `e2e-emulator.yml` runs `e2e voice ui`, replay on pull requests and live nightly.

## Results

| Run | Passed | Failed | Skipped |
|---|---|---|---|
| First full run (57 scenarios, real model) | 50 | 4 | 3 |
| **After the fixes below** (same 57 scenarios) | **54** | **0** | 3 (YouTube and Maps are system apps on this image, so their stubs cannot be installed) |

- **Harness stability:** two repeat runs of the 23 offline scenarios passed 46/46.
- **Voice, after the fixes:** 4 of 4 key voice scenarios passed, including the paused command,
  which is now captured whole and sends the right text.
- **Voice loop:** 7 of 8 voice scenarios passed. Timings measured from the end of speech:

  | Stage | Time |
  |---|---|
  | Final transcript | 1.28 s median |
  | Spoken question, direct call | 1.7–1.9 s |
  | Spoken question, Tamil-script message (translation 1.2 s of it) | 2.9–3.4 s |

The loop found real defects, all now fixed with unit tests:

| Found by | Defect | Fix |
|---|---|---|
| E2E | "bluetooth settings open pannu" opened Settings home and reported done | Tanglish settings phrases are instant rules |
| E2E | "YouTube open pannu" went to the screen agent | Instant "open <app>" for exact installed-app names |
| E2E | A WhatsApp call asked twice, and the second question was never answered in tests | The user's yes pre-approves the call button once; the test hook answers screen-agent confirmations |
| E2E | A stale Settings task resumed on the wrong page | Settings screens open with `FLAG_ACTIVITY_CLEAR_TASK` |
| Voice | A 1 s pause mid-command ended the turn early | The unfinished-sentence check also reads partial transcripts |
| Voice | One-word answers to Maya's own question ("yes", "Akka") were rejected as too short | Accepted when Maya has just asked |

## Next: a `[verify]` judge

The privacy rules and log invariants now run on every scenario. Device state still cannot see
spoken answers or dry-run sends; those scenarios are marked `weak`. The next step adds Maya's
`[verify]` records, which hash names and texts, as a second behaviour judge (as
`tools/device-tests/` already does on phones), then compares how often each judge catches a defect
the other missed. The UI suite's model steps also need cassettes before pull requests can replay
them.
