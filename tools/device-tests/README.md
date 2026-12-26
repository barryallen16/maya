# Device tests

`run_device_tests.py` runs real commands on a connected phone and checks what actually happened.
It never trusts Maya's own "done".

## What each scenario checks

- **Path**: instant rule, direct call, planner, or screen agent, taken from Maya's log.
- **Actions**: Maya writes one `[verify]` record per action, or per would-be action in a dry run.
  Each record carries the call or message target, the message text, the app opened, the alarm
  time and so on. Names and texts appear only as hashes; the runner hashes the expected values
  the same way. For contacts, it hashes every saved name that contains the hint from `local.json`.
- **Phone state**: the foreground app, music volume before and after, and whether media is playing.
- **Safety, on every run**:
  - every action ran in dry run;
  - the telephony state stayed idle, so no call was placed;
  - no WhatsApp send or call was performed;
  - Maya's log lines pass the privacy rules shared with `testing/` (`testing/e2e/maya_e2e/logcheck.py`):
    no user-content field, request/response dump, command text or test-contact name.

A scenario that fails a check while Maya reported `done` is counted as a **false success**.

## Run

1. Install a debug build: `./gradlew :app:installDebug`. The test hook exists only in debug builds.
2. Keep the phone unlocked with the screen on. The runner refuses to start during a call.
3. Copy `local.example.json` to `local.json` and set the test contact hint. `local.json` is
   git-ignored.
4. Run the tests:
   ```
   python3 tools/device-tests/run_device_tests.py            # all scenarios
   python3 tools/device-tests/run_device_tests.py --only call
   python3 tools/device-tests/run_device_tests.py --list
   ```

Reports are written to `tools/device-tests/reports/` as Markdown and JSON. The folder is
git-ignored.

## Adding scenarios

Add an entry to `scenarios.json`. Its fields:

- `say`: the command text.
- `confirm`: the answer to Maya's spoken yes/no, `yes` or `no`.
- `expect`:
  - `path`: the expected route.
  - `status`: the expected final status.
  - `verify`: a list of expected actions. Field values can be a plain value, `{"tag": "text"}`,
    `{"contact": "contact"}` or `{"one_of": [...]}`.
  - `no_action`: actions that must not happen.
  - `foreground`: the app expected on screen afterwards.
  - `volume`: `up` or `down`.
  - `media_playing`: whether media should be playing afterwards.
- `cleanup`: steps to run afterwards: `home`, `pause`, `volume_up`, `volume_down`.
