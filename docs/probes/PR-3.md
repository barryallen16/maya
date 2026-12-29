# PR-3: AlarmClock intents with setPackage

**Question and method.** Do `AlarmClock` intents with `setPackage` work on both clocks, and what do
`DISMISS_ALARM` / `SNOOZE_ALARM` do on ringing, near, far, repeating and duplicate alarms, with and
without `<queries>`? Decides `noui.clock` constants.

**Device / API.** Stock Google APIs arm64 emulators, API 30 and API 33, package `app.maya.probe`
(K0.0 probe app). D1 two clocks (OnePlus 7T, Morphe) and D2 HyperOS clock were not available.

**Steps.**

1. Query `SET_ALARM`, `SHOW_ALARMS`, `DISMISS_ALARM`, `SNOOZE_ALARM` with and without
   `targetPkg=com.google.android.deskclock`.
2. Fire `SET_ALARM` with `hour=7`, `minute=30`, `SKIP_UI=true` or `false` and a synthetic label.
3. Fire `DISMISS_ALARM` / `SNOOZE_ALARM` with `SEARCH_MODE` set to the SDK values
   (`android.time`, `android.next`, `android.label`, `android.all`), plus `HOUR`/`MINUTES`, label and
   `SNOOZE_DURATION` where used.
4. Capture the DeskClock screen with `app.maya.probe.CAPTURE`; read alarm times, labels, switches and
   `nextAlarm` only.

**Structure-only observations.**

- Resolution with and without `setPackage`:
  - `SET_ALARM` → `com.android.deskclock/.HandleSetAlarmApiCalls` on API 30,
    `com.android.deskclock/.HandleSetApiCalls` on API 33.
  - `SHOW_ALARMS`, `DISMISS_ALARM`, `SNOOZE_ALARM` → `com.android.deskclock/.HandleApiCalls` on both.
- Firing `SET_ALARM` from the probe app threw `SecurityException` until
  `com.android.alarm.permission.SET_ALARM` was declared; after that the fire returned ok.
- Search-mode values are `android.time`, `android.next`, `android.label`, `android.all`. Passing the
  constant-style strings (`android.intent.extra.alarm.SEARCH_MODE_TIME`) made emulator DeskClock crash
  with `IllegalArgumentException: Unknown search mode`.
- `SET_ALARM` with `SKIP_UI=true` created the alarm on both APIs; the alarm list gained the new time.
  API 30 updated `nextAlarm`; API 33 showed the new alarm in the list but `nextAlarm` stayed empty in
  the captured screen for that run.
- `SET_ALARM` with `SKIP_UI=false` also created the alarm without showing a picker on API 30; API 33
  was not checked with `SKIP_UI=false`.
- `DISMISS_ALARM` with `SEARCH_MODE=android.time` + `HOUR`/`MINUTES` removed the matching alarm on
  both APIs.
- `SNOOZE_ALARM` and `DISMISS_ALARM` with `SEARCH_MODE=android.next` on a far, non-ringing alarm
  returned ok with no visible change. `SEARCH_MODE=android.all` produced no visible clear on API 30
  in this run.
- Ringing, near, repeating, duplicate alarms, `SKIP_UI` picker behavior on API 33, the D1 two clocks,
  Morphe, D2 HyperOS clock and `<queries>` presence were not tested.

**Decision (baseline).** Stock emulator DeskClock handles `SET_ALARM`, `SHOW_ALARMS`, `DISMISS_ALARM`
and `SNOOZE_ALARM` through `HandleSetAlarmApiCalls` / `HandleSetApiCalls` and `HandleApiCalls`, and
requires `com.android.alarm.permission.SET_ALARM`. Final `noui.clock` constants and OEM clock behavior
need D1/D2 runs.
