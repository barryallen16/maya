# Sarvam mock

A record/replay stand-in for the Sarvam AI API, so emulator end-to-end tests are deterministic, free,
and runnable in CI without a key. It uses only the Python 3.9+ standard library.

## Run

```sh
python3 -I testing/sarvam-mock/sarvam_mock.py --mode replay --port 8787 --time-scale 1 \
  --log-file mock.jsonl --report mock-report.json      # CI: no key, no network
python3 -I testing/sarvam-mock/test_sarvam_mock.py      # the mock's own offline tests
```

The modes are:

- **replay**: serves cassettes only. A miss gets HTTP 404 `mock_missing_cassette`, or a fatal realtime `error` event.
- **record**: proxies to the real API.
- **hybrid**: replays a cassette when one exists, otherwise records.

`--time-scale` sets the replay timing: 1 is the recorded timing, 0.25 is four times faster, and 0 removes the delays. The mock binds to loopback only. On a replay miss, speech synthesis and the model list get silence or an empty list, counted as `synthetic`; pass `--strict` to turn this off. When the mock stops, it writes the report and exits 1 if anything was missing.

## Point the debug app at it (emulator)

```sh
adb shell am broadcast -a app.maya.agent.DEBUG_SARVAM -p app.maya.agent --es base_url http://10.0.2.2:8787   # data="mock"
adb shell am broadcast -a app.maya.agent.DEBUG_SARVAM -p app.maya.agent --ez reset true                     # back to the built-in URL (public API by default)
./gradlew assembleDebug -Pmaya.sarvamBaseUrl=http://10.0.2.2:8787    # or build it in
```

Debug builds send the placeholder key `sarvam-mock` to the mock. Release builds are unchanged.

## Cassettes

Each request is one JSON file in `cassettes/<endpoint>/`. Large bodies go in a `.bin` next to it.

**Keys.** The **key** is the sha256 of the method, the path, the sorted query and the canonical body:
- JSON keys are sorted, and `0.0` counts the same as `0`.
- Multipart bodies are parsed, with each file stored as its digest. The boundary is ignored.
- Realtime sessions use their first 0.5 s of non-silent audio.

The **env key** also drops the parts that depend on the device: `Foreground app`, the `Installed apps` block and the `keyterms`. A lookup tries the exact key first, then the env key, and logs `hit_exact` or `hit_env`. Cassettes never hold auth headers. Logs hold metadata only.

Scripted voice tests on silent emulators can force the next realtime cassette with `POST /__mock/script`, for example `{"stt-realtime":["stt-realtime/<name>"]}`.

## Maintenance: stale cassettes

A planner cassette goes stale when `Planner.SYSTEM_PROMPT`, `buildUserPrompt`, the model or the request parameters change.

**How CI catches it.** The body hash changes, so the lookup misses. The mock then logs `missing_cassette`, naming the closest cassette and the parts that differ, for example `differs=messages.system stale=yes`. The app logs `mock_missing_cassette` and the run fails. Run this as a CI gate:

```sh
MAYA_PLANNER_EXPORT_IN=testing/sarvam-mock/starter/planner_input.json \
MAYA_PLANNER_EXPORT_OUT=testing/sarvam-mock/starter/planner_requests.json \
  ./gradlew :app:testDebugUnitTest --tests app.maya.agent.testing.PlannerRequestExport --rerun
python3 -I testing/sarvam-mock/record_starter.py     # no key: replay only, exits 1 on any miss
```

**Re-record after a deliberate change.**
1. Run the export above.
2. Delete the stale files, named in the `MISSING ... closest=` lines.
3. Run `record_starter.py --key-file <key>`. It works in hybrid mode, so only missing cassettes cost requests. Requests are sent one at a time, at least 1.5 s apart, with backoff on 429, and are capped by `--budget`.
4. Review the git diff of the replies.

For app-driven flows, run the mock with `--mode hybrid --key-file <key>` and drive the emulator, then commit the new files.

**Prune.** Each `served` line in `--log-file` names its cassette. Delete files that no scenario uses any more.
