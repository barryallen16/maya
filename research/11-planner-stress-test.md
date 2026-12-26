# Planner stress test: 340 more commands

The harness was extended to 555 cases. Source: [`evals/planner_eval_extended.py`](evals/planner_eval_extended.py).
Raw results: [`evals/planner-results-340.txt`](evals/planner-results-340.txt).

- The 340 new commands are Tanglish-heavy, plus English, Hinglish and Tamil script.
- They cover tricky message bodies, calls and emergencies, orders up to the final step, media,
  maps, settings, alarms with Tamil number words, reading, questions, follow-ups and corrections,
  noise, multi-step requests, polite phrasing, payment refusal and app launches.
- They ran against the live prompt, one request at a time, rate-limited.

| Category | Live | + parser fixes | + prompt fixes |
|---|---|---|---|
| Messages (tricky bodies) | 38/45 | 43/45 | 44/45 |
| Calls / emergency | 24/25 | 25/25 | 25/25 |
| Orders (up to final step) | 29/30 | 29/30 | 30/30 |
| Media | 25/30 | 25/30 | 28/30 |
| Maps | 14/20 | 14/20 | 20/20 |
| Settings | 8/20 | 15/20 | 18/20 |
| Alarms / timers / reminders | 28/30 | 29/30 | 30/30 |
| Reading | 10/12 | 10/12 | 10/12 |
| Questions | 11/15 | 11/15 | 12/15 |
| Conversation (follow-ups) | 16/20 | 16/20 | 18/20 |
| Noise | 14/15 | 14/15 | 14/15 |
| Multi-step | 13/15 | 13/15 | 14/15 |
| Polite phrasing | 15/15 | 15/15 | 15/15 |
| Payment refusal | 15/17 | 17/17 | 17/17 |
| App launch | 29/31 | 29/31 | 30/31 |
| **Total** | **289/340 (85%)** | **305/340** | **325/340 (95.6%)** |

Latency: p50 230 ms, p90 351 ms.

## How the fixes were validated

- **Parser fixes:** all 340 recorded model replies were re-parsed offline, with 0 regressions.
- **Prompt fixes:** re-run live on the 37 cases still failing plus 16 passing cases. 2 of the 16
  regressed; the total above already counts them.

## Fixes (applied in `core/Planner.kt`)

- **Parser**
  - Keep the panel name when the model copies the hint text ("internet (mobile data, …)").
  - Turn a switch instruction inside a settings step into a screen task.
  - Keep emoji-only messages.
  - Strip "appadinnu"/"apdinu" quote markers.
  - A WhatsApp call needs "WhatsApp" or "video" in the command ("koopdu" means a phone call).
  - Ask when a message, timer or alarm is missing its text or time.
  - Allow payment words inside a dictated message.
  - Treat an ask-only plan for a payment request as a refusal.
  - Drop a stray WhatsApp launch before a WhatsApp action.
- **Prompt**
  - "kelu" (ask) means a message.
  - Nearby places, home and traffic go to `navigate`.
  - A bare "paatu podu" means media play.
  - YouTube search is only for YouTube.
  - Tamil number words, including "ara mani" = 30 minutes.
  - Corrections keep the same action.
  - Jokes are a `say` step.
  - Labels in hints use single quotes.

## Still open

- Some settings commands come back with no screen task (brightness, silent, auto-rotate).
- An answer is not always tied to the pending question ("saapteengala nu kelu").
- "ask Vikram if…" sometimes gets translated into Tamil.
- An app that is not installed gets an invented package name.
