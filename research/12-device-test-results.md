# Device test results (POCO F6, Android 16)

Runner: [`tools/device-tests`](../tools/device-tests). Every scenario runs in dry run: calls and
sends are only logged. Each one is checked against Maya's `[verify]` records and against the
phone's real state (foreground app, volume, media playback). Safety invariants are checked on
every run.

| Run | Passed | False successes | Safety violations |
|---|---|---|---|
| First full run | 28/33 | 3 | 0 |
| After fixes (full run, then the failing scenarios again) | 32/33 | 0 | 0 |

The first run surfaced several problems, each fixed with a unit test:
- **Reused text.** A message reused the previous command's text. Message text must now come from
  what was just said.
- **Missing apps.** The planner's app list was cut alphabetically, which dropped WhatsApp and
  YouTube. Named and everyday apps now come first, and every installed app counts as valid.
- **Stray screen tasks.** A plain "open X" got an extra screen task, which jumped to another app.
  These tasks are dropped, and the guess-an-app pre-open is skipped when the planner has already
  prepared the screen.
- **A word taken for a name.** "Appadiye" ("like that") matched the contact "Appa". Everyday
  Tanglish words are no longer name candidates.
- **"Done" without playing.** Maya reported done on a play request when nothing played. Playback
  is now checked before "done" is reported.

Still open: playing the first YouTube result through the screen agent is unreliable (1 of 2 runs
ended stuck). It is now reported honestly instead of as done.
