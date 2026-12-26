# Architecture research: making a hands-free phone agent fast and reliable

Goal set by the team: an all-doing voice assistant for a person who cannot use their hands, with
"LLM-level intelligence and no latency", speaking Tamil / Tanglish / English / Hindi, on Sarvam AI.

## What the research says

Citations with links and verification status: [references.md](references.md).

| Work | Result | Lesson for Maya |
|---|---|---|
| Minitap (AndroidWorld) | A multi-agent split (planner, sub-goal tracking, decider) with added goal verification reaches 98.0% on all 116 tasks (83.2% → 98.0% like for like; 41.7% was a single-agent baseline on a 90-task subset) | Only the decider needs a frontier model; plan and verify separately from acting |
| AutoDroid-V2 | One LLM call generates a whole script; 5.7–13.4× lower LLM latency than step-by-step agents | Plan once, then execute locally |
| V-Droid | Scores candidate actions instead of generating free text; 6.1× faster | Constrain the model's choices to what is on screen |
| MobileGPT | Task memory and recall; −62.5% latency and −68.8% cost on learned tasks (vs a GPT-4 baseline) | Cache successful plans and replay them without a model call |
| UFO2 (Windows) | API-first actions plus multi-step execution; up to 51.5% fewer steps on OSWorld-W (up to 10% on WAA) | Prefer system APIs/intents over tapping |
| MAS-Bench | Hybrid API + GUI agents are ~39% more efficient than GUI-only | Use intents/deep links where they exist, GUI only for the rest |
| MobileUse | Reflection only when something goes wrong | Do not pay for reflection on every step |
| Google Voice Access | Grammar-based instant commands; "show numbers" fallback | Most daily commands need no model at all |
| Android AppFunctions | Restricted to system assistants | Not available to a third-party app; use intents |

## Design adopted: "plan once, act directly, think only when stuck"

1. **Hear fast** – stream microphone audio to Sarvam's realtime speech-to-text while the user
   speaks, so the transcript is ready about when they stop. On-device Silero VAD ends the turn;
   unfinished sentences ("... saying", "Vikram-kku message pannu") get extra time.
2. **Instant rules (no model)** – timers, alarms (absolute and relative), time/date, media keys,
   volume, torch, navigation, arithmetic, settings screens.
3. **Direct calls (no model)** – English/Tanglish/Hinglish call grammar, an on-phone contact
   resolver (emoji-stripped, phonetic folding, one entry per person, prefers the number that is
   on WhatsApp), explicit spoken yes/no, then a direct call.
4. **One planner call** – the command, the previous command, candidate contacts and installed
   apps go to `sarvam-105b-conversations` in JSON mode; it returns tool steps (call, WhatsApp
   message/call, open app, alarm/timer, navigate, YouTube/web search, media, volume, torch,
   settings, read screen, say, ask, ui_task). A validator repairs or rejects unsafe plans.
5. **Screen agent only for leftovers** – the accessibility screen agent finishes in-app
   work (ordering food, replying in an app), starting on the right screen with a concrete goal.
6. **Speak** – Sarvam TTS with cached fixed phrases.

Safety: explicit spoken yes/no for every call and message, no money movement, sensitive apps
blocked, no audio-routing changes during phone calls, metadata-only logs.

## Measured so far

- Planner (real model, synthetic contacts): 201/215 scenarios ([03](03-planner-evaluation.md)), then
  289/340 on a harder set, 325/340 after fixes ([11](11-planner-stress-test.md)); median about
  220 ms per plan.
- Contact resolution: 40 lookups over 3,000 contacts in ~0.1 s (was 1.9 s for one lookup).
- Earlier build's real device logs: 6/56 tasks achieved, median 8.7 s end-to-end, every task
  through the step-by-step screen agent (see `02-device-log-failure-analysis.md`).
