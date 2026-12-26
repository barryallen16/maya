# Speech recognition benchmark (Sarvam saaras:v4)

**Question:** which STT settings best capture this user's commands: Tanglish, Tamil, English and
Hinglish, with contact names, app names, times and message bodies?

**Method:** round trip through synthetic speech.
- 31 clips (28 commands, 3 of them in both voices) were synthesized with `bulbul:v4-flash`, using
  two Tamil voices (`arun_ta_customer`, `nila_ta_customer`), at 16 kHz mono PCM16.
- Each clip was transcribed by REST `/speech-to-text` across mode × `language_code` × keyterms:
  268 requests, sequential, no rate-limit errors.
- Each transcript was scored for:
  - exact name spelling (as in the keyterm list);
  - whether the name was found at all;
  - numbers written as digits;
  - message-body words kept;
  - the user's own words kept (not translated);
  - output in the expected script.
- The realtime WebSocket was tested in 7 sessions, streaming 100 ms chunks in real time.

Full table: [`evals/stt-benchmark-results.md`](evals/stt-benchmark-results.md).

| Mode / language / keyterms | Name spelled exactly | Numbers as digits | Own words kept | Wrong script |
|---|---|---|---|---|
| translit / auto / on | 84% | 0% | 100% | 0 |
| **codemix / auto / on** | **88%** | **100%** | **100%** | **0** |
| codemix / auto / off | 70% | 75% | 100% | 0 |
| codemix / ta-IN / on | 95% | 100% | 96% | 2 (Hindi rendered as Tamil) |
| transcribe / auto / on (8 clips) | 0% | 50% | 100% | 0 |
| translate / auto / on (8 clips) | 91% | 100% | **0%** | 0 |

## Findings

- **codemix with keyterms** spelled "VJ Siddhu Vlogs" exactly in every clip. translit gave
  "VJ Sidhu" or "Vijay Sidhu" with or without keyterms. On real devices this name had been misheard
  in all 9 attempts.
- **Names under translit:**
  - they get re-spelled ("Aniruthukku");
  - they get glued to Tamil endings ("Jayakku", "Swiggyila").
  - codemix keeps the Latin name and hyphenates the ending ("Jaya-க்கு").
- **Numbers under translit:** they come back as words ("six thirty a m", "ainooru roopai"), which
  breaks alarm and timer rules. codemix gives "6:30 AM" and "₹500".
- **Forcing `ta-IN` breaks Hindi** commands, so `auto` is used.
- **translate changes meaning** ("Tell Amma that you don't want food"). It must never be used for
  commands or for confirmations.
- **Pauses:** at `silence_duration_ms=700`, a one-second pause inside a sentence split it into two
  finals. At 1000 ms it stayed one, ending about 1.2 s after the last word.

## Decision (applied)

- `codemix`, `language_code=auto`, keyterms always on (max 50, each item one exact display name),
  `silence_duration_ms=1000`.
- Every final sentence is joined.
- The call grammar accepts Tamil-script endings and verbs ("Jaya-க்கு call பண்ணு").

**Caveat:** these are clean synthetic voices, not the user. Confirm the result with recordings of
real use.
