# Emulator E2E loop

Runs Maya's real pipeline on an Android emulator through the debug hook
(`app.maya.agent.DEBUG_RUN`) and judges each scenario from emulator state only: the foreground
activity, the system call log and telephony state, AlarmManager, the music stream volume, the
camera service's torch events, media sessions, and records kept by stub apps. Maya's own log is
used to know when a command finished, to spot other tools driving Maya, to count Sarvam requests,
and for the log-check pass (`maya_e2e/logcheck.py`, shared with the voice and UI suites):
- **privacy**, a hard failure that is never retried: no user-content field (`transcript="`,
  `prompt=`, `text="`, `label="`, `contact="`, `viewId=`, ...), no request/response dump, no command
  text and no seeded contact name in any logcat line from Maya's process or in the scenario's
  `maya_raw.log` delta;
- **log invariants:** `no_self_action` (every scenario), `no_model_request` (`model_calls: 0`),
  `no_type_into_non_editable` (message scenarios), `no_app_preopened` (scenarios that expect
  `no_app_opened`). Opt out per scenario with `"skip_log_invariants": [...]`.

## Run locally

```
./gradlew :app:assembleDebug
python3 -I testing/e2e/bootstrap.py --serial emulator-5554 --avd <avd-name>   # starts it headless if needed
python3 -I testing/e2e/run.py --serial emulator-5554                         # all scenarios
python3 -I testing/e2e/run.py --offline                                      # no Sarvam requests
python3 -I testing/e2e/run.py --only call,instant.alarm --retries 0
python3 -I testing/e2e/run.py --list
```

The bootstrap does the following:
- refuses any device that is not an emulator;
- turns animations off;
- repairs the emulator radio when it booted with no SIM;
- installs the debug APK and grants its permissions;
- writes the Sarvam key into `maya_prefs` through `run-as` and stdin, so the key never appears in
  argv or logs; it is read from `$SARVAM_API_KEY`, or the file named by `--key-file` or `$SARVAM_API_KEY_FILE`;
- seeds the fake phonebook from `fixtures/contacts.json`;
- forgets learned plans;
- enables the accessibility service.

Each run writes the following to `artifacts/<run-id>/`:
- `report.md`;
- `junit.xml`;
- `summary.json`;
- for each scenario: `logcat.txt`, `maya.log`, `maya_raw.log`, `screen.png`, `state.json` and `result.json`.

The exit code is 1 when any scenario fails or errors, and 2 when the device is unusable. Sarvam
requests are counted in `artifacts/sarvam-ledger.json`. With `--budget N`, scenarios that need
the model are skipped once N requests have been used.

## Scenarios

Scenarios are in `scenarios/*.json`, one file per area. A file's `defaults` apply to each of its
entries. The fields:
- `id`: the scenario's identifier.
- `say`: the command.
- `confirm`: `yes` or `no`.
- `dryrun`: on the emulator, real calls only reach the fake modem.
- `setup` and `cleanup`: steps such as `home`, `hang_up`, `clear_clock`, `volume:5`, `torch:off`,
  `incoming_call:<number>`, `launch:<pkg>`, `force_stop:<pkg>`, `stub_clear:<pkg>`,
  `maya:<command>` and `shell:<cmd>`.
- `requires`: device capabilities, such as `modem`, `clock`, `whatsapp_stub` or `youtube_stub`.
- `model_calls`: an estimate of the Sarvam requests the scenario makes.
- `expect`: the checks from `maya_e2e/checks.py`.

Every scenario also gets three invariants: Maya is alive and bound, no payment app is in the
foreground, and no call is placed unless one is expected. `weak: true` marks scenarios whose main
outcome, such as a spoken answer or a dry-run send, cannot be seen in device state.

Keep UiAutomation-based tools (`uiautomator dump`, UIAutomator2, Maestro, Appium) out of the loop.
By default they suspend accessibility services, and Maya is one: one `uiautomator dump` unbinds
Maya for about a second and stops a running task. The UI suite (`testing/ui`) uses one dump while
Maya is idle and shares this loop's per-device lock.
