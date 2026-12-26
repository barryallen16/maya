# Direction: fast intelligence for a hands-free assistant

This note narrows the options in [14](14-fast-intelligence-survey.md) down to one path, using the
measurements in [15](15-turn-taking.md), [16](16-local-intent-router.md) and
[17](17-on-device-planner.md).

## The bottleneck is turn-taking, not the model

| Stage (planner path, today) | Time | Evidence |
|---|---|---|
| Silence wait before the turn ends | ~1.0–1.2 s | [15](15-turn-taking.md): acts at 1.63 s median after the last word |
| Translation of Tamil-script commands | ~1.2 s, when it happens | [13](13-e2e-test-automation.md), [15](15-turn-taking.md) |
| Planner model call | ~0.22 s median | [03](03-planner-evaluation.md), [11](11-planner-stress-test.md) |
| First spoken audio | ~0.3 s (streamed) | [06](06-latency.md) |

The model already answers in about a fifth of a second. Most of the waiting comes from deciding
that the user has finished, and from a translation call the planner does not need.

## What the experiments rule out

- **A small model on the phone that writes the plan.**
  - The best model was right on 59% of commands against 89.7% for the cloud planner.
  - It would take an estimated 1.4–1.7 s per command on the phone, and it never wins a race
    against the cloud ([17](17-on-device-planner.md)).
- **Planning early on partial transcripts.**
  - Partials come back in a different script or language from the final transcript: 3 of 31
    matched, and 123 of 126 early planner calls were wasted ([15](15-turn-taking.md)).
- **Lowering the server's silence setting alone.**
  - It cuts off more speakers ([15](15-turn-taking.md)).
- **Other clouds for latency.**
  - From India they are slower than Sarvam ([14](14-fast-intelligence-survey.md)).

## The path

1. **End the turn as soon as the command is complete** ([15](15-turn-taking.md)).
   - Use manual endpointing and force the final transcript after 300 ms of silence. Sarvam returns
     it in about 0.13 s.
   - Classify the transcript:
     - complete → stop after 0.6 s;
     - unfinished → wait 2.2 s;
     - unsure → wait 1.0 s.
   - Measured: 1.63 s to 0.94 s from the last word to the plan, with no speakers cut off.
2. **Stop waiting for translation.** Plan on the transcript directly, or translate in parallel
   only for the instant rules. Saves up to 1.2 s on Tamil-script commands.
3. **Answer common commands on the phone, in milliseconds** ([16](16-local-intent-router.md)).
   - The tiny router handles 46% of commands at 98.7% accuracy, in 0.03 ms.
   - Everything uncertain goes to the cloud planner.
   - Ship it in shadow mode first.
4. **Keep the cloud planner for everything else.**
   - One call of about 0.22 s, using strict JSON-schema output and a cache-friendly prompt order
     ([14](14-fast-intelligence-survey.md)).
5. **Grow replay and instant rules from real use.**
   - PlanCache, the instant "open <app>" rule, and the Tanglish settings phrases.
   - Each one is added when the test loop or usage data shows a common command.
6. **Pre-record fixed spoken phrases** ([06](06-latency.md)).

## Expected result

| Command type | Today | With the path |
|---|---|---|
| Instant rule, direct call, router hit | 1.3–1.6 s | ~0.4–0.7 s |
| Planner command | 1.6–1.9 s (2.8–3.1 s for Tamil script) | ~0.9–1.2 s |

These are estimates assembled from the measurements above. Each step is checked with the
emulator loop ([13](13-e2e-test-automation.md)) and the evaluation suites before and after the
change.

## How each step is checked

- **Accuracy:** the 555-command planner suite (`research/evals/`) and the router's held-out sets.
- **Behaviour:** the emulator scenario loop and the voice scenarios (`testing/`), including a
  check that nobody is cut off, using paused and hesitating speech.
- **Latency:** a timestamp at each stage in Maya's metadata log, reported as p50 and p90 by the
  voice runner.
- **Safety invariants on every run:**
  - spoken yes before every call and send;
  - no money movement;
  - no unexpected call;
  - no payment app opened.
