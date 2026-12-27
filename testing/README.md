# Testing

Everything runs from one script:

```
python3 testing/run_tests.py                       # unit tests + emulator scenarios that need no Sarvam (free)
python3 testing/run_tests.py --changed             # only the suites your changes affect
python3 testing/run_tests.py unit                  # JVM unit tests + harness self-tests, about 1 minute
python3 testing/run_tests.py e2e --only call,instant
python3 testing/run_tests.py e2e voice --sarvam replay    # model scenarios from recorded answers (free)
python3 testing/run_tests.py e2e voice --sarvam record    # pays only for new or changed requests
python3 testing/run_tests.py ui                           # the live UI-driven suite, offline steps (free)
python3 testing/run_tests.py ui --sarvam live --only 05   # one of its model steps against the real API
python3 testing/run_tests.py all --sarvam live            # real API for every request (releases, nightly)
python3 testing/run_tests.py planner                      # planner prompt vs the real model (paid)
python3 testing/run_tests.py --list                       # show the plan, run nothing
```

| Suite | Where | What it checks |
|---|---|---|
| `unit` | `app/src/test`, `testing/e2e/test_harness.py` | The JVM tests (grammar, contacts, planner, conversation flow, safety gate, screen tree, agent loop, raw-log replay of field failures) and the harness's own tests, including the privacy rules applied to every log template in the app's source |
| `mock` | `testing/sarvam-mock` | The Sarvam record/replay server itself |
| `stubs` | `testing/stub-apps` | The stand-in apps' own unit tests |
| `e2e` | `testing/e2e` | Emulator scenario loop, judged from device state, with safety invariants and the log-check pass on every run |
| `voice` | `testing/voice` | Spoken commands through the real recognition path, with the privacy rules (needs `--sarvam replay`, `record` or `live`) |
| `ui` | `testing/ui` | Live UI-driven suite: types goals into MainActivity, taps Run and Stop, follows `maya_raw.log` and aborts on the abort rules; ends with a privacy audit |
| `planner` | `research/evals` | 215 (or `--planner-set extended`: 340) commands against the real model; always paid |

`all` runs every suite except `planner`. Phone runs on real hardware are separate:
`tools/device-tests/` (dry run, judged from `[verify]` records and phone state), and
`testing/ui/run_ui.py --serial <phone>` (the UI suite, including its WhatsApp steps with two test
contacts).

## The log-check pass (privacy)

Maya's logs carry metadata only: timings, sizes, status codes, action verbs, package names and the
hashes in `[verify]` records. `testing/e2e/maya_e2e/logcheck.py` holds the rules every on-device
suite applies:
- **Privacy, a hard failure:** no field that carries user content (`transcript="`, `prompt=`,
  `raw="`, `spoken="`, `text="`, `label="`, `contact="`, `savedContacts=`, `viewId=`), no request or
  response dump (`[planner_req]`, `[planner_res]`, `[confirm_translate]`), no command text of 12 or
  more characters and no seeded contact name. The e2e runner scans every logcat line from Maya's
  process and the scenario's `maya_raw.log` delta; a privacy failure is never retried. The voice
  runner scans its streamed lines and raw-log delta; the UI suite audits the whole run.
- **Log invariants (e2e):** Maya never taps or types on its own UI (`no_self_action`, every scenario);
  instant paths make no model request (`no_model_request`, scenarios with `model_calls: 0`); message
  scenarios never type into a non-editable node; scenarios that expect `no_app_opened` pre-open no
  app. A scenario can opt out of one with `"skip_log_invariants": [...]`.
- **Abort rules (UI suite):** the same `self_app_action` rule stops a live step the moment it matches.

Findings name the rule, the source and the line number, never the leaked text. `unit` also applies
the rules to the app's log templates, so a new `prompt=$x` fails before any device run.

## The UI suite and UiAutomation

`testing/ui/run_ui.py` locates MainActivity's controls with `uiautomator dump`. UiAutomation
connects with flags 0, which unbinds every accessibility service while it is connected: on the
Android 15 emulator, Maya is unbound for about a second, logs `[stop] requested` (a running task
would stop) and then `[service] connected`. The suite dumps only while Maya is idle, waits until the
service is bound again, and does not count the rebinds it caused as service restarts. The e2e and
voice loops never use UiAutomation.

With `--sarvam off` or `replay` the suite runs its offline steps (quick intents, cancel, payment
refusal); its model steps have no cassettes yet, so they run with `record` or `live`. Without
`--contact1/--contact2` (or `MAYA_E2E_CONTACT_1/_2`) the WhatsApp steps are skipped; they stop at
Maya's confirmation and never send. It shares the e2e lock, so the two never drive one device at once.

## Sarvam credits

| `--sarvam` | Maya talks to | Key | Cost |
|---|---|---|---|
| `off` (default) | nobody; scenarios that need the model are skipped | no | free |
| `replay` | the local mock, which answers from `testing/sarvam-mock/cassettes/` | no | free |
| `record` | the mock, which replays what it has and records the rest from Sarvam | yes | only new or changed requests |
| `live` | Sarvam directly | yes | every request |

- **After a prompt or model change:** run `--sarvam record` once. The changed requests are
  recorded, and `--sarvam replay` is free again.
- **Missing cassettes:** in replay mode, a request with no recorded answer fails the run and names
  the stale cassette.
- **The key:** comes from `--key-file`, `$SARVAM_API_KEY` or `$SARVAM_API_KEY_FILE`, and is never
  printed.
- **`--budget N`:** caps the real requests in one run.

## Emulator

The script uses the first running emulator, or `--serial`. Before e2e and voice runs it prepares
the emulator, unless you pass `--no-setup`:
1. builds and installs the debug APK;
2. writes the key;
3. seeds test contacts;
4. enables the accessibility service;
5. installs the stand-in apps.

Create an AVD once:
```
sdkmanager "system-images;android-35;google_apis;arm64-v8a"   # x86_64 on Intel/Linux hosts
avdmanager create avd -n maya-e2e -k "system-images;android-35;google_apis;arm64-v8a" -d pixel_6
emulator -avd maya-e2e -no-window -no-audio -no-boot-anim &
```

On Google APIs images, YouTube and Maps are real system apps, so the stand-ins can't replace them
there:
- **Maps:** the real-app scenario runs against the real app.
- **YouTube:** the bundled app forces an update before it will play. Its real-app scenario is
  opt-in for Play Store images: `MAYA_E2E_YOUTUBE_PLAYABLE=1`.
- **The YouTube stand-in** (`youtube_stub`) needs an image without Google apps.

## CI

- **`.github/workflows/unit-tests.yml`** runs `testing/run_tests.py unit` on every push and pull request.
- **`.github/workflows/e2e-emulator.yml`** builds an x86_64-capable APK, starts an emulator and runs
  `e2e voice ui`:
  - **Pull requests:** the free path, `--sarvam replay` (the UI suite runs its offline steps).
  - **Nightly:** live, when the `SARVAM_API_KEY` secret is set, capped by `MAYA_E2E_BUDGET`.

Background: [research/13](../research/13-e2e-test-automation.md) (how the loop works) and
[research/19](../research/19-real-apps-and-hardware.md) (covering real apps and hardware).
