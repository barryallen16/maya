# Testing

Everything runs from one script:

```
python3 testing/run_tests.py                       # unit tests + emulator scenarios that need no Sarvam (free)
python3 testing/run_tests.py --changed             # only the suites your changes affect
python3 testing/run_tests.py unit                  # just the JVM unit tests, about 1 minute
python3 testing/run_tests.py e2e --only call,instant
python3 testing/run_tests.py e2e voice --sarvam replay    # model scenarios from recorded answers (free)
python3 testing/run_tests.py e2e voice --sarvam record    # pays only for new or changed requests
python3 testing/run_tests.py all --sarvam live            # real API for every request (releases, nightly)
python3 testing/run_tests.py planner                      # planner prompt vs the real model (paid)
python3 testing/run_tests.py --list                       # show the plan, run nothing
```

| Suite | Where | What it checks |
|---|---|---|
| `unit` | `app/src/test` | Grammar, contact resolution, plan parsing and repair, instant rules, safety gate, screen tree, agent loop |
| `mock` | `testing/sarvam-mock` | The Sarvam record/replay server itself |
| `stubs` | `testing/stub-apps` | The stand-in apps' own unit tests |
| `e2e` | `testing/e2e` | Emulator scenario loop, judged from device state, with safety invariants on every run |
| `voice` | `testing/voice` | Spoken commands through the real recognition path (needs `--sarvam replay`, `record` or `live`) |
| `planner` | `research/evals` | 215 (or `--planner-set extended`: 340) commands against the real model; always paid |

`all` runs every suite except `planner`. Phone runs on real hardware are separate:
`tools/device-tests/` (dry run, judged from `[verify]` records and phone state).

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

`.github/workflows/e2e-emulator.yml` builds an x86_64-capable APK and starts an emulator. Then:
- **Default:** it runs the loop on the free path, `--sarvam replay` (or `off` for scenarios that
  never need the model).
- **Live:** with a `SARVAM_API_KEY` secret it can run live, for a nightly or release check.

Background: [research/13](../research/13-e2e-test-automation.md) (how the loop works) and
[research/19](../research/19-real-apps-and-hardware.md) (covering real apps and hardware).
