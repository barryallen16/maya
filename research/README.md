# Research

This folder records why Maya is built the way it is, and the evidence behind each choice. Each
note ends with what was applied in the code and what is still open. Paper and documentation
citations are in [references.md](references.md).

| # | Topic | Evidence |
|---|---|---|
| [01](01-architecture-research.md) | Architecture: plan once, act directly, think only when stuck | Literature on mobile agents; design adopted |
| [02](02-device-log-failure-analysis.md) | Why the earlier build failed on real phones | 56 real tasks, 254 model calls, aggregated |
| [03](03-planner-evaluation.md) | Planner accuracy and latency against the real model | 215 scenarios |
| [04](04-capability-gaps-and-sarvam-updates.md) | Capability gaps for hands-free users; Sarvam platform updates | Voice Access, Voice Control, Sarvam docs |
| [05](05-speech-recognition-benchmark.md) | Which speech-to-text settings fit this user | 31 clips × 268 requests, plus realtime tests |
| [06](06-latency.md) | Where the waiting goes, and what was cut | Measured round trips |
| [07](07-app-deep-links.md) | Deep links instead of screen tapping | Verified on a device with `pm resolve-activity` |
| [08](08-screen-agent-reliability.md) | Making the screen agent dependable | Device-log failures, then tests |
| [09](09-calls-and-notifications.md) | Answering calls and replying to messages hands-free | Android audio-capture rules, in-call UI ids |
| [10](10-memory-and-personalisation.md) | Learning the user: plan replay and personal facts | Design and tests |
| [11](11-planner-stress-test.md) | 340 more commands, failure causes and fixes | 85% to 95.6% |
| [12](12-device-test-results.md) | End-to-end results on a phone | 33 dry-run scenarios, outcome-checked |

Runnable evaluations are in [`evals/`](evals/). They need `SARVAM_API_KEY` and run requests one
at a time, because API keys are rate-limited. Raw device logs are kept out of this repository
because they contain personal data.
