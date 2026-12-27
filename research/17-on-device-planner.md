# On-device planner: can a small local model replace the cloud call?

**Answer: no, not today.** The best small model was right on 59% of commands, against 89.7% for the
cloud planner scored the same way. On the phone it would be slower too: an estimated 1.4–1.7 s per
command, against about 0.23 s for the cloud.

## Setup

- **Runtime:** llama.cpp. One model was loaded at a time; the largest file was 1.8 GB.
- **Models:** 4-bit GGUF builds from the official Hugging Face releases, each checked against its
  published hash:
  - Qwen2.5-1.5B-Instruct
  - Qwen2.5-0.5B-Instruct
  - xLAM-2-1B-fc-r
  - Gemma 3 1B
  - Qwen2.5-3B, at 3-bit (Q3_K_M)
- **Prompt and output:**
  - A short prompt held the same tool catalogue.
  - The fixed part of the prompt was cached, so each command added only about 14 tokens.
  - Output was constrained by a JSON-schema grammar.
- **Scoring:** the same checks and parse rules as the cloud evaluation, on all 340 cases of
  [11](11-planner-stress-test.md).

## Results (340 cases)

| Model | Correct |
|---|---|
| Cloud planner (`sarvam-105b-conversations`) | **89.7%** |
| Qwen2.5-1.5B | 59.1% |
| Qwen2.5-3B (Q3) | 53.2% |
| xLAM-2 1B | 52.1% |
| Qwen2.5-0.5B | 40.9% |
| Gemma 3 1B | 26.5% |

- The weakest categories were alarms with Tamil number words (5 of 30 for Qwen 1.5B), general
  questions (1 of 15) and calls (11 of 25).
- With the grammar, 99–100% of outputs were valid JSON. Without it, xLAM produced invalid JSON 28%
  of the time.
- Letting the model name contacts and apps, and mapping the names in code, raised accuracy: Qwen
  1.5B went from 52.6% to 59.1%, and Qwen 0.5B from 25% to 41%.

## Latency

- **Mac, Qwen 1.5B:**
  - Metal: about 0.33 s median and 0.65 s p90.
  - CPU: about 0.97 s median.
- **Phone estimate (POCO F6):**
  - Basis: published Snapdragon 8 Gen 3 llama.cpp figures for a 1.5B Q4 model (123 tokens/s to
    read the prompt, 28.7 tokens/s to generate), scaled for the 8s Gen 3.
  - Qwen 1.5B on the CPU: about 1.4–1.7 s median and 2.8–3.4 s p90.
  - The prompt cache would have to be saved to disk; without it, the first command takes about
    18 s.
  - Gemma on the GPU: about 0.7 s, but it is the least accurate model.
- **Emulator:** the emulator runs on Apple cores, so its numbers (0.75–1.3 s after warm-up) are
  faster than the phone would be.

## Hybrid designs considered

| Design | Verdict |
|---|---|
| Race local against cloud, take the first valid plan | Rejected. The cloud's p99 is 0.44 s with 0 failures in 340 calls, so the local model never wins, and it costs about 1.5 s of CPU and 1.2 GB per command. |
| Local only when the cloud is unreachable | Low value. Speech-to-text and TTS are cloud services too, so a full outage leaves no transcript to plan from. |
| Local only for trusted tools | Only `open_app` is precise enough (88%), and it is now an instant rule with no model at all. |

## Licences

xLAM-2 is non-commercial and Qwen2.5-3B is research-only, so neither could ship.

## Revisit when

All of these hold:

- speech recognition also runs on the device;
- a 1–1.5B model with a permissive licence has been fine-tuned on the cloud planner's replies;
- the name-based schema is in place, with a saved prompt cache;
- an allow-list of tools, based on measured precision, is defined.
