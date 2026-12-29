# Maya architecture

> Status note (2026-12-30): this diagram describes the legacy `app/src/main/java/app/maya/agent/` pipeline that still runs in release builds and for all non-allowlisted debug turns (including 11-language replies, `RideFlow`, `MetroFlow`, `TaskRunner`, WhatsApp group polls, Google Tasks, and Bluetooth SCO).
> Debug builds also check `app/src/main/java/app/maya/agent/rebuild/AndroidRebuildBridge.kt` (`BuildConfig.DEBUG`) for 5 offline intents before falling back to this pipeline.
> Code comments are banned across `.kt`, `.kts`, `.java`, and `.py` files (`tools/lint/comments_guard.py`).

Maya is a voice agent for people who cannot use their hands. It runs entirely inside one Android
`AccessibilityService` and uses Sarvam AI for speech and language. The design goal is
assistant-level understanding with as little waiting as possible, so most commands never reach a
step-by-step screen agent.

**Principle: plan once, act directly, and think only when stuck.** The research behind this is in
[`research/01-architecture-research.md`](../research/01-architecture-research.md).

## 1. Command pipeline

```mermaid
flowchart TD
    W["Wake word 'Hey Maya' (on-device ONNX)<br/>or tap the mascot"] --> L
    L["Listen<br/>AudioIO + Silero VAD<br/>stream PCM to Sarvam realtime STT (codemix)"] --> T{Call in progress?}
    T -- ringing / in call --> CC["Call control<br/>answer · decline · end · speaker<br/>CallControl + CallActions"]
    T -- no --> K{"Cancel word, or the answer<br/>to an open question?<br/>ConversationFlow"}
    K -- cancel --> KX[End the task and say so]
    K -- "who / what to say" --> KM["Complete the message<br/>no model call"] --> TS
    K -- no --> RM{"Reminder?<br/>ReminderCommand"}
    RM -- "remind me ... at 8" --> RA["Schedule it: spoken and notified,<br/>or a labelled Clock alarm"]
    RM -- no --> M{Request to move money?}
    M -- yes --> MR[Refuse and say so]
    M -- no --> Q{"Instant rule?<br/>QuickIntents"}
    Q -- match --> QA["Run on the phone<br/>timer · alarm · time/date · media · volume<br/>torch · navigate · arithmetic · settings"]
    Q -- no --> F{Teach or forget a fact?}
    F -- yes --> PF["PersonalFacts<br/>'en veedu Anna Nagar'"]
    F -- no --> D{"Direct call?<br/>DirectCommands"}
    D -- "call X / X-kku call pannu" --> DR["ContactResolver<br/>then a spoken yes/no<br/>then ACTION_CALL"]
    D -- no --> C{"Learned plan?<br/>PlanCache"}
    C -- replay --> RP[runPlan]
    C -- no --> P["Planner: one LLM call<br/>sarvam-105b-conversations, JSON mode, about 220 ms"]
    P --> V["Planner.parse<br/>validate and repair the plan"] --> RP
    RP --> TS["Tool steps<br/>call · WhatsApp send/call · app link · open app<br/>alarm · navigate · search · media · read/reply messages"]
    RP -- "ui_task (leftovers)" --> SA["Screen agent<br/>AgentLoop + ActionExecutor<br/>one LLM call per step, vision fallback"]
    SA --> SG["SafetyGate<br/>local rules + Prism risk + confirmation"]
    QA & DR & TS & SG & CC & PF & KX & MR & RA --> S["Speak in the user's language<br/>ReplyLanguages + Phrases, Mayura for the rest<br/>Bulbul streamed to AudioTrack, cached fixed phrases"]
    S --> FU["6-second follow-up window, once, after a spoken command<br/>next command without the wake word"]
```

| Stage | Code | Model calls | Typical cost |
|---|---|---|---|
| Listen | `voice/AudioIO.kt`, `voice/StreamingStt.kt` | realtime STT while the user speaks | transcript about 1 s after speech ends |
| Instant rules | `core/QuickIntents.kt` | none | about 0 ms |
| Direct calls | `core/DirectCommands.kt` | none | about 10 ms, plus the spoken yes/no |
| Learned plans | `core/PlanCache.kt` | none | about 0 ms |
| Planner | `core/Planner.kt`, `MayaService.planAndRun` | one chat call | about 220 ms median (measured) |
| Screen agent | `core/AgentLoop.kt`, `service/ActionExecutor.kt` | one per step | about 1 s per step |
| Speak | `voice/StreamingTts.kt`, `MayaService.speakPhrase` | streamed TTS | first audio about 0.3 s, cached phrases 0 s |

## 2. Components

```mermaid
flowchart LR
    subgraph Service["MayaService (AccessibilityService)"]
        direction TB
        RT[runTask] --> PAR[planAndRun / runPlan / runToolStep]
        PAR --> DEV[performDeviceStep]
        PAR --> AG[AgentLoop runtime]
        RT --> CALL[runCallCommand]
    end
    subgraph Core["core/ (pure Kotlin, unit-tested)"]
        QI[QuickIntents] --- DC[DirectCommands + ContactResolver]
        PL[Planner] --- PC[PlanCache]
        PFS[PersonalFacts] --- DL[DeepLinks]
        CCt[CallControl] --- MS[MessageStore]
        SGt[SafetyGate] --- ST[ScreenTree]
        CF[ConversationFlow] --- CS[ConversationSession]
        RL[ReplyLanguages + Phrases] --- RC[ReminderCommand]
        PB[Playbooks] --- TC[ToggleCheck]
    end
    subgraph Voice["voice/"]
        AIO[AudioIO] --- SST[StreamingStt]
        STT2[StreamingTts] --- WWD[WakeWordDetector]
    end
    subgraph Android["Android"]
        INT[Intents: call, WhatsApp link, Clock, Maps, app links]
        A11Y[Accessibility tree and gestures]
        NL[MessageListener: NotificationListenerService]
    end
    subgraph Sarvam["Sarvam AI"]
        S1[saaras:v4 STT]
        S2[sarvam-105b-conversations]
        S3[bulbul:v4-flash TTS]
        S4[sarvam-prism risk]
        S5[mayura translate]
    end
    Service --> Core
    Service --> Voice
    Service --> Android
    Voice --> S1
    Voice --> S3
    PAR --> S2
    AG --> S2
    SGt --> S4
    RT --> S5
```

## 3. Listening

- Audio (16 kHz PCM16) is streamed over a WebSocket to `saaras:v4` in **codemix** mode. The mode
  was benchmarked on Tanglish, Tamil, English and Hinglish commands
  ([research/05](../research/05-speech-recognition-benchmark.md)):
  - it keeps the user's own words;
  - it spells saved names as keyterms;
  - it writes numbers as digits.
- Keyterms bias recognition toward app names and the people the user actually contacts. Those
  names are learned from successful calls and messages, plus starred and trusted contacts.
- The server ends a sentence after 1 s of silence, and every sentence is kept and joined. If the
  words so far end where more must follow ("... saying", "Vikram-kku message pannu"), the local
  recorder waits 2.2 s instead of 1 s.
- The socket opens during the wake cue, and the connection to Sarvam is pre-warmed, so both are
  ready when recording starts.

## 4. Deciding without a model

- **Instant rules** are anchored patterns in English, Tanglish and Hinglish. Requests that merely
  mention a keyword are blocked: "delete the alarm at 7 am" or "message amma that my alarm is at 7"
  never set an alarm.
- **Direct calls**: `ContactResolver` matches the spoken name against the phonebook.
  - It strips emoji and accents but keeps Indic vowel signs.
  - It folds common Indian spelling variants (th/t, dh/d, ee/i, w/v, y/i).
  - It scores exact, whole-word, prefix ("Jaya" for "Jayadithya") and close-spelling matches.
  - It lists each person once and prefers their default number, then the number that is also on
    WhatsApp.
  - Its index is cached per contact list, at about 2 ms per lookup over 3,000 contacts.
- **Learned plans**: after a plan succeeds, `PlanCache` stores a template with slots for the
  contact, message text, numbers and queries. "Naga-kku message pannu …" then replays without a
  model call, and calls and sends still ask yes/no. Failed replays are forgotten.

## 5. Planner

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant M as MayaService
    participant P as Planner (Sarvam chat)
    participant V as Planner.parse
    participant W as WhatsApp
    U->>M: "Jaya-kku message pannu naan late-aa varen"
    M->>M: contact candidates (on the phone)
    M->>P: command + previous command + contacts (numbered) + apps
    P-->>M: {"steps":[{"tool":"whatsapp_message","contact":1,"text":"naan late-aa varen"}]}
    M->>V: validate and repair (contact, text, payment, stray steps)
    M->>U: "Jaya-க்கு, naan late-aa varen, அனுப்பட்டுமா?"
    U-->>M: "yes" (two listening windows; silence = no)
    M->>W: deep link to the chat with the text filled in
    M->>W: tap Send, then check that the box emptied
    M->>U: "Message அனுப்பியாச்சு."
```

**What goes into the prompt:**
- The command, plus its English meaning for Indic script.
- The previous command in this conversation (forgotten after 3 idle minutes); for an answer, the
  command it answers.
- The foreground app.
- Up to six matching contacts, as a numbered list.
- Facts the user taught.
- The installed apps.

**Tools the model can return:** `call`, `call_number` (emergency numbers or spoken digits),
`whatsapp_message`, `whatsapp_call`, `app_search` / `app_open` (deep links), `open_app`,
`set_timer`, `set_alarm`, `alarm_in`, `navigate`, `youtube_search`, `web_search`, `media`,
`volume`, `torch`, `settings`, `global`, `read_screen`, `read_messages`, `reply_message`, `say`,
`ask` and `ui_task`.

**What `Planner.parse` repairs:**
- Contact references:
  - A contact given as "3. Vikram", or by name, is accepted.
  - A phone call becomes a WhatsApp call when "WhatsApp" was said.
- Alarms: a relative alarm sent as `set_alarm` becomes `alarm_in`.
- Stray steps:
  - A stray "home", and an app relaunch after a step that already opened a screen, are dropped.
  - A search is dropped when the plan already answers the question.
- Message text:
  - The Tamil quote marker ("nu", "னு") is stripped.
  - A message that copies the whole spoken command becomes a question.
- Missing or broken pieces:
  - A missing person, text or time becomes a question; the plan is never handed blindly to the
    screen agent.
  - A switch instruction put inside a settings step still gets its screen task.
- **Money never moves**: payment requests are refused whatever the model planned, and plans that
  would open a banking or payment app are refused. A dictated message that only mentions money is
  still allowed.

A question (`ask`) ends the plan. Maya speaks it and listens for the answer without the wake word.
A question about a message (who, or what to say) leaves `ConversationFlow` waiting for the person
or the text, and the answer completes the message with no second model call. Any other answer is
planned together with the command it answers. Maya asks at most twice in a row, and a question
waits a minute for its answer.

## 6. Conversation

- Every turn moves `turnEpoch`. A tap, a stop or Volume Down moves it too, and any work still
  running for an older turn gives up, so a barge-in is never overtaken by a stale result.
- "Cancel", "vendam" and similar words end whatever is pending, with no model call.
- After a finished task, the microphone stays open for 6 seconds, so the next command needs no
  wake word. Silence, a stray yes/no or background talk closes the window quietly; it never opens
  during a call or while media plays.

## 7. Hands-free calls and messages

- **While ringing**, Maya hears the wake word and accepts only "answer" or "decline". **During a
  call** it accepts only "end" or "speaker".
- Call controls try three methods in turn: Telecom, then the call notification's buttons, then the
  on-screen buttons (found by view id, label or accessibility action).
- Maya never changes audio routing during a call.
- `MessageListener`, a NotificationListenerService, keeps recent chat notifications in memory only.
  "Read my messages" and "Vikram enna sonnaan" read them aloud. Replies go through the
  notification's direct-reply action after a spoken yes.

## 8. Screen agent

Tasks with no direct tool go to the accessibility agent with a concrete goal and hint, already on
the right screen. Examples: ordering food up to the final button, replying inside an app, playing
the first YouTube result.

The agent:
- waits for the screen to settle after launches and searches;
- double-checks "nothing changed" before saying so;
- treats a window that is still loading as loading, not as sensitive;
- strips model template tokens from replies;
- refuses taps on a WhatsApp chat header when the goal is to type;
- uses per-app tips from `assets/playbooks`;
- can ask the user one question mid-task (`Action.Ask`), within the clarify budget;
- at a WhatsApp send card, accepts a spoken or tapped change, which re-runs the message.

`SafetyGate` keeps its local risk rules, its `sarvam-prism` risk scoring, sensitive-app masking
and password-field blocking. Call screens always need confirmation.

## 9. Safety model

```mermaid
flowchart LR
    A[Planned action] --> B{Call, message,<br/>reply or WhatsApp call?}
    B -- yes --> C["Spoken yes/no<br/>explicit yes only"] -->|yes| E[Act]
    C -->|no / silence / unclear| X[Cancel and say so]
    B -- no --> D{Payment, or a banking app?}
    D -- yes --> R[Refuse and say so]
    D -- no --> G{Screen-agent tap?}
    G -- yes --> H["SafetyGate<br/>risk words · Prism · sensitive apps · password fields"]
    H -->|risky| C
    H -->|safe| E
    G -- no --> E
```

- No audio-routing changes during a phone or VoIP call.
- Logs carry metadata only: timings, counts and statuses. They never contain transcripts, message
  text or names. Verification records hash names and texts.

## 10. Testing

| Layer | What | Where |
|---|---|---|
| Unit | grammar, contact resolution, plan parsing and repair, conversation flow, instant rules, deep links, plan cache, playbooks, call control, message store, safety gate, screen tree, agent loop, streaming TTS, raw-log replay, setup permissions | `app/src/test`, run with `./gradlew testDebugUnitTest` |
| Planner vs real model | 550+ realistic commands checked against expectations | [`research/evals`](../research/evals) |
| Device, end to end | dry-run scenarios checked against `[verify]` records and real phone state, with safety invariants on every run | [`tools/device-tests`](../tools/device-tests) |
| UI-driven, live | goals typed into the setup screen: quick intents, cancel, payment refusal, missing-contact and draft gates, WhatsApp confirm, with abort rules and the privacy audit | [`testing/ui`](../testing/ui), run with `run_tests.py ui` |
| Emulator, end to end (CI) | scenario loop judged from device state; stub apps for WhatsApp, YouTube and others; Sarvam record/replay; spoken input through the real recognition path | [`testing/`](../testing) |

The device runner never trusts Maya's own "done". When a check fails but Maya reported success,
it is counted as a **false success**.
