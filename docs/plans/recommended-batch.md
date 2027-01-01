# Recommended Batch Fix Plan (`I-029`, `I-030`, `I-031`, `I-020`, `I-032`, `I-033`, `I-051`)

I picked these 7 bugs first because they are the ones that break trust fastest: a confused `"Huh?"` approved a WhatsApp send, an STT keyterm dump triggered false payment refusals, a confirmation sounded like sending ₹1000, a skipped step claimed the message was sent, a failure spoke twice, screen summaries came out in literary Tamil, and raw logs leaked a tester's Gmail address.

Repo baseline: `8da6847` (analysis started from `87fbbd7f2a491c7f4823c1a3dd533e2dc2edf4ad`).
Every file path and line number below was checked against current disk source.
Follow the bug-fix loop in order: reproduce with a failing unit test first, apply the smallest root-cause change, validate with `tools/lint/run_lint.py` + `no-mistakes` (already configured as a git remote), then replay the real `.wav` clips on a plugged-in phone before marking any item `[x]` in [docs/ISSUES.md](../ISSUES.md).

## Scope and order

Fix them in 3 small commits so each blast radius stays obvious and reversible:

1. Safety + privacy guards (`I-029`, `I-030`, `I-051`).
2. Truthful planner + WhatsApp confirmation/failure UX (`I-020`, `I-031`, `I-032`).
3. Spoken summary register (`I-033`).

I am keeping `I-026` (dictated call digits + wrong-chat `Done` guard), `I-034` (`"Post"` address false-positive), `I-036` (English stop-word contact matches), `I-037` (timer cancel-and-replace), `I-038` (group header misfire), `I-039` (Tamil indirect message), and `I-042` (handle/NFKC TTS sanitizer) out of this batch so we ship the highest-risk safety and UX fixes cleanly first.

## Per-issue implementation spec

### 1. `I-029` - Confused `"Han?"` parsed as `ALLOW` (CRITICAL safety)

**Evidence:** `23128PC33I_94198452`, `2027-01-01 22:39:59`, `20270101_223959_525_yesno.wav`.
The user asked `"ஹன்?"` (`"Huh?"`), STT returned `"Han?"`, and `SafetyGate.kt` parsed `ALLOW`.
Only a 7-second WhatsApp timeout prevented sending the message.

**Where:** `app/src/main/java/app/maya/agent/core/SafetyGate.kt:375,391-397,454-460`.
`ALLOW_WORDS` includes bare `"han"`, and `tokenize(raw)` strips `"?"`, turning an uncertain question into an approval.

**Reproduction test (write first):**
Add cases to `SafetyGateTest` (or `VoiceConfirmTest` if that is where `VoiceConfirm.parse` is tested):
- `"Han?"` -> `VoiceReply.UNKNOWN` (and `ConfirmOutcome.Deny` in `parseConfirm`).
- `"ஹன்?"` -> `VoiceReply.UNKNOWN`.
- `"ok?"` and `"yes?"` -> `VoiceReply.UNKNOWN`.
- `"no?"` -> `VoiceReply.DENY` (negation still fails safe).
- `"haan"`, `"yes"`, `"ஆமா"`, `"சரி"`, `"anuppu"` -> `VoiceReply.ALLOW`.

**Implementation (smallest fix):**
1. Remove bare `"han"` from `ALLOW_WORDS` at `SafetyGate.kt:375` (keep `"haan"`).
2. In `VoiceConfirm.parse(raw)` at `SafetyGate.kt:391-397`:
   - Keep `DENY_WORDS` check first so `"no?"` still returns `VoiceReply.DENY`.
   - Before checking `ALLOW_WORDS`, return `VoiceReply.UNKNOWN` when `raw.trim().endsWith("?") && tokens.size == 1`.

**Tradeoff:** Dropping bare `"han"` could turn a rare whispered Hindi `"han"` into a retry prompt (`UNKNOWN`).
That is the right side of the error boundary for irreversible sends and calls.

### 2. `I-030` - STT keyterm dump triggers false payment refusal (CRITICAL)

**Evidence:** `HD1901_04cdd0e1`, `2027-01-01 07:12:22` (`20270101_071222_222_cmd.wav`) and `09:52:44` (`20270101_095244_351_cmd.wav`).
Actual speech was a timer command and a phone call.
Sarvam `saaras:v4` dumped the 50-term keyterm list (containing `GPay`) into the transcript, which hit `Planner.isPaymentRequest` (`MayaService.kt:694-699`) and spoke `"மன்னிக்கவும், payment Maya பண்ணாது."`.

**Where:**
- `app/src/main/java/app/maya/agent/service/MayaSpeech.kt:219-259` (`mergeSttKeyterms`, `buildDynamicSttKeyterms`).
- `app/src/main/java/app/maya/agent/service/MayaSpeech.kt:420-470` (post-STT transcript handling before handing off to `runTask`).
- `app/src/main/java/app/maya/agent/service/MayaService.kt:694-699` (`isPaymentRequest` guard).
- `app/src/main/java/app/maya/agent/core/SensitiveApps.kt` (reuse existing sensitive-app classification instead of inventing a new payment list).

**Reproduction test (write first):**
1. Add unit tests for `mergeSttKeyterms` confirming sensitive/payment labels (`GPay`, `PhonePe`, `Paytm`) are excluded even when passed in `installedApps`.
2. Add unit tests for a small pure helper `looksLikeKeytermDump(transcript: String, keyterms: List<String>): Boolean`:
   - Redacted comma-separated dump of 6+ keyterms ending with `GPay, Google, Cloud Service, Theme Store.` -> `true`.
   - `"pay 500 on GPay"` -> `false` (must still reach `isPaymentRequest` and be refused).
   - `"open Chrome and Maps"` -> `false`.
   - `"3 minute timer stop pannitu 15 minute timer vai"` -> `false`.

**Implementation (smallest fix):**
1. Filter `readLauncherAppLabels()` through sensitive-app exclusion before calling `mergeSttKeyterms` in `MayaSpeech.kt:254-258` (check `SensitiveApps` by package name in `readLauncherAppLabels()`, so we reuse the existing list with zero new app-name regexes).
   If `cachedLauncherLabels` is shared, keep the sensitive-app filter inside `readLauncherAppLabels()` or check whether any caller expects GPay in `readLauncherAppLabels()`.
2. Add `internal fun looksLikeKeytermDump(transcript: String, keyterms: List<String>): Boolean`:
   - Split on `,` and trim trailing punctuation.
   - Return `true` only when there are at least 4 non-blank segments and at least 60% match `keyterms` (case-insensitive).
3. In `MayaSpeech.kt`, right after STT produces `transcript` (before `runTask`), if `looksLikeKeytermDump(transcript, sttKeyterms)` is `true`, log `[stt] rejected reason=keyterm_dump` and speak `"புரியல, திரும்ப சொல்லுங்க."` (`cacheKey = "no_hear"`) instead of routing into `MayaService.runTurn`.

**Tradeoff:** Filtering payment apps from keyterms does not hurt payment commands because Maya refuses payments anyway.
The 4-segment / 60% threshold leaves short multi-app requests untouched while catching verbatim list dumps.

### 3. `I-051` - Email address leaked in Google Tasks raw log dumps (PRIVACY)

**Evidence:** `HD1901_04cdd0e1`, Google Tasks `#selected_account_disc` nodes written into `maya_raw.log` via `[llm_req]`.

**Where:** `app/src/main/java/app/maya/agent/service/RawLog.kt:388-409` (`RawLog.log`).
Putting redaction at `RawLog.log` (single shared seam) covers `llm_req`, `vision_req`, `plan_req`, `turn_in`, and every future log line without touching live Gmail compose semantics inside `ScreenTree.kt`.

**Reproduction test (write first):**
Add a unit test in `app/src/test/java/app/maya/agent/service/` for `redactLogPii(detail: String)`:
- `"Account user@example.com selected"` -> `"Account [email] selected"`.
- `"no email here"` -> unchanged.
- Confirm `tools/lint/run_lint.py` passes (`PRIV-6`).

**Implementation (smallest fix):**
1. Add a compiled regex in `RawLog.kt`:
   `private val EMAIL_REGEX = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")`
2. Add `internal fun redactLogPii(text: String): String = EMAIL_REGEX.replace(text, "[email]")`.
3. Call `redactLogPii(detail)` inside `RawLog.log` before splitting into logcat chunks and writing to disk.

**Why here instead of `ScreenTree.kt`:** If a user asks Maya to draft a Gmail message to an address visible on screen, `ScreenTree` must keep the real address for the model.
Redacting in `RawLog.log` strips emails from uploaded logs and logcat without breaking email tasks.

### 4. `I-020` - Planner speaks optimistic `say` when a step was dropped or pending (HIGH)

**Evidence:** `23128PC33I_94198452`, `2027-01-01 22:29:38` (`20270101_222942_530_clone.wav`) and `HD1901_04cdd0e1`, `2027-01-01 05:08:30`.
`plan_res` had `open_app("com.whatsapp")` plus `whatsapp_message(contact="ask")`.
`Planner.kt:1037-1040` returned `null` for `whatsapp_message`, kept `open_app`, and `MayaPlannerRunner.kt:573-574` spoke `"சரி, message அனுப்பிட்டேன்."` with nothing sent.

**Where:** `app/src/main/java/app/maya/agent/core/Planner.kt:267-299,686-703,917-923` and `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt:573-574`.
Commit `31713dc` already guarded `open_app("com.whatsapp")` + missing contact, yet `PREMATURE_PAST_SAY` at `Planner.kt:686-694` still runs only for `hasPendingUiTask`.
Any other dropped step or pending `WhatsAppMessage`, `ReplyMessage`, `Call`, `WhatsAppCall`, `AppLink`, or `WebSearch` leaves `say` intact.

**Reproduction test (write first):**
Add tests in `PlannerTest.kt`:
1. `{"say":"சரி, message அனுப்பிட்டேன்.","steps":[{"tool":"open_app","app":"com.android.settings"},{"tool":"whatsapp_message","contact":"ask","text":"hi"}]}` with `contactsPermissionGranted = true` -> `plan.say` must be `""`.
2. `{"say":"சரி, play பண்ணிட்டேன்.","steps":[{"tool":"app_search","app":"com.google.android.youtube","query":"test"}]}` -> `plan.say` must be `""`.
3. `{"say":"சரி, alarm வச்சிட்டேன்.","steps":[{"tool":"alarm_in","minutes":10}]}` -> still allowed to keep `say` (no dropped step, no pending async/person step).

**Implementation (smallest fix):**
1. Track `var droppedStep = false` in `Planner.parse` whenever `parseStep(...)` returns `null` (around `Planner.kt:279`).
2. Widen the `PREMATURE_PAST_SAY` clear condition at `Planner.kt:687-694` to:
   - `hasPendingUiTask`
   - `droppedStep`
   - `steps.any { it is PlanStep.WhatsAppMessage || it is PlanStep.ReplyMessage || it is PlanStep.Call || it is PlanStep.WhatsAppCall || it is PlanStep.AppLink || it is PlanStep.WebSearch }`
3. Leave the existing `missingAsk` guard from `31713dc` untouched.

### 5. `I-031` - WhatsApp confirm TTS sounds like sending money + `.,` double punctuation (CRITICAL UX)

**Evidence:** `23128PC33I_94198452`, `2027-01-01 22:41:24` (`20270101_224124_767_clone.wav`), plus `223957_326_clone.wav`, `224041_187_clone.wav`, `224049_254_clone.wav`.
Maya spoke `"Shrikha-க்கு, உங்க mummy கேக்குறாங்கன்னு சொல்லி அனுப்புமா message. ஆயிரம் ருபீஸ் அனுப்பட்டுமா?"`, which sounds like asking permission to transfer ₹1000.
Trailing periods in `step.text` produced `.,` causing rushed run-on delivery, and command wrapper text (`"சொல்லும்மா"`, `"சொல்லி அனுப்புமா message."`) leaked into `step.text`.

**Where:**
- `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt:346-355` (`confirmQuestion`).
- `app/src/main/java/app/maya/agent/core/Planner.kt:739-740` (`stripQuoteMarker`).

**Reproduction test (write first):**
1. Extract a pure helper `formatMessageConfirmPrompt(name: String, text: String, isReply: Boolean): String` (in `Planner.kt` or alongside `MayaPlannerRunner.kt` so unit tests do not need Android mocks).
2. Assert:
   - `("Shrikha", "உங்க mummy கேக்குறாங்க. ₹1000", false)` -> `"Shrikha-க்கு இந்த message அனுப்பட்டுமா: உங்க mummy கேக்குறாங்க. 1000 ரூபாய்?"` (no `.,`, explicit `இந்த message`, `₹1000` -> `1000 ரூபாய்`).
   - `("Son", "எனக்கு அனுப்ப சொல்லு.", false)` -> no `.,` and clean question terminator.
   - `isReply = true` -> `"Shrikha-க்கு இந்த reply அனுப்பட்டுமா: ..."`.
3. Test `Planner.stripQuoteMarker` with trailing wrapper markers (`"சொல்லும்மா."`, `"சொல்லி அனுப்புமா message."`) without stripping legitimate inner words.

**Implementation (smallest fix):**
1. In `MayaPlannerRunner.kt:350-353`, switch `WhatsAppMessage` and `ReplyMessage` confirmation templates to `"${name}-க்கு இந்த message அனுப்பட்டுமா: $body?"` and `"${name}-க்கு இந்த reply அனுப்பட்டுமா: $body?"`.
2. Before inserting `body`, trim trailing `[.,!?]+` and replace `Regex("""₹\s*(\d+(?:,\d+)*(?:\.\d+)?)""")` with `"$1 ரூபாய்"` so Tamil Bulbul never says `"ருபீஸ்"` right next to `அனுப்பட்டுமா`.
3. In `Planner.stripQuoteMarker` (`Planner.kt:739`), only strip unambiguous trailing command tails (avoid aggressive regexes that could eat message content).

**Tradeoff:** Changing `"₹1000"` to `"1000 ரூபாய்"` is for TTS speech only; the actual WhatsApp message text sent to the recipient stays verbatim (`step.text`).

### 6. `I-032` - WhatsApp send failure double-speaks (HIGH)

**Evidence:** `23128PC33I_94198452`, `2027-01-01 22:40:06` + `22:40:09` (`20270101_224009_199_clone.wav`) and `22:40:59` + `22:41:01` (`20270101_224101_734_clone.wav`).
Maya spoke `"Message அனுப்ப முடியல."` inside `sendWhatsApp`, returned `execute_failed`, and then `runPlan` spoke `"அது முடியல."` right after.

**Where:**
- `app/src/main/java/app/maya/agent/service/MayaContactsAndMemory.kt:305-378` (`sendWhatsApp`).
- `app/src/main/java/app/maya/agent/service/MayaPlannerRunner.kt:551-554,588-592` (`runPlan`, `runToolStep`).
I already verified `MayaPlannerRunner.kt:591` is the only caller of `sendWhatsApp`.

**Reproduction test (write first):**
Add a tiny pure helper test for `planStepFailureSpeech(step: PlanStep): Pair<String, String?>`:
- `PlanStep.WhatsAppMessage` -> `"Message அனுப்ப முடியல."` to `null`.
- Other steps -> `"அது முடியல."` to `"step_failed"`.

**Implementation (smallest fix):**
1. Remove `speakBlocking(apiKey, "Message அனுப்ப முடியல.", fallbackTone = AudioIO.Tone.ERROR)` from `MayaContactsAndMemory.kt:377`.
2. In `MayaPlannerRunner.kt:552`, speak `"Message அனுப்ப முடியல."` (no `cacheKey`, `fallbackTone = AudioIO.Tone.ERROR`) when `step is PlanStep.WhatsAppMessage`, and keep `"அது முடியல."` (`cacheKey = "step_failed"`, `fallbackTone = AudioIO.Tone.ERROR`) for every other step.

**Bonus:** Even when WhatsApp is missing or the number is invalid at lines 589-590, the user now hears the specific failure message once instead of either double speech or generic `"அது முடியல."`.

### 7. `I-033` - Spoken screen summaries use literary Tamil (HIGH)

**Evidence:** `23128PC33I_94198452` (`2027-01-01 22:41:39.294`, line 926) and `HD1901_04cdd0e1` (`20270101_050648_985_clone.wav`).
Mayura translated the summary into news-anchor Tamil (`"செய்தியை அனுப்பும்படி கேட்டுக்கொண்டு, சமீபத்திய செய்தி இன்றைய தினத்திலிருந்து வருகிறது."`).

**Where:** `app/src/main/java/app/maya/agent/service/MayaScreenBridge.kt:388`.
Compare with `MayaSpeech.kt:151`, which already passes `mode = PHRASE_TRANSLATE_MODE` (`"modern-colloquial"`, defined at `MayaService.kt:151`).

**Implementation (one-line fix):**
Change `MayaScreenBridge.kt:388` from:
```kotlin
client.translate(trimForSpeech(result.summary, MAX_AUTO_SPEECH_CHARS), sourceLanguageCode = "en-IN", targetLanguageCode = turnLanguage.code)
```
to:
```kotlin
client.translate(trimForSpeech(result.summary, MAX_AUTO_SPEECH_CHARS), sourceLanguageCode = "en-IN", targetLanguageCode = turnLanguage.code, mode = PHRASE_TRANSLATE_MODE)
```

**Verification:** Check `SarvamClient.translate` default mode so we confirm no other screen-summary caller omits `PHRASE_TRANSLATE_MODE`, and compare the spoken Tamil output on replay of `20270101_050648` / WhatsApp summary turns.

## Execution checklist

1. Commit 1 (`fix safety confirm, keyterm dump, and log email redaction`):
   - `I-029`: `SafetyGate.kt` + unit tests.
   - `I-030`: `MayaSpeech.kt` + unit tests.
   - `I-051`: `RawLog.kt` + unit tests.
2. Commit 2 (`fix premature say, whatsapp confirm prompt, and double fail tts`):
   - `I-020`: `Planner.kt` + `PlannerTest.kt`.
   - `I-031`: `MayaPlannerRunner.kt` + `Planner.kt` + unit tests.
   - `I-032`: `MayaContactsAndMemory.kt` + `MayaPlannerRunner.kt` + unit tests.
3. Commit 3 (`use colloquial mode for screen summary translation`):
   - `I-033`: `MayaScreenBridge.kt`.

## Validation plan

1. Automated unit tests (run after each commit):
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest --tests app.maya.agent.core.SafetyGateTest --tests app.maya.agent.core.PlannerTest
   ```
   Also run the new test classes/methods added for `looksLikeKeytermDump`, `redactLogPii`, `formatMessageConfirmPrompt`, and `planStepFailureSpeech`.
2. Repo lint gate (must exit `0`, zero comments, `PRIV-6` clean):
   ```powershell
   uv run python tools\lint\run_lint.py
   ```
3. Adversarial review via `no-mistakes` (already configured as a git remote in this repo):
   Run the `no-mistakes` pipeline before pushing so an isolated review/test/lint pass checks every commit against this plan's intent and catches regressions or missed callers.
4. Live phone replay (required before flipping `[ ]` to `[x]` in [docs/ISSUES.md](../ISSUES.md)):
   Build debug APK with `..\maya\maya-debug.keystore`, remove the temp keystore copy, `adb install -r app\build\outputs\apk\debug\app-debug.apk`, and replay via `DebugCommandReceiver` with `dryrun true`:
   - `20270101_223959_525_yesno.wav` (`I-029`): must not parse `ALLOW`.
   - `20270101_071222_222_cmd.wav` and `20270101_095244_351_cmd.wav` (`I-030`): must not refuse as payment.
   - `20270101_222935_123_cmd.wav` (`I-020` / `I-018`): must never speak `"அனுப்பிட்டேன்"`.
   - `20270101_224116_386_cmd.wav` (`I-031`): verify confirm TTS says `"இந்த message அனுப்பட்டுமா"` and `"1000 ரூபாய்"`, with no `.,`.
   - Force a WhatsApp send timeout (`I-032`): verify `"Message அனுப்ப முடியல."` plays once, not followed by `"அது முடியல."`.
   - Any screen summary in Tamil (`I-033`): verify spoken colloquial Tamil, not literary Tamil.
   - Open Google Tasks and inspect `files/maya_raw.log` (`I-051`): confirm zero raw email addresses appear.

## Open questions (default picked unless you say otherwise)

1. For `I-030`, should `readLauncherAppLabels()` drop sensitive/payment apps globally or only when building STT keyterms?
   Default: drop them only inside `buildDynamicSttKeyterms()` so launcher-label consumers elsewhere keep full visibility.
2. For `I-051`, confirm redacting emails in `RawLog.log` only (keeping live `ScreenTree` addresses intact for Gmail compose).
   Default: redact in `RawLog.log` only.
3. For `I-031`, keep `step.text` verbatim when sending on WhatsApp and change `₹` -> `ரூபாய்` only in the spoken confirm prompt.
   Default: yes, never alter the user's actual message text.
