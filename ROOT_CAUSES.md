# Maya: why the findings happen, and how to make them impossible

Companion to `FINDINGS.md` (72 issues). The issues come from a handful of design choices. Patching each symptom
adds another regex, and every regex both blocks good commands and misses bad ones (the findings show both).
This document names each root cause, the design change that removes the whole class, and the experiment
that tested it.

## The one-paragraph diagnosis

Today the planner model **writes the program**: one free-text JSON plan with actions, contact numbers, message
text and times. Code then tries to **catch bad programs with regexes**, and a **free-roaming screen agent catches
everything else**. So nothing ties an action to the user's words. The model can add a call the user never asked for
(S1, S14), ignore a "don't" (S2), invent message text (S5), translate dictated words (M1), or pick an app that
isn't installed (A1). The regex guards then over-block good commands (M3, M4, M7).

**The fix: the model labels, code decides.** The model only marks what was said (intent, negation, and the exact
words for the recipient, message, number and time). Deterministic code resolves those words, checks them against
a capability policy, and runs typed actions. The screen agent works only inside a bounded task.

## Root causes

**RC1. Actions aren't grounded in the user's words.**
- *Issues:* S1, S2, S5, S6, S7, S8, S14, K1, K8, A1, A6, R7.
- *Mechanism:* the plan's arguments (number, contact, time, app) are taken on trust. The only checks are text
  regexes, and they run after planning.
- *Fix:* a **grounding gate** in front of every executor. Each step must be licensed by a verb in the command,
  every argument must trace to a span or to dialogue context, and a negated command never acts.
- *Evidence (E1):* on the latest main's recorded plans, it blocked 25 of 29 harmful plans. It blocked 4.7% of good
  plans, almost all of them dictated text the planner had translated; RC2 removes those. All 4 misses were words
  inside a message, which RC2 handles.

**RC2. Message text is generated, not copied.**
- *Issues:* M1, M2, M4, M7, M12, S6, S14.
- *Mechanism:* the prompt asks for a "natural recipient-facing message". The model rewrites and translates, then a
  literal validator rejects the result, so nothing is sent. Names and verbs inside the message also license
  recipients and actions.
- *Fix:* **message frames**: recipient span plus content span, cut from the utterance.
  - Dictated content is sent byte-for-byte.
  - Indirect requests (ask, kelu, poocho) may be rephrased, but are always read back before sending.
  - Words inside the content never add a recipient or an action.
- *Evidence (E2, E6):* a deterministic frame parser got the content right in 119 of 129 message scenarios and fixed
  all 4 gate misses. Sarvam returning spans got the content right in 16 of 16 and the recipient in 20 of 20, and an
  exact-substring check caught the one rewrite.

**RC3. Safety is keyword-based, not capability-based.**
- *Issues:* S3, S9, S15, M3, S11, S13.
- *Mechanism:* payment words anywhere in the command trigger a refusal, so "tell Amma I paid the bill" is refused.
  Nothing models destructive or purchase actions at all, so "uninstall WhatsApp" goes to the agent.
- *Fix:* a **capability policy** decided on the requested action, before planning. Every capability Maya has is
  listed with a risk tier and confirmation rule; anything unlisted (uninstall, delete, reset, buy, pay) is refused.
  Message content is never scanned for policy.
- *Evidence (E5):* refused all 21 payment, purchase and destructive requests in the suite, while messages
  mentioning money or GPay passed.

**RC4. The free screen agent is the fallback for everything.**
- *Issues:* A2, A3, A4, S3, S9, R2, R7, K5, K6, X1 (and most of the cost).
- *Mechanism:* any plan that fails or is empty goes to an open-ended agent with up to 10 steps and no idea of
  progress. Examples: 19 Sarvam calls for "open Rapido", and a Google search for a question it had already answered.
- *Fix:* no implicit fallback.
  - **Feasibility first:** is the app installed (real package manager, not the capped prompt list), is the page
    reachable by a direct intent.
  - Then a **typed executor**, or a **task flow with checked milestones** (the new `task/` package: ride and metro
    today), where the agent may run one milestone at a time with a small budget.
  - Settings pages open through their `Settings.ACTION_*` intents.
- *Evidence:* the ride-flow unit tests book the right ride with Cash, take "no" for no, and say "isn't installed"
  instead of opening another app.

**RC5. Contacts are resolved in three places with three rules.**
- *Issues:* S4, S7, M6, M13, M14, C1.
- *Mechanism:* the model picks a contact index; fuzzy matchers in code use different thresholds; ties aren't
  treated as ambiguity; there's no transliteration or relation mapping.
- *Fix:* one **entity resolver**:
  - ICU transliteration (Tamil and Devanagari to Latin; built into Android);
  - relation aliases (mom, mother, அம்மா, माँ → Amma);
  - unique first names;
  - numbers as entities;
  - ranked scores, with a tie meaning ask.
  - The WhatsApp header check uses the same resolver.
- *Evidence (E4, E6):* "mom" → Amma, "dad" → Appa, "Jaya Aka" → Jaya Akka (not Jaya ❤️), "Vikrem" → Vikram.

**RC6. Conversation state is implicit.**
- *Issues:* M5, M8, M9, R1, R4, K2.
- *Mechanism:* ClarifyingPlan, DraftingMessage and session flags with ad-hoc escapes. A follow-up is re-planned
  from scratch, so "I'm on the way" is planned without its recipient. An Ask step drops the rest of the plan.
- *Fix:* an explicit **dialogue state**: pending intent, filled slots, the question asked, and the expected answer
  type (text, contact, yes/no, choice).
  - The next utterance is interpreted against that type first. A message body is taken verbatim, never re-planned.
  - Multi-step commands become a queue of intents run in order, each with its own confirmation.

**RC7. Logging is free-form strings.**
- *Issues:* P1–P5.
- *Mechanism:* any call site can log anything; the privacy rules run only as tests afterwards.
- *Fix:* a **typed telemetry API** that accepts only counts, enums, hashes and durations. Content needs an explicit
  debug-only wrapper that is compiled out of release builds; WAV capture is off by default; a lint test rejects raw
  strings.

**RC8. Audio routing is shared global state.**
- *Issues:* B1, B2, B4, C3.
- *Mechanism:* SCO, communication device and audio mode are toggled from many places, and Maya's own
  IN_COMMUNICATION mode is read as "in a call".
- *Fix:* one **AudioSession owner** (Idle → Listening → Speaking → InCall) holding the route by lease.
  - Call state comes from TelephonyCallback, never from the audio mode.
  - A real call resets the session.

**RC9. No budgets or gates in the build.**
- *Issues:* T1–T4, X1, X2, P5.
- *Fix:* every push runs the E2E replay suite (free), the privacy test and the size cap, plus prompt-size, token and
  latency budgets. The new scenario sets join `testing/e2e/scenarios`, with no-Sarvam ones marked `model_calls: 0`.

**RC10. The screen capture throws information away.**
- *Issues:* agent flailing on rich screens (A2, A4, K5), and the Rapido look-alike: fares were never visible.
- *Mechanism:* a clickable row without its own text gets a label made of its first three child texts, and its
  children are then skipped. "Bike · 1 · FASTEST" keeps the seat count and badge but loses the ₹ fare and the ETA;
  the agent and task flows can't see what the user must choose between.
- *Fix:* never drop text. When a row's texts don't all fit in its label, keep them as children
  (`ActionExecutor.walk`). Longer term, capture rows as structured records (texts, prices, times) instead of one
  rolled-up string.
- *Evidence:* on the Rapido look-alike, ride rows read as "Bike · 1 · FASTEST" with no fare until the children were
  kept.

## Target design

```
utterance ─► Understand ─► Resolve ─► Decide ─────► Act ─────────────► Converse
            labels+spans   entities   capability    typed executors     dialogue state
            (rules, then   contacts,  allow/confirm  call · message ·   expected answer
             model spans)  apps, time  /refuse        alarm · task flows  type, queue
                                  ▲ grounding gate: every argument traced to a span or context
Observe: typed telemetry only (no content)
```

## Order of work

0. **Now (stops every critical issue, no planner rewrite):**
   - capability policy and grounding gate in front of the existing executors;
   - negation handling;
   - typed logging, with content logs removed.
1. **Message frames and entity resolver:** spans, ICU transliteration, relations, ties ask.
2. **Labelling contract:** the planner returns labels and spans for the common intents; keep the old planner for the
   long tail behind the same gate; delete the regex validators it replaces.
3. **Dialogue state and multi-step queue;** task flows for ride, metro, food and tasks; no free-agent fallback.
4. **AudioSession owner;** build gates and budgets.

Experiments and their data: `~/maya-backup/explore` and `/tmp/maya-research`
(`grounding2.py`, `frames.py`, `e6_spans.py`).
