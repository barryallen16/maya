# Fast intelligence for Maya: a survey

How to turn a spoken, code-mixed command into the exact phone action with LLM-level understanding,
without LLM-level latency.

- **Date:** 2026-12-26. Web sources were read on this date.
- **Scope:** research only. No code, phone or emulator was touched. This repository
  was read, not modified.
- **Evidence labels:**
  - **[M]** measured by Maya's own research notes (`research/03`, `05`, `06`, `11`, `12`) or read from its code [R1][R2].
  - **[V]** read on the cited page today.
  - **[S]** vendor or author claim, read on the page but not independently reproduced.
  - **[E]** my estimate. The arithmetic is shown next to it.
  - **[U]** unverified: seen only in a search snippet, or not found.
- **Numbering:** sections follow the brief: 1 latency budget, 2 options catalogue, 3 decision matrix,
  4 recommended architecture, 5 references. References are cited as `[R#]`.

---

## 0. Summary in one screen

1. **Most of the wait is not the model.** Today's planner path takes about 1.3–1.6 s from the end of
   speech to the first sound [M]. About 1.0 s of that is the fixed silence wait before the turn is
   declared over. The planner is about 0.22 s and the first TTS audio about 0.3 s. A Sarvam chat
   round trip with a tiny prompt already costs about 0.14–0.18 s [M], so shrinking the planner prompt
   can save only about 40–80 ms. The big levers are therefore:
   - ending the turn sooner: a completeness check on partial transcripts plus a small end-of-turn
     model, then finalising the transcript at once;
   - running the planner *during* the wait, on stable partial transcripts;
   - starting audio sooner (pre-synthesised confirmations, or an earcon).
2. **Sarvam already has most of the parts.**
   - Realtime STT supports `endpointing=manual` with a client-sent `flush` [V][R3].
   - Prism, on the Decisions API, returns *calibrated* probabilities over 2–255 options with no text
     generation. Sarvam reports a 44 ms median on one B200 GPU [S][R19].
   - `sarvam-105b-conversations` has cached-input pricing: ₹0.25 instead of ₹10 per 1M tokens during
     the introductory period, which ends with 2026; the changelog lists ₹5 against ₹15 [V][R5][R17].
     It also has native tools and strict JSON-schema output [V][R7].
   - Sarvam also serves EmbeddingGemma 2 on an Embeddings API [V][R4].
3. **The understanding gap can be closed by distillation, not by running a big model on the phone.**
   The 555-command corpus and the live planner are a ready teacher:
   - A small on-device intent-and-slot model (an encoder of 47–140M parameters) can answer the
     common cases in about 10–30 ms [E].
   - It abstains when unsure, and the planner handles the rest. See sections 2c–2e and 4.
   - A *generative* model on the phone is not faster. On the POCO F6, a 270M–1B model with today's
     prompt takes about 2 s. Fine-tuned with a tiny prompt it takes about 0.2–0.35 s, which only ties
     the cloud. It is worth building only as an offline fallback (2b).
4. **Tamil is the hard constraint everywhere.**
   - Most off-the-shelf turn detectors list Hindi but not Tamil.
   - Most small LMs list neither Tamil nor romanised Tamil.
   - The exception for turn-taking is the open TamilEOT model: 8.7 MB, int8, 83.7% accuracy on held-out
     Tamil calls, against 70.3% for zero-shot Smart Turn v3.2 [S][R12].
   - Every option in this survey therefore comes with a Tanglish test on Maya's own corpus.
5. **Other clouds are not faster from India.** Groq's roughly 100 ms is measured in North America,
   and India is about 200 ms away. Claude Haiku, GPT-4.1 and Gemini Flash run 0.5–0.8 s at p50 in
   voice benchmarks. Sarvam's 0.22 s from Indian GPUs is already among the fastest options; the
   others are useful as teachers and references (2a-2).
6. **The screen agent is slow because of waiting, not thinking.** The model is about 20% of each
   1.06 s step. Event-driven settling, several actions per step and a screen-skill cache help more
   than any on-device VLM. On-device VLMs take 2–5 s per step on newer chips (2i).

---

## Constraints, stated and challenged

| Constraint | As given | Challenge / nuance |
|---|---|---|
| Sarvam plus minimal on-device work | Team preference; `VISION.md` says "Sarvam only, end to end" | Sarvam's own platform now hosts third-party open models: Gemma 4 31B, Qwen 3.8 27B, GLM-5.3 Flash, DeepSeek V4.1 Flash, EmbeddingGemma 2 [V][R4]. Maya already uses `qwen38-27b` through Sarvam for vision. **"Sarvam as provider" is wider than "Sarvam models".** Options that call another vendor, or that put a model on the phone, are marked **⚑ breaks preference**. |
| POCO F6: Snapdragon 8s Gen 3, 12 GB RAM, HyperOS (Android 15/16) | Fixed | The 8s Gen 3 is a cut-down 8 Gen 3, so most published phone benchmarks are for a faster chip (see 2b). Treat 8 Gen 3 numbers as an upper bound. |
| Privacy (contacts, messages) | Today Sarvam receives audio, keyterms, the transcript, up to 6 matching contact names and the app list (`README.md`) | On-device routing would keep the common commands' text on the phone. Sarvam inference runs on GPUs in India [V][R5], which matters for data residency. |
| Cost | Not a blocker today | Per command [E] (from Sarvam prices [V][R8]): STT for a 4 s command ≈ ₹0.033 (₹0.49/min); planner ≈ ₹0.03 uncached (3,000 input tokens at ₹10/1M) or ≈ ₹0.006 with a 2,500-token cached prefix; a 50-character TTS reply ≈ ₹0.10 (₹2 per 1,000 characters). From 2027 the changelog prices (₹15 input / ₹5 cached / ₹60 output [V][R17]) give about ₹0.047 uncached or ₹0.022 cached per plan. **TTS, not the LLM, is the largest per-command cost** either way, so caching phrases saves money as well as time. |
| Offline (nice to have) | Not required | Only on-device options work offline. Sarvam Edge (on-device STT, TTS and translation) is offered through commercial partnership only [V][R10]. |
| Indian languages and code-mixing | Tanglish, Tamil script, English, Hinglish | Most benchmarks are English. Every candidate needs a Tanglish test on Maya's corpus before it is trusted. |
| Rate limits | Pay-as-you-go: chat 60 requests/min, Prism and embeddings 120/min, STT and TTS 150/min [V][R9] | One user issues a few commands a minute, so speculative calls (2–3 per command) fit. They would not fit a shared key. |

---

## 1. Latency budget model

### 1.1 Today (planner path)

| Stage | Today | Evidence |
|---|---|---|
| End of speech → STT final | About 1.2 s after the last word: server VAD `silence_duration_ms=1000`; the local recorder waits 1.0 s, or 2.2 s after an unfinished sentence | [M] `research/05`, `06` |
| Decision: instant rules, direct-call grammar, PlanCache | About 0–10 ms; contact lookup about 2 ms | [M] `docs/architecture.md` |
| Decision: planner (`sarvam-105b-conversations`, JSON mode) | p50 219–230 ms, p90 about 340–351 ms | [M] `research/03`, `11` |
| Same API, tiny prompt | 0.18 s total; 0.14 s to first byte with streaming | [M] `research/06` |
| Action | Intent dispatch takes milliseconds. App launch depends on the app and on cold, warm or hot start; Maya has not measured it | Measure with `adb shell am start -W` ("TotalTime") [V][R30] |
| First audio | 0.30 s to the first streamed byte; 0 s for a cached phrase | [M] `research/06` |
| **End of speech → first sound** | **About 1.3–1.6 s** | [M] `research/06` |
| Screen agent (leftovers) | About 1.06 s per step at p50 (the LLM is about 0.22 s of it) | [M] `research/02` |

**Where the 1.3–1.6 s goes** [E]: silence wait ≈ 1.0 s (about two thirds), planner ≈ 0.22 s (about
15%), first audio ≈ 0.3 s (about 20%). The planner's own cost above the bare round trip is only about
40–80 ms (0.22 s against 0.14–0.18 s). The cloud call is **dominated by its fixed round trip, not by
prompt or output length.**

### 1.2 Floors and levers, stage by stage

| Stage | Theoretical floor | Practical target | Levers (ranked) |
|---|---|---|---|
| **A. End of turn** | Humans reply with a mean gap of about +208 ms and a mode of 0 ms across 10 languages; listeners *predict* the end of a turn [V][R13]. The machine floor is a VAD frame (Silero: 30+ ms chunk, under 1 ms of compute [V][R14]) plus an end-of-turn classifier (Smart Turn v3: "as little as 10 ms" on some CPUs, about 65 ms on a cloud instance [S][R11]; TamilEOT tiny int8: 83 ms p50 on a laptop CPU, 120–155 ms through a live adapter [S][R12]) plus a short silence guard (LiveKit's default `min_delay` is 0.3 s with its turn detector [V][R15]) | **0.3–0.5 s** after the last word for commands that are clearly complete; keep about 1.0–2.2 s for unfinished ones | 1) An audio end-of-turn model running on the phone (TamilEOT for Tamil, Smart Turn v3 for Hindi and English). 2) A text completeness check on the partial transcript: Maya's grammar already knows "Vikram-kku message pannu" is unfinished, so use it the other way too (complete → short wait). 3) Context: a yes/no confirmation can close after about 0.3 s. 4) Finalise at once. Stopping Maya's recorder already makes `awaitFinal` send `end`, which finalises the transcript [R1]. `endpointing=manual` + `flush` does the same without closing the socket [V][R3]. 5) Adaptive per-user pause statistics, like LiveKit's dynamic endpointing [V][R15]. |
| **B. STT final** | Saaras v4 time to first token is "below 150 ms" [S][R16]. How long `flush` takes to produce the final is **not published** [U] | 0.1–0.2 s [E], to be measured | `stream_type=fast` partials [V][R3]; plan on the stable partial and use the final only to confirm; keep the socket warm (it closes after 60 s of silence) |
| **C. Decision** | Rules and grammar: about 0 ms [M]. On-device classifier or embedding router: tens of ms (see 2c–2d). Prism: 44 ms server median on one B200 [S][R19], plus the network. Sarvam chat: 0.14–0.18 s floor [M] | **0 ms visible** when a speculative plan made on a partial turns out valid; otherwise 0.05–0.25 s | 1) *Avoid* the call: rules, PlanCache, an on-device router. 2) *Hide* the call: speculate on partials during stage A. 3) Calibrated routing with Prism. 4) Strict structured output or native tools, for fewer repairs and re-asks. 5) Fewer output tokens (short keys, functional tokens; see 2a). 6) Prompt caching, which mostly cuts cost (see 2a). |
| **D. Action** | Intent dispatch: milliseconds. App launch: app-dependent, unmeasured | Start TTS *while* the app launches | Run the confirmation TTS in parallel with resolving the intent and the contact; deep links instead of screen taps (`research/07`) |
| **E. First audio** | 0 ms for a cached clip or an earcon | **0 ms** for templated confirmations; 0.3 s when streamed | Pre-synthesise templated confirmations for the top contacts and apps ("Amma-kku call pannattuma?"); play an earcon the moment the turn ends; keep a TTS WebSocket open. Sarvam Edge on-device TTS reports 260 ms to first audio on a Galaxy S25 Ultra [S][R10] (partnership only). |

### 1.3 What this means

[E] Three example commands, using the targets above:

| Command | Path | Today [M] | Target [E] | How |
|---|---|---|---|---|
| "Amma-kku call pannu" | grammar → confirm | ≈ 1.0–1.2 s + 0.3 s ≈ 1.3–1.5 s | **≈ 0.35–0.5 s** | short end-of-turn wait (complete command) + pre-synthesised "Amma-kku call pannattuma?" |
| "Vikram-kku message pannu naan late-aa varen" | planner → confirm | ≈ 1.0–1.2 + 0.22 + 0.3 ≈ 1.5–1.7 s | **≈ 0.7–0.8 s** | planner speculated on the stable partial during a 0.4 s end-of-turn wait; streamed TTS, because the reply contains the message text |
| Same, but the final differs from the partial | planner after final | — | **≈ 1.0–1.1 s** | 0.4 s end-of-turn + 0.15 s final + 0.22 s plan + 0.3 s TTS |

**Floor for the whole chain** [E]: about 0.4–0.6 s from the last word to the first sound when the
speculation hits and the reply is cached, against 1.3–1.6 s today. Past that point, the remaining
time is the end-of-turn guard itself, and only a better end-of-turn predictor can cut it.

**Risk:** for a user whose speech may be slow or effortful, ending the turn too early is worse than
ending it late. Maya's spoken yes/no before every call and send is a natural repair point. Tune the
false-cut rate per user and per state before tuning the mean delay.

---

## 2. Options catalogue

Each option lists how it works, latency, accuracy evidence, fit with Tamil and Tanglish, cost,
privacy, effort and risks. **⚑** marks options that break the "Sarvam plus minimal on-device"
preference.

### 2a. Cloud LLMs

#### 2a-1. Sarvam's own models (December 2026)

| Model (API ID) | What it is | Status | Latency | Price per 1M tokens (in / cached / out) |
|---|---|---|---|---|
| `sarvam-105b-conversations` | Sarvam 105B tuned for voice and chat agents. 32K context; reasoning always off. Supports "native-script, romanised and code-mixed text" in the 10 most-spoken Indian languages [V][R5] | Serverless; runs on GPUs in India [V][R5] | p50 0.22 s for Maya's planner; 0.18 s for a tiny prompt [M] | ₹10 / ₹0.25 / ₹25, introductory until the end of 2026 [V][R5][R8]; the 2026-10-10 changelog lists ₹15 / ₹5 / ₹60, presumably the list price once the introductory period ends [V][R17][U] |
| `sarvam-105b` | Flagship MoE: 106B total, about 10B active, 128K context [V][R18]. Reasoning defaults to low and can be turned off with `"none"` [V][R4] | Serverless | Not measured by Maya | Same as above |
| `sarvam-prism` | Decision model built on Sarvam 105B. Returns a calibrated probability for every option of yes/no, choice (2–255 options) and score questions. No text generation [V][R6] | Serverless; Decisions API `POST /v2/systemone`. Open weights under Apache 2.0; self-hosting needs one GPU with at least 120 GB in FP8 [S][R19] | **44 ms median on one B200** (1,000 sequential requests; input size not stated) [S][R19]. Network overhead from a phone is unmeasured | ₹4 input / ₹0 output [V][R6] |
| `sarvam-30b` | MoE: 32B total, about 2.4B active, 65K context [V][R18] | **Removed from the API** [V][R20]. Weights are Apache 2.0, so it can be self-hosted. Too big for the phone [E]: 32B parameters at 4 bits ≈ 16 GB, more than the F6's 12 GB of RAM | n/a | n/a |
| `sarvam-m` | 24B, based on Mistral Small [V][R18] | **Removed from the API** [V][R20] | n/a | n/a |
| Third-party models hosted by Sarvam: `gemma4` (31B), `glm5.3-flash`, `deepseekv4.1-flash-*`, `qwen38-27b` | Sarvam's model page lists `gemma4` as its pick for "fastest answers", because it skips reasoning by default [V][R4] | Serverless | Not measured by Maya | gemma4: ₹35 / ₹10 / ₹90 [V][R4][R17] |

**Accuracy evidence for Sarvam 105B:**
- Artificial Analysis Intelligence Index [V][R18]:
  - Sarvam 105B scores 18; Sarvam 30B 12; Sarvam M 8.
  - 105B's "agentic index" is 25.
  - Artificial Analysis also notes "high hallucination rates" (AA-Omniscience −60).
- Sarvam's own figures for 105B [S][R21]: Tau2 68.3, BrowseComp 49.5. In a pairwise Indic comparison
  judged by Gemini 3, 105B wins 90% of comparisons.
- Maya's own corpus is the most relevant evidence: 85% live, then **95.6%** after parser and prompt fixes
  on 340 harder commands [M].

Sarvam's own Voice Agents product routes each request among "a constellation of open-weight models
along with `sarvam-105b-conversations`". It argues that "a smaller, faster model with a tight
harness" can beat a bigger, slower one because "latency is a feature". No latency figures are
given [V][R28].

**Platform features that matter for speed (all [V][R7]):**
- **Native tools:**
  - `tools` with `tool_choice` set to `auto`, `none`, `required` or a named tool.
  - `parallel_tool_calls: false` limits each turn to one call.
  - `function.arguments` comes back as a JSON *string*.
- **Structured outputs:**
  - `response_format: json_schema` with `strict: true` constrains the output to the schema.
  - `json_object`, which Maya uses today, only guarantees valid JSON.
  - Strict schemas would remove the parse and repair failures that device logs showed (`research/02`).
- **Logprobs:**
  - Available on most models through `top_logprobs` plus
    `include: ["message.output_text.logprobs"]` (Responses API).
  - This could give a confidence signal for each planned tool. Whether `sarvam-105b-conversations`
    supports it needs a test [U].
- **Prompt caching:**
  - Cached input is priced at ₹0.25 per 1M tokens on `sarvam-105b-conversations` [V][R5].
  - The docs do not say how caching works: no minimum prefix, no TTL, no usage field [V][R7][R17].
  - Only `gemma4` documents a latency benefit, through an `x-session-affinity` header [V][R17].
  - **Lever for Maya:** the user prompt currently puts the installed-apps list *after* the command
    (`research/evals/planner_eval.py`). Moving everything stable (rules, worked examples, apps,
    facts) into a fixed prefix, ahead of the command, previous command and contacts, should maximise
    prefix reuse. The cost cut is certain. Any latency cut must be measured.
- **Prism as a router:**
  - One request can ask several questions about the same state.
  - The state is counted once, and options are scored independently in a fixed internal order, so
    option order does not change answers [V][R6].
  - **Calibration** [S][R6]:
    - On answers given with at least 90% confidence, Prism expects 3.3% to be wrong and gets 2.2%
      wrong in English.
    - In Indian languages it expects 5.4% and gets 4.4%.
  - **Caveat** [S][R6]: at a 0.9 threshold, only about 38.4% of Indian-language answers clear the bar,
    against 68.5% in English. The published languages are "English, 10 Indian languages, and
    Hinglish"; **Tanglish is not named**.

#### 2a-2. Other fast cloud providers, for reference ⚑ (all break the preference)

**Main finding: no published benchmark shows a non-Sarvam model beating Maya's measured p50 of
about 220 ms *from India*.**
- Every independent latency benchmark found runs from North America. Artificial Analysis, for one,
  measures from Google Cloud us-central1 [V][R100].
- The round trip from East US is about 198 ms to Central India and 216 ms to South India [V][R108].
- So even Groq's roughly 100 ms (measured in North America) would land near 300 ms from an Indian
  phone [E].

| Model / host | Latency (where measured) | Accuracy in voice-agent tests | Price per 1M tokens (in / out) | India residency |
|---|---|---|---|---|
| Groq `gpt-oss-120b` | Time to first answer token or tool call: p50 98 ms, p95 217 ms (Pipecat, Aug 2026, region not stated) [V][R102] | 86.3% strict pass on scripted 30-turn tool conversations [V][R102] | $0.33 / $0.71 [S][R105] | No Indian data centre found [U] |
| Groq `llama-3.1-8b-instant` | p50 114 ms, p95 130 ms to first token (Ottawa, 5 runs) [S][R104]; 560 tok/s [S][R105] | — | — | — |
| Cerebras `gpt-oss-120b`, `qwen-3.8-27b` | About 3,000 and 1,850 tok/s (host's own claim) [S][R106] | — | — | No [U] |
| SambaNova Cloud | Every model marked "Preview… not for production" [S][R107] | — | — | — |
| Claude Haiku 4.5 | p50 637 ms, p95 1,615 ms (Pipecat) [V][R102] | **98.0%** strict pass [V][R102] | $1 / $5 [S][R133] | Bedrock cross-region inference within India (Mumbai, Hyderabad) since 2026-09-29 [V][R109]. Haiku 5.5 followed on 2026-12-15 [V][R110], at $0.10 / $0.50 [S][R133] |
| GPT-4.1 / GPT-4.1-mini / GPT-6 Luna | GPT-4.1: p50 536 ms, p95 1,771 ms (Pipecat) [V][R102]. GPT-6 Luna: Artificial Analysis headline 1.09 s with reasoning off (mixed workloads) [S][R136] | GPT-4.1 96.3%; GPT-4.1-mini 85.3% [V][R102] | Luna $0.10 / $0.50; 4.1-mini $0.40 / $1.60 [S][R131] | OpenAI models on Bedrock with in-country inference in India [V][R111]. GPT-4.1 shuts down on 2027-01-14 [S][R103] |
| Gemini 2.5 Flash (thinking off) / 3.x Flash and Flash-Lite | 2.5 Flash: p50 550 ms, p95 850 ms (Pipecat) [V][R102]. 3.1 Flash-Lite: "2.5× faster time to first answer token" than 2.5 Flash (vendor) [S][R134] | 2.5 Flash 89.9%; gemini-3.6-flash (minimal thinking) 97.1%; gemini-3.5-flash-lite 68.6% [V][R102] | 2.5 Flash-Lite $0.10 / $0.40; 3.1 Flash-Lite $0.25 / $1.50 [S][R132] | Local processing offered to regulated Indian customers (news report) [S][R137]. Per-model status in Mumbai unverified [U] |

**Code-mix evidence for these models.**
- MILU: across 11 Indic languages the best model (GPT-4o) averages 74% [V][R128].
- Indi-RomCoM: LLMs underperform on romanised Indic-English instructions, and get worse as code-mixing density rises [V][R129].
- AI4Bharat's Indic LLM-Arena targets Tanglish and Hinglish but has published no leaderboard yet [V][R130].
- **No public Tanglish tool-calling benchmark exists for any of them.** Maya's 555 commands would be the first, which is why experiment E7 runs them.
- On speed, Artificial Analysis data (via benchlm.ai) put Gemini 2.5 Flash at 0.48 s and GPT-4.1 nano at 0.63 s to first token, measured from us-central1 and averaged over mixed workloads [S][R101].
- A Gemini 3.1 Flash-Lite customer reports sub-second p95 for classifiers and tool calls [S][R135].

**Pipecat's rule of thumb:** an optimised voice pipeline adds roughly 500 ms on top of the LLM, so "a
model much above 700 ms TTFAT is too slow for most voice agents" [V][R102]. Maya's planner, at 220 ms,
is already well inside that budget.

**Prompt caching across providers** [V/S][R112–R117]:
- **OpenAI:** automatic; cached input up to 95% off; minimum 1,024 tokens; a `prewarm` option can cut
  time to first token.
- **Gemini:** implicit caching for 2.5 and later; minimum 2,048 tokens (2.5) or 4,096 (3 and 4).
- **Anthropic:** minimum 4,096 tokens on Haiku 4.5 and 512 on Haiku 5.5.
  - It claims "up to 85% latency reduction", but its own table shows 11.5 s → 2.4 s at 100k tokens
    and only 1.6 s → 1.1 s at 10k.
- **Groq:** caching on `gpt-oss` models only, at a 50% discount.
- **Implication [E]:** at Maya's prompt size (about 2,800 tokens; see 2b), caching mainly cuts *cost*.
  Expect a latency gain of tens of milliseconds at most.

**Native tools, JSON mode and output tokens.**
- **Strict structured outputs.** They are the only mode that guarantees the schema, but the first
  request with a new schema has extra latency [S][R118]. The Berkeley Function Calling Leaderboard
  scores native function calling ("FC") and prompted JSON ("Prompt") as separate modes, so check a
  model's FC row before switching [S][R119].
- **Format restrictions can hurt reasoning.** "Let Me Speak Freely?" finds that format restrictions
  degrade reasoning, more so the stricter the format [V][R120]. Maya's plans are short and need no
  reasoning, so this matters little.
- **Constrained decoding is now nearly free.** XGrammar reports "near-zero overhead" [V][R121]; see
  JSONSchemaBench for a comparison of engines [V][R122].
- **Functional tokens (Octopus v2).** Each function becomes a single special token. Octopus v2 reports
  95% less context and being 35× faster than Llama-7B with retrieval-based function calling, from a
  2B on-device model [V][R123].
- **Parallel calls (LLMCompiler).** Up to 3.7× faster than ReAct [V][R124]. This matters little for
  Maya's one- and two-step plans.
- **Implication for Maya [E]:** shorter keys and enum tool names (for example `"t":"wm"`) shorten the
  output JSON. But the message text must be copied out verbatim, and the round trip dominates, so
  the saving is roughly 10–40 ms. Worth doing only as part of a schema change that also adds strict
  output.

**Native-audio cloud models (speech in, tool call out)** ⚑ — see 2g.

### 2b. On-device small language models ⚑ (all break the "minimal on-device" preference)

**Hardware reality for the POCO F6 (Snapdragon 8s Gen 3, SM8635).**
- **It is slower than an 8 Gen 3.** Memory bandwidth is 67.2 GB/s against 76.8 GB/s, with an
  Adreno 735 GPU against an Adreno 750, and a lower-clocked prime core [S][R142]. Decode is limited by
  memory bandwidth, so **expect about 10–15% slower decode than published 8 Gen 3 figures** [E].
- **The NPU path is unavailable today.**
  - SM8635 is not in LiteRT-LM's NPU model table [S][R141].
  - In a Google AI Edge Gallery issue filed from a POCO F6, only CPU and GPU were offered.
  - A second POCO F6 report shows the NPU failing with "Failed to create engine" / "Some ops are not
    accelerated" [V][R140].
  - **The GPU works** on this phone [V][R140].
- **Gemini Nano / AICore is not available.** The ML Kit GenAI device list includes newer POCO models
  (F7 Ultra, F8 Pro and Ultra, and others) but not the F6 [S][R143].
  - Non-embedding GenAI APIs are meant for foreground use, with background-use and battery quotas.
  - Function calling there is "Experimental".
  - No language list is published [S][R143][R144].

**Models** (fine-tuning is needed in every case; none was evaluated on Tanglish). SmolLM2 and
MobileLLM-R1 were not researched in the time available.

| Model | Size / licence | Indic evidence | Tool-calling evidence | Speed evidence (8 Gen 3-class or newer) |
|---|---|---|---|---|
| **FunctionGemma 270M** | 288 MB file, 551 MB peak RSS; Gemma terms [V][R145] | Safety evaluations were English-only; language list not published [V][R145] | BFCL Simple 61.6, Irrelevance 73.7; **Mobile Actions: 58% base → 85% fine-tuned** [V][R145]. Google's Gallery blog gives 1,916 / 142 tok/s on a Pixel 7 Pro CPU [S][R147] | Galaxy S25 Ultra CPU (4 threads, int8): **prefill 1,718 tok/s, decode 125.9 tok/s, TTFT 0.3 s** with a 512-token prompt [V][R145] |
| Gemma 3 270M / 1B | 1B int4: 529 MB file, about 1.0 GB RSS [S][R167] | "140+ languages"; Gemma 3 1B IndicGenBench 41.4 (pre-trained) [S][R149] | Gemma 3 1B: BFCL v4 7.17% untuned [S][R157] | Gemma 3 1B int4 on S24 Ultra: **GPU 2,531 / 49 tok/s**; CPU 379 / 55 [S][R167]. Prefill drops at longer contexts [S][R167] |
| Gemma 3n E2B / Gemma 4 E2B | About 2 GB [S][R150]; Gemma 4 E2B: Apache-2.0, audio input [S][R151] | Gemma 4: "35+ languages out-of-the-box"; MMMLU E2B 67.4 [S][R151] | Gemma 4 E2B: τ2-bench 24.5% [S][R151] | 3n E2B on S24 Ultra GPU: 816 / 16 tok/s [S][R146]. Gemma 4 E2B on S26 Ultra GPU: 3,808 / 52 tok/s [S][R146] |
| Qwen3 0.6B / 1.7B | Apache-2.0 [S][R152] | Lists Tamil and Hindi among 119 languages [S][R152] | BFCL v4: 23.93% / 28.41% [S][R157] | Qwen2.5-1.5B on Xiaomi 14 (8 Gen 3): llama.cpp CPU 157 / 34.5; MNN CPU 260 / 45.7 tok/s [V][R168] |
| Llama 3.2 1B / 3B | Llama licence [S][R153] | 8 official languages including Hindi, **not Tamil** [S][R153] | BFCL v4: 10.82% / 21.95% [S][R157] | Xiaomi 14: 1B MNN CPU 322 / 55 tok/s [V][R168]. OnePlus 12 ExecuTorch: 1B 261 / 50 tok/s, RSS 1.9 GB; 3B 90 / 20 tok/s, RSS 3.7 GB [S][R153] |
| Phi-4-mini, SmolLM3-3B, MobileLLM-Pro | 3.8B (MIT) / 3B / 1B (non-commercial) [S][R154–R156] | No Indic languages listed | Phi-4-mini "could sometimes hallucinate function names" [S][R154] | Phi-4-mini on S24 Ultra GPU: 314 / 10 tok/s [S][R146] |
| **Sarvam-1 (2B)** (Sarvam's own) | Card says 2B, metadata 3B; **Sarvam non-commercial licence; base model**, must be fine-tuned [V][R26] | 10 Indic languages **including Tamil**; tokenizer fertility 1.4–2.1 [V][R26] | None | Not measured; GGUF builds exist (llama.cpp) [S][R158] |

**Tool-calling specialists:**
- **Octopus v2** (functional tokens):
  - 99.52% accuracy against GPT-4's 98.57% on 20 Android APIs.
  - 0.38 s per call on an A100.
  - **1.1–1.7 s on an unnamed Android phone.**
  - 100 examples per API still gave 98.1% [V][R123].
- **TinyAgent:**
  - 1.1B model, 12.71% → 78.89% after training on 80K GPT-4-generated examples (about $500).
  - **Tool RAG** (a DeBERTa classifier selecting about 4 tools) cut the prompt from 2,762 to 1,397
    tokens [V][R160].
- **xLAM-2 and Hammer 2.1:** BFCL v4 21–41% at 0.5–3B, but **non-commercial (CC BY-NC) weights**
  [S][R161][R162].
- **ToolACE-2:** 8B, too big for the phone [S][R163].
- **Data needs:**
  - Octopus: 100–1,000 examples per API.
  - Google's Mobile Actions recipe: 9.65K rows.
  - TinyAgent: 80K [S][R164][R160].

**Runtimes:**
- **LiteRT-LM** replaces MediaPipe LLM Inference, which is now deprecated [S][R166].
  - It has a Kotlin API, CPU/GPU/NPU back-ends and constrained decoding for function calls.
  - `Session::Clone()` lets a static prompt prefix be prefilled once [S][R165].
- **llama.cpp** has an Adreno OpenCL back-end and `cache_prompt`, which reprocesses only the suffix
  that differs [S][R174][R175].
- **MNN** has the fastest CPU decode in the Xiaomi 14 comparison [V][R168]. Its authors report CPU
  prefill 8.6× faster than llama.cpp, and GPU prefill up to 25.3× [S][R172].
- **ONNX Runtime GenAI** has an Android CPU path and a QNN execution provider, but no 8 Gen 3 LLM
  figures were found [S][R176].
- **PowerInfer-2** targets 47B-class models and is not relevant at Maya's scale [S][R173].
- **MLC-LLM** on the Xiaomi 14 GPU runs Llama-3.2-1B at 189 prefill / 20 decode tok/s, against 450 / 22.5 for llama.cpp GPU [V][R168].
- **ExecuTorch** figures are in the model table above [S][R153].
- **NPU stacks:** llm.npu reports more than 1,000 tok/s prefill on an 8 Gen 3 [S][R170]; HeteroInfer
  reports 1,092 tok/s [S][R171]. Qualcomm Genie lists Llama-3.2-3B only on 8 Elite-class chips
  [S][R169]. **None is usable on the F6 today.**
- **Finding from the Xiaomi 14 study:** "NPUs excel at compute-bound prefilling, while CPUs outperform
  … in memory-bound decoding" [V][R168].

**Thermals and battery:**
- On an 8 Gen 3, the prime-core frequency is "nearly halved" by round 99 of repeated inference, and
  the temperature rises from about 34 to 42 °C [S][R177].
- A llama.cpp cold start is about 10× slower than a warm one [S][R177].
- Gemma 3 270M int4 used "0.75% of the battery for 25 conversations" on a Pixel 9 Pro (vendor)
  [S][R148].

**Latency of Maya's planner on the phone** [E] (8 Gen 3-class figures above; the F6 will be slower).
Maya's planner prompt is about 2,100 system tokens plus about 700 user tokens, about 2,800 in total
(my count over `Planner.kt` and the eval harness: 8,249 characters of system prompt, 96 of them Tamil
script). Output is about 20–60 tokens.

| Setup | Arithmetic | Decision latency |
|---|---|---|
| Full prompt, Gemma 3 1B, GPU | 2,800 ÷ 2,531 ≈ 1.1 s prefill + 45 ÷ 49 ≈ 0.9 s decode | **≈ 2.0 s**, about 9× slower than the cloud planner |
| Full prompt, FunctionGemma 270M, CPU | 2,800 ÷ 1,718 ≈ 1.6 s + 45 ÷ 126 ≈ 0.36 s | **≈ 2.0 s** |
| Full prompt, Llama 3.2 3B, CPU | 2,800 ÷ 90 ≈ 31 s | **unusable** |
| Prefix kept in the KV cache (about 250 new tokens), Gemma 3 1B, GPU | 0.1 s + 0.9 s | **≈ 1.0 s**; decode now dominates |
| **Fine-tuned, short prompt (100–200 tokens in, 15–30 out), FunctionGemma 270M, CPU** | 0.06–0.12 s + 0.12–0.24 s | **≈ 0.2–0.35 s**; about the same as the cloud planner |
| Fine-tuned, short prompt, Gemma 3 1B, GPU | 0.04–0.08 s + 0.3–0.6 s | ≈ 0.35–0.7 s |
| **Intent classifier instead (MiniLM-class encoder, int8)** | p50 7.3 ms for 128 tokens on 1 Arm thread [S][R186] | **≈ 10–30 ms** with tokenisation [E] |

**Battery per command** [E] (Xiaomi-14-class energy per token [V][R168]; 5,000 mAh at about 3.87 V
≈ 70 kJ):
- Full prompt on CPU: about 45 J per command. At 200 commands a day that is about 13% of the battery.
- Fine-tuned 150-token prompt: about 4 J per command, about 1.2% a day.

**Verdict.**
- **A generative model on this phone is not faster than the Sarvam planner (about 0.22 s).** At best it
  ties, after fine-tuning and with a tiny prompt.
- Its real value is being **offline**, keeping text **on the phone**, and having **no network
  tail**: the planner's p99 is 439–785 ms and its maximum 2.3 s [M].
- For speed, the on-device winner is a **classifier or tagger** (10–30 ms), not a generator. A
  generator is worth it only as the offline fallback.
- **If one is built:**
  - Use FunctionGemma 270M, fine-tuned on about 100–1,000 planner-labelled examples per tool, on
    LiteRT-LM CPU or GPU.
  - Keep `ContactResolver`, validation and repair in Kotlin, and give the model a cloud fallback
    below a confidence threshold.
  - Tamil and Tanglish quality is the open risk: every published evaluation is in English.

### 2c. Classical and neural NLU (intent + slots), on the phone

| Option | How it works | Latency (phone or CPU) | Accuracy evidence | Tanglish / Tamil fit | Size | Effort | Risks |
|---|---|---|---|---|---|---|---|
| Regex grammar (today: QuickIntents, DirectCommands) | Anchored patterns | About 0 ms [M] | 32/33 device scenarios pass [M] | Hand-written Tanglish | — | Done | Brittle to paraphrase |
| fastText / character n-grams | Linear model over subword or character n-grams | Sub-millisecond [E] | fastText classifies 500K sentences among 312K classes in under a minute on a CPU [V][R182]. **Character n-gram SVM won Malayalam-English** (weighted F1 0.95), **but XLM-R won Tamil-English** (0.87) [V][R184] | Robust to spelling noise | Under 1 MB to a few MB (FastText.zip [V][R183]) | S | Weak on structure; no slots |
| JointBERT-style joint intent + slot tagger | Encoder with a classification head plus BIO slot tagging | MobileBERT: 62 ms on a Pixel 4 [V][R185]. MiniLM-L6 INT8 on LiteRT: p50 7.3 ms for 128 tokens on 1 Arm CPU thread (vivo X300, community card) [S][R186] | ATIS 97.9 intent / 96.1 slot F1; SNIPS 98.6 / 97.0 (quoted by DIET) [V][R181]. **MASSIVE ta-IN (XLM-R base): intent 83.5, slot F1 81.1, exact match 72.3** [V][R201] | Fine-tune on Maya's own Tanglish data | 20–120 MB int8 | M | Needs labelled slots; message-body span tagging must be exact |
| Rasa DIET | Transformer over sparse plus dense features | About 80 ms per utterance (hardware not stated) [V][R181] | Within 1–2% of JointBERT; trains about 6× faster [V][R181] | — | — | M | Python and Rasa stack, not Android-native |
| **Multilingual encoders as the backbone** | Fine-tuned for the classifier or tagger | See embedders in 2d | **Tanglish BANKING77 (77 intents, dev macro-F1, community card): LaBSE 91.70, XLM-R 91.55, mmBERT 91.22, MuRIL 90.23, IndicBERT 89.82** [S][R199]. MuRIL was trained on transliterated text but scores low on Latin-script Tamil tasks (entity F1 7.00) [V][R188] | LaBSE and XLM-R lead on Tanglish; check each tokenizer's unknown-token rate on Tamil script first [S][R199] | LaBSE 471M, XLM-R-base about 278M, IndicBERT v2 278M [V][R189] | M | Large for phone int8; the card's test-set defect (69.28) [S][R199] |
| **Distil from the planner (synthetic data)** | The live planner labels thousands of generated Tanglish paraphrases; train the small model on them | — | PromptMix: from 2 real examples per intent plus 50 generated, a DistilBERT scored 79.7 on BANKING77 against 79.9 for GPT-3.5 [V][R205]. CST5: about 100 seeds gave "up to 20× less labeled data" for Hinglish parsing [V][R204]. Synthetic data is "less helpful" for close intents [V][R206]. Dual encoders beat BERT-Large with 10–30 examples per intent [V][R207] | Teacher is Sarvam itself (95.6% on the corpus) | — | M | Close intents (call vs WhatsApp call, message vs ask) stay with the planner or rules |

Every row except the regex grammar puts a small model on the phone (⚑, but 1–120 MB, not an LLM).

**Datasets.**
- MASSIVE has Tamil and Hindi, in native script only [V][R201].
- Speech-MASSIVE has no Indian languages [V][R202].
- Hinglish-TOP / CST5 covers Hinglish [V][R204].
- GLUECoS, LinCE and DravidianCodeMix have no intent tasks [V].
- **No public Tanglish command or intent dataset was found.** Maya's 555 commands are the only
  relevant test set and must be kept held out.

### 2d. Retrieval and semantic routers

| Option | How it works | Latency | Accuracy evidence | Tanglish fit | Size | Effort | Risks |
|---|---|---|---|---|---|---|---|
| **Embedding k-nearest-neighbour router** (aurelio `semantic-router` pattern) | Embed example commands per route; route to the nearest, above a threshold | "Decides in milliseconds" (no figures) [S][R209] | Without a threshold "the best route always wins, however weak"; calibration needs "tens of labelled queries" (Platt) or "hundreds" (isotonic). In the docs' example a threshold lifts accuracy from 0.75 to 0.875 [V][R209] | Depends on the embedder | Embedder plus an index of a few KB | S | One global threshold fails; use one per route (vCache: per-prompt thresholds gave up to 12.5× more hits and 26× fewer errors [V][R220]) |
| **Romanised-Indic embedders** ⚑ (small, on-device) | Students distilled so romanised and mixed text lands near native script | No phone figures | Dakshina romanised → native R@1 (community cards): **indic-e5-small 0.931 overall, 0.845 Tamil** (47M, 53 MB int8, MIT) [V][R196]; **indic-embed-small 0.993 overall, 0.99 Tamil** (140M) [S][R197]; bge-m3 0.53–0.61 (Tamil 0.47); LaBSE about 0.48–0.51; multilingual-e5-small about 0.40–0.48 [S][R197][R196] | **Best published fit for Tanglish** | 53–282 MB | S | Self-reported; untested on intents |
| EmbeddingGemma (308M) ⚑ (on-device model) | General multilingual embedder, 100+ languages | "<15 ms (256 tokens) on EdgeTPU" [S][R194]. **INT8 ONNX on a Snapdragon 8 Gen 3 CPU: 374 ms warm per 128-token query, 1.82 GB peak** (community report) [S][R187] | — | Not trained for romanised Tamil | <200 MB RAM quantised [S][R194] | S | **Too slow on CPU**; GPU and NPU untested |
| **Sarvam-hosted embeddings** (`embeddinggemma-2`) | Cloud embedding API | Network round trip (unmeasured) | — | — | — | S | Adds a call; no gain over the planner unless batched |
| **Sarvam Prism as a router** | Ask a `choice` question over the tool list with calibrated probabilities (2a-1) | 44 ms server median plus network [S][R19] | Calibrated (2a-1) | Hinglish named; Tanglish not named [S][R6] | Cloud | S | Fewer Indian-language answers clear 0.9 (38.4%) [S][R6] |
| SetFit few-shot classifier | Contrastive fine-tune of a sentence encoder, then a head | About 2 ms (W5H2 key, hardware unstated) [S][R74] | 91.1% ± 1.7% on MASSIVE with 8 examples per class [V][R74]; "an order of magnitude faster to train" [V][R208] | Inherits the embedder's Tanglish fit | Same as the encoder | S | — |
| Out-of-scope rejection | A "none of these" class plus thresholds | — | On CLINC150, classifiers "struggle to identify out-of-scope queries" [V][R213]; nearest-neighbour DNNC is competitive at 10 examples per intent [V][R214] | — | — | S | Noise and fragments must route to `ask` or to the planner |

Production precedent: NeMo Guardrails has an `embeddings_only` mode with a similarity threshold and
a fallback intent [V][R212]. vLLM Semantic Router uses a ModernBERT classifier, but at 601–780 ms on
CPU for about 500 tokens (9–14 ms on GPU) [V][R211]. **Model size and hardware dominate router
latency on a phone.**

### 2e. Cascades, routers and speculation

**Cascades: small first, large on doubt.**
- RouteLLM cuts cost "by over 2 times in certain cases" [V][R215].
- FrugalGPT matches GPT-4 with "up to 98% cost reduction" [V][R216].
- AutoMix gives more than 50% lower cost at comparable performance [V][R217].
- Hybrid LLM (edge plus cloud) makes "up to 40% fewer calls to the large model, with no drop in
  response quality" [V][R218].
- "Why Agent Caching Fails": a five-tier cascade "handles 85% of interactions locally" [V][R74].
- **On calibration:** large models are well calibrated on multiple-choice questions, but less so on
  new tasks [V][R219]. Prism's published calibration is the strongest calibration evidence available
  for Indian languages [S][R6].

**Speculation: start before the turn ends.**

| Mechanism | Evidence | Fit for Maya |
|---|---|---|
| **Predictive ASR** (Alexa): predict the full utterance from a prefix and prefetch | **28% of utterances predicted correctly at a 20% downstream overhead, saving 356 ms on average on a hit**; or 23% at 8% overhead and about 300 ms. Upper bound 57% (Interspeech 2023) [V][R222] | Maya's commands are short and formulaic, and PlanCache templates are exactly the predictor [E] |
| **LiveKit preemptive generation** | On by default: it starts the LLM "as soon as a final transcript arrives, before the turn is confirmed" and cancels if the transcript changes. It skips turns over 10 s, and "doesn't always reduce latency" [V][R221] | Same pattern for Maya: Sarvam final (or a stable partial), then the planner, while the end-of-turn model decides |
| **Speculative tool execution on Android** | Galaxy S26 Ultra, Llama-3.2-3B on the NPU. Rules on partials predict tool calls and only read-only tools run early: **median time to first audio fell from 5.79 s to 4.60 s**. An LLM predictor was more accurate (F1 59.9 vs 39.4) but finished too late [V][R223] | Confirms the rule: speculate *reads*, never *writes*. Calls and sends wait for the final and the spoken yes |
| Drafting replies while the user speaks (PredGen, LTS-VoiceAgent) | PredGen roughly halves latency in simulation [V][R224]. LTS-VoiceAgent starts reasoning on meaningful prefixes [V][R225] | Research-grade |
| **Working while Maya speaks** | Ultravox runs read-only, repeatable tools early, while state-changing tools wait; default timeout 2.5 s [V][R226]. Running tools in parallel with speech [V][R227] | Speak "Sari, Vikram-kku…" while the contact resolves and the deep link opens |
| Several ASR hypotheses | Using several hypotheses improves intent accuracy over the top one alone [V][R228] | Only if Sarvam exposes alternatives (not documented) [U] |

**Maya-specific note.** `research/06` estimated about 0.2 s from speculation and set it aside because
partials and finals differ on contacts and message text. With an end-of-turn model, the partial
that triggers speculation is the one that ended the turn, so the remaining differences are
finalisation edits.
- **Measure the partial-to-final edit rate per slot** before building speculation.
- **Expected value [E]:** about 0.2–0.35 s saved on roughly 25–50% of planner-path commands, at
  10–20% extra planner calls. That fits the 60 requests/min pay-as-you-go limit for one user.

### 2f. Turn-taking: ending the turn sooner, and barge-in

The single biggest block of waiting is the 1.0 s silence wait (section 1).

**Maya already has half the mechanism** [R1]:
- `StreamingStt` runs with `endpointing=vad`, `silence_duration_ms=1000` and `stream_type=fast`.
- The recorder stops either when the server's final arrives and `DirectCommands.looksUnfinished` is
  false, or after 1.0 s of local silence (2.2 s if the command looks unfinished).
- `awaitFinal` then sends `{"event":"end"}`, which finalises what is buffered.
- Partial transcripts are delivered, but `MayaService` passes no `onPartial` handler, so they are
  unused today.

So **the lever is *when* the recorder stops**. Every option below decides that moment. If one
socket is ever kept open across turns, `endpointing=manual` with `{"event":"flush"}` "force-finalizes
buffered audio without waiting for speech_end" [V][R3].

| Option | How it works | Latency / size | Accuracy evidence | Tamil / Tanglish fit | Cost / privacy | Effort | Risks |
|---|---|---|---|---|---|---|---|
| Fixed silence (today) | Server VAD `silence_duration_ms=1000`; local 1.0 s, or 2.2 s after an unfinished sentence | About 1.2 s after the last word [M] | — | Language-neutral | Free | — | Slow on every turn |
| **Silence tuned per state** | Short wait (about 0.4–0.5 s) after a command the grammar sees as complete; about 0.3 s in yes/no windows; keep 2.2 s for unfinished ones | 0 ms of compute | Not measured. LiveKit's own defaults drop to 0.3 s minimum and 2.5 s maximum once a turn model is present [V][R15] | Uses Maya's existing Tanglish grammar | Free, local | S | Cutting off a slow speaker. Mitigated by the spoken yes/no before every call and send |
| **Audio end-of-turn model: TamilEOT** (Smart Turn v3 recipe, trained on Tamil) | Whisper-tiny encoder + binary head on the last 8 s of audio, run when VAD sees silence | 8.7 MB int8; 83 ms p50 inference-only on an i5 laptop CPU; 120–155 ms through a live adapter [S][R12]. Phone timing unmeasured | 83.71% accuracy, ROC-AUC 0.905 on 4,168 held-out clips from 30 unseen calls, against 70.30% / 0.751 for Smart Turn v3.2 zero-shot [S][R12] | **Tamil-specific.** Trained on narrowband telephone calls; "wideband or close-mic speech is out of distribution" [S][R12] | Local, BSD-2 | M | Domain shift (phone mic, Tanglish commands); int8 graphs need onnxruntime ≥ 1.24 [S][R12] |
| **Audio end-of-turn model: Smart Turn v3.2** | Same architecture, about 8M parameters | 8 MB int8 on CPU; "as little as 10 ms on some CPUs"; about 65 ms on a Pipecat Cloud instance [S][R11] | Per-language figures published by the project (Hindi 90.11% accuracy, quoted by [R12]) | 23 languages including Hindi, Bengali and Marathi; **not Tamil** [V][R11] | Local, BSD-2; open data and training code [V][R11] | S–M | Tanglish not covered; fine-tune with TamilEOT data plus Maya's own recordings |
| Text end-of-turn model (LiveKit, deprecated) | Small LM over the transcript | 396 MB; about 50–160 ms per turn on CPU [V][R15] | Hindi: 99.4% true-positive, 96.3% true-negative rate [V][R15] | 14 languages, Hindi but **no Tamil** [V][R15] | Local | M | Large for a phone; deprecated |
| LiveKit multimodal turn detector (v1 in the cloud, v1-mini local) ⚑ | Audio plus the agent's last message | v1-mini: about 310–340 MB of memory [V][R15] | Published on eot-bench (not read) [U] | 14 languages, no Tamil [V][R15] | v1 is a LiveKit cloud call | M | Wrong languages; large |
| Voice Activity Projection (VAP) | Predicts future voice activity continuously from two-channel dialogue audio (CPC + transformers) | "Real-time with CPU settings" [V][R22] | A multilingual model (English, Mandarin, Japanese) matches monolingual ones [V][R23] | No Indic training data | Local | L (research code, needs Tamil data) | Research-grade |
| **Fine-tune on Maya's own audio** | Label end-of-turn boundaries on the phone from Maya's own sessions: "user kept talking" against "turn ended" | Same as Smart Turn / TamilEOT | — | Best possible fit: this user, this mic, Tanglish | Labels stay on the phone; training is offline | M | Needs consent and an opt-in data path |

**Pitfall: language tags.** A LiveKit community helper for Indian telephony keeps the TamilEOT model
active "when code-mixed Tamil gets reported as en-IN". Without that, it "silently falls back to
fixed timing". It also caps the maximum wait at 1.2 s in yes/no and slot-picking phases [S][R27].
Maya's language choice must therefore not depend on Saaras's `language` field for Tanglish.

**Barge-in.** Sarvam advises driving barge-in "off `vad.speech_start` or early partials, not
`transcript.final`" [V][R3]. TTS over WebSocket has no server-side cancel, so barge-in closes the
socket (`research/references.md`, note 15d). Android's `AcousticEchoCanceler` must stop Maya's own
TTS from triggering the VAD. AEC quality on HyperOS is unmeasured (`research/04`, gap 3).

**Recommendation.**
- Run Silero VAD, then a grammar completeness check, then an end-of-turn model: TamilEOT-tiny for
  Tamil and Tanglish, Smart Turn v3.2 for English and Hindi.
- When it fires, stop the recorder at once. That sends `end` and finalises the transcript; on a
  long-lived socket, `flush` does the same.
- Use per-state thresholds, and keep a 2.2 s ceiling after unfinished commands.
- Judge it on recordings of the real user. Two numbers matter: the *false-cut rate*, and the median
  last-word-to-final delay.

### 2g. End-to-end SLU and speech-to-intent

Can Maya skip "STT final, then planner" and go from audio straight to a tool call?

#### 2g-1. Sarvam's speech LLMs

| Model | What it is | Fit for Maya |
|---|---|---|
| `saaras:v4` (in use) | Already an audio LLM: an audio encoder plus a "Sarvam-3B" hybrid state-space decoder trained from scratch. Time to first token "below 150 ms" [S][R16]. Keyterm prompting gives 16.03% WER on IndicContextEval L5 [S][R16]. Accepts a `prompt` terminology hint [V][R3] | Outputs transcripts only, with no intents [V][R29]. A plain `prompt` hint (for example the expected answer type) is worth testing |
| **Sarvam Audio** | "An audio extension of Sarvam 3B" with context-aware transcription. Includes **speech-to-command**: it "infers a function name and its parameters directly from audio" (example: `payBill` with biller, account and amount) [S][R25] | **The Sarvam-native end-to-end speech-to-intent path, if it ships to the API.** The launch blog (Feb 2026) said "available soon on the Sarvam Dashboard". No model ID or endpoint was found in the docs today [U]. Track it |
| Shuka v1 | Saaras v1 encoder + Llama-3-8B-Instruct, joined by a projector of about 60M parameters. Only the projector was fine-tuned, on fewer than 100 h of English and Hindi; other languages are zero-shot. 9B parameters, `llama3` licence, no function calling, not deployed [V][R24] | Not a fit: too big for the phone, research-grade |
| Sarvam Edge (on-device) ⚑ (on-device, but Sarvam's own) | STT: 74M parameters, about 294 MB FP16, time to first token under 300 ms, real-time factor about 0.12 on a Snapdragon 8 Gen 3. TTS: 24M, about 60 MB, 260 ms to first audio on a Galaxy S25 Ultra. Translation: about 150M, about 334 MB, about 200 ms to first token. **No on-device LLM is named** [S][R10] | Offline STT and TTS only, through a commercial partnership ("Contact Us"); no public SDK [V][R10] |

#### 2g-2. Other end-to-end systems ⚑

| System | Evidence | Tamil / Tanglish |
|---|---|---|
| ASR-then-NLU against end-to-end (research) | NVIDIA's end-to-end model reaches 90.14% intent accuracy on SLURP and beats a cascade "unless an oracle ASR model is provided" [V][R229]. **Speech-MASSIVE zero-shot: the cascade beats end-to-end (69.10 vs 57.07 / 62.24)** [V][R202] | No Indian languages |
| Audio2Tool (2026): speech models against ASR+LLM pipelines on tool calls | Qwen3-Omni-30B scores 92.4 on simple commands, 74.7 multi-intent, 41.7 blended. Whisper + Gemma-27B scores 87.9 / 62.8 / 50.5. "Speech models do not yet consistently outperform strong ASR–LLM pipelines" [V][R231] | — |
| Gemini Live (native audio, async function calls) ⚑ | Lists ta-IN and hi-IN [S][R126]. "Async function calls without dead air" [S][R125]. **p95 from end of speech to reply audio: 1,253 ms** (Gemini 3.8 Live, English bank-call test without tools, US) [V][R103] | No published Tamil quality numbers; sends raw audio to Google |
| OpenAI GPT-Realtime-2 ⚑ | Several tools at once [S][R127]. p95 1,700 ms for GPT-Live-1 (Coval) [V][R103]. $32 / $64 per 1M audio tokens [S][R131] | Only a vendor testimonial on Tamil WER [S][R127] |
| Qwen3-Omni, Ultravox, Voxtral ⚑ | Qwen3-Omni: speech input in 19 languages, no Hindi or Tamil, function calling listed as future work [V][R232]. Ultravox v0.6: Hindi WER 29.74 → 10.34, no Tamil [V][R233]. Voxtral: calls functions straight from speech, Hindi supported [V][R234] | No Tamil |
| Picovoice Rhino ⚑ (on-device) | Speech-to-intent from fixed YAML grammars [V][R230] | No Hindi or Tamil listed [V][R230] |

**Verdict.**
- End-to-end speech-to-intent is **not viable for Tanglish today**.
- The cloud native-audio models have about 1.25 s p95 to the first reply audio, which is no faster
  than Maya's chain, and they break both the preference and the privacy model.
- The one to watch is **Sarvam Audio's speech-to-command** (2g-1).

### 2h. Memory and replay

| Option | How it works | Gain | Evidence | Tamil fit | Cost / privacy | Effort | Risks |
|---|---|---|---|---|---|---|---|
| **PlanCache (today)** | A successful plan becomes a word template with slots (contact, text, number, query). Exact match replays it with no model call; 64 entries, least recently used evicted | Model call skipped (about 0.22 s saved) [M] | `research/10` | Tamil endings normalised | Local; stores no names or bodies | Done | Only exact phrasings hit |
| MobileGPT-style task memory | Explore, select, derive, recall | −62.5% latency and −68.8% cost on tasks already learned, against a GPT-4 baseline [V][R86] | Verified in `research/references.md` | n/a | Local | — | — |
| Agentic Plan Caching | Exact keyword match on the task, then a small model adapts the stored plan | −50.31% cost and −27.28% latency at 96.61% of the best accuracy. Hit rate rises from 14% to 46% as the cache fills to 100 entries. **Fuzzy matching raised hits to 64% but cut accuracy to 77%; semantic caching gave false hits** [V][R73] | NeurIPS 2025 | n/a | — | M | False hits |
| **Canonical intent key** ("Why Agent Caching Fails") | Replace fuzzy or semantic matching with a structured intent key from a few-shot classifier | GPTCache reached 37.9% accuracy and APC 0–12%. A SetFit key with **8 examples per class reached 91.1% ± 1.7% on MASSIVE in about 2 ms**, against 68.8% for a 20B LLM at 3,447 ms. A five-tier cascade "handles 85% of interactions locally" [V][R74] | Abstract read | MASSIVE has Tamil (see 2c), but not Tanglish | Local | M | Benchmark is not Maya's corpus |
| User-specific few-shot | Put the user's own past successful commands for the same intent into the planner prompt as worked examples | Better fit to personal phrasing; costs input tokens [E] | LearnAct: one demonstration took Gemini-1.5-Pro from 19.3% to 51.7% (offline GUI tasks) [V][R76] | Learns this user's Tanglish | The examples include names, which the planner already receives | S | Bigger prompt; examples go stale |
| Preferred app per intent | Learn "music → Spotify", "ride → Rapido" from use and corrections | Fewer `ask` turns | `research/10` "Next" | n/a | Local | S | — |

**Take-away.**
- Exact keys beat fuzzy keys; the evidence from [R73] and [R74] agrees.
- Keep PlanCache exact, but **key it on a canonical intent produced by the on-device classifier**
  (intent plus slot types) instead of on surface words. Then "Amma-kku call pannu", "call Amma" and
  "Amma ko phone lagao" share one template.
- Keep re-resolving the contact and keep the yes/no before every call and send.

### 2i. The GUI-agent half (leftover screen tasks)

The screen agent takes about 1.06 s per step at p50, and the LLM is only about 20% of that [M]. About
16% of the corpus plans are `open_app + ui_task` (88 of 545 parsed results; my tally of
`research/evals`).

| Option | How it works | Latency | Accuracy evidence | Fit | Effort | Risks |
|---|---|---|---|---|---|---|
| **Cloud decider on the accessibility tree (today)** | One `sarvam-105b-conversations` call per step on the trimmed tree | About 1 s per step [M] | 32/33 dry-run device scenarios pass (`research/12`) | Tree text is in the app's own language | Done | Flaky on YouTube "first result" |
| On-device VLM agent ⚑ | A 3–4B VLM on the phone's NPU decides each step | **2–5 s per step on chips newer than the F6's.** BlinkAgent: 2.05 s per step at 49.3% success on a Galaxy S26 Ultra NPU, 7.02 GB peak memory [V][R59]. DroidPrefill (Snapdragon 8 Elite Gen 5): prefill 1,473 tokens/s but decode 17.9 tokens/s, about 5 s per step, 23–38% success on easy AndroidWorld tasks [V][R60] | Weaker than the cloud decider | **Not a fit today** | L | Slower, less accurate, heavy memory |
| Small grounding VLMs as the vision fallback ⚑ (unless hosted by Sarvam) | Find a target element from a screenshot | — | ScreenSpot-Pro: UI-TARS-1.5-7B 49.6 [V][R41]; Ferret-UI Lite 3B 53.3, with 28.0 on AndroidWorld [V][R45]; GUI-Owl-7B 66.4 on AndroidWorld [V][R46]; ShowUI-2B 75.1% zero-shot grounding [V][R43]. The OS-Atlas abstract gives no scores, and its 4B/7B sizes are unverified [U][R53]. Maya's current fallback `qwen38-27b` reports 81.9 on AndroidWorld (self-reported) [S][R55] | Current fallback already strong | — | Self-reported numbers |
| **Cut steps and waits** | Settle on accessibility events instead of fixed 350 ms polls; several actions per reply (tap, type, enter); a short action format (AgentCPM-GUI uses about 9.7 output tokens per action [V][R51]); choose among on-screen candidates (V-Droid [R87]); start the next call while the current action settles (PastForward: 1.63–2.36× faster steps [V][R62]) | Attacks the 80% of the step that is not the model | Speculative next action: up to 55% correct guesses and up to 20% lower latency [V][R70] | Language-neutral | M | Pipelined steps need a rollback check |
| **Screen-skill cache** (beside PlanCache) | Key on app, screen signature and goal pattern; store element ids and labels, not coordinates; check that the element exists and the screen has settled before each replayed step | AppAgentX: steps 9.1 → 5.7, task time 147 s → 60 s, success 41.7% → 62.5% [V][R68]. Plan caching −27% latency [V][R73] | A replay study found **17% of scenarios could not be replayed reliably, mostly through timing** [V][R79] | Language-neutral | M | UI changes; delete a skill on failure |
| Learn from one demonstration (a caregiver does it once) | Store the trajectory as a skill | LearnAct: one demonstration took Gemini-1.5-Pro from 19.3% to 51.7% offline and UI-TARS-7B from 18.1% to 32.8% live [V][R76] | — | Good for repeated chores | M | Demonstrations need privacy care |
| Decomposition (Minitap, Mobile-Agent-E) | Split planner, sub-goal tracker, decider and verifier; keep long-term "tips and shortcuts" | Minitap: 281 s per task (IQR 166–571 s) against 137 s for a single agent, about $1.26–1.32 per task; moving every role except the decider to Qwen3-VL-8B gives $1.12 [V][R67]. **Slower per task, but far more reliable** (98% on AndroidWorld; `research/references.md`) | Mobile-Agent-E: +22 points on its own benchmark from Tips and Shortcuts memory [V][R75] | Use for hard, long tasks only, never on the voice fast path | M–L | Cost and latency per task |
| Set-of-Mark "show numbers" fallback | Number the clickable elements on an overlay; the user says "anju" / "5" to tap (Voice Access style) | **No model call**, so instant; the grammar matches numbers in Tamil, Hindi and English | Set-of-Mark prompting [R2]; `research/04` gap 1 | Deterministic, so it works whenever the agent fails | S–M | Many elements on dense screens |
| Android AppFunctions | Apps expose functions to agents | — | Calling *other apps'* functions needs the privileged `EXECUTE_APP_FUNCTIONS`, "granted only to authorized system assistants" (experimental, Android 16+) [V][R80][R81]. The ML Kit GenAI Agent API has an "app trusted" level, under which a target app names the agent packages it trusts [V][R82]. App Actions are deprecated [V][R83] | Not usable unless each app names Maya | — | Platform-gated |
| Accessibility tree or vision | — | Tree ≈ 4,000 tokens raw, ≈ 1,830 trimmed; a 512×512 screenshot ≈ 900–1,300 tokens [V][R60]; full-resolution screenshots with history ≈ 5,646 visual tokens, against ≈ 1,375 at 540×1200 [V][R59] | AndroidWorld M3A: text beat screenshots for GPT-4 Turbo (30.6 vs 25.4) but not for Gemini 1.5 Pro (19.4 vs 22.8) [V][R65]. AndroidLab: GPT-4o did better with screenshots (31.16 vs 25.36) [V][R66]. **The best input depends on the model** | Tree text keeps Tamil labels exactly | — | — |

**Policy note (for a Play release, not for sideloading).**
- Google Play prohibits Accessibility API use that "enables an app to autonomously initiate, plan,
  and execute actions or decisions".
- Apps flagged `isAccessibilityTool="true"` "are exempt from this prohibition" when that "is for the
  app's core purpose of assisting people with disabilities" [V][R85] (policy update effective
  2025-10-30 [V][R84]).
- Maya fits the exemption, but it must declare it.

**No benchmark of Indian-language app screens exists.** In other languages the gap from English is
11–18 points (MPR-GUI [V][R57]). Maya should build its own small set: Swiggy, Zomato, WhatsApp and
YouTube with the phone set to Tamil and to Hindi.

---

## 3. Decision matrix

**How to read it.**
- Each option is scored 1–5, where **5 is best**. For effort, 5 means days of work; for risk, 5 means
  low risk.
- **Latency** is the change in last-word → first-sound or decision time for the commands the option
  covers.
- **Accuracy** is the expected quality on Maya's kind of commands, judged from the evidence in
  section 2.
- **Code-mix** is the strength of the evidence on Tanglish and Tamil.
- **Privacy:** 5 means the text stays on the phone.
- Scores are my judgement from the cited evidence, not measurements. Section 4.4 lists the
  experiments that would replace them with numbers.
- **⚑** marks options that break the "Sarvam plus minimal on-device" preference.

| # | Option | Latency | Accuracy | Code-mix | Cost | Privacy | Offline | Effort | Risk | Total | Note |
|---|---|---|---|---|---|---|---|---|---|---|---|
| **Turn-taking** |||||||||||
| T1 | Per-state silence from partial-transcript grammar (no model) | 4 | 3 | 4 | 5 | 5 | 5 | 5 | 3 | 34 | About −0.5 s on complete commands; false cuts are the risk |
| T2 | TamilEOT-tiny / Smart Turn v3.2 ONNX ⚑ (small) | 5 | 3 | 3 | 5 | 5 | 5 | 4 | 3 | 33 | 8–9 MB; Tamil model trained on telephone audio |
| T3 | LiveKit turn detector (cloud v1 or local mini) ⚑ | 4 | 4 | 1 | 3 | 3 | 2 | 2 | 3 | 22 | No Tamil; 300+ MB |
| T4 | VAP models | 4 | 2 | 1 | 5 | 5 | 5 | 1 | 2 | 25 | Research-grade; no Indic data |
| **Deciding** |||||||||||
| D1 | Planner as today (`105b-conversations`, JSON mode) | 3 | 5 | 5 | 4 | 3 | 1 | 5 | 4 | 30 | 95.6% on the corpus; p99 439–785 ms |
| D2 | Planner + strict schema + cached stable prefix + compact keys | 3 | 5 | 5 | 5 | 3 | 1 | 4 | 4 | 30 | Cost ÷2 (2027 prices) to ÷5 (introductory); fewer repairs |
| D3 | **Speculative planner on stable partials** | 4 | 5 | 5 | 4 | 3 | 1 | 3 | 3 | 28 | Hides 0.2–0.35 s on a hit; never execute writes early |
| D4 | Prism Decisions API (routing, yes/no) | 3 | 3 | 3 | 5 | 3 | 1 | 4 | 3 | 25 | Calibrated; Tanglish not named; only 38.4% of Indic answers clear 0.9 |
| D5 | Sarvam-hosted `gemma4` (31B) as planner | 3 | 3 | 2 | 3 | 3 | 1 | 5 | 3 | 23 | "Fastest answers" claim untested; Indic quality unknown |
| D6 | Groq / Cerebras fast open models ⚑ | 2 | 3 | 2 | 4 | 2 | 1 | 4 | 2 | 20 | About 100 ms in the US, about 300 ms from India [E] |
| D7 | Claude Haiku 5.5 / GPT-6 Luna on Bedrock India ⚑ | 2 | 4 | 3 | 4 | 3 | 1 | 4 | 2 | 23 | Good teachers and references; 0.5–0.6 s |
| D8 | Gemini 3.x Flash ⚑ | 2 | 4 | 3 | 4 | 2 | 1 | 4 | 2 | 22 | 97.1% on Pipecat at about 0.8 s |
| D9 | On-device generative planner, 1–3B, full prompt ⚑ | 1 | 2 | 2 | 5 | 5 | 5 | 2 | 2 | 24 | 2–30 s on this class of phone |
| D10 | On-device fine-tuned FunctionGemma 270M, short prompt ⚑ | 3 | 3 | 2 | 5 | 5 | 5 | 2 | 3 | 28 | About 0.2–0.35 s; Tanglish unproven; best offline fallback |
| D11 | Gemini Nano / AICore ⚑ | – | – | – | 5 | 5 | 5 | – | 1 | – | **Not available on the POCO F6** |
| D12 | fastText / character n-gram intent classifier | 5 | 2 | 3 | 5 | 5 | 5 | 5 | 3 | 33 | Tiny baseline; no slots |
| D13 | **Distilled encoder intent + slot model** (MiniLM / e5 class) ⚑ (small) | 5 | 4 | 4 | 5 | 5 | 5 | 3 | 3 | 34 | 10–30 ms; act only above a threshold |
| D14 | **Romanised-Indic embedding k-NN router** (indic-e5-small) ⚑ (small) | 5 | 3 | 4 | 5 | 5 | 5 | 4 | 3 | 34 | 53 MB; best Tanglish alignment published |
| D15 | **Canonical-intent PlanCache (SetFit key)** | 5 | 4 | 4 | 5 | 5 | 5 | 4 | 4 | 36 | Exact keys beat fuzzy; builds on PlanCache |
| D16 | Cloud native-audio (Gemini Live, GPT-Realtime) ⚑ | 2 | 3 | 2 | 3 | 1 | 1 | 2 | 2 | 16 | About 1.25 s p95 to audio; raw audio leaves for a US vendor |
| D17 | Sarvam Audio speech-to-command (when shipped) | 4 | 3 | 4 | 4 | 3 | 1 | 3 | 2 | 24 | Not yet in the API docs |
| **Speaking** |||||||||||
| S1 | **Pre-synthesised confirmations + earcon** | 5 | 5 | 5 | 5 | 4 | 4 | 5 | 4 | 37 | About −0.3 s; also cuts TTS spend |
| **Screen agent** |||||||||||
| G1 | Cut steps and waits (event settle, multi-action, candidate choice, pipelining) | 4 | 4 | 5 | 4 | 3 | 1 | 3 | 3 | 27 | The model is only about 20% of each step |
| G2 | Screen-skill cache + learn from one demonstration | 5 | 3 | 5 | 5 | 4 | 3 | 3 | 3 | 31 | Timing is what breaks replays |
| G3 | On-device VLM screen agent ⚑ | 1 | 2 | 2 | 5 | 5 | 5 | 1 | 2 | 23 | 2–5 s per step on newer chips |

**Reading the totals.**
- The highest-scoring options are cheap, local and Sarvam-compatible: **S1, D15, T1, D13, D14, T2
  and D12**.
- They do not *replace* the planner. They **shrink how often, and how visibly, it is waited on**.
- The planner variants (D1–D3) keep the best accuracy and code-mix scores and stay the backbone.

---

## 4. Recommended architecture

### 4.1 Principle

**Compile the LLM's understanding ahead of time. Do the cloud planning while the user is still
speaking. Make the first sound without waiting on a model.**

The planner's intelligence stays the source of truth. It is used in three ways:
- **live,** for new or ambiguous commands;
- **speculatively,** on stable partial transcripts during the end-of-turn wait;
- **offline,** as a teacher that labels synthetic Tanglish data. Small on-device models and an
  intent-keyed PlanCache then answer the common cases in milliseconds, and abstain when unsure.

### 4.2 Candidate architectures

| | **A. Sarvam-native, latency hidden** (recommended first) | **B. A plus a distilled on-device router** (recommended second) ⚑ small on-device models | **C. On-device function-calling model** (experiment only) ⚑ |
|---|---|---|---|
| End of turn | Silero VAD → a completeness check on partial transcripts (QuickIntents / DirectCommands / `looksUnfinished`) → TamilEOT-tiny or Smart Turn v3.2 ONNX (about 9 MB) → stop the recorder and send `end`/`flush` | Same | Same |
| Decide | Rules → PlanCache → **speculative planner on the stable partial** → planner on the final if the partial was wrong. `sarvam-105b-conversations` with a strict `json_schema`, a stable cached prefix and compact keys. Prism for calibrated yes/no confirmations | Rules → **on-device intent and slot model** (an encoder of 47–140M parameters, distilled from the planner, with calibrated thresholds per intent and a "none" class) → canonical-intent PlanCache → speculative planner → planner | A fine-tuned function-calling model of under 1B parameters on the phone, generating the plan from a short prompt, with the cloud planner as fallback |
| Speak | Earcon at end of turn; **pre-synthesised templated confirmations** ("Amma-kku call pannattuma?") for frequent contacts and apps; streamed TTS when the message text must be read back | Same | Same |
| Latency, last word → first sound [E] | Grammar path ≈ 0.35–0.5 s; planner path ≈ 0.7–0.8 s on a speculation hit and ≈ 1.0–1.1 s on a miss (today ≈ 1.3–1.6 s) | Same as A for rule hits; router hits ≈ 0.35–0.5 s. Also cuts the planner's tail (p99 439–785 ms, max 2.3 s [M]) | Depends on decode speed on the phone (see 2b); probably no faster than A on the F6 |
| Accuracy | Same planner, so 95.6% on the corpus [M]; strict schema should cut parse and repair failures | Router acts only above a threshold set for **≤ 1% wrong actions**; everything else goes to the planner | Unknown; small models trail on Tanglish |
| Privacy | Unchanged (the transcript and up to 6 contact names go to Sarvam) | Commands the router handles never send their text to a planner (STT still sees the audio) | Best (apart from STT) |
| Offline | No | Partly: instant rules plus router intents run offline, but STT is still cloud unless on-device STT is added (Sarvam Edge through partnership, or Android's on-device recogniser, whose Tamil support is unverified; `research/04`) | Partly, same STT caveat |
| Effort | S–M | M (data generation, training, an Android runtime for the encoder) | L |
| Main risks | Cutting off a slow speaker; a speculative plan used when the final differs (mitigated: never *execute* a write before the final transcript and the spoken yes) | Wrong-intent actions (mitigated by thresholds and the yes/no gate); model upkeep | Speed, RAM, battery, Tanglish quality |

**Track D (watch, no build yet): Sarvam Audio speech-to-command.** If Sarvam exposes it, it could
replace "STT final + planner" with one audio-to-tool-call hop [S][R25]. Test it on recorded Maya
commands with candidate contacts given as context.

### 4.3 Do this first

Ordered by gain against effort. Every step is reversible, and none changes the safety gates.

1. **Instrument the budget.**
   - Log per-stage timestamps, metadata only: last-word time (the realtime API's word timestamps,
     `timestamp_granularity=word` [V][R3]), local VAD end, recorder stop, `transcript.final`,
     decision ready, first audio byte, action dispatched.
   - Without these, no later change can be judged.
2. **Shorten the end of turn without a new model.**
   - Pass `onPartial` (unused today) into the listening loop.
   - When the latest partial already matches a complete instant rule or direct call, stop the
     recorder after about 0.4–0.5 s of silence instead of 1.0 s. Keep 2.2 s when `looksUnfinished`
     is true. In yes/no windows, use about 0.3–0.35 s.
   - `awaitFinal` already sends `end`, which finalises the transcript.
   - Expected: about 0.5 s off most instant-rule and direct-call commands [E].
3. **Pre-synthesise the confirmations.**
   - Templates × the top contacts and apps, cached as WAV in the existing phrase cache.
   - Play the existing `LISTEN_END` earcon the moment the turn ends.
   - Expected: about 0.3 s off every confirmation that needs no message text [E].
4. **Planner hygiene on the same model.**
   - Move every stable part of the prompt (rules, worked examples, installed apps, personal facts)
     into one fixed prefix, ahead of the command, previous command and contacts. Today the app list
     sits after the command.
   - Switch to `response_format: json_schema` with `strict: true` [V][R7], or native `tools` with
     `tool_choice: required`.
   - Keep `max_tokens` small. Shorten keys only if the schema change makes it free.
   - Expected: planner cost falls to about one fifth at introductory prices, or about half at
     the changelog's 2027 prices. The latency gain is uncertain and must be measured. There should
     be fewer parse-and-repair paths.
5. **Add the TamilEOT / Smart Turn v3.2 ONNX end-of-turn model** (about 9 MB int8, open, BSD-2) on top
   of step 2, for commands the grammar cannot judge. Tune the false-cut rate on recordings of the
   real user.
6. **Speculative planning** on the stable partial, for commands headed to the planner.
   - A partial counts as stable when it has not changed for about 150–250 ms and the completeness
     check passes.
   - Launch the planner, then compare the final with the speculated input, normalised. Reuse the plan
     when they match; otherwise re-plan.
   - **Never dispatch a call, send or other write before the final and the spoken yes.** Read-only
     preparation is fine: resolving a contact, checking that a deep link resolves, synthesising the
     confirmation.
7. **Start the distillation data pipeline (prepares B).**
   - Generate Tanglish, Tamil-script, Hinglish and English paraphrases per intent from real seeds.
   - Have the live planner label them, as teacher. Keep the 555 commands strictly as the held-out
     test set.
   - Run the router in shadow mode, logging only metadata.

### 4.4 Experiments and metrics (on Maya's 555-command corpus unless noted)

**Metrics, defined once:**
- **pass rate** — the plan matches the expectation; same checker as `research/evals`.
- **wrong-action rate** — a call, send or other write with the wrong tool, contact or text. This is
  the safety metric and must stay at about 0.
- **unneeded-ask rate** — the agent asks when the corpus says it should act.
- **coverage@1%** — the share of commands decided without a cloud LLM call while the wrong-action
  rate stays ≤ 1%.
- **latency** — p50, p90 and p99, in ms, broken down by stage.
- **cost** — ₹ per 100 commands.

| # | Experiment | Variants | Primary metrics | Decision rule |
|---|---|---|---|---|
| E1 | **End-of-turn replay** (needs audio: real recordings of the user; TTS clips as in `research/05` only for a first pass) | Fixed 1.0 s; per-state silence (step 2); plus TamilEOT-tiny; plus Smart Turn v3.2; thresholds 0.5 and 0.75 | False-cut rate (turn ended while the speaker had more to say); last word → final p50/p90; share of turns closed within 0.5 s | Ship the variant with the lowest p50 whose false-cut rate is ≤ 2% (target to be set with the user) |
| E2 | **Partial-vs-final stability** (stream the corpus audio through realtime STT with `stream_type=fast`) | Stability windows of 100 / 200 / 300 ms | Share of commands whose stable-partial plan equals the final plan; edit rate per slot (contact, text, number); ms saved; extra planner calls | Build speculation only if plan-equality ≥ 50% at ≤ 25% extra calls |
| E3 | **Planner variants** | Today's JSON mode; strict `json_schema`; native `tools`; stable cached prefix; compact keys | Pass rate, wrong-action rate, p50/p90/p99 latency, output tokens, ₹/100 | Adopt any variant that is no worse on pass rate and better on p90 or cost |
| E4 | **Prism as router and confirmer** | `choice` over the tool list (plus over the candidate contacts); `noul` for spoken yes/no answers | Top-1 accuracy, expected calibration error, coverage at p ≥ 0.9 with error among the covered, latency from an Indian network p50/p90 | Use for yes/no if error ≤ 1% at the chosen threshold; use as a router only if coverage@1% ≥ 40% |
| E5 | **On-device router** | indic-e5-small, indic-embed-small, LaBSE / multilingual-e5 baselines; k-NN against SetFit against a fine-tuned intent and slot head; 8 / 50 / 200 synthetic examples per intent | Coverage@1%, wrong-action rate, latency and RAM on the POCO F6, APK size | Ship in shadow mode first; turn on per intent when coverage@1% holds for 2 weeks of real use |
| E6 | **On-device function-calling model** (only if 2b suggests it can beat 220 ms) | A fine-tuned sub-1B model with functional tokens; short prompt (about 150 tokens) | Pass rate, on-device prefill/decode tok/s, ms to decision, RAM, battery per 100 commands | Keep only if p50 ≤ 150 ms and pass rate ≥ 90% |
| E7 | **Cloud reference** ⚑ (from an Indian network) | Haiku 5.5 on Bedrock India, GPT-6 Luna, Gemini 3.6 Flash, Groq `gpt-oss-120b`, Sarvam-hosted `gemma4` | Pass rate, p50/p95 time to first answer or tool call, ₹/100 | Reference and teacher candidates only, unless the preference changes |
| E8 | **Screen agent** (the 33 device scenarios, plus YouTube and food-order flows) | Event-driven settle; several actions per reply; candidate selection; screen-skill cache | Steps per task, seconds per task, success, false successes | Adopt changes that cut seconds per task with no new false successes |

---

## 5. References

All web sources were read on 2026-12-26, either by me or by one of the four research threads of this
survey. Labels in the text show how each number was checked: [V] read on the page; [S] vendor or
author claim; [U] unverified. A few later checks of the threads' claims are noted in the text:
Alexa predictive ASR [R222], "Why Agent Caching Fails" [R74], the Play policy [R84][R85], Pipecat
[R102] and indic-e5-small [R196].

**Maya (local, read-only)**
- R1 — Maya repo docs: `docs/architecture.md`, `README.md`, `VISION.md`, and `app/src/main/java/app/maya/agent/` (`voice/StreamingStt.kt`, `service/MayaService.kt`, `core/Planner.kt`, `core/DirectCommands.kt`).
- R2 — Maya research notes `research/01`–`12`, `research/references.md`, and `research/evals/` (planner results for 215 and 340 cases, STT benchmark).

**Sarvam**
- R3 — Realtime streaming STT (`endpointing`, `flush`, `stream_type`, keyterms, word timestamps): https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/realtime-streaming
- R4 — Open-weight models on Sarvam (list, prices, reasoning switches, tools on every chat model): https://docs.sarvam.ai/api/token-factory/models
- R5 — Sarvam 105B Conversations (pricing incl. cached input, languages, India GPUs): https://www.sarvam.ai/token-factory/models/sarvam-105b-conversations
- R6 — Sarvam Prism model page and Decisions API: https://docs.sarvam.ai/api/token-factory/models/sarvam-prism , https://docs.sarvam.ai/api/token-factory/decisions-api
- R7 — Chat Completion API (tools, `json_schema` strict, logprobs, session affinity): https://docs.sarvam.ai/api/token-factory/chat-completions
- R8 — Pricing, credits and rate limits: https://docs.sarvam.ai/api/getting-started/pricing
- R9 — Rate limits: https://docs.sarvam.ai/api/getting-started/rate-limits
- R10 — Sarvam Edge: https://www.sarvam.ai/blogs/sarvam-edge , https://www.sarvam.ai/products/edge
- R16 — Introducing Saaras V4: https://www.sarvam.ai/blogs/introducing-saaras-v4
- R17 — Changelog 2026-10-10 (pricing, session affinity): https://docs.sarvam.ai/changelog/2026/10/10
- R18 — Artificial Analysis, "Sarvam 105B and Sarvam 30B: India enters the open-weights race": https://artificialanalysis.ai/articles/sarvam-105b-Sarvam-30b-everything-you-need-to-know
- R19 — Introducing Sarvam Prism (44 ms on B200, calibration): https://www.sarvam.ai/blogs/sarvam-prism
- R20 — Deprecations (sarvam-m and sarvam-30b removed): https://docs.sarvam.ai/api/getting-started/deprecations
- R21 — Open-sourcing Sarvam 30B and 105B: https://www.sarvam.ai/blogs/sarvam-30b-105b
- R24 — Shuka v1 model card: https://huggingface.co/sarvamai/shuka-1
- R25 — Sarvam Audio: https://www.sarvam.ai/blogs/sarvam-audio
- R26 — Sarvam-1 model card: https://huggingface.co/sarvamai/sarvam-1
- R28 — Voice Agents models: https://docs.sarvam.ai/voice-agents/build/models
- R29 — Speech-to-Text overview: https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/overview

**Turn-taking and audio**
- R11 — Pipecat Smart Turn v3.2 README: https://github.com/pipecat-ai/smart-turn/blob/main/README.md
- R12 — TamilEOT / smart-turn-tamil model card (arXiv:2609.05631): https://huggingface.co/santhosh-005/smart-turn-tamil
- R13 — Stivers et al., "Universals and cultural variation in turn-taking in conversation", PNAS 2009: https://pmc.ncbi.nlm.nih.gov/articles/PMC2705608/
- R14 — Silero VAD: https://github.com/snakers4/silero-vad
- R15 — LiveKit turn detector: https://docs.livekit.io/agents/logic/turns/turn-detector/
- R22 — Inoue et al., Real-time and continuous turn-taking prediction using VAP: https://arxiv.org/abs/2401.04868
- R23 — Inoue et al., Multilingual turn-taking prediction using VAP: https://arxiv.org/abs/2403.06487
- R27 — LiveKit community, India telephony helpers with Tamil turn detection: https://community.livekit.io/t/open-source-helpers-for-india-telephony-with-livekit-region-pinning-trai-pre-call-checks-tamil-turn-detection/2231
- R30 — Android app startup time (`am start -W`): https://developer.android.com/topic/performance/vitals/launch-time

**GUI agents, memory and replay**
- R41 — UI-TARS-1.5-7B: https://huggingface.co/ByteDance-Seed/UI-TARS-1.5-7B
- R43 — ShowUI: https://arxiv.org/abs/2411.17465
- R45 — Ferret-UI Lite: https://arxiv.org/abs/2509.26539
- R46 — GUI-Owl / Mobile-Agent-v3: https://arxiv.org/abs/2508.15144
- R51 — AgentCPM-GUI: https://arxiv.org/html/2506.01391v2
- R53 — OS-Atlas: https://arxiv.org/abs/2410.23218
- R55 — Qwen3.8-27B card and Sarvam `qwen38-27b`: https://huggingface.co/Qwen/Qwen3.8-27B , https://docs.sarvam.ai/api/token-factory/models/qwen-3-8-27b
- R57 — MPR-GUI multilingual GUI benchmark: https://arxiv.org/abs/2512.00756
- R59 — BlinkAgent: https://arxiv.org/abs/2612.26032
- R60 — DroidPrefill: https://arxiv.org/html/2611.20772
- R62 — PastForward: https://arxiv.org/abs/2609.32166
- R65 — AndroidWorld (M3A): https://arxiv.org/html/2405.14573
- R66 — AndroidLab: https://arxiv.org/html/2410.24024v1
- R67 — Minitap ("Do Multi-Agents Dream of Electric Screens?"): https://arxiv.org/html/2602.07787
- R68 — AppAgentX: https://arxiv.org/html/2503.02268
- R70 — Speculative Actions: https://arxiv.org/abs/2510.04371
- R73 — Agentic Plan Caching: https://arxiv.org/html/2506.14852v2
- R74 — Basu, "Why Agent Caching Fails and How to Fix It": https://arxiv.org/abs/2602.18922
- R75 — Mobile-Agent-E: https://arxiv.org/abs/2501.11733
- R76 — LearnAct: https://arxiv.org/abs/2504.13805
- R79 — Record-and-replay study: https://arxiv.org/html/2504.20237v1
- R80 — Android AppFunctions: https://developer.android.com/ai/appfunctions
- R81 — `EXECUTE_APP_FUNCTIONS`: https://developer.android.com/reference/android/Manifest.permission#EXECUTE_APP_FUNCTIONS
- R82 — ML Kit GenAI Agent API, tools and functions: https://developer.android.com/agents/skills/device-ai/mlkit-agent-api/references/tools_and_functions
- R83 — App Actions deprecated: https://developers.google.com/assistant/app
- R84 — Google Play policy update (2025-10-30): https://support.google.com/googleplay/android-developer/answer/16550159
- R85 — Google Play Accessibility API policy: https://support.google.com/googleplay/android-developer/answer/10964491
- R86 — MobileGPT: https://arxiv.org/abs/2312.03003
- R87 — V-Droid: https://arxiv.org/abs/2503.15937
- Also consulted by the GUI thread (no number cited above):
  - UI-TARS https://arxiv.org/abs/2501.12326
  - UI-TARS-2 https://arxiv.org/abs/2509.02544
  - GUI-Actor https://arxiv.org/abs/2506.03143
  - UI-Venus https://arxiv.org/abs/2508.10833
  - MAI-UI https://arxiv.org/abs/2512.22047
  - Holo3.1 https://huggingface.co/blog/Hcompany/holo31
  - UGround https://arxiv.org/abs/2410.05243
  - LightAgent https://arxiv.org/abs/2510.22009
  - Tandem https://arxiv.org/abs/2610.26660
  - MobileExplorer https://arxiv.org/abs/2605.26546
  - LiMAC https://arxiv.org/html/2410.17883
  - DroidRun https://mobilerun.ai/blog/posts/droidrun-achieved-state-of-the-art-performance
  - Speculate with Memory https://arxiv.org/abs/2607.12236
  - AOSpec https://arxiv.org/abs/2608.00881
  - Agent Workflow Memory https://arxiv.org/abs/2409.07429
  - SkillWeaver https://arxiv.org/abs/2504.07079
  - AndroidWorld leaderboard https://benchlm.ai/benchmarks/androidworld
  - SecAgent https://arxiv.org/abs/2603.08533

**Cloud LLMs (non-Sarvam)**
- R100 — Artificial Analysis performance methodology: https://artificialanalysis.ai/methodology/performance-benchmarking
- R101 — benchlm.ai speed feed (Artificial Analysis data): https://benchlm.ai/llm-speed
- R102 — Pipecat voice-readiness benchmark (Aug 2026): https://www.pipecat.ai/benchmarks/voice-readiness
- R103 — Coval, voice AI models 2026: https://coval.ai/blog/voice-ai-models-2026
- R104 — LatencyGrid: https://latencygrid.dev/
- R105 — Groq models: https://console.groq.com/docs/models
- R106 — Cerebras models: https://inference-docs.cerebras.ai/models/overview
- R107 — SambaNova supported models: https://docs.sambanova.ai/cloud/docs/get-started/supported-models
- R108 — Azure region-to-region latency (East US): https://www.azurespeed.com/Azure/RegionToRegionLatency/EastUS
- R109 — AWS: Claude Haiku 4.5 India cross-region inference (2026-09): https://aws.amazon.com/about-aws/whats-new/2026/09/claude-region-expansion-in-sk/
- R110 — AWS: Claude Haiku 5.5 India (2026-12): https://aws.amazon.com/about-aws/whats-new/2026/12/bedrock-claude-haiku-india-cris/
- R111 — AWS: OpenAI models on Bedrock with in-country inference in India: https://aws.amazon.com/blogs/machine-learning/introducing-openai-models-on-amazon-bedrock-for-in-country-inferencing-in-india/
- R112 — OpenAI prompt caching: https://platform.openai.com/docs/guides/prompt-caching
- R113 — OpenAI latency optimisation: https://platform.openai.com/docs/guides/latency-optimization
- R114 — Gemini context caching: https://aistudio.google.com/docs/caching
- R115 — Anthropic prompt caching docs: https://platform.claude.com/docs/en/build-with-claude/prompt-caching
- R116 — Anthropic prompt caching blog: https://claude.com/blog/prompt-caching
- R117 — Groq prompt caching: https://console.groq.com/docs/prompt-caching
- R118 — OpenAI Structured Outputs: https://developers.openai.com/api/docs/guides/structured-outputs
- R119 — Berkeley Function Calling Leaderboard: https://gorilla.cs.berkeley.edu/leaderboard.html
- R120 — "Let Me Speak Freely?": https://arxiv.org/abs/2408.02442
- R121 — XGrammar: https://arxiv.org/abs/2411.15100
- R122 — JSONSchemaBench: https://arxiv.org/abs/2501.10868
- R123 — Octopus v2 (functional tokens): https://arxiv.org/abs/2404.01744
- R124 — LLMCompiler: https://arxiv.org/abs/2312.04511
- R125 — Gemini Live API: https://aistudio.google.com/docs/live-api
- R126 — Gemini Live languages and voices: https://docs.cloud.google.com/gemini/platform/models/live-api/configure-language-voice
- R127 — OpenAI voice models in the API (May 2026): https://openai.com/index/advancing-voice-intelligence-with-new-models-in-the-api
- R128 — MILU: https://arxiv.org/abs/2411.02538
- R129 — Indi-RomCoM: https://arxiv.org/abs/2606.30790
- R130 — AI4Bharat Indic LLM-Arena: https://ai4bharat.iitm.ac.in/blog/indic-llm-arena/
- R131 — OpenAI pricing: https://developers.openai.com/api/docs/pricing
- R132 — Gemini API pricing: https://aistudio.google.com/docs/pricing
- R133 — Claude pricing: https://platform.claude.com/docs/en/about-claude/pricing
- R134 — Google blog, Gemini 3.1 Flash-Lite: https://blog.google/innovation-and-ai/models-and-research/gemini-models/gemini-3-1-flash-lite/
- R135 — Google Cloud blog, Gemini 3.1 Flash-Lite GA: https://cloud.google.com/blog/products/ai-machine-learning/gemini-3-1-flash-lite-is-now-generally-available
- R136 — Artificial Analysis, GPT-6 Luna: https://artificialanalysis.ai/models/gpt-6-luna
- R137 — BusinessWorld, Google sovereign-ready Gemini capacity in India: https://www.businessworld.in/article/google-expands-local-ai-infra-in-india-launches-sovereign-ready-gemini-capacity-579343

**NLU, routers, cascades, speculation, speech-to-intent**
- R181 — DIET (quotes JointBERT, arXiv:1902.10909): https://arxiv.org/html/2004.09936
- R182 — fastText: https://arxiv.org/abs/1607.01759
- R183 — FastText.zip: https://arxiv.org/abs/1612.03651
- R184 — HASOC-Dravidian code-mixed (char n-grams vs XLM-R): https://arxiv.org/abs/2107.14336
- R185 — MobileBERT: https://arxiv.org/abs/2004.02984
- R186 — Arm MiniLM-L6-v2 INT8 LiteRT card: https://huggingface.co/Arm/minilm-l6-v2-int8-litert
- R187 — EmbeddingGemma-300M ONNX on Snapdragon 8 Gen 3 (community discussion): https://huggingface.co/onnx-community/embeddinggemma-300m-ONNX/discussions/25
- R188 — MuRIL: https://huggingface.co/google/muril-base-cased
- R189 — IndicBERT v2: https://huggingface.co/ai4bharat/IndicBERTv2-MLM-only
- R194 — Introducing EmbeddingGemma: https://developers.googleblog.com/en/introducing-embeddinggemma/
- R196 — indic-e5-small: https://huggingface.co/cidcodes/indic-e5-small
- R197 — indic-embed-small: https://huggingface.co/altslate/indic-embed-small
- R199 — Tanglish BANKING77 intent card (LaBSE, XLM-R, MuRIL, IndicBERT): https://huggingface.co/Swift-Support/labse-intent-1.0
- R201 — MASSIVE: https://arxiv.org/html/2204.08582v1
- R202 — Speech-MASSIVE: https://arxiv.org/html/2408.03900v1
- R204 — CST5 / Hinglish TOP: https://arxiv.org/abs/2211.07514
- R205 — PromptMix: https://arxiv.org/html/2310.14192v1
- R206 — Sahu et al. 2022, data augmentation for intent classification: https://arxiv.org/abs/2204.01959
- R207 — Efficient intent detection with dual sentence encoders: https://arxiv.org/abs/2003.04807
- R208 — SetFit: https://arxiv.org/abs/2209.11055
- R209 — aurelio semantic-router (calibration docs, repo): https://docs.aurelio.ai/docs/semantic-router/v1/user-guide/features/calibration , https://github.com/aurelio-labs/semantic-router
- R211 — vLLM Semantic Router latency study: https://arxiv.org/html/2603.12646v1
- R212 — NeMo Guardrails configuration reference: https://docs.nvidia.com/nemo/guardrails/configure-guardrails/configuration-reference
- R213 — CLINC150 out-of-scope: https://arxiv.org/abs/1909.02027
- R214 — DNNC: https://arxiv.org/abs/2010.13009
- R215 — RouteLLM: https://arxiv.org/abs/2406.18665
- R216 — FrugalGPT: https://arxiv.org/abs/2305.05176
- R217 — AutoMix: https://arxiv.org/abs/2310.12963
- R218 — Hybrid LLM: https://arxiv.org/abs/2404.14618
- R219 — Language models (mostly) know what they know: https://arxiv.org/abs/2207.05221
- R220 — vCache: https://arxiv.org/abs/2502.03771
- R221 — LiveKit turn tuning (preemptive generation): https://docs.livekit.io/agents/logic/turns/tuning/
- R222 — Personalized predictive ASR for latency reduction (Interspeech 2023): https://arxiv.org/html/2305.13794
- R223 — Speculative tool execution for on-device voice agents: https://arxiv.org/html/2610.07641
- R224 — PredGen: https://arxiv.org/abs/2506.15556
- R225 — LTS-VoiceAgent: https://arxiv.org/abs/2601.19952v1
- R226 — Ultravox async tools: https://docs.ultravox.ai/tools/async-tools
- R227 — Asynchronous tool usage for real-time agents: https://arxiv.org/abs/2410.21620
- R228 — N-best ASR hypotheses for SLU: https://arxiv.org/abs/2001.05284
- R229 — End-to-end SLU on SLURP (NVIDIA): https://arxiv.org/abs/2307.07057
- R230 — Picovoice Rhino FAQ: https://picovoice.ai/docs/faq/rhino/
- R231 — Audio2Tool: https://arxiv.org/html/2604.22821v2
- R232 — Qwen3-Omni: https://arxiv.org/html/2509.17765
- R233 — Ultravox v0.6: https://huggingface.co/fixie-ai/ultravox-v0_6-llama-3_1-8b
- R234 — Voxtral: https://mistral.ai/news/voxtral
- Also consulted by the NLU thread:
  - XLM-R https://arxiv.org/abs/1911.02116
  - LaBSE https://arxiv.org/abs/2007.01852
  - multilingual-e5-small https://huggingface.co/intfloat/multilingual-e5-small
  - bge-m3 https://arxiv.org/abs/2402.03216
  - EmbeddingGemma docs https://github.com/google-gemma/docs/blob/main/docs/models/embeddinggemma/index.md
  - Krutrim Vyakyarth https://huggingface.co/krutrim-ai-labs/Vyakyarth
  - HingBERT https://arxiv.org/abs/2305.15722
  - MTOP https://arxiv.org/abs/2008.09335
  - vLLM Semantic Router blog https://vllm.ai/blog/2025-09-11-semantic-router

**On-device models and runtimes**
- R140 — Google AI Edge Gallery issue #857 (POCO F6, SM8635: NPU unavailable or failing, GPU works): https://github.com/google-ai-edge/gallery/issues/857
- R141 — LiteRT-LM NPU support: https://developers.google.com/edge/litert/next/litert_lm_npu
- R142 — Snapdragon spec comparison (8s Gen 3 vs 8 Gen 3): https://gist.github.com/EwoutH/754fa40ad9ddc93d55084fc46569c759
- R143 — ML Kit GenAI APIs (device list, quotas): https://developers.google.com/ml-kit/genai
- R144 — ML Kit GenAI Prompt API on Android: https://developers.google.com/ml-kit/genai/prompt/android
- R145 — FunctionGemma model card: https://gemma.ai/models/functiongemma/model-card/ (redirected from https://ai.google.dev/gemma/docs/functiongemma/model_card)
- R146 — LiteRT-LM overview and performance table: https://developers.google.com/edge/litert-lm/overview
- R147 — Google blog, on-device function calling in AI Edge Gallery: https://developers.googleblog.com/en/on-device-function-calling-in-google-ai-edge-gallery/
- R148 — Introducing Gemma 3 270M: https://developers.googleblog.com/en/introducing-gemma-3-270m/
- R149 — Gemma 3 model page: https://gemma.ai/models/gemma-3/
- R150 — Gemma 3n developer guide: https://developers.googleblog.com/en/introducing-gemma-3n-developer-guide/
- R151 — Gemma 4 model card: https://gemma.ai/models/gemma-4/model-card/
- R152 — Qwen3 blog: https://qwenlm.github.io/blog/qwen3/
- R153 — Llama-3.2-1B-Instruct card (ExecuTorch figures): https://huggingface.co/meta-llama/Llama-3.2-1B-Instruct
- R154 — Phi-4-mini-instruct: https://huggingface.co/microsoft/Phi-4-mini-instruct
- R155 — SmolLM3-3B: https://huggingface.co/HuggingFaceTB/SmolLM3-3B
- R156 — MobileLLM-Pro: https://huggingface.co/facebook/MobileLLM-Pro
- R157 — Berkeley Function Calling Leaderboard v4 (data_overall.csv): https://gorilla.cs.berkeley.edu/leaderboard.html
- R158 — Sarvam-1 blog: https://www.sarvam.ai/blogs/sarvam-1
- R160 — TinyAgent: https://bair.berkeley.edu/blog/2024/05/29/tiny-agent/ , https://arxiv.org/abs/2409.00608
- R161 — xLAM-2-1b-fc-r: https://huggingface.co/Salesforce/xLAM-2-1b-fc-r
- R162 — Hammer: https://github.com/MadeAgents/Hammer , https://arxiv.org/abs/2410.04587
- R163 — ToolACE: https://arxiv.org/abs/2409.00920
- R164 — Mobile Actions dataset and recipe: https://huggingface.co/datasets/google/mobile-actions , https://ai.google.dev/gemma/docs/mobile-actions
- R165 — LiteRT-LM repository: https://github.com/google-ai-edge/LiteRT-LM
- R166 — MediaPipe LLM Inference for Android (deprecated): https://ai.google.dev/edge/mediapipe/solutions/genai/llm_inference/android
- R167 — Gemma3-1B-IT LiteRT card: https://huggingface.co/litert-community/Gemma3-1B-IT
- R168 — "Is Your NPU Ready for LLMs?" (Xiaomi 14 table, energy per token): https://arxiv.org/html/2607.05475
- R169 — Qualcomm Llama-v3.2-3B (AI Hub / Genie): https://huggingface.co/qualcomm/Llama-v3.2-3B-Instruct , https://aihub.qualcomm.com/mobile/models/llama_v3_2_3b_instruct
- R170 — llm.npu: https://arxiv.org/abs/2407.05858
- R171 — HeteroInfer: https://arxiv.org/html/2501.14794v1
- R172 — MNN-LLM: https://arxiv.org/html/2506.10443v1
- R173 — PowerInfer-2: https://arxiv.org/abs/2406.06282
- R174 — llama.cpp server README (`cache_prompt`): https://github.com/ggml-org/llama.cpp/blob/master/tools/server/README.md
- R175 — Qualcomm OpenCL back-end for llama.cpp: https://www.qualcomm.com/developer/blog/2024/11/introducing-new-opn-cl-gpu-backend-llama-cpp-for-qualcomm-adreno-gpu
- R176 — ONNX Runtime QNN execution provider: https://onnxruntime.ai/docs/execution-providers/QNN-ExecutionProvider.html
- R177 — LLM performance benchmarking on mobile platforms: https://arxiv.org/html/2410.03613v5
