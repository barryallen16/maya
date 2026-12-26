# Screen agent reliability

The screen agent finishes the tasks no tool covers. These are the failures seen on devices (see
[02](02-device-log-failure-analysis.md)) and how the agent now handles each.

## Already handled

- "tap [4]" parses: brackets are stripped. "tap #view_id" works when the id is unique.
- A leading "#search_edit_text" is removed from typed text.
- Element ids that don't exist are rejected before any confirmation.
- Repeated taps on the same element warn on the second and stop on the third; scroll ping-pong is
  caught.
- Multi-line replies run only the first action, and tap-then-type is merged into a single type.

## Changes (`core/AgentLoop.kt`, with tests)

1. **Loading versus sensitive.**
   - A window with no package right after a launch now waits up to 6 × 350 ms before deciding. It
     still masks if the package never appears, so the check fails closed.
   - A tree with 0–2 nodes waits up to two polls before falling back to vision.
2. **Settling.**
   - Launches, app-chooser picks and searches get 6 polls, and an unchanged screen no longer ends
     the wait early.
   - After a search, 8 or fewer nodes counts as still loading. This is the 6-element YouTube
     header seen in the logs.
3. **Double check before saying "no change".** One more 350 ms capture before telling the model a
   tap did nothing.
4. **Template tokens stripped** (`[/INST]`, `<s>`, `<|…|>`) from every reply line.
5. **WhatsApp header guard.** On a messaging goal in an open chat, taps on the contact name, photo
   or status are rejected, and the model is told to type into the message box.

Six of the seven new tests fail on the base code and pass now. The seventh, a fail-closed masking
check, passes on both. Worst-case cost: about 1.2 s more on slow launches and searches.

## The bigger lever: fewer tasks reach the agent

Most tasks no longer reach the agent at all:
- Instant rules, direct calls, deep links and WhatsApp deep links handle the common tasks.
- The planner hands over only a concrete goal and hint, on the right screen.
- A missing person, text or time becomes a question, not a hand-off.

## Next

- Strict one-action JSON replies.
- Re-finding a target that moved.
- Tapping YouTube's "Did you mean" and picking the main app in choosers automatically.
- Verifying the goal before accepting "done".
- A Voice Access-style "show numbers" fallback (see [04](04-capability-gaps-and-sarvam-updates.md)).
