# Local intent router: answering common commands in milliseconds

**Question:** can a tiny on-device model take common commands from the cloud planner, without
losing accuracy?

## Data

- **Training:** 3,354 rows from 89 template families, plus paraphrase rules. No model calls were
  used.
  - By language: Tanglish 1,882, English 885, Hinglish 441, Tamil script 146.
  - Labels: 28 intents, plus character spans for the contact, message text, query or place, app
    and time.
- **Held-out test sets:**
  - 522 synthetic rows from 23 unseen template families, with names and message bodies not seen in
    training;
  - the planner evaluation sets: 215 cases as the development set and 340 as the test set
    ([03](03-planner-evaluation.md), [11](11-planner-stress-test.md)). Near-duplicate training rows
    were removed.

## Candidates (340-case test set)

| | (a) Char n-gram TF-IDF + logistic regression, rule-based slots | (b) multilingual-e5-small embeddings + head | (c) e5-small fine-tuned (intent + slot tags) |
|---|---|---|---|
| Intent accuracy | 77.1% | 76.8% | **82.9%** |
| Intent accuracy on unseen phrasings | 60.9% | 58.2% | **76.6%** |
| Full-plan exact match (n=168) | **82.1%** | 80.4% | 79.2% |
| Message text F1 / verbatim | **0.90 / 37 of 41** | 0.87 / 34 | 0.86 / 34 |
| Size | **0.3–1.4 MB** | 118 MB | 118 MB |
| Latency (p50) | **0.03 ms on an emulator** | 3.5 ms (Mac) | 3–4 ms (Mac) |

Message text is always cut verbatim from the transcript, never generated, so nothing is translated
or rewritten.

## Cascade: local when confident, cloud otherwise

Run on the 340-case test set. The cloud answers are the recorded planner replies, from an older
prompt that scored 89.7%.

| Threshold | Handled locally | Local accuracy | End-to-end accuracy | Mean decision time |
|---|---|---|---|---|
| none (cloud only) | 0% | — | 89.7% | 259 ms |
| **(a) at 0.8** | **45.9%** | **98.7%** | **92.9%** | **147 ms** |
| (a) at 0.9 | 37.4% | 99.2% | 92.1% | 168 ms |
| (c) at 0.8 | 62.4% | 95.8% | 93.5% | — |

On the development set, (a) at 0.8 handles 62% locally at 98.5% accuracy.

## Rules that keep it safe

- **Always sent to the cloud:**
  - follow-ups and answers to Maya's questions;
  - any command with a missing or invalid detail (contact, app, time, text);
  - a call or message that mentions money but names no payment app. The planner's own rules then
    decide whether the money words are just part of the message.
- **Refused locally:** payment requests.
- **Calls and sends** still go through `runPlan`: the spoken yes/no question and the refusal to
  open sensitive apps both still apply.
- **Screen tasks** run locally only for fixed templates: a settings switch, or playing the first
  YouTube result.

## Recommendation

1. **Ship (a) in shadow mode first.** It runs next to the cloud planner and logs agreement. It
   needs no tokenizer or ONNX runtime.
2. **Turn it on at a threshold of 0.8 once shadow logs confirm the numbers.**
3. **Move intent detection to (c) once real usage data exists.** It generalises best to new
   phrasings, but needs three things first:
   - recalibration;
   - vocabulary pruning (118 MB to about 20 MB);
   - an on-device tokenizer.

## Caveats

- Some slot rules were fixed after looking at five test errors. Before those fixes, coverage was
  43.5% at 96.0% local accuracy.
- The cloud baseline here is the older prompt; today's prompt scores higher, so the real gain is
  smaller.
- Latency is simulated as router time plus the recorded cloud time.
