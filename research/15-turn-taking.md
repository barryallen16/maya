# Turn-taking: acting sooner after the user stops speaking

**Question:** how much of the wait after the last word can be removed without cutting the user off
mid-command?

## Method

- **Clips:** 44 streamed in real time to Sarvam realtime STT, with the same settings as Maya
  (codemix, fast, keyterms, 128 ms chunks):
  - 31 commands;
  - one clip with a 1 s pause;
  - 12 clips with one mid-command gap stretched to 0.7–1.2 s, to imitate a hesitating speaker.
- **Replay:** Maya's local stop rule and Silero VAD were ported and replayed on the recorded
  server events.
- **Requests used:** 46 (21 realtime sessions, 22 planner calls, 3 translate calls).

Times below run from the last speech sound until the plan is ready. Voices are synthetic.

## Baseline

| Server `silence_duration_ms` | Final transcript (median / p90) | Maya acts (median / p90) | Speaker cut off |
|---|---|---|---|
| 1000 (current) | 1.22 / 1.29 s | 1.63 / 1.69 s | 2 of 13 pauses |
| 700 | 0.89 / 0.94 s | 1.35 / 1.42 s | 5 of 13 |
| 500 | 0.72 / 0.77 s | 1.17 / 1.24 s | 5 of 13 |

- **The longer wait for unfinished sentences never fired at 1000 ms.** The local 1.0 s silence
  stop beat the server's final transcript, so "Jaya-kku message pannu … (pause) …" was cut. This
  is fixed by checking partial transcripts too (`MayaService`, `silenceStopProvider`).
- **Lowering the server silence alone is unsafe.** It cut off more speakers at 700 and 500 ms.
- **Sarvam can finalise on demand.** With `endpointing=manual`, sending `speech_end` returns the
  final transcript in 133 ms (median; p90 170 ms; 57 samples).

## Speculative planning on partial transcripts: rejected

Partial transcripts are plain transcription in whatever language the session locked onto. For
example, the partial "There are message panna…" became the final "Jaya-க்கு message பண்ணு…".

- With a partial stable for 300 ms, the last partial matched the final transcript in only 3 of
  31 commands, and 123 of 126 speculative planner calls would have been wasted.
- Of 8 partial/final pairs run through the real planner, 3 plans matched, 3 had different message
  text, and 2 chose the wrong action.

## End-of-turn detectors

Tested on 368 full commands and 1,417 word-by-word truncations, cross-validated by command:

| Detector | Full commands called complete | Truncations called complete (cut-off risk) |
|---|---|---|
| `looksUnfinished` (rule) | 100% | 84% |
| LiveKit multilingual (default) | 95% | 84% |
| Tiny classifier, trained here (214 KB, threshold 0.79) | 65% | 5% |

On real STT output, 300 ms into the silence, using a forced final transcript:

| Detector | Command endings called complete | Mid-command pauses called complete |
|---|---|---|
| `looksUnfinished` | 44/44 | 5/13 |
| Tiny classifier (≥ 0.5) and not `looksUnfinished` | 36/44 | **0/13** |

The audio model (Pipecat Smart Turn v3.2) called 10 of 13 mid-command pauses complete, and its
training data has no Tamil. It is not used.

## Recommended policy (replayed on the recorded data)

1. Use `endpointing=manual`. After 300 ms of silence, send `speech_end` and classify the joined
   final transcript.
2. Act on the classification:
   - **Complete** (classifier ≥ 0.5 and not `looksUnfinished`): start planning now, and stop the
     microphone after 0.6 s of silence.
   - **Unfinished** (`looksUnfinished`, or classifier < 0.05): wait 2.2 s.
   - **Anything else:** wait 1.0 s, as today.
3. If speech resumes, cancel the early plan and keep joining sentences. Confirmation still comes
   after the final transcript.

| Policy | Acts (median / p90) | Speaker cut off | Wasted planner calls |
|---|---|---|---|
| Current | 1.63 / 1.69 s | 2 of 13 | 0 |
| **Recommended** | **0.94 / 1.35 s** | **0 of 13** | **0** |

The second delay is translation. Every Tamil-script command waits 1.18–1.30 s for a translate call
before planning, and the translation is poor ("VJ Siddhu Vlogs Empower Your Reading…"). Running it
in parallel with the planner, or dropping it, saves up to 1.2 s more.

**Caveats:**
- Zero cut-offs in 13 pauses still allows a true rate of up to about 23%, so the 0.6 s safety wait
  stays.
- The voices are synthetic.
- Mobile networks will add 50–150 ms to the forced final transcript.
