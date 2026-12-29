# Cloned voice for Maya: requirements and issues

Status: partially shipped in commit `8448d99`.
Shipped: encrypted `SecretStore` voice ID storage (R1-R3, R8, R16), Settings UI copy and controls (R4-R5, R20-R21), `/voices/clone/stream` plus REST fallback (R6-R7, R9, R19), automatic Bulbul fallback (R12-R13), and `clone_v2|$speaker` cache key isolation (R15/I10).
Still open: unsupported-language guard (R11), 1,000-character chunking (R14/I5), clone pace control (I4/Q6), save-time key validation (Q4), and deleting old `maya_cue_*` WAVs when the voice ID changes (Q9).
Date: 2026-12-28 (status updated 2026-12-30).
Target completion context: Sarvam year-end hackathon ends 2026-12-30.

## What we are trying to do

Maya speaks replies using Bulbul voices.
Each reply language has one fixed Bulbul speaker in code.
Tamil uses the male voice `gokul_ta_narration` because Bulbul v4-flash has no natural female Tamil voice character.
The team wants an optional cloned voice so a user can hear Maya in a real person's voice, for example a female family member's voice for Tamil.

Sarvam Instant Voice Cloning was verified to work for this.
A voice is created once from a short reference recording.
After that, text plus the returned voice ID produces speech in that cloned voice.

## Product decisions already made

Nothing account-specific ships inside the app.
No API key is baked into the app.
No fixed voice ID is baked into the app.
Each user brings their own Sarvam API key, which Maya already requires today.
Each user creates their own cloned voice on their own Sarvam account.
Each user pastes the resulting voice ID into Maya's settings.
The user's key and voice ID then come from the same account by construction.

The app must tell the user that cloning requires the permission of the person whose voice it is.
The app must explain, in the settings area where the voice ID goes, how to create a voice on their own Sarvam account.
If the user pastes no voice ID, Maya keeps using the current Bulbul voices exactly as today.
The cloned voice is an optional extra, never a requirement.

Our own key and test voices are for local testing and development only.
They must not be hardcoded into shipped code, release notes, or demo material.

## Requirements

R1. The user can enter a cloned voice ID in Maya's settings.
R2. The entered voice ID is stored on the device with the same protection Maya gives the Sarvam API key today.
R3. The voice ID is never shown in full after entry, following the masked status pattern Maya uses for the API key.
R4. The settings area explains the consent rule in plain language.
R5. The settings area gives short instructions for creating a cloned voice on the user's own Sarvam account and finding the voice ID to paste.
R6. When a voice ID is saved and the user's own API key is present, Maya speaks through the cloned voice instead of the Bulbul speaker for that reply.
R7. When no voice ID is saved, or the field is cleared, Maya speaks with the current Bulbul voices exactly as today.
R8. The user can clear a saved voice ID and return to the default voices.
R9. Every request to the cloning service sends an explicit language code taken from the current reply language.
R10. Language codes are translated per endpoint where Sarvam requires it.
R11. If a reply language is not supported by cloning, Maya uses the Bulbul voice for that language.
R12. If a cloning request fails for any reason, Maya still speaks the same reply through Bulbul in the same turn.
R13. A cloning failure must never leave the user in silence.
R14. Long spoken output must not be lost or cut off because of cloning text limits.
R15. Cached fixed phrases must never play audio recorded in the other voice mode.
R16. The voice ID never appears in logs, logcat, the status pill, transcripts, or any exported file.
R17. Test and development voice IDs and keys exist only in local test setup, never in shipped code.
R18. Tanglish and other Latin-script Indian language text must be speakable correctly when the language code is explicit.
R19. First audio for a cloned reply should arrive by streaming, comparable to today's Bulbul streaming, and the delay should be measured.
R20. The consent and setup explanation must be understandable by a first-time, non-technical user.
R21. Turning the cloned voice off and on again must not require restarting the app or re-entering the key.
R22. All existing privacy log rules keep passing with the new feature present.

## Issues found

I1. Account mismatch on voice IDs.
A voice ID only works with the API key of the Sarvam subscription that created it.
Sarvam returns HTTP 400 with the message "Voice not accessible for this subscription" for a mismatched key.
This was reproduced on 2026-12-28.
The repo `.env` key belongs to one subscription.
The hackathon-registered account owns a different voice ID created from the same sample.
The `.env` key cannot use that voice ID.
The product model above avoids this for end users, because each user supplies a matching key and voice ID pair.
Local testing must always use a key and voice ID from the same subscription.

I2. Shell text mangling in local tests.
Passing Tamil text as a shell command argument on Windows corrupted the text.
The clone then spoke a short meaningless line.
Sending the text from a UTF-8 file fixed it.
Any local test scripts must pass non-ASCII text by file or a UTF-8 safe method.

I3. Audio format differs from Bulbul streaming.
Bulbul streaming in Maya is raw linear16 at 24 kHz.
The clone stream returned a WAV container at 22050 Hz, mono, 16-bit PCM.
Maya's `PcmStreamAssembler` in `voice/StreamingTts.kt` already skips RIFF headers and reads the sample rate from the header, and `openTrack` opens the track at the detected rate.
Other playback paths, such as cached phrase files and tone playback in `voice/AudioIO.kt`, assume 24 kHz.
Those paths have not been checked against 22050 Hz audio yet.

I4. Pace control is unclear.
Maya's Bulbul payload includes a pace value.
The cloning documentation used so far does not state an equivalent pace field.
Whether cloned speech can be sped up or slowed down at the same range is unverified.

I5. Text length limit.
The cloning API accepts at most 1000 characters of text per request.
Maya speaks some long output, such as message readouts and screen summaries.
How that output behaves under the limit is undecided.

I6. Language detection inside cloning is unsafe for Tanglish.
Sarvam documents that omitted language codes are detected from the text.
Romanized Indic text can be detected wrongly or rejected.
Explicit language codes avoided the problem in testing.
Requirement R9 exists because of this issue.

I7. Consent and licensing.
Sarvam's guide states that a voice may only be cloned with the right to use it.
Commercial licensing terms apply.
The person whose voice is cloned must have given permission.
Permission for the sample already used locally was confirmed by the team on 2026-12-28.

I8. Beta status.
The Instant Voice Cloning notebook describes the feature as being in beta.
Quality and limits may change.
Output quality depends heavily on the reference recording.

I9. Reference recordings degrade easily.
Sarvam recommends 10 to 15 seconds of clean single-speaker audio.
Music, noise, overlapping voices, and heavy-handed noise removal all degrade the clone.
Aggressive cleanup tools were deliberately not used on the test sample for this reason.

I10. Cache collision risk.
Maya caches fixed phrase audio on disk, keyed by a hash that includes the speaker name.
A cloned voice mode must not reuse Bulbul recordings, and Bulbul mode must not reuse cloned recordings.
No such separation exists today because the clone mode does not exist yet.

I11. Which languages use the clone.
Cloning supports synthesis in 12 Indian languages.
Maya replies in 11 Indian languages plus English.
Whether one saved voice ID should serve every reply language, or only some, is open. See open questions.

I12. Fixed cues are undecided.
Maya speaks fixed cues such as the wake cue and confirmation prompts.
Whether those cues use the cloned voice or keep the Bulbul voice is open. See open questions.

## Open questions

Q1. Should one saved voice ID be used for every reply language, or only for selected languages such as Tamil and English?
Q2. Should fixed cues, such as the wake cue and yes-or-no prompts, use the cloned voice?
Q3. What should Maya do when the saved voice ID belongs to a different subscription than the saved key?
Q4. Should Maya test a saved voice ID when it is entered, and tell the user immediately if Sarvam rejects it?
Q5. What text length handling is acceptable for long readouts under the 1000 character cloning limit?
Q6. Is a pace or speed control needed for cloned speech to match today's Bulbul pace behavior?
Q7. Does the cloned stream meet the first-audio latency Maya users expect, measured on a real phone?
Q8. Should more than one cloned voice be storable, or is one voice ID enough?
Q9. What happens to cached cloned audio when the user changes or clears the voice ID?
Q10. Does the hackathon judge account need its own key and voice ID pair for the demo, separate from any end-user flow?

## Verified Sarvam API facts

Facts below were verified against live calls on 2026-12-28 unless a documentation source is named.

Create a voice.
`POST https://api.sarvam.ai/voices/create` with multipart fields `file`, `name`, and `language`.
`language` is the BCP-47 language of the reference clip.
A successful response is HTTP 201 with a body shaped like `{"status":"success","data":{"voice_id":"svc-...","status":"saved","reference_text":"...","background_noise_removed":true}}`.
The header used by Maya for other Sarvam calls is `API-SUBSCRIPTION-KEY`.

Speak with a cloned voice, streaming.
`POST https://api.sarvam.ai/voices/clone/stream` with multipart fields `voice_id`, `text`, and `language_code`.
The response is a binary audio stream.
In testing the stream was WAV, 22050 Hz, mono, 16-bit PCM.
Audio starts arriving before the full response completes.

Speak with a cloned voice, one shot.
`POST /voices/clone` exists and requires `text`.
Sending only a file to that endpoint returns HTTP 400 with "text: Field required".

Supported synthesis languages.
Assamese `as-IN`, Bengali `bn-IN`, English `en-IN`, Gujarati `gu-IN`, Hindi `hi-IN`, Kannada `kn-IN`, Malayalam `ml-IN`, Marathi `mr-IN`, Odia `od-IN`, Punjabi `pa-IN`, Tamil `ta-IN`, Telugu `te-IN`.
Urdu is not supported and returns HTTP 400.

Cross-lingual synthesis works.
A Tamil reference voice spoke English correctly in testing with `language_code=en-IN`.
The reference clip language does not need to match the synthesis language.

Text limit.
The `text` field accepts at most 1000 characters on the REST and HTTP stream paths, per Sarvam documentation.

Reference audio guidance from Sarvam documentation.
WAV is the recommended format.
16,000 to 24,000 Hz mono 16-bit PCM matches the recommendation.
10 to 15 seconds is recommended, with a 5 second minimum.
Uploads over 50 MB are rejected.
Leading silence is trimmed by the API.
Only the first 60 seconds are used, so the best speech should come first.
The API adjusts usable recording levels automatically.
Failed create-time quality checks return HTTP 422.
One-shot reference audio on generate calls is limited to 15 seconds and 10 MB.
A saved voice avoids re-uploading audio on every request.

Server-side noise handling.
The successful create response for our test sample reported `background_noise_removed: true`.
Heavy local denoising before upload is therefore unnecessary for at least light noise.

Documentation sources.
Voice cloning supported languages: https://docs.sarvam.ai/api/api-guides-tutorials/voice-cloning/supported-languages
Reference audio preparation: https://docs.sarvam.ai/api/api-guides-tutorials/voice-cloning/how-to/prepare-reference-audio
HTTP streaming: https://docs.sarvam.ai/api/api-guides-tutorials/voice-cloning/how-to/http-streaming
Cookbook notebook: https://github.com/sarvamai/sarvam-ai-cookbook/blob/main/getting-started/voice-cloning/Instant_Voice_Cloning.ipynb

## Verified test results

Reference sample.
A 25.43 second WhatsApp voice note, Opus 48 kHz mono.
Speech was present throughout with healthy levels.
The segment from 0.45 seconds to 15.45 seconds was converted to 16 kHz mono WAV with only an 80 Hz high-pass filter.
Saaras transcribed that segment as coherent Tamil and reported `ta-IN`.
Sarvam accepted the segment and removed background noise on its side.

Tamil synthesis test.
The clone spoke the Tamil sentence "வணக்கம். நான் மாயா. உங்களுக்கு எப்படி உதவ முடியும்?" with `language_code=ta-IN`.
Saaras transcribed the result back as the same sentence with `ta-IN`.
Output duration was 2.79 seconds.

English synthesis test.
The same clone spoke "Hello, I am Maya. How can I help you?" with `language_code=en-IN`.
Saaras transcribed the result back word for word with `en-IN`.
Output duration was 2.33 seconds.

Tanglish synthesis test.
The clone spoke "Vanakkam. Naan Maya. Ungalukku eppadi udhava mudiyum?" with explicit `language_code=ta-IN`.
Saaras in codemix mode heard the same sentence in Tamil script with `ta-IN`.
Output duration was 3.13 seconds.

Failed first Tamil test.
The first Tamil attempt produced meaningless audio.
The cause was shell argument encoding on Windows, not the clone.
The corrected file-based test passed.
See issue I2.

Account mismatch test.
The hackathon account's voice ID returned HTTP 400, "Voice not accessible for this subscription", when called with the repo `.env` key.
See issue I1.

Local test artifacts.
Cleaned reference slice: `Downloads/maya-voice-sample-clean.wav`.
Cloned Tamil test audio: `Downloads/maya-clone-test-tamil.wav`.
Cloned Tanglish test audio: `Downloads/maya-clone-test-tanglish.wav`.
Working files from the session were kept under the machine temp directory in a `clone-work` folder.
Those paths are local to the development machine and are not part of the repo.

Local test voice IDs, for local testing only.
A test voice exists under the repo `.env` subscription and speaks correctly, as shown in the tests above.
A second voice ID exists under the hackathon-registered subscription, created from the same sample.
The second voice ID cannot be used with the `.env` key.
Neither ID may be hardcoded into shipped code.
The full IDs are in the team chat history for 2026-12-28 and were deliberately not repeated in release material.

## Current app facts relevant to this work

API key storage.
`SecretStore.kt` stores the Sarvam API key encrypted in `maya_prefs` under an encoded key, with a legacy plain-text fallback.
`MayaService.readApiKey()` reads it.
The key constant is `MainActivity.KEY_API`.

Settings screen.
The setup and settings UI lives in `MainActivity.kt`.
API key status and entry are around the setup card near line 539.
Toggle rows for wake word, fast chime, and mascot border are near lines 581 to 641.
The reply language picker is near lines 645 to 657.
New settings rows should follow these existing patterns and the tokens in `ui/MayaTokens.kt` and `DESIGN.md`.

Reply languages and speakers.
`ReplyLanguage` carries a Bulbul `speaker` per language.
Tamil and Tanglish use `gokul_ta_narration`.
Spoken replies are rendered through `Phrases` and `renderLine` in `MayaSpeech.kt`, with Mayura translation for languages without hand-written phrases.

Speech paths.
Streaming speech goes through `voice/StreamingTts.kt`, which posts JSON to the Bulbul stream endpoint with `speaker`, `language_code`, and `pace`.
REST speech goes through `SarvamClient.synthesize` in `sarvam/SarvamClient.kt`, also with a speaker.
Fixed phrase audio is cached in WAV files under the app cache directory.
The cache file name hashes the text, pace, language code, and speaker, in `MayaSpeech.phraseCacheFile`.

Streaming playback.
`PcmStreamAssembler` strips RIFF/WAV headers from streams and records the header sample rate.
`StreamingTts` opens the `AudioTrack` at the detected rate, which defaults to 24,000 Hz for raw streams.
This matters because clone streams arrive as 22050 Hz WAV.

Logging rules.
Logs must carry metadata only.
`testing/e2e/maya_e2e/logcheck.py` enforces the privacy rules in device suites, and `testing/README.md` documents them.
A voice ID must be treated with the same care as the API key under these rules.
The app has backup disabled in the manifest.

Testing infrastructure.
Unit tests live in `app/src/test` and run with `./gradlew testDebugUnitTest`.
Device suites live under `testing/` and `tools/device-tests/`.
The device runner never trusts Maya's own "done" and checks phone state directly.

## Hackathon scoring context

Voice cloning counts under the Content Studio product in the Sarvam year-end hackathon.
Each product beyond the first three adds 5 leaderboard points.
The leaderboard is 10 percent of the final score.
Judges carry the rest on whether it works, Sarvam depth, usefulness, originality, and polish.
A cloned voice that a user sets up themselves with consent fits the depth and usefulness criteria.
A hardcoded demo voice would not fit the product decisions in this file.

## Related documents

`VISION.md` states the Sarvam-only scope and the resist list.
`REQUIREMENTS.md` section 2 item 5 tracks the female Tamil voice problem.
`README.md` lists the spoken language and voice status.
`DESIGN.md` sets the design tokens for any new settings UI.
`audit/ISSUES.md` records live device findings.
`audit/FINDINGS.md` records the end-to-end audit findings, including language handling issues L1.
