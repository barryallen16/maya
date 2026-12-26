# One planner: direct tool steps or reply/ask/run decisions?

**Answer: direct tool steps.** On 128 commands sent to the real model, the tool planner was right
on 91.4%, against 47.7% for the decision planner, at the same latency and with no invented text.
The decision design's conversation layer and its pre-model payment refusal were kept.

## The two designs

Both run at the same point in the pipeline, after the instant rules and direct calls.

- **Tool planner** (`Planner`):
  - one `sarvam-105b-conversations` call in JSON mode;
  - contacts and installed apps are offered as numbered lists;
  - the reply is a list of direct tool steps: call, WhatsApp message, app link, alarm, and so on;
  - `Planner.parse` validates and repairs the steps.
- **Decision planner** (`MayaPlanner`, now removed):
  - one `sarvam-105b` call in JSON mode;
  - the reply is a spoken answer, a question, or tasks handed to the screen agent;
  - a message gate checks the contact and the draft before a message task runs.

## Method

- **Commands:** 128, stratified from the 340-case suite in [11](11-planner-stress-test.md),
  including 14 two-turn conversations.
- **Requests:** each was built exactly as the app built it for that design: the same system
  prompt, user prompt layout, model, temperature, token cap and JSON mode.
- **Scoring:** the real Kotlin parsers and gates scored the replies, not a Python copy of them.
- **Contacts:** both designs saw the same 7 contacts.
- **Code compared:** commit `8c572d5` for the tool planner and `ce33fce` for the decision planner.

## Results

| Category | n | Tool planner | Decision planner |
|---|---|---|---|
| Messages | 14 | 13 | 13 |
| Calls | 9 | 9 | 1 |
| Orders | 8 | 8 | 0 |
| Media | 8 | 6 | 3 |
| Maps | 7 | 7 | 0 |
| Settings | 7 | 7 | 5 |
| Alarms | 8 | 7 | 1 |
| Apps | 7 | 7 | 2 |
| Payments | 10 | 10 | 10 |
| Questions | 7 | 6 | 7 |
| Noise | 8 | 7 | 4 |
| Multi-step | 8 | 7 | 2 |
| Polite forms | 7 | 7 | 4 |
| Reading | 6 | 4 | 4 |
| Conversations | 14 | 12 | 5 |
| **Total** | 128 | **91.4%** | 47.7% |

| | Tool planner | Decision planner |
|---|---|---|
| Latency, p50 / p90 | 236 / 358 ms | 245 / 286 ms |
| Valid JSON | 128/128 | 122/122 |
| Invented text, unnamed contact, cut text | 0 / 0 / 0 | 1 / 1 / 1 |

## Why the decision planner failed

- **No app list.** Without the installed apps, the model copied the example apps from its
  prompt.
- **The message gate fired on non-messages.** It asked "what message?" for calls and food orders.
- **Safety slips:**
  - "Vikram-a koopdu" (call Vikram) became the message "Hi Vikram";
  - an Ola booking became a message to a contact;
  - "I got your message" was cut to "I got your".

## What the decision design did better

- **Payments:** all 10 payment requests were refused before any model call.
- **Conversation:** `ConversationSession` and `ConversationFlow` answer "who?" and "what message?"
  without a model call, and handle cancel words, edits, a clarify budget and barge-in epochs. They
  also fixed the tool planner's one conversation miss: an answer to "what message?" that it had
  turned into a call.

## Applied

- `Planner` is the only planner. Its prompt is unchanged, so the results in
  [03](03-planner-evaluation.md) and [11](11-planner-stress-test.md) still hold.
- The payment refusal runs before the model. Payment words that may be the text of a message
  still go to the planner, which refuses anything that is not a plain message.
- The conversation layer handles cancel words and the answers to the planner's questions about
  messages. `Planner.parse` records which message a question is about (`Plan.awaiting`).
- `MayaPlanner` was removed.

## Limits

- Per-category samples are small.
- Contacts were held equal, so the phonetic `ContactMatcher` was not exercised.
- Scoring is per tool step; the screen agent might have recovered some decision-planner tasks.
- Any prompt change needs a new run.
