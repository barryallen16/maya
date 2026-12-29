# Sequence fixtures

T0-fix flow replay fixtures live under `fixtures/sequences/<model>_<flow>_<case>.json` (§9).
Each file is a JSON array of steps:

```json
[
  {
    "snapshot": { "seq": 1, "eventSeq": 1, "capturedAtMs": 100, "windows": [], "nodes": [], "fingerprint": {}, "masked": false },
    "on": { "act": { "type": "Tap", "node": 1 }, "result": { "type": "Done" } },
    "next": 1,
    "events": ["STATE_HIT"]
  }
]
```

Fields:

- `snapshot`: the `ScreenSnapshot` returned while the step is current.
- `on`: the single `UiAction` and `ActResult` allowed on this step (`act`, `result`).
- `next`: zero-based index of the step to move to after `on` succeeds; omitted means stay.
- `events`: expected flow telemetry event names for this step.

## Replay with `FakeScreenPort`

`app.maya.testkit.SequenceStep` and `ScriptedAction` mirror this format in Kotlin, and
`FakeScreenPort(sequence)` drives it:

- `snapshot(ctx)` returns the current step's snapshot and records it.
- `act(a, basis, ctx)` records `a`, then requires the current step's `on.act == a`; otherwise the
  replay fails with `AssertionError` (unlisted action). On success it returns `on.result` and moves
  to `next` when present.
- `await(p, ...)` tests the current snapshot and returns it or `null`; `settle(...)` returns the
  current snapshot; `type(...)` records text and returns the scripted `typeResult`; `screenshot`
  returns `null`.

Sample self-test: `core/testkit/src/test/kotlin/app/maya/testkit/SequenceReplayTest.kt`.
