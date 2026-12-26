# Planner evaluation against the real model

Harness: [`evals/planner_eval.py`](evals/planner_eval.py). It reads `SYSTEM_PROMPT` straight from
`core/Planner.kt`, sends the same request the app sends (`sarvam-105b-conversations`, JSON mode,
temperature 0, `reasoning_effort: none`, 350 max tokens), applies the same repair rules as
`Planner.parse`, and checks each plan against an expectation. Contacts and apps are synthetic.

Run: `SARVAM_API_KEY=... python3 research/evals/planner_eval.py [Planner.kt] [filter]`
(requests are sequential and spaced out: keys are rate-limited and parallel runs hit HTTP 429).

## Results

| Run | Cases | Passed | Median | p90 |
|---|---|---|---|---|
| First prompt | 36 | 25 | 289 ms | 386 ms |
| + worked examples and plan repairs | 39 | 38 | 217 ms | 300 ms |
| Full suite (generated breadth) | 215 | 201 (93.5%) | 219 ms | 338 ms |

Raw output of the 215-case run: [`evals/planner-results-215.txt`](evals/planner-results-215.txt).

## What the first prompt got wrong, and the fix

| Failure | Example | Fix |
|---|---|---|
| Whole command copied as the message | text = "Jaya-kku message pannu naan late-aa varen" | Worked examples; `isWholeCommand` turns a copy into a question |
| Sent instead of asking | "message pannu", "2" | Worked examples; noise → `ask`; a question ends the plan |
| Payment planned as a message or app task | "Amma-kku 500 rupees GPay pannu" | Payment refusal enforced in code, whatever the model planned |
| Contact as "3. Vikram" or a name | — | Parser accepts numbered labels and clear name matches |
| Relative alarm as `set_alarm` with seconds | "10 nimishathula alarm vai" | Parser maps it to `alarm_in` |
| Stray "home" after navigating | — | Dropped unless the user asked for home/back |
| Launcher given as the app for a toggle | — | Launcher and relaunches after a screen-opening step are removed |
| WhatsApp call planned as phone call | "Jaya-kku whatsapp call pannu" | `whatsapp_call` tool; parser converts when "whatsapp" was said |
| Tamil quote marker kept | "saapadu ready nu" | Trailing "nu" stripped |
| "previous song" → next, "2 plus 2" → Calculator, "navigate to X" → Maps taps | — | Handled by instant rules before the planner (no model) |
| Search opened next to an answer | "who wrote thirukkural" | Search dropped when a `say` answers and no search was asked |

## Remaining known misses (after fixes)

- "paatu podu" (play a song) is planned as a YouTube search for "பாட்டு" – acceptable but not ideal.
- Settings toggles depend on the screen agent tapping the switch (Android does not let apps toggle
  Wi-Fi/Bluetooth directly).
