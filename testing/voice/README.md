# Voice scenarios

These tests run spoken commands through the real recognition path on an emulator:

1. Voice activity detection
2. Sarvam streaming speech-to-text
3. End-of-speech rules
4. Spoken yes/no answers
5. Action

Debug builds have an audio source that plays WAV files into the path the microphone feeds, one file
per listening turn, in real time. Release builds don't include it.

## Run

```
python3 testing/voice/run_voice.py --serial emulator-5554 --push    # push clips, run all scenarios
python3 testing/voice/run_voice.py --serial emulator-5554 --only "timer en"
python3 testing/voice/run_voice.py --list
```

Prepare the emulator with `testing/e2e/bootstrap.py` first. Results go to `testing/voice/runs/`,
which is git-ignored: one log and one raw-log delta per scenario plus a results JSON. Each result
shows the time from the end of speech to the final transcript, the stop and the action.

Every scenario also gets the privacy rules shared with the e2e loop (`testing/e2e/maya_e2e/logcheck.py`):
a user-content field, a request/response dump, a seeded contact name or one of the scenario's
spoken texts in Maya's lines or its `maya_raw.log` delta fails it (`PRIVACY: ...`), as does an action
on Maya's own UI.

## Scenarios

`scenarios.json` lists one audio file per turn. For example,
`["call_jaya_tanglish.wav", "yes_en.wav"]` is a command followed by its spoken "yes". With no
`confirm` set, the next audio turn answers Maya's yes/no question. A turn with no file left hears
silence.

You can also trigger a scenario directly:

```
adb shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent \
  --es audio call_jaya_tanglish.wav,yes_en.wav --ez dryrun true
```

## Clips

`clips/` holds 16 kHz mono PCM16 WAVs, listed in `clips/manifest.json`. The voices are synthetic,
made with Sarvam TTS (`bulbul:v4-flash`). To add one, put its text in `make_clips.py` and run
`SARVAM_API_KEY=... python3 testing/voice/make_clips.py`. Clips that already exist are not
re-synthesized.

`clip_index.py` identifies which clip a realtime session streamed. It is a reference for the
Sarvam mock (`testing/sarvam-mock/`), which replays recorded speech-to-text sessions offline.
