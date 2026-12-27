# References

The works cited in Maya's research notes, each checked against its source on 2026-12-26. The sources were the arXiv abstract page, the paper's arXiv HTML full text for figures not in the abstract, or the official documentation page.

Verified column:
- **Yes**: the source supports the claim as worded.
- **Partly**: the source supports the claim with a correction, given in the column and the notes.
- **Not verified**: the source could not be found or read in the time available.

| # | Work | Authors | Year | Link | Claim used in Maya | Verified |
|---|---|---|---|---|---|---|
| 1 | Do Multi-Agents Dream of Electric Screens? Achieving 100% on AndroidWorld Through Task Decomposition (Minitap mobile-use) | Favreau et al. | 2026 | [arXiv:2602.07787](https://arxiv.org/abs/2602.07787) | Success went from 41.7% to 79.4% to 98% by splitting the planner, sub-goal tracker, decider and goal verifier. Only the decider needs a strong model. | Partly. The numbers come from different setups. 41.7% is a single-agent baseline and 79.4% is the full initial system, both on the 90-task "Cloud-90" subset. 98.0% is the final system's mean success rate on all 116 tasks with held-out seeds. The "decider only" claim is supported. |
| 2 | AutoDroid-V2: Boosting SLM-based GUI Agents via Code Generation | Wen et al. | 2024 | [arXiv:2412.18116](https://arxiv.org/abs/2412.18116) | One LLM call generates a whole script. LLM latency is 5.7–13.4× lower than step-by-step agents. | Yes |
| 3 | V-Droid: Advancing Mobile GUI Agents: A Verifier-Driven Approach to Practical Deployment | Dai et al. | 2025 | [arXiv:2503.15937](https://arxiv.org/abs/2503.15937) | Scores candidate actions instead of generating free text; 6.1× faster. | Yes |
| 4 | MobileGPT: Explore, Select, Derive, and Recall: Augmenting LLM with Human-like Memory for Mobile Task Automation | Lee et al. | 2023 | [arXiv:2312.03003](https://arxiv.org/abs/2312.03003) | Task memory and replay; −62.5% latency on repeated tasks. | Yes |
| 5 | UFO2: The Desktop AgentOS | Zhang et al. | 2025 | [arXiv:2504.14603](https://arxiv.org/abs/2504.14603) | API-first actions and multi-action steps; −51% LLM calls. | Partly. API-first actions are supported. The 51.5% figure is the best-case cut in steps (one LLM call each), on OSWorld-W only; on WAA the cut is up to 10%. |
| 6 | MAS-Bench: A Unified Benchmark for Shortcut-Augmented Hybrid Mobile GUI Agents | Zhao et al. | 2025 | [arXiv:2509.06477](https://arxiv.org/abs/2509.06477) | Hybrid API+GUI agents are about 39% more efficient than GUI-only agents. | Yes |
| 7 | MobileUse: A GUI Agent with Hierarchical Reflection for Autonomous Mobile Operation | Li et al. | 2025 | [arXiv:2507.16853](https://arxiv.org/abs/2507.16853) | Hierarchical reflection, run only on demand. | Yes |
| 8 | AndroidWorld: A Dynamic Benchmarking Environment for Autonomous Agents (M3A agent) | Rawles et al. | 2024 | [arXiv:2405.14573](https://arxiv.org/abs/2405.14573) | Numbered element ids, action history, screen settling. | Partly. Numbered marks and a summary-based action history are described for M3A. Screen settling belongs to the environment's observation layer, not to M3A. |
| 9 | AppAgent: Multimodal Agents as Smartphone Users | Zhang et al. | 2023 | [arXiv:2312.13771](https://arxiv.org/abs/2312.13771) | Cited as prior work: a tap/swipe action space and an app knowledge base built from exploration or demonstrations. | Yes |
| 10a | Mobile-Agent-v2: Mobile Device Operation Assistant with Effective Navigation via Multi-Agent Collaboration | Wang (Junyang) et al. | 2024 | [arXiv:2406.01014](https://arxiv.org/abs/2406.01014) | Reflection after a wrong action. | Yes |
| 10b | Mobile-Agent-E: Self-Evolving Mobile Assistant for Complex Tasks | Wang (Zhenhailong) et al. | 2025 | [arXiv:2501.11733](https://arxiv.org/abs/2501.11733) | Reflection after a wrong action. | Yes |
| 11 | AutoDroid: LLM-powered Task Automation in Android | Wen et al. | 2023 | [arXiv:2308.15272](https://arxiv.org/abs/2308.15272) | App memory. | Yes |
| 12 | Set-of-Mark Prompting Unleashes Extraordinary Visual Grounding in GPT-4V | Yang et al. | 2023 | [arXiv:2310.11441](https://arxiv.org/abs/2310.11441) | Overlay numbered marks on screen regions so the model can refer to them. | Yes |
| 13 | Get started with Voice Access spoken commands (Android Accessibility Help) | Google | Accessed 2026-12-26 | [support.google.com](https://support.google.com/accessibility/android/answer/6151848) | Voice Access supports English, Spanish, German, Italian, French, Portuguese and Japanese, but not Tamil or Hindi. | Yes |
| 14 | Sharing audio input (Android Developers) | Google | Page updated 2026-12-24 | [developer.android.com](https://developer.android.com/media/platform/sharing-audio-input) | During a voice call, an accessibility service can still capture audio. | Yes, with conditions (see notes) |
| 15a | Decisions API (Sarvam docs) | Sarvam AI | Accessed 2026-12-26 | [docs.sarvam.ai](https://docs.sarvam.ai/api/token-factory/decisions-api) | Returns calibrated yes/no probabilities and charges for input tokens only. | Yes |
| 15b | Sarvam-105B (Sarvam docs) | Sarvam AI | Accessed 2026-12-26 | [docs.sarvam.ai](https://docs.sarvam.ai/api/api-guides-tutorials/models/sarvam-105b) | `sarvam-105b` reasoning is on by default and counts toward `max_tokens`. | Yes (see note on the conversations variant) |
| 15c | Realtime streaming speech-to-text API (Sarvam docs) | Sarvam AI | Accessed 2026-12-26 | [docs.sarvam.ai](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/realtime-streaming) | The realtime STT WebSocket, with interim transcripts. | Yes |
| 15d | Which text-to-speech API to use / WebSocket streaming API (Sarvam docs) | Sarvam AI | Accessed 2026-12-26 | [HTTP stream vs WebSocket](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/which-api-to-use), [WebSocket](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/streaming-api/web-socket) | Streaming TTS. | Yes |

## Notes

1. **Minitap.** Like for like on all 116 tasks, the initial system scored 83.2% and the final system 98.0% (pass@3 100%). The five LLM agents are planning, sub-goal tracking, state capture, decision and execution. Goal verification on device evidence is one of the added mechanisms, not one of the five agents. Removing only the decomposition costs 26.1 points, and the mechanisms add 11.7 points over a single agent. Abstract: "the decision agent is the one role that needs a frontier model." Accepted at the NeurIPS 2026 workshop "Agents in the Wild" (per the arXiv comments).
2. **AutoDroid-V2.** The paper reports "reducing LLM inference latency by 5.7-13.4× compared to baselines". The agent generates a multi-step script for each request. The design targets on-device small models guided by per-app API documentation. The paper also reports 43.5× fewer input tokens and 5.8× fewer output tokens.
3. **V-Droid.** The LLM is used as a verifier that scores a discretized set of candidate actions. It takes 4.3 s per step, "6.1x faster compared with existing mobile agents". Accepted to MobiCom 2026 (per the arXiv comments).
4. **MobileGPT.** "MobileGPT" is the system name; the arXiv title is the one in the table. The paper reports latency −62.5% and cost −68.8% against a GPT-4 baseline when it adapts tasks it has already learned.
5. **UFO2.** The paper says the Puppeteer component prefers an API "if a semantically equivalent API is available", otherwise it falls back to GUI actions. Speculative multi-action execution is described as "lowering inference cost by up to 51.5%".
6. **MAS-Bench.** The abstract reports "39% greater execution efficiency than GUI-only counterparts" and up to 68.3% success. The shortcuts tested are APIs, deep links and RPA scripts. The ACL Anthology lists it as 2026.acl-long.316.
7. **MobileUse.** The abstract describes a "reflection-on-demand strategy" across action, trajectory and task levels. It reports 62.9% on AndroidWorld and 44.2% on AndroidLab.
8. **AndroidWorld / M3A.** M3A uses "bounding boxes with numeric labels" and a per-step summary that "will serve as the action history". The environment "employs heuristics to ensure the UI elements are not in a transient state" and offers a wait action for loading screens.
9. **AppAgent.** Accepted to CHI 2025 (per the arXiv comments).
10. **Mobile-Agent-v2 / Mobile-Agent-E.**
    - In v2, a reflection agent "observes the outcomes of each operation and handles any mistakes".
    - In E, an Action Reflector does error verification, and a long-term memory stores Tips and Shortcuts.
11. **AutoDroid.** App knowledge is added through "exploration-based memory injection". It reports 71.3% task success on 158 tasks and was published at MobiCom 2024 (per the arXiv comments).
12. **Set-of-Mark.** No notes.
13. **Voice Access.** The page says: "You can use Voice Access in English, Spanish, German, Italian, French, Portuguese, or Japanese." The list may change over time.
14. **Sharing audio input.** This is Android 10+ behaviour.
    - A call counts as active when `AudioManager.getMode()` is `MODE_IN_CALL` or `MODE_IN_COMMUNICATION`.
    - The call always receives audio, and "the app can capture audio if it is an accessibility service". This covers microphone input.
    - Capturing the call's own uplink or downlink (`VOICE_UPLINK` / `VOICE_DOWNLINK`) needs a privileged, pre-installed app with `CAPTURE_AUDIO_OUTPUT`.
    - Outside a call, an accessibility service shares input with another app only while its UI is on top.
15. **Sarvam.**
    - (a) **Decisions API.**
      - Endpoint `POST /v2/systemone`, serving the models `sarvam-prism` and `clef`. Question types are `noul` (yes/no), `choice` and `score`.
      - The docs say Sarvam Prism's probabilities "are calibrated".
      - Pricing: ₹4 per 1M input tokens and ₹0 per 1M output tokens.
      - Generation fields such as `max_tokens`, `temperature` and `stream` are rejected with 422.
    - (b) **Sarvam-105B.**
      - The page says "On `sarvam-105b`, reasoning (`reasoning_effort`, default `low`) is enabled by default". Reasoning tokens count toward completion tokens, so "a small `max_tokens` can be consumed entirely by reasoning".
      - To turn it off, the page gives `reasoning_effort=None`. It does not show the JSON value to send.
      - On `/v1/chat/completions`, an omitted `max_tokens` defaults to 2,048 and reasoning counts toward it. On `/v2/chat/completions`, an omitted `max_tokens` lets generation run to the context limit.
      - `sarvam-105b-conversations` has reasoning "always off": a `reasoning_effort` level is accepted but ignored.
      - The same content is also at `docs.sarvam.ai/api/token-factory/models/sarvam-105b`.
    - (c) **Realtime STT.**
      - Endpoint `GET /speech-to-text-realtime/ws`; `saaras:v4` is the default model.
      - It sends `transcript.partial` events during an utterance and `transcript.final` at the end, and its VAD is tuned in milliseconds.
      - Sample rate must be 8000 or 16000 Hz. The socket closes after 60 s with no audio.
    - (d) **TTS streaming.** There are three TTS APIs for the same Bulbul models:
      - REST: `POST /text-to-speech`.
      - HTTP stream: `POST /text-to-speech/stream`. Returns raw audio as it is generated; up to 3,500 characters and 24,000 Hz.
      - WebSocket: `wss://api.sarvam.ai/text-to-speech/ws`. Takes many utterances over one connection, with config, text and flush messages. It has no server-side cancel, so barge-in is handled by closing the socket.
