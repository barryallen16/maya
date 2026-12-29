# Maya Ideas Log

Ideas parked for later.
Parking an idea here is not a commitment to build it.

## 1. Spoken onboarding guide (parked 2026-12-28)

- **Idea:** A voice companion for first-run setup that speaks each step, fires that step's own permission prompt or settings page, and listens for "done", "repeat", "photos", or "stop".
- **Tried:** A first version shipped in `8d7abe0` using Android system TTS and speech recognition, so it would work before the user has a Sarvam key.
It failed its first live test on the OnePlus the same day and the tester reported it as unusable.
The code was removed the same day.
- **Why parked:** The suspected causes are the recognizer mishearing Tanglish and Tamil, long TTS instructions the user cannot interrupt, and a fragile listen-restart after each settings page opens.
None of these were confirmed, because the exact failure sequence was never captured.
- **Options when revisited:** Fix the system-speech version after reproducing it properly.
Rebuild it on the Sarvam pipeline, which only works after the key step is done.
Or keep it gated off behind a flag until a supervised test passes.
- **History:** This replaced issue 15 in `ISSUES.md`, which was deleted when the code was removed.

## 2. Quiet-mic nudge (parked 2026-12-28)

- **Idea:** When the mic captures near-silence or a turn ends with empty speech, show a short calm nudge telling the user to move closer or speak again instead of timing out silently.
- **Source:** Spotted while trying Ishaara (`https://ishaara-sarvam.vercel.app/`) during the Sarvam buildathon swap checkpoint, where a quiet mic showed `"Hard to hear. Move the phone closer to them."` instead of an error.
- **Why worth considering:** Prevents the "did Maya freeze?" moment during real-world and first-time tests with minimal code (~10 lines on low RMS or empty STT).
