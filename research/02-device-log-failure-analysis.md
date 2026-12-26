# Device-log failure analysis (earlier build, 2026-12-26 09:51–12:11)

Source: 8 unique raw logs from a team member's test phone, 56 tasks, 66 recordings, 254 LLM calls,
259 agent steps. The raw logs and per-task table stay out of this repository because they contain
personal data (contact names and message text); this page keeps only aggregates.
"(inf)" marks an inference from later context.

## Outcome

Only **6 / 56 (11%)** tasks did what the user asked (3 WhatsApp messages, open Chrome, open
Settings, tell the time). The fast path never ran: all 56 went through the step-by-step agent.

| Status | Tasks |
|---|---|
| done | 10 |
| stopped by user | 17 |
| max_steps | 12 |
| denied at confirmation | 12 |
| parse_error | 2 |
| stuck / masked / execute_failed | 1 each |

STT/translation: 16 correct, 18 meaning kept but drifted, 24 (43%) materially wrong.

## Failure categories (tasks affected)

1. **Speech-to-text wrong – 24.** "VJ Siddhu Vlogs" misheard in all 9 attempts; output in Punjabi
   or Gujarati script; speech-to-English mode turned commands into statements; the app's own
   name "மாயா" read as "vanished" and sent (inf).
2. **Tapping wrong elements – 17.** Profile photo / chat header instead of the message box;
   random videos; a daily auto power-off switched on with no confirmation (risk score 0.09).
3. **App transitions and unreadable screens – 17.** WhatsApp clone chooser on every launch
   (18 tasks); false "screen did not change"; YouTube results captured before rendering.
4. **Wrong app or contact – 16.** From home, "message…" opened SMS 5/5 times; guessed a
   contact when none was named.
5. **Loops / stuck – 13.**
6. **Confirmations – 18 prompts.** ~11 of 12 denials correctly blocked a wrong action; voice
   answers never worked (0/8 windows usable); 4 of 6 allows came from silence.
7. **Action format / parse errors – 8.** 70% of replies contained several actions; "tap [4]",
   "tap #menu_item_view" failed; "[/INST]" leaked.
8. **Model rewrote message text – 7.**
9. **Follow-ups/corrections lost context – 4/4.**
10. **Recording problems** – 6/66 hit the 7 s cap; 7/66 captured no audio.
11. **Noise run as a goal – 3.**

## Latency (p50 / p90)

| Measure | p50 | p90 |
|---|---|---|
| Mic recording | 5.5 s | 6.9 s |
| STT | 673 ms | 993 ms |
| LLM per step | 220 ms | 388 ms |
| Full agent step | 1.06 s | 1.73 s |
| End-to-end, all tasks | 8.7 s | 17.5 s |
| Done with a send confirmation | 20.6 s median | |

The LLM is ~20% of each step; the rest is screen waits, capture, risk scoring and execution.

## How the design answers each finding

| Finding | Response |
|---|---|
| Fast path never ran | Instant rules widened (alarms, time, media, volume, torch, navigation, arithmetic); direct calls; one planner call |
| SMS chosen / WhatsApp chooser | WhatsApp actions use a deep link to `com.whatsapp` (verified: resolves straight to the chat, no chooser) |
| Model rewrote text | Planner keeps the user's words; whole-command copies become a question; "nu" quote marker stripped |
| Speech-to-English drift | `codemix` mode keeps the user's own words and writes names and digits correctly (benchmarked in [05](05-speech-recognition-benchmark.md)); keyterms learned from people the user contacts |
| Guessing contacts | Planner must `ask`; Maya listens for the answer without the wake word |
| Voice confirmations failed | Explicit spoken yes/no with streaming STT; silence = no |
| Follow-ups lost | Previous command passed to the planner for 3 minutes |
| Recording cut mid-sentence | All final sentences joined; unfinished sentences get 2.2 s instead of 1 s |
