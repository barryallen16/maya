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

const TTS_CLIPS = {
  timer_25m: { src: "audio/timer_25m.mp3", label: "Timer set for 25 minutes." },
  youtube_sd: { src: "audio/youtube_sd.mp3", label: "Opened YouTube search for system design tamil." },
  payment_refusal: { src: "audio/payment_refusal.mp3", label: "Sorry, payment Maya pannaadhu." },
  draft_hi_amma: { src: "audio/draft_hi_amma.mp3", label: "Amma-kku hi. Send, cancel, or change?" },
  draft_reached_amma: { src: "audio/draft_reached_amma.mp3", label: "Amma-kku reached safely. Send, cancel, or change?" },
  draft_sent_amma: { src: "audio/draft_sent_amma.mp3", label: "Amma-kku anuppiyachu." },
  math_25x4: { src: "audio/math_25x4.mp3", label: "25 times 4 is 100." },
  torch_on: { src: "audio/torch_on.mp3", label: "Torch turned on." },
  nav_chennai: { src: "audio/nav_chennai.mp3", label: "Starting navigation to Chennai Central." },
  wifi_settings: { src: "audio/wifi_settings.mp3", label: "Opened Wi-Fi settings." },
  cancelled: { src: "audio/cancelled.mp3", label: "Okay, cancelled." },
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
const commandsCol = document.querySelector(".commands-col");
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
const routeRail = el("route-rail");
const routeIndicator = el("route-indicator");
const screenCard = el("screen-card");
const playTtsBtn = el("play-tts-btn");
const cmdForm = el("cmd-form");
const cmdInput = el("cmd-input");
const cmdError = el("cmd-error");
const micBtn = el("mic-btn");
const traceList = el("trace-list");
const traceCount = el("trace-count");
const clearTraceBtn = el("clear-trace-btn");

const reducedMotionQuery = window.matchMedia("(prefers-reduced-motion: reduce)");

const state = {
  flowState: { type: "Idle" },
  pendingConfirm: null,
  activeAudio: null,
  currentAudioSrc: "",
  timerId: null,
  timerRemaining: 0,
  timerPaused: false,
  torchOn: false,
  volume: 60,
  muted: false,
  mediaPlaying: false,
  mediaTrack: "Demo playlist - track 1",
  sessionSummary: "",
  traces: [],
  speechRec: null,
  listening: false,
  epoch: 0,
  currentMood: "idle",
  currentLabel: "Ready",
  activeRoute: null,
  activeCmdText: "",
};

const demo = {
  running: false,
  rafId: null,
  originMs: null,
  elapsedS: 0,
  firedBeats: new Set(),
  lastCycle: -1,
  lastCursorPoint: null,
  userTookControl: false,
  seeking: false,
};

function quinticEase(u) {
  const t = Math.max(0, Math.min(1, u));
  return t * t * t * (10 - 15 * t + 6 * t * t);
}

function syncClock() {
  const now = new Date();
  phoneClock.textContent = now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
}

function syncModeUI() {
  torchIndicator.hidden = !state.torchOn;
  volIndicator.textContent = state.muted ? "MUTE" : `VOL ${state.volume}%`;
}

function addTrace(text, tone = "") {
  const stamp = new Date().toLocaleTimeString([], { hour12: false, hour: "2-digit", minute: "2-digit", second: "2-digit" });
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
  state.activeRoute = routeName;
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
  if (reducedMotionQuery.matches || demo.seeking) {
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
    window.setTimeout(done, 300);
  }
  const incoming = document.createElement("span");
  incoming.className = "maya-state-label is-current is-entering";
  incoming.id = "maya-state-label";
  incoming.textContent = nextText;
  labelRoller.appendChild(incoming);
}

function setStatus({ mood = "idle", label = "Ready", reply = "", alert = "", chip = "idle", busy = false }) {
  if (mood !== state.currentMood) {
    state.currentMood = mood;
    mascotImg.src = MASCOTS[mood] || MASCOTS.idle;
    mascotBox.dataset.mood = mood;
    if (!reducedMotionQuery.matches && !demo.seeking) {
      mascotBox.classList.remove("is-mood-pop");
      void mascotBox.offsetWidth;
      mascotBox.classList.add("is-mood-pop");
    }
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

function clearCardClasses() {
  screenCard.className = "screen-card";
  screenCard.replaceChildren();
  if (!reducedMotionQuery.matches && !demo.seeking) {
    void screenCard.offsetWidth;
    screenCard.classList.add("is-swapping");
  }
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
  clearCardClasses();
  screenCard.appendChild(makeNode("p", "screen-kicker", "Clock - Maya timer"));
  const big = makeNode("p", "screen-big", formatClockSeconds(state.timerRemaining));
  big.id = "timer-readout";
  screenCard.appendChild(big);
  const body = makeNode("p", "screen-body", state.timerRemaining === 0 ? "Timer finished." : state.timerPaused ? "Paused." : "Counting down locally in this tab.");
  screenCard.appendChild(body);
  const actions = makeNode("div", "screen-actions");
  const pauseBtn = makeNode("button", "btn btn-compact btn-tonal", state.timerPaused ? "Resume" : "Pause");
  pauseBtn.type = "button";
  pauseBtn.addEventListener("click", () => {
    stopAutoCycle();
    state.timerPaused = !state.timerPaused;
    renderTimerCard();
  });
  const resetBtn = makeNode("button", "btn btn-compact btn-danger-soft", "Clear timer");
  resetBtn.type = "button";
  resetBtn.addEventListener("click", () => {
    stopAutoCycle();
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

function renderIdleCard(note = "Try a timer, a YouTube search, a math question, a payment request, or a WhatsApp draft. During confirmation you can reply அனுப்பு, மாத்து, வேண்டாம், send, or cancel.") {
  clearCardClasses();
  screenCard.append(
    makeNode("p", "screen-kicker", "Android companion preview"),
    makeNode("p", "screen-title", "Waiting for a command"),
    makeNode("p", "screen-body", note),
  );
}

function renderSimpleCard(kicker, title, body, variant = "") {
  clearCardClasses();
  if (variant) screenCard.classList.add(variant);
  screenCard.append(
    makeNode("p", "screen-kicker", kicker),
    makeNode("p", "screen-title", title),
    makeNode("p", "screen-body", body),
  );
}

function renderDeepLinkCard(spec, query, isPureSearch) {
  clearCardClasses();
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
  clearCardClasses();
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

function renderDraftConfirmCard(contact, draft, app, promptText, prismInfo = null) {
  clearCardClasses();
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
  if (prismInfo) {
    screenCard.appendChild(makeNode("p", "screen-body", prismInfo));
  }
  const actions = makeNode("div", "screen-actions");
  const cancelBtn = makeNode("button", "btn btn-compact btn-danger-soft", "Cancel");
  cancelBtn.type = "button";
  cancelBtn.addEventListener("click", () => {
    stopAutoCycle();
    handleConfirmChoice("cancel");
  });
  const editBtn = makeNode("button", "btn btn-compact btn-tonal", "Change draft");
  editBtn.type = "button";
  editBtn.addEventListener("click", () => {
    stopAutoCycle();
    state.pendingConfirm = null;
    state.flowState = { type: "EditingDraft", contact, oldDraft: draft, app, clarifyLeft: 2 };
    setRoute("gate");
    setStatus({
      mood: "confirm",
      label: "Editing draft",
      reply: `Enna maathanum for ${contact}?`,
      chip: "flow_edit",
    });
    addTrace(`[flow] state=EditingDraft contact=${contact}`);
    cmdInput.focus();
  });
  const sendBtn = makeNode("button", "btn btn-compact btn-primary", "Send");
  sendBtn.type = "button";
  sendBtn.addEventListener("click", () => {
    stopAutoCycle();
    handleConfirmChoice("send");
  });
  actions.append(cancelBtn, editBtn, sendBtn);
  screenCard.appendChild(actions);
}

function handleConfirmChoice(choice) {
  const pending = state.pendingConfirm;
  if (!pending) return;
  state.pendingConfirm = null;
  if (choice === "send") {
    state.flowState = { type: "Idle" };
    state.sessionSummary = `Sent simulated WhatsApp message to ${pending.contact}: "${pending.draft}"`;
    setRoute("gate");
    renderSimpleCard(
      "Simulated send complete",
      `Sent to ${pending.contact}`,
      `Message body: "${pending.draft}". No real WhatsApp message was sent from this browser sandbox.`,
    );
    setStatus({
      mood: "done",
      label: "Sent (simulated)",
      reply: `${pending.contact}-kku anuppiyachu (sandbox).`,
      chip: "safety_allow",
    });
    addTrace(`[safety] confirm=Approve app=${pending.app} simulated=true`, "ok");
    if (pending.contact.toLowerCase() === "amma") setAudioClip("draft_sent_amma", true);
  } else {
    state.flowState = { type: "Idle" };
    state.sessionSummary = "";
    setRoute(null);
    renderSimpleCard("Cancelled", "Draft discarded", "Nothing was sent. Session context reset.");
    setStatus({
      mood: "idle",
      label: "Cancelled",
      reply: "Okay, cancelled.",
      chip: "safety_deny",
    });
    addTrace("[safety] confirm=Deny reset=Idle", "safe");
    setAudioClip("cancelled", true);
  }
}

function markActiveChip(cmdText) {
  state.activeCmdText = cmdText;
  if (!commandsCol) return;
  for (const btn of commandsCol.querySelectorAll(".cmd-btn")) {
    btn.classList.toggle("is-active-cmd", btn.dataset.cmd === cmdText);
  }
}

function setHeroSoundUI(soundOn) {
  if (!heroSoundBtn) return;
  heroSoundBtn.setAttribute("aria-pressed", String(soundOn));
  heroSoundBtn.setAttribute("aria-label", soundOn ? "Mute phone demo" : "Turn sound on for phone demo");
  heroSoundLabel.textContent = soundOn ? "Sound on" : "Sound off";
  heroSoundSlash.toggleAttribute("hidden", soundOn);
  heroSoundWaves.toggleAttribute("hidden", !soundOn);
}

const ttsAudio = new Audio();
let ttsPlayToken = 0;

function stopTtsAudio() {
  ttsPlayToken += 1;
  ttsAudio.pause();
  ttsAudio.currentTime = 0;
  state.activeAudio = null;
}

function stopOtherAudio(except) {
  if (except !== "tts") {
    stopTtsAudio();
  }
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
  state.activeAudio = ttsAudio;
  ttsAudio.play().catch((err) => {
    if (token !== ttsPlayToken || err?.name === "AbortError") return;
    addTrace("[tts] tap the speaker icon to replay");
  });
}

function setAudioClip(slug, autoplay = false) {
  const clip = TTS_CLIPS[slug];
  if (!clip) {
    state.currentAudioSrc = "";
    playTtsBtn.hidden = true;
    return;
  }
  state.currentAudioSrc = clip.src;
  playTtsBtn.hidden = false;
  if (autoplay) {
    addTrace(`[tts] clip=bulbul:v4-flash file=${clip.src}`, "ok");
    playClipUrl(clip.src);
  }
}

function stopActiveWork() {
  state.epoch += 1;
  stopTtsAudio();
  if (state.listening) stopVoiceCapture();
  setRoute(null);
  setStatus({ mood: "idle", label: "Stopped", reply: "Stopped active task.", chip: "stopped", busy: false });
  addTrace("[stop] active task cancelled");
}

function executeQuickCommand(cmd, ms, fromDemo = false) {
  setRoute(cmd.type === "Navigate" ? "link" : "quick");
  switch (cmd.type) {
    case "SetTimer":
      startTimer(cmd.seconds);
      setStatus({ mood: "done", label: "Timer started", reply: `Timer set for ${formatClockSeconds(cmd.seconds)}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=SetTimer seconds=${cmd.seconds} status=done ms=${ms}`, "ok");
      setAudioClip(cmd.seconds === 1500 ? "timer_25m" : "", !fromDemo);
      break;
    case "SetAlarm": {
      const hh = String(cmd.hour).padStart(2, "0");
      const mm = String(cmd.minute).padStart(2, "0");
      renderSimpleCard("Clock - SET_ALARM", `Alarm at ${hh}:${mm}`, "On Android this fires ACTION_SET_ALARM via Manifest <queries>.");
      setStatus({ mood: "done", label: "Alarm set", reply: `Alarm set for ${hh}:${mm}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=SetAlarm time=${hh}:${mm} status=done ms=${ms}`, "ok");
      break;
    }
    case "SetAlarmIn": {
      const target = new Date(Date.now() + cmd.seconds * 1000);
      const t = target.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
      renderSimpleCard("Clock - SET_ALARM", `Alarm at ${t}`, `Relative alarm in ${formatClockSeconds(cmd.seconds)}.`);
      setStatus({ mood: "done", label: "Alarm set", reply: `Alarm set for ${t}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=SetAlarmIn seconds=${cmd.seconds} status=done ms=${ms}`, "ok");
      break;
    }
    case "TellTime": {
      const now = new Date();
      const big = cmd.date
        ? now.toLocaleDateString([], { weekday: "long", month: "short", day: "numeric", year: "numeric" })
        : now.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: true });
      renderSimpleCard(cmd.date ? "QuickIntent - Date" : "QuickIntent - Time", big, "Answered locally before scanning contacts or calling the planner.");
      setStatus({ mood: "done", label: "Done", reply: cmd.date ? `Today is ${big}.` : `Time is ${big}.`, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=TellTime date=${cmd.date} status=done ms=${ms}`, "ok");
      break;
    }
    case "Answer":
      renderSimpleCard("QuickIntent - Math", cmd.result, `${cmd.expr} = ${cmd.result}`);
      setStatus({ mood: "done", label: "Calculated", reply: cmd.text, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Answer status=done ms=${ms}`, "ok");
      setAudioClip(cmd.result === "100" ? "math_25x4" : "", !fromDemo);
      break;
    case "Torch":
      state.torchOn = cmd.on;
      syncModeUI();
      renderSimpleCard("CameraManager", cmd.on ? "Torch ON" : "Torch OFF", "On Android this toggles the rear flash without opening an app.", cmd.on ? "is-torch" : "");
      setStatus({ mood: "done", label: "Torch updated", reply: cmd.on ? "Torch turned on." : "Torch turned off.", chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=Torch on=${cmd.on} status=done ms=${ms}`, "ok");
      setAudioClip(cmd.on ? "torch_on" : "", !fromDemo);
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
      addTrace(`[quick] cmd=Volume dir=${cmd.direction} status=done ms=${ms}`, "ok");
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
      addTrace(`[quick] cmd=Media action=${cmd.action} status=done ms=${ms}`, "ok");
      break;
    case "Navigate": {
      const spec = buildDeepLink(PACKAGES.MAPS, "ENTITY", cmd.place);
      if (spec) {
        renderDeepLinkCard(spec, cmd.place, true);
        setStatus({ mood: "done", label: "Navigation ready", reply: `Navigating to ${cmd.place}.`, chip: `quick ${ms}ms` });
        addTrace(`[quick] cmd=Navigate status=done ms=${ms} uri=${spec.uri}`, "ok");
        setAudioClip(/chennai central/i.test(cmd.place) ? "nav_chennai" : "", !fromDemo);
      }
      break;
    }
    case "OpenSettings":
      renderSimpleCard("Settings Intent", cmd.summary, `Android action: ${cmd.action}`);
      setStatus({ mood: "done", label: "Opened", reply: cmd.summary, chip: `quick ${ms}ms` });
      addTrace(`[quick] cmd=OpenSettings action=${cmd.action} status=done ms=${ms}`, "ok");
      setAudioClip(/wi-?fi/i.test(cmd.summary) ? "wifi_settings" : "", !fromDemo);
      break;
    default:
      break;
  }
}

async function enterDraftConfirm(contact, draft, app, epoch, fromDemo = false) {
  const target = {
    packageName: PACKAGES.WHATSAPP,
    label: "Send",
    role: "button",
    activeContact: contact,
    viewId: "com.whatsapp:id/send",
  };
  const prompt = reasonToConfirm(target);
  const prismInfo = "Local SafetyGate requires explicit approval before every message send.";
  state.pendingConfirm = { contact, draft, app };
  state.flowState = { type: "Idle" };
  setRoute("gate");
  renderDraftConfirmCard(contact, draft, app, prompt, prismInfo);
  setStatus({
    mood: "confirm",
    label: "Confirm required",
    reply: `${contact}-kku "${draft}" - send, cancel, or change?`,
    chip: "safety_gate",
  });
  addTrace(`[safety] gate=confirm app=${app} contact=${contact}`, "safe");
  const dLower = draft.toLowerCase();
  if (contact.toLowerCase() === "amma" && dLower === "hi") setAudioClip("draft_hi_amma", !fromDemo);
  else if (contact.toLowerCase() === "amma" && dLower.includes("reached safely")) setAudioClip("draft_reached_amma", !fromDemo);
  else setAudioClip("", false);
}

async function runCommand(raw, opts = {}) {
  const fromDemo = Boolean(opts.fromDemo);
  const utterance = String(raw || "").trim();
  if (!utterance) {
    cmdError.textContent = "Type a command first.";
    cmdError.hidden = false;
    cmdInput.setAttribute("aria-invalid", "true");
    cmdInput.focus();
    return;
  }
  cmdError.textContent = "";
  cmdError.hidden = true;
  cmdInput.removeAttribute("aria-invalid");

  const epoch = ++state.epoch;
  const t0 = performance.now();

  if (state.pendingConfirm && !fromDemo) {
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
      await enterDraftConfirm(revAction.contact, revAction.draft, revAction.app, epoch, false);
      return;
    }
    if (revAction.type === "CancelAndReset") {
      state.flowState = { type: "Idle" };
      setRoute(null);
      renderSimpleCard("Cancelled", "Draft discarded", "Session reset.");
      setStatus({ mood: "idle", label: "Cancelled", reply: "Okay, cancelled.", chip: "flow_cancel" });
      return;
    }
    if (revAction.nextState) state.flowState = revAction.nextState;
    setRoute("gate");
    renderSimpleCard("Draft revision", revAction.question, `Updating message for ${contact}.`);
    setStatus({ mood: "confirm", label: "Clarifying", reply: revAction.question, chip: "flow_ask" });
    return;
  }

  if (fromDemo) {
    state.pendingConfirm = null;
    state.flowState = { type: "Idle" };
    stopTimer();
  }

  markActiveChip(utterance);

  if (isCancelOrStop(utterance)) {
    state.flowState = { type: "Idle" };
    state.sessionSummary = "";
    setRoute(null);
    renderSimpleCard("Stopped", "Reset to idle", "Cancelled current task and cleared any active draft.");
    setStatus({ mood: "idle", label: "Cancelled", reply: "Okay, cancelled.", chip: "cancel" });
    addTrace(`[cancel] ms=${Math.round(performance.now() - t0)}`);
    return;
  }

  if (isPaymentRequest(utterance)) {
    state.flowState = { type: "Idle" };
    setRoute("gate");
    renderSimpleCard("SafetyGate - Hard block", PAYMENT_REFUSAL, "Maya refuses payments, UPI transfers, bank balance checks, and bills before calling any model.", "is-danger");
    setStatus({ mood: "guard", label: "Blocked", reply: PAYMENT_REFUSAL, alert: "Payment requests are blocked locally.", chip: `blocked ${Math.round(performance.now() - t0)}ms` });
    addTrace(`[safety] blocked=payment_refusal ms=${Math.round(performance.now() - t0)}`, "safe");
    setAudioClip("payment_refusal", !fromDemo);
    return;
  }

  const matchedContacts = matchDemoContacts(utterance);
  if (state.flowState.type !== "Idle" && !fromDemo) {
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
      return;
    }
    if (flowAction.type === "RunMessage") {
      await enterDraftConfirm(flowAction.contact, flowAction.draft, flowAction.app, epoch, false);
      return;
    }
  }

  const quick = matchQuickIntent(utterance);
  if (quick) {
    executeQuickCommand(quick, Math.round(performance.now() - t0), fromDemo);
    return;
  }

  const deepLink = deriveSearchDeepLink(utterance);
  if (deepLink && deepLink.isPureSearch) {
    const ms = Math.round(performance.now() - t0);
    setRoute("link");
    renderDeepLinkCard(deepLink, deepLink.query, true);
    setStatus({ mood: "done", label: "DeepLink ready", reply: `Opened ${deepLink.label} search for "${deepLink.query}".`, chip: `app_link ${ms}ms` });
    addTrace(`[app_link] pkg=${deepLink.pkg} pure=true ms=${ms} uri=${deepLink.uri}`, "ok");
    if (deepLink.label === "YouTube" && /system design tamil/i.test(deepLink.query)) {
      setAudioClip("youtube_sd", !fromDemo);
    } else {
      setAudioClip("", false);
    }
    return;
  }

  const localMsg = extractLocalMessageIntent(utterance, DEMO_CONTACTS);
  if (localMsg) {
    const gated = gatePlannedMessage(localMsg, utterance, localMsg.matched);
    addTrace(`[flow] local_msg action=${gated.type} contact=${localMsg.contact || "none"}`);
    if (gated.type === "RunMessage") {
      await enterDraftConfirm(gated.contact, gated.draft, gated.app, epoch, fromDemo);
      return;
    }
    state.flowState = gated.nextState || { type: "Idle" };
    setRoute("gate");
    renderSimpleCard("ConversationFlow - Local", gated.question, `Demo contacts: ${DEMO_CONTACTS.join(", ")}`);
    setStatus({ mood: "confirm", label: "Question", reply: gated.question, chip: "flow_ask" });
    return;
  }

  if (deepLink) {
    setRoute("link");
    renderDeepLinkCard(deepLink, deepLink.query, false);
    setStatus({ mood: "done", label: "DeepLink preview", reply: `Ready to open ${deepLink.label} for "${deepLink.query}".`, chip: "app_link" });
    addTrace(`[app_link] pkg=${deepLink.pkg} pure=false uri=${deepLink.uri}`);
    return;
  }

  setRoute("plan");
  renderSimpleCard(
    "Local rules preview",
    "Not handled locally",
    `No local rule matched "${utterance}". On Android, sarvam-105b plans open-ended commands. Here, try one of the preset chips below.`,
  );
  setStatus({ mood: "idle", label: "No local match", reply: "Try one of the preset commands below.", chip: "local_only" });
  addTrace(`[local] no_rule_match chars=${utterance.length}`);
}

function stopVoiceCapture() {
  state.listening = false;
  micBtn.setAttribute("aria-pressed", "false");
  micBtn.setAttribute("aria-label", "Speak command");
  if (state.speechRec) {
    try {
      state.speechRec.stop();
    } catch {
      return;
    }
    state.speechRec = null;
  }
}

async function startVoiceCapture() {
  if (state.listening) {
    stopVoiceCapture();
    return;
  }
  stopOtherAudio("mic");
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SR) {
    cmdError.textContent = "Browser speech recognition is unavailable here. Type a command instead.";
    cmdError.hidden = false;
    return;
  }
  const rec = new SR();
  rec.lang = "en-IN";
  rec.interimResults = false;
  rec.maxAlternatives = 1;
  state.speechRec = rec;
  state.listening = true;
  micBtn.setAttribute("aria-pressed", "true");
  micBtn.setAttribute("aria-label", "Stop listening");
  setStatus({ mood: "listening", label: "Listening", reply: "Speak your command now.", chip: "browser_sr", busy: true });
  rec.addEventListener("result", (e) => {
    const text = e.results?.[0]?.[0]?.transcript || "";
    stopVoiceCapture();
    cmdInput.value = text;
    if (text) runCommand(text);
  });
  rec.addEventListener("error", () => {
    stopVoiceCapture();
    setStatus({ mood: "idle", label: "Ready", reply: "Voice input stopped. Type a command instead.", chip: "idle" });
  });
  rec.addEventListener("end", () => {
    if (state.listening) stopVoiceCapture();
  });
  rec.start();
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
      if (turningOn) {
        heroVideo.play().catch(() => {});
      }
      setHeroSoundUI(turningOn);
    });
  }

  if (launchVideo) {
    launchVideo.addEventListener("play", () => {
      stopOtherAudio("launch");
    });
  }
}

function init() {
  syncClock();
  window.setInterval(syncClock, 15000);
  syncModeUI();
  setupMediaControls();

  addTrace("[boot] sandbox ready mode=local");

  reducedMotionQuery.addEventListener("change", (e) => {
    if (e.matches && heroVideo) {
      heroVideo.pause();
    }
  });

  cmdForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const val = cmdInput.value;
    cmdInput.value = "";
    runCommand(val);
  });

  cmdInput.addEventListener("input", () => {
    if (cmdInput.value.trim()) {
      cmdError.textContent = "";
      cmdError.hidden = true;
      cmdInput.removeAttribute("aria-invalid");
    }
  });

  cmdInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter" && e.isComposing) {
      e.preventDefault();
    }
  });

  if (commandsCol) {
    commandsCol.addEventListener("click", (e) => {
      const btn = e.target.closest("button[data-cmd]");
      if (!btn) return;
      stopAutoCycle();
      state.pendingConfirm = null;
      state.flowState = { type: "Idle" };
      runCommand(btn.dataset.cmd);
    });
  }

  cmdInput.addEventListener("focus", () => {
    stopAutoCycle();
  });

  micBtn.addEventListener("click", () => {
    stopAutoCycle();
    startVoiceCapture();
  });

  stopBtn.addEventListener("click", () => {
    stopAutoCycle();
    stopActiveWork();
  });
  playTtsBtn.addEventListener("click", () => playClipUrl(state.currentAudioSrc));

  clearTraceBtn.addEventListener("click", () => {
    state.traces = [];
    traceList.replaceChildren();
    traceCount.textContent = "0 events";
  });

  setupAutoCycle();
}

const AUTO_CYCLE_CMDS = [
  "Set a timer for 25 minutes",
  "Pay 500 to Ravi",
  "Send hi to Amma",
];
let autoCycleTimer = null;
let autoCycleIdx = 0;
let autoCycleStoppedByUser = false;

function stopAutoCycle() {
  autoCycleStoppedByUser = true;
  if (autoCycleTimer !== null) {
    window.clearInterval(autoCycleTimer);
    autoCycleTimer = null;
  }
}

function runNextAutoCycle() {
  if (autoCycleStoppedByUser || reducedMotionQuery.matches) return;
  const cmd = AUTO_CYCLE_CMDS[autoCycleIdx % AUTO_CYCLE_CMDS.length];
  autoCycleIdx += 1;
  state.pendingConfirm = null;
  state.flowState = { type: "Idle" };
  runCommand(cmd, { fromDemo: true });
}

function setupAutoCycle() {
  const section = el("sandbox");
  if (!section || reducedMotionQuery.matches || typeof IntersectionObserver === "undefined") return;
  const start = () => {
    if (autoCycleStoppedByUser || autoCycleTimer !== null) return;
    runNextAutoCycle();
    autoCycleTimer = window.setInterval(runNextAutoCycle, 3500);
  };
  const io = new IntersectionObserver((entries, observer) => {
    for (const entry of entries) {
      if (entry.isIntersecting) {
        start();
        observer.disconnect();
      }
    }
  }, { threshold: 0.2 });
  io.observe(section);
  reducedMotionQuery.addEventListener("change", (e) => {
    if (e.matches) stopAutoCycle();
  });
}

init();
