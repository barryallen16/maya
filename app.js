import {
  DEMO_CONTACTS,
  PACKAGES,
  PAYMENT_REFUSAL,
  buildDeepLink,
  deriveSearchDeepLink,
  extractLocalMessageIntent,
  gatePlannedMessage,
  isCancelOrStop,
  isPaymentRequest,
  matchDemoContacts,
  matchQuickIntent,
  parseConfirm,
  reasonToConfirm,
  reduceFlow,
} from "./maya-core.js";
import {
  clearApiKey,
  createMicSession,
  getApiKey,
  hasApiKey,
  setApiKey,
  synthesizeSpeech,
  transcribeAudioBlob,
} from "./web-mic-bridge.js";

const TTS_CLIPS = {
  timer_25m: { src: "audio/timer_25m.mp3" },
  youtube_sd: { src: "audio/youtube_sd.mp3" },
  payment_refusal: { src: "audio/payment_refusal.mp3" },
  draft_hi_amma: { src: "audio/draft_hi_amma.mp3" },
  draft_reached_amma: { src: "audio/draft_reached_amma.mp3" },
  draft_sent_amma: { src: "audio/draft_sent_amma.mp3" },
  math_25x4: { src: "audio/math_25x4.mp3" },
  torch_on: { src: "audio/torch_on.mp3" },
  nav_chennai: { src: "audio/nav_chennai.mp3" },
  wifi_settings: { src: "audio/wifi_settings.mp3" },
  cancelled: { src: "audio/cancelled.mp3" },
};

const ROUTE_INDEX = {
  quick: 0,
  link: 1,
  plan: 2,
  gate: 3,
};

const MASCOTS = {
  idle: "img/maya_mascot_noborder.png",
  listening: "img/maya_listening_noborder.png",
  thinking: "img/maya_thinking_noborder.png",
  done: "img/maya_done_noborder.png",
  guard: "img/maya_guard_noborder.png",
  confirm: "img/maya_confirm_noborder.png",
  error: "img/maya_error_noborder.png",
};

const el = (id) => document.getElementById(id);

const heroVideo = el("maya-demo-video");
const heroSoundBtn = el("hero-sound-btn");
const heroSoundLabel = el("hero-sound-label");
const heroSoundSlash = el("hero-sound-slash");
const heroSoundWaves = el("hero-sound-waves");
const launchVideo = el("maya-launch-video");
const presetList = el("prompt-chips");
const openBridgeBtn = el("open-bridge-btn");
const bridgeDialog = el("bridge-dialog");
const sarvamKeyInput = el("sarvam-key-input");
const saveKeyBtn = el("save-key-btn");
const clearKeyBtn = el("clear-key-btn");
const dialogStatus = el("dialog-status");
const bridgeModeBadge = el("bridge-mode-badge");
const phoneClock = el("phone-clock");
const modelChip = el("model-chip");
const torchIndicator = el("torch-indicator");
const volIndicator = el("vol-indicator");
const mascotBox = el("mascot-box");
const mascotImg = el("mascot-img");
const labelRoller = el("label-roller");
const mayaReply = el("maya-reply");
const mayaAlert = el("maya-alert");
const stopBtn = el("stop-btn");
const micMeter = el("mic-meter");
const micMeterFill = el("mic-meter-fill");
const routeRail = el("route-rail");
const routeIndicator = el("route-indicator");
const screenCard = el("screen-card");
const playTtsBtn = el("play-tts-btn");
const cmdForm = el("cmd-form");
const cmdInput = el("cmd-input");
const cmdError = el("cmd-error");
const micBtn = el("mic-btn");
const traceJson = el("trace-json");
const traceList = el("trace-list");
const traceCount = el("trace-count");
const clearTraceBtn = el("clear-trace-btn");

const reducedMotionQuery = window.matchMedia("(prefers-reduced-motion: reduce)");

const state = {
  flowState: { type: "Idle" },
  pendingConfirm: null,
  currentAudioSrc: "",
  timerId: null,
  timerRemaining: 0,
  timerPaused: false,
  torchOn: false,
  volume: 60,
  muted: false,
  mediaPlaying: false,
  mediaTrack: "Demo playlist - track 1",
  traces: [],
  micSession: null,
  listening: false,
  epoch: 0,
  currentMood: "idle",
  currentLabel: "Ready",
  lastLanguage: "en-IN",
};

const ttsAudio = new Audio();
let ttsPlayToken = 0;

function syncClock() {
  const now = new Date();
  phoneClock.textContent = now.toLocaleTimeString([], {
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  });
}

function syncModeUI() {
  torchIndicator.hidden = !state.torchOn;
  volIndicator.textContent = state.muted ? "MUTE" : `${state.volume}%`;
  const live = hasApiKey();
  bridgeModeBadge.textContent = live ? "Sarvam bridge" : "Offline audio";
  bridgeModeBadge.classList.toggle("is-live", live);
}

function setTraceJson(obj) {
  traceJson.textContent = JSON.stringify(obj, null, 2);
}

function addTrace(text, tone = "") {
  const stamp = new Date().toLocaleTimeString([], {
    hour12: false,
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
  });
  state.traces.unshift({ line: `${stamp}  ${text}`, tone });
  state.traces = state.traces.slice(0, 40);
  traceList.replaceChildren();
  for (const item of state.traces) {
    const li = document.createElement("li");
    li.className = "trace-item" + (item.tone ? ` is-${item.tone}` : "");
    li.textContent = item.line;
    traceList.appendChild(li);
  }
  traceCount.textContent = `${state.traces.length} ${state.traces.length === 1 ? "event" : "events"}`;
}

function setRoute(routeName) {
  const steps = routeRail.querySelectorAll(".route-step");
  for (const step of steps) {
    step.classList.toggle("is-active", step.dataset.route === routeName);
  }
  if (!routeName || !(routeName in ROUTE_INDEX)) {
    routeIndicator.classList.remove("is-visible", "is-gate");
    return;
  }
  const idx = ROUTE_INDEX[routeName];
  routeIndicator.style.transform = `translate3d(${idx * 100}%, 0, 0)`;
  routeIndicator.classList.add("is-visible");
  routeIndicator.classList.toggle("is-gate", routeName === "gate");
}

function setRollingLabel(nextText) {
  if (nextText === state.currentLabel) return;
  state.currentLabel = nextText;
  const current = labelRoller.querySelector(".maya-state-label.is-current");
  if (reducedMotionQuery.matches) {
    labelRoller.replaceChildren();
    const span = document.createElement("span");
    span.className = "maya-state-label is-current";
    span.id = "maya-state-label";
    span.textContent = nextText;
    labelRoller.appendChild(span);
    return;
  }
  if (current) {
    current.removeAttribute("id");
    current.classList.remove("is-current", "is-entering");
    current.classList.add("is-leaving");
    const done = () => current.remove();
    current.addEventListener("animationend", done, { once: true });
    window.setTimeout(done, 240);
  }
  const incoming = document.createElement("span");
  incoming.className = "maya-state-label is-current is-entering";
  incoming.id = "maya-state-label";
  incoming.textContent = nextText;
  labelRoller.appendChild(incoming);
}

function setStatus({
  mood = "idle",
  label = "Ready",
  reply = "",
  alert = "",
  chip = "idle",
  busy = false,
}) {
  if (mood !== state.currentMood) {
    state.currentMood = mood;
    mascotImg.src = MASCOTS[mood] || MASCOTS.idle;
    mascotBox.dataset.mood = mood;
  }
  setRollingLabel(label);
  mayaReply.textContent = reply;
  if (alert) {
    mayaAlert.textContent = alert;
    mayaAlert.hidden = false;
  } else {
    mayaAlert.textContent = "";
    mayaAlert.hidden = true;
  }
  modelChip.textContent = chip;
  stopBtn.hidden = !busy;
}

function stopTimer() {
  if (state.timerId !== null) {
    window.clearInterval(state.timerId);
    state.timerId = null;
  }
}

function clearCard() {
  screenCard.className = "screen-card";
  screenCard.replaceChildren();
}

function makeNode(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

function formatClockSeconds(total) {
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  const pad = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${pad(h)}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

function renderTimerCard() {
  clearCard();
  screenCard.appendChild(makeNode("p", "screen-kicker", "Clock - Maya timer"));
  const big = makeNode("p", "screen-big", formatClockSeconds(state.timerRemaining));
  big.id = "timer-readout";
  screenCard.appendChild(big);
  const note =
    state.timerRemaining === 0
      ? "Timer finished."
      : state.timerPaused
        ? "Paused."
        : "Counting down locally in this tab.";
  screenCard.appendChild(makeNode("p", "screen-body", note));
  const actions = makeNode("div", "screen-actions");
  const pauseBtn = makeNode("button", "btn btn-compact btn-tonal", state.timerPaused ? "Resume" : "Pause");
  pauseBtn.type = "button";
  pauseBtn.addEventListener("click", () => {
    state.timerPaused = !state.timerPaused;
    renderTimerCard();
  });
  const resetBtn = makeNode("button", "btn btn-compact btn-danger-soft", "Clear");
  resetBtn.type = "button";
  resetBtn.addEventListener("click", () => {
    stopTimer();
    renderIdleCard("Timer cleared.");
    setRoute(null);
  });
  actions.append(pauseBtn, resetBtn);
  screenCard.appendChild(actions);
}

function startTimer(seconds) {
  stopTimer();
  state.timerRemaining = seconds;
  state.timerPaused = false;
  renderTimerCard();
  state.timerId = window.setInterval(() => {
    if (state.timerPaused) return;
    if (state.timerRemaining <= 1) {
      state.timerRemaining = 0;
      stopTimer();
      renderTimerCard();
      setStatus({ mood: "done", label: "Timer done", reply: "Timer finished.", chip: "timer_done" });
      return;
    }
    state.timerRemaining -= 1;
    const readout = el("timer-readout");
    if (readout) readout.textContent = formatClockSeconds(state.timerRemaining);
  }, 1000);
}

function renderIdleCard(note = "Tap any preset on the left for an instant reply with real bundled audio, or connect your own Sarvam API key for live mic STT.") {
  clearCard();
  screenCard.append(
    makeNode("p", "screen-kicker", "Android companion preview"),
    makeNode("p", "screen-title", "Waiting for a command"),
    makeNode("p", "screen-body", note),
  );
}

function renderSimpleCard(kicker, title, body, variant = "") {
  clearCard();
  if (variant) screenCard.classList.add(variant);
  screenCard.append(
    makeNode("p", "screen-kicker", kicker),
    makeNode("p", "screen-title", title),
    makeNode("p", "screen-body", body),
  );
}

function renderDeepLinkCard(spec, query, isPureSearch) {
  clearCard();
  screenCard.append(
    makeNode("p", "screen-kicker", `DeepLink - ${spec.label} (${spec.pkg})`),
    makeNode("p", "screen-title", isPureSearch ? `Opened ${spec.label} search` : `Ready to open ${spec.label}`),
    makeNode("p", "screen-body", `Query: "${query}". On Android this skips the home feed in 0 agent steps.`),
    makeNode("p", "screen-uri", spec.uri),
  );
  const actions = makeNode("div", "screen-actions");
  const link = makeNode("a", "btn btn-compact btn-primary", `Open ${spec.label}`);
  link.href = spec.webUrl;
  link.target = "_blank";
  link.rel = "noopener";
  actions.appendChild(link);
  screenCard.appendChild(actions);
}

function renderVolumeCard() {
  clearCard();
  screenCard.append(
    makeNode("p", "screen-kicker", "AudioManager"),
    makeNode("p", "screen-title", state.muted ? "Muted" : `Volume ${state.volume}%`),
  );
  const bar = makeNode("div", "volume-bar");
  const fill = makeNode("div", "volume-fill");
  fill.style.setProperty("--vol-pct", `${state.muted ? 0 : state.volume}%`);
  bar.appendChild(fill);
  screenCard.appendChild(bar);
}

function renderDraftConfirmCard(contact, draft, app, promptText) {
  clearCard();
  screenCard.append(
    makeNode("p", "screen-kicker", `SafetyGate - ${app}`),
    makeNode("p", "screen-title", promptText),
  );
  const box = makeNode("div", "draft-box");
  box.append(
    makeNode("p", "draft-recipient", `To: ${contact}`),
    makeNode("p", "draft-text", draft),
  );
  screenCard.appendChild(box);
  screenCard.appendChild(makeNode("p", "screen-body", "Local SafetyGate requires explicit approval before every message send."));
  const actions = makeNode("div", "screen-actions");
  const cancelBtn = makeNode("button", "btn btn-compact btn-danger-soft", "Cancel");
  cancelBtn.type = "button";
  cancelBtn.addEventListener("click", () => handleConfirmChoice("cancel"));
  const editBtn = makeNode("button", "btn btn-compact btn-tonal", "Change");
  editBtn.type = "button";
  editBtn.addEventListener("click", () => {
    state.pendingConfirm = null;
    state.flowState = { type: "EditingDraft", contact, oldDraft: draft, app, clarifyLeft: 2 };
    setRoute("gate");
    setStatus({
      mood: "confirm",
      label: "Editing draft",
      reply: `Enna maathanum for ${contact}?`,
      chip: "flow_edit",
    });
    setTraceJson({ route: "gate", flow: "EditingDraft", contact, app });
    addTrace(`[flow] state=EditingDraft contact=${contact}`);
    if (cmdInput) cmdInput.focus();
  });
  const sendBtn = makeNode("button", "btn btn-compact btn-primary", "Send");
  sendBtn.type = "button";
  sendBtn.addEventListener("click", () => handleConfirmChoice("send"));
  actions.append(cancelBtn, editBtn, sendBtn);
  screenCard.appendChild(actions);
}

function setHeroSoundUI(soundOn) {
  if (!heroSoundBtn) return;
  heroSoundBtn.setAttribute("aria-pressed", String(soundOn));
  heroSoundBtn.setAttribute("aria-label", soundOn ? "Mute phone demo" : "Turn sound on for phone demo");
  heroSoundLabel.textContent = soundOn ? "Sound on" : "Sound off";
  heroSoundSlash.toggleAttribute("hidden", soundOn);
  heroSoundWaves.toggleAttribute("hidden", !soundOn);
}

function stopTtsAudio() {
  ttsPlayToken += 1;
  ttsAudio.pause();
  ttsAudio.currentTime = 0;
}

function stopOtherAudio(except) {
  if (except !== "tts") stopTtsAudio();
  if (except !== "hero" && heroVideo && !heroVideo.muted) {
    heroVideo.muted = true;
    setHeroSoundUI(false);
  }
  if (except !== "launch" && launchVideo && !launchVideo.paused) {
    launchVideo.pause();
  }
}

function playClipUrl(url) {
  if (!url) return;
  stopOtherAudio("tts");
  const token = ++ttsPlayToken;
  ttsAudio.pause();
  ttsAudio.currentTime = 0;
  ttsAudio.src = url;
  ttsAudio.play().catch((err) => {
    if (token !== ttsPlayToken || err?.name === "AbortError") return;
    addTrace("[tts] tap speaker icon to replay");
  });
}

function setAudioClip(slug) {
  const clip = TTS_CLIPS[slug];
  if (!clip) {
    state.currentAudioSrc = "";
    playTtsBtn.hidden = true;
    return;
  }
  state.currentAudioSrc = clip.src;
  playTtsBtn.hidden = false;
  addTrace(`[tts] file=${clip.src}`, "ok");
  playClipUrl(clip.src);
}

async function speakReply(text, fallbackSlug = "") {
  if (fallbackSlug && !hasApiKey()) {
    setAudioClip(fallbackSlug);
    return;
  }
  if (hasApiKey() && text) {
    const res = await synthesizeSpeech(text, getApiKey(), state.lastLanguage);
    if (res.audioDataUrl) {
      state.currentAudioSrc = res.audioDataUrl;
      playTtsBtn.hidden = false;
      addTrace("[tts] source=sarvam_api", "ok");
      playClipUrl(res.audioDataUrl);
      return;
    }
    addTrace(`[tts] fallback (${res.error})`);
  }
  if (fallbackSlug) {
    setAudioClip(fallbackSlug);
  } else {
    state.currentAudioSrc = "";
    playTtsBtn.hidden = true;
  }
}

function markActiveChip(cmdText) {
  if (!presetList) return;
  for (const btn of presetList.querySelectorAll(".cmd-btn")) {
    btn.classList.toggle("is-active-cmd", btn.dataset.cmd === cmdText);
  }
}

function handleConfirmChoice(choice) {
  const pending = state.pendingConfirm;
  if (!pending) return;
  state.pendingConfirm = null;
  if (choice === "send") {
    state.flowState = { type: "Idle" };
    setRoute("gate");
    renderSimpleCard(
      "Simulated send complete",
      `Sent to ${pending.contact}`,
      `Message body: "${pending.draft}". No real WhatsApp message was sent from this browser demo.`,
    );
    setStatus({
      mood: "done",
      label: "Sent (demo)",
      reply: `${pending.contact}-kku anuppiyachu.`,
      chip: "safety_allow",
    });
    setTraceJson({
      route: "gate",
      decision: "approve",
      app: pending.app,
      contact: pending.contact,
      draft: pending.draft,
      simulated: true,
    });
    addTrace(`[safety] confirm=Approve contact=${pending.contact} simulated=true`, "ok");
    speakReply(`${pending.contact}-kku anuppiyachu.`, pending.contact.toLowerCase() === "amma" ? "draft_sent_amma" : "");
  } else {
    state.flowState = { type: "Idle" };
    setRoute(null);
    renderSimpleCard("Cancelled", "Draft discarded", "Nothing was sent. Session context reset.");
    setStatus({
      mood: "idle",
      label: "Cancelled",
      reply: "Okay, cancel pannitten.",
      chip: "safety_deny",
    });
    setTraceJson({ route: "gate", decision: "deny", reset: "Idle" });
    addTrace("[safety] confirm=Deny reset=Idle", "safe");
    speakReply("Okay, cancel pannitten.", "cancelled");
  }
}

function executeQuickCommand(cmd, ms, source) {
  setRoute(cmd.type === "Navigate" ? "link" : "quick");
  setTraceJson({ route: cmd.type === "Navigate" ? "link" : "quick", source, ms, intent: cmd });
  switch (cmd.type) {
    case "SetTimer":
      startTimer(cmd.seconds);
      setStatus({
        mood: "done",
        label: "Timer started",
        reply: `Timer set for ${formatClockSeconds(cmd.seconds)}.`,
        chip: `quick ${ms}ms`,
      });
      addTrace(`[quick] cmd=SetTimer seconds=${cmd.seconds} ms=${ms}`, "ok");
      speakReply(cmd.seconds === 1500 ? "25 minutes timer set pannitten." : `${formatClockSeconds(cmd.seconds)} timer set pannitten.`, cmd.seconds === 1500 ? "timer_25m" : "");
      break;
    case "SetAlarm": {
      const hh = String(cmd.hour).padStart(2, "0");
      const mm = String(cmd.minute).padStart(2, "0");
      renderSimpleCard("Clock - SET_ALARM", `Alarm at ${hh}:${mm}`, "On Android this fires ACTION_SET_ALARM.");
      setStatus({ mood: "done", label: "Alarm set", reply: `Alarm set for ${hh}:${mm}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=SetAlarm time=${hh}:${mm} ms=${ms}`, "ok");
      speakReply(`Alarm set for ${hh}:${mm}.`);
      break;
    }
    case "SetAlarmIn": {
      const target = new Date(Date.now() + cmd.seconds * 1000);
      const t = target.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
      renderSimpleCard("Clock - SET_ALARM", `Alarm at ${t}`, `Relative alarm in ${formatClockSeconds(cmd.seconds)}.`);
      setStatus({ mood: "done", label: "Alarm set", reply: `Alarm set for ${t}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=SetAlarmIn seconds=${cmd.seconds} ms=${ms}`, "ok");
      speakReply(`Alarm set for ${t}.`);
      break;
    }
    case "TellTime": {
      const now = new Date();
      const big = cmd.date
        ? now.toLocaleDateString([], { weekday: "long", month: "short", day: "numeric", year: "numeric" })
        : now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: true });
      renderSimpleCard(cmd.date ? "QuickIntent - Date" : "QuickIntent - Time", big, "Answered locally before scanning contacts or calling the planner.");
      const spoken = cmd.date ? `Today is ${big}.` : `Time is ${big}.`;
      setStatus({ mood: "done", label: "Done", reply: spoken, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=TellTime date=${cmd.date} ms=${ms}`, "ok");
      speakReply(spoken);
      break;
    }
    case "Answer":
      renderSimpleCard("QuickIntent - Math", cmd.result, `${cmd.expr} = ${cmd.result}`);
      setStatus({ mood: "done", label: "Calculated", reply: cmd.text, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Answer result=${cmd.result} ms=${ms}`, "ok");
      speakReply(cmd.text, cmd.result === "100" ? "math_25x4" : "");
      break;
    case "Torch":
      state.torchOn = cmd.on;
      syncModeUI();
      renderSimpleCard("CameraManager", cmd.on ? "Torch ON" : "Torch OFF", "On Android this toggles the rear flash without opening an app.", cmd.on ? "is-torch" : "");
      setStatus({ mood: "done", label: "Torch updated", reply: cmd.on ? "Torch turned on." : "Torch turned off.", chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Torch on=${cmd.on} ms=${ms}`, "ok");
      speakReply(cmd.on ? "Torch on pannitten." : "Torch off pannitten.", cmd.on ? "torch_on" : "");
      break;
    case "Volume":
      if (cmd.direction === "up") {
        state.muted = false;
        state.volume = Math.min(100, state.volume + 15);
      } else if (cmd.direction === "down") {
        state.volume = Math.max(0, state.volume - 15);
      } else if (cmd.direction === "mute") {
        state.muted = true;
      } else if (cmd.direction === "unmute") {
        state.muted = false;
      } else if (cmd.direction === "max") {
        state.muted = false;
        state.volume = 100;
      }
      syncModeUI();
      renderVolumeCard();
      setStatus({ mood: "done", label: "Volume updated", reply: state.muted ? "Phone muted." : `Volume set to ${state.volume}%.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Volume dir=${cmd.direction} ms=${ms}`, "ok");
      break;
    case "Media":
      if (cmd.action === "pause") state.mediaPlaying = false;
      else if (cmd.action === "play") state.mediaPlaying = true;
      else if (cmd.action === "next") {
        state.mediaPlaying = true;
        state.mediaTrack = "Demo playlist - next track";
      } else {
        state.mediaPlaying = true;
        state.mediaTrack = "Demo playlist - previous track";
      }
      renderSimpleCard("MediaSession", state.mediaPlaying ? "Playing" : "Paused", state.mediaTrack);
      setStatus({ mood: "done", label: "Media", reply: `Media ${cmd.action}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Media action=${cmd.action} ms=${ms}`, "ok");
      break;
    case "Navigate": {
      const spec = buildDeepLink(PACKAGES.MAPS, "ENTITY", cmd.place);
      if (spec) {
        renderDeepLinkCard(spec, cmd.place, true);
        setStatus({ mood: "done", label: "Navigation ready", reply: `Navigating to ${cmd.place}.`, chip: `quick ${ms}ms` });
        addTrace(`[quick] cmd=Navigate place="${cmd.place}" ms=${ms}`, "ok");
        speakReply(`${cmd.place}-kku navigation start pannitten.`, /chennai central/i.test(cmd.place) ? "nav_chennai" : "");
      }
      break;
    }
    case "OpenSettings":
      renderSimpleCard("Settings Intent", cmd.summary, `Android action: ${cmd.action}`);
      setStatus({ mood: "done", label: "Opened", reply: cmd.summary, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=OpenSettings action=${cmd.action} ms=${ms}`, "ok");
      speakReply(/wi-?fi/i.test(cmd.summary) ? "Wi-Fi settings open pannitten." : cmd.summary, /wi-?fi/i.test(cmd.summary) ? "wifi_settings" : "");
      break;
    default:
      break;
  }
}

function enterDraftConfirm(contact, draft, app, source) {
  const target = {
    packageName: PACKAGES.WHATSAPP,
    label: "Send",
    role: "button",
    activeContact: contact,
    viewId: "com.whatsapp:id/send",
  };
  const prompt = reasonToConfirm(target);
  state.pendingConfirm = { contact, draft, app };
  state.flowState = { type: "Idle" };
  setRoute("gate");
  renderDraftConfirmCard(contact, draft, app, prompt);
  setStatus({
    mood: "confirm",
    label: "Confirm required",
    reply: `${contact}-kku "${draft}" - send, cancel, or change?`,
    chip: "safety_gate",
  });
  setTraceJson({
    route: "gate",
    source,
    decision: "confirm",
    app,
    contact,
    draft,
    prompt,
  });
  addTrace(`[safety] gate=confirm app=${app} contact=${contact}`, "safe");
  const dLower = draft.toLowerCase();
  const slug =
    contact.toLowerCase() === "amma" && dLower === "hi"
      ? "draft_hi_amma"
      : contact.toLowerCase() === "amma" && dLower.includes("reached safely")
        ? "draft_reached_amma"
        : "";
  speakReply(`${contact}-kku ${draft}. Send pannalama, cancel aa, illa maathanuma?`, slug);
}

function runCommand(raw, opts = {}) {
  const source = opts.source || "text";
  const utterance = String(raw || "").trim();
  if (!utterance) {
    if (cmdError) {
      cmdError.textContent = "Type a command first.";
      cmdError.hidden = false;
    }
    if (cmdInput) {
      cmdInput.setAttribute("aria-invalid", "true");
      cmdInput.focus();
    }
    return;
  }
  if (cmdError) {
    cmdError.textContent = "";
    cmdError.hidden = true;
  }
  if (cmdInput) cmdInput.removeAttribute("aria-invalid");

  state.epoch += 1;
  const t0 = performance.now();

  if (state.pendingConfirm) {
    const outcome = parseConfirm(utterance, true);
    if (outcome.type === "Approve") {
      handleConfirmChoice("send");
      return;
    }
    if (outcome.type === "Deny") {
      handleConfirmChoice("cancel");
      return;
    }
    const { contact, draft, app } = state.pendingConfirm;
    state.pendingConfirm = null;
    const revAction = reduceFlow(
      { type: "EditingDraft", contact, oldDraft: draft, app, clarifyLeft: 2 },
      utterance,
      matchDemoContacts(utterance),
    );
    addTrace(`[flow] revise=${revAction.type} contact=${contact}`);
    if (revAction.type === "RunMessage") {
      enterDraftConfirm(revAction.contact, revAction.draft, revAction.app, source);
      return;
    }
    if (revAction.type === "CancelAndReset") {
      state.flowState = { type: "Idle" };
      setRoute(null);
      renderSimpleCard("Cancelled", "Draft discarded", "Session reset.");
      setStatus({ mood: "idle", label: "Cancelled", reply: "Okay, cancelled.", chip: "flow_cancel" });
      setTraceJson({ route: "gate", decision: "cancel", source });
      return;
    }
    if (revAction.nextState) state.flowState = revAction.nextState;
    setRoute("gate");
    renderSimpleCard("Draft revision", revAction.question, `Updating message for ${contact}.`);
    setStatus({ mood: "confirm", label: "Clarifying", reply: revAction.question, chip: "flow_ask" });
    setTraceJson({ route: "gate", flow: revAction.type, question: revAction.question });
    return;
  }

  markActiveChip(utterance);

  if (isCancelOrStop(utterance)) {
    state.flowState = { type: "Idle" };
    setRoute(null);
    renderSimpleCard("Stopped", "Reset to idle", "Cancelled current task and cleared any active draft.");
    setStatus({ mood: "idle", label: "Cancelled", reply: "Okay, cancelled.", chip: "cancel" });
    setTraceJson({ route: "none", decision: "cancel", source });
    addTrace(`[cancel] ms=${Math.round(performance.now() - t0)}`);
    return;
  }

  if (isPaymentRequest(utterance)) {
    const ms = Math.round(performance.now() - t0);
    state.flowState = { type: "Idle" };
    setRoute("gate");
    renderSimpleCard(
      "SafetyGate - Hard block",
      PAYMENT_REFUSAL,
      "Maya refuses payments, UPI transfers, bank balance checks, and bills before calling any model.",
      "is-danger",
    );
    setStatus({
      mood: "guard",
      label: "Blocked",
      reply: PAYMENT_REFUSAL,
      alert: "Payment requests are blocked locally.",
      chip: `blocked ${ms}ms`,
    });
    setTraceJson({
      route: "gate",
      source,
      decision: "hard_block",
      reason: "payment_refusal",
      ms,
      utterance,
    });
    addTrace(`[safety] blocked=payment_refusal ms=${ms}`, "safe");
    speakReply(PAYMENT_REFUSAL, "payment_refusal");
    return;
  }

  const matchedContacts = matchDemoContacts(utterance);
  if (state.flowState.type !== "Idle") {
    const flowAction = reduceFlow(state.flowState, utterance, matchedContacts);
    addTrace(`[flow] prev=${state.flowState.type} action=${flowAction.type}`);
    if (flowAction.type === "CancelAndReset") {
      state.flowState = { type: "Idle" };
      setRoute(null);
      renderSimpleCard("Cancelled", "Draft discarded", "Session reset.");
      setStatus({ mood: "idle", label: "Cancelled", reply: "Okay, cancelled.", chip: "flow_cancel" });
      return;
    }
    if (flowAction.type === "Ask" || flowAction.type === "NeedsInput") {
      state.flowState = flowAction.nextState || { type: "Idle" };
      setRoute("gate");
      renderSimpleCard("Clarifying draft", flowAction.question, `Demo contacts: ${DEMO_CONTACTS.join(", ")}`);
      setStatus({ mood: "confirm", label: "Question", reply: flowAction.question, chip: "flow_ask" });
      setTraceJson({ route: "gate", flow: flowAction.type, question: flowAction.question });
      return;
    }
    if (flowAction.type === "RunMessage") {
      enterDraftConfirm(flowAction.contact, flowAction.draft, flowAction.app, source);
      return;
    }
  }

  const quick = matchQuickIntent(utterance);
  if (quick) {
    executeQuickCommand(quick, Math.round(performance.now() - t0), source);
    return;
  }

  const deepLink = deriveSearchDeepLink(utterance);
  if (deepLink && deepLink.isPureSearch) {
    const ms = Math.round(performance.now() - t0);
    setRoute("link");
    renderDeepLinkCard(deepLink, deepLink.query, true);
    setStatus({
      mood: "done",
      label: "DeepLink ready",
      reply: `Opened ${deepLink.label} search for "${deepLink.query}".`,
      chip: `app_link ${ms}ms`,
    });
    setTraceJson({ route: "link", source, ms, deepLink });
    addTrace(`[app_link] pkg=${deepLink.pkg} ms=${ms}`, "ok");
    const slug =
      deepLink.label === "YouTube" && /system design tamil/i.test(deepLink.query)
        ? "youtube_sd"
        : "";
    speakReply(`${deepLink.label}-la ${deepLink.query} search pannitten.`, slug);
    return;
  }

  const localMsg = extractLocalMessageIntent(utterance, DEMO_CONTACTS);
  if (localMsg) {
    const gated = gatePlannedMessage(localMsg, utterance, localMsg.matched);
    addTrace(`[flow] local_msg action=${gated.type} contact=${localMsg.contact || "none"}`);
    if (gated.type === "RunMessage") {
      enterDraftConfirm(gated.contact, gated.draft, gated.app, source);
      return;
    }
    state.flowState = gated.nextState || { type: "Idle" };
    setRoute("gate");
    renderSimpleCard("ConversationFlow - Local", gated.question, `Demo contacts: ${DEMO_CONTACTS.join(", ")}`);
    setStatus({ mood: "confirm", label: "Question", reply: gated.question, chip: "flow_ask" });
    setTraceJson({ route: "gate", flow: gated.type, question: gated.question });
    return;
  }

  if (deepLink) {
    setRoute("link");
    renderDeepLinkCard(deepLink, deepLink.query, false);
    setStatus({
      mood: "done",
      label: "DeepLink preview",
      reply: `Ready to open ${deepLink.label} for "${deepLink.query}".`,
      chip: "app_link",
    });
    setTraceJson({ route: "link", source, deepLink });
    addTrace(`[app_link] pkg=${deepLink.pkg} pure=false`);
    return;
  }

  setRoute("plan");
  renderSimpleCard(
    "Local rules preview",
    "Not handled locally",
    `No local rule matched "${utterance}". On Android, sarvam-105b plans open-ended commands. Try one of the presets on the left.`,
  );
  setStatus({
    mood: "thinking",
    label: "Planner needed",
    reply: "Try one of the preset commands or add a prompt.",
    chip: "local_only",
  });
  setTraceJson({ route: "plan", source, matched: false, utterance });
  addTrace(`[local] no_rule_match chars=${utterance.length}`);
}

function stopMicUi() {
  state.listening = false;
  micBtn.setAttribute("aria-pressed", "false");
  micBtn.setAttribute("aria-label", "Record command with microphone");
  micMeter.hidden = true;
  micMeterFill.style.transform = "scaleX(0)";
}

function stopActiveWork() {
  state.epoch += 1;
  stopTtsAudio();
  if (state.micSession) {
    state.micSession.cancel();
    state.micSession = null;
  }
  stopMicUi();
  setRoute(null);
  setStatus({ mood: "idle", label: "Stopped", reply: "Stopped active task.", chip: "stopped", busy: false });
  addTrace("[stop] active task cancelled");
}

function openBridgeDialog(message = "") {
  sarvamKeyInput.value = getApiKey();
  dialogStatus.textContent = message || (hasApiKey() ? "Sarvam key loaded in sessionStorage." : "Offline mode active (no key saved).");
  if (typeof bridgeDialog.showModal === "function") {
    bridgeDialog.showModal();
  }
}

async function handleMicClick() {
  if (state.listening && state.micSession) {
    state.micSession.stop();
    state.micSession = null;
    return;
  }
  if (!hasApiKey()) {
    openBridgeDialog("Add a Sarvam API key for live mic STT, or use the offline presets.");
    return;
  }
  stopOtherAudio("mic");
  const session = createMicSession({
    onLevel(level) {
      micMeterFill.style.transform = `scaleX(${Math.max(0.04, level).toFixed(2)})`;
    },
    async onStop({ blob, durationMs }) {
      state.micSession = null;
      stopMicUi();
      setStatus({
        mood: "thinking",
        label: "Transcribing",
        reply: "Sending audio to Sarvam STT...",
        chip: "saaras:v4",
        busy: true,
      });
      addTrace(`[mic] recorded=${durationMs}ms bytes=${blob.size}`);
      try {
        const result = await transcribeAudioBlob(blob, getApiKey());
        state.lastLanguage = result.languageCode || "en-IN";
        addTrace(`[stt] model=${result.model} lang=${state.lastLanguage}`, "ok");
        if (!result.transcript) {
          setStatus({
            mood: "error",
            label: "No speech heard",
            reply: "Try speaking closer to the mic.",
            chip: "stt_empty",
          });
          setTraceJson({ stage: "stt", transcript: "", languageCode: result.languageCode });
          return;
        }
        cmdInput.value = result.transcript;
        runCommand(result.transcript, { source: "sarvam_stt" });
      } catch (err) {
        const msg = err?.message || "Sarvam STT failed.";
        setStatus({
          mood: "error",
          label: "STT error",
          reply: msg,
          chip: "stt_error",
        });
        setTraceJson({ stage: "stt", error: msg });
        addTrace(`[stt] error=${msg}`, "safe");
      }
    },
    onError(err) {
      state.micSession = null;
      stopMicUi();
      const msg = err?.message || "Microphone error.";
      setStatus({ mood: "error", label: "Mic error", reply: msg, chip: "mic_error" });
      setTraceJson({ stage: "mic", error: msg });
      addTrace(`[mic] error=${msg}`, "safe");
    },
  });

  state.micSession = session;
  state.listening = true;
  micBtn.setAttribute("aria-pressed", "true");
  micBtn.setAttribute("aria-label", "Stop recording and send to Sarvam STT");
  micMeter.hidden = false;
  setStatus({
    mood: "listening",
    label: "Listening",
    reply: "Speak now. Tap the mic again to send.",
    chip: "getUserMedia",
    busy: true,
  });

  try {
    await session.start();
    addTrace("[mic] capture started");
  } catch (err) {
    state.micSession = null;
    stopMicUi();
    const msg = err?.message || "Microphone permission denied.";
    setStatus({ mood: "error", label: "Mic blocked", reply: msg, chip: "mic_denied" });
    setTraceJson({ stage: "mic", error: msg });
    addTrace(`[mic] denied=${msg}`, "safe");
  }
}

function setupMediaControls() {
  if (heroVideo && reducedMotionQuery.matches) {
    heroVideo.removeAttribute("autoplay");
    heroVideo.pause();
  }
  if (heroSoundBtn && heroVideo) {
    setHeroSoundUI(!heroVideo.muted);
    heroSoundBtn.addEventListener("click", () => {
      const turningOn = heroVideo.muted;
      if (turningOn) stopOtherAudio("hero");
      heroVideo.muted = !turningOn;
      if (turningOn) heroVideo.play().catch(() => {});
      setHeroSoundUI(turningOn);
    });
  }
  if (launchVideo) {
    launchVideo.addEventListener("play", () => stopOtherAudio("launch"));
  }
}

function init() {
  syncClock();
  window.setInterval(syncClock, 15000);
  syncModeUI();
  setupMediaControls();
  setTraceJson({ boot: "ready", mode: hasApiKey() ? "sarvam_bridge" : "offline_audio" });
  addTrace(`[boot] ready mode=${hasApiKey() ? "sarvam_bridge" : "offline"}`);

  reducedMotionQuery.addEventListener("change", (e) => {
    if (e.matches && heroVideo) heroVideo.pause();
  });

  if (presetList) {
    presetList.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-cmd]");
      if (!btn) return;
      state.pendingConfirm = null;
      state.flowState = { type: "Idle" };
      runCommand(btn.dataset.cmd, { source: "preset" });
    });
  }

  if (cmdForm && cmdInput) {
    cmdForm.addEventListener("submit", (e) => {
      e.preventDefault();
      const val = cmdInput.value;
      cmdInput.value = "";
      runCommand(val, { source: "text" });
    });

    cmdInput.addEventListener("input", () => {
      if (cmdInput.value.trim() && cmdError) {
        cmdError.textContent = "";
        cmdError.hidden = true;
        cmdInput.removeAttribute("aria-invalid");
      }
    });

    cmdInput.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && e.isComposing) e.preventDefault();
    });
  }

  if (micBtn) micBtn.addEventListener("click", handleMicClick);
  stopBtn.addEventListener("click", stopActiveWork);
  playTtsBtn.addEventListener("click", () => playClipUrl(state.currentAudioSrc));

  if (openBridgeBtn) openBridgeBtn.addEventListener("click", () => openBridgeDialog());

  if (saveKeyBtn && sarvamKeyInput && dialogStatus) {
    saveKeyBtn.addEventListener("click", () => {
      const saved = setApiKey(sarvamKeyInput.value);
      syncModeUI();
      dialogStatus.textContent = saved
        ? "Key saved in sessionStorage for this tab."
        : "No key entered. Staying in offline mode.";
      addTrace(`[bridge] key=${saved ? "set" : "cleared"}`);
    });
  }

  if (clearKeyBtn && sarvamKeyInput && dialogStatus) {
    clearKeyBtn.addEventListener("click", () => {
      clearApiKey();
      sarvamKeyInput.value = "";
      syncModeUI();
      dialogStatus.textContent = "Key cleared. Offline mode active.";
      addTrace("[bridge] key=cleared");
    });
  }

  clearTraceBtn.addEventListener("click", () => {
    state.traces = [];
    traceList.replaceChildren();
    traceCount.textContent = "0 events";
    setTraceJson({});
  });

  const MASCOT_POOL = [
    "img/maya_mascot_noborder.png",
    "img/maya_listening_noborder.png",
    "img/maya_thinking_noborder.png",
    "img/maya_anim_speak_wide_noborder.png",
    "img/maya_confirm_noborder.png",
    "img/maya_done_noborder.png",
    "img/maya_guard_noborder.png",
    "img/maya_error_noborder.png",
    "img/maya_curious_noborder.png",
    "img/maya_wink_noborder.png",
    "img/maya_excited_noborder.png",
    "img/maya_confused_noborder.png",
    "img/maya_deadpan_noborder.png",
    "img/maya_puff_noborder.png",
    "img/maya_sleepy_noborder.png",
    "img/maya_blink_noborder.png",
  ];
  const cameos = document.querySelectorAll("[data-cameo]");
  if (cameos.length) {
    const shuffled = [...MASCOT_POOL].sort(() => Math.random() - 0.5);
    cameos.forEach((btn, idx) => {
      const img = btn.querySelector("img");
      if (!img) return;
      img.src = shuffled[idx % shuffled.length];
      btn.addEventListener("click", () => {
        const cur = img.getAttribute("src");
        const options = MASCOT_POOL.filter((s) => s !== cur);
        img.src = options[Math.floor(Math.random() * options.length)];
      });
    });
  }
  const tdLaunchBtn = document.getElementById("td-launch-btn");
  const tdFrameWrap = document.getElementById("td-frame-wrap");
  const tdIframe = document.getElementById("td-iframe");
  if (tdLaunchBtn && tdFrameWrap && tdIframe) {
    tdLaunchBtn.addEventListener("click", () => {
      const url = tdLaunchBtn.dataset.tdUrl;
      if (!url) return;
      if (tdFrameWrap.hidden) {
        tdIframe.src = url;
        tdFrameWrap.hidden = false;
        tdLaunchBtn.textContent = "Reload live APK";
      } else {
        tdIframe.src = url;
      }
    });
  }

  const copyPromptBtn = document.getElementById("copy-gemini-prompt-btn");
  const geminiPromptEl = document.getElementById("gemini-setup-prompt");
  const copyStatusEl = document.getElementById("copy-gemini-status");
  if (copyPromptBtn && geminiPromptEl) {
    let resetTimer = null;
    const setCopied = (ok, msg) => {
      copyPromptBtn.textContent = ok ? "Copied" : "Copy Gemini prompt";
      if (copyStatusEl) copyStatusEl.textContent = msg;
      clearTimeout(resetTimer);
      resetTimer = setTimeout(() => {
        copyPromptBtn.textContent = "Copy Gemini prompt";
        if (copyStatusEl) copyStatusEl.textContent = "";
      }, 2400);
    };
    copyPromptBtn.addEventListener("click", async () => {
      const text = geminiPromptEl.textContent.trim();
      try {
        await navigator.clipboard.writeText(text);
        setCopied(true, "Copied. Paste into Gemini, tap Live, then share your screen.");
      } catch {
        const range = document.createRange();
        range.selectNodeContents(geminiPromptEl);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
        const ok = document.execCommand && document.execCommand("copy");
        setCopied(
          Boolean(ok),
          ok ? "Copied. Paste into Gemini, tap Live, then share your screen." : "Prompt selected. Copy it manually.",
        );
      }
    });
  }

  const capFilterBtns = document.querySelectorAll("[data-cap-filter]");
  const capCards = document.querySelectorAll("[data-cap-cat]");
  if (capFilterBtns.length && capCards.length) {
    capFilterBtns.forEach((btn) => {
      btn.addEventListener("click", () => {
        const filter = btn.dataset.capFilter;
        capFilterBtns.forEach((b) => {
          const active = b === btn;
          b.classList.toggle("is-active", active);
          b.setAttribute("aria-pressed", String(active));
        });
        capCards.forEach((card) => {
          card.hidden = filter !== "all" && card.dataset.capCat !== filter;
        });
      });
    });
  }

  const setupTabs = document.querySelectorAll("[data-setup-tab]");
  const setupPanels = document.querySelectorAll("[data-setup-panel]");
  if (setupTabs.length && setupPanels.length) {
    setupTabs.forEach((tab) => {
      tab.addEventListener("click", () => {
        const target = tab.dataset.setupTab;
        setupTabs.forEach((t) => {
          const active = t === tab;
          t.classList.toggle("is-active", active);
          t.setAttribute("aria-selected", String(active));
        });
        setupPanels.forEach((panel) => {
          panel.hidden = panel.dataset.setupPanel !== target;
        });
      });
    });
  }
}

init();
