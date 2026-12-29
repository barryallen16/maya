const SESSION_KEY_NAME = "maya_sarvam_api_key";
const MAYA_PROXY_BASE = "https://maya-api.isroot.in";
const SARVAM_STT_URL = "https://api.sarvam.ai/speech-to-text";
const SARVAM_TTS_URL = "https://api.sarvam.ai/text-to-speech";
const MAX_RECORD_MS = 15000;

export function getApiKey() {
  try {
    return (window.sessionStorage.getItem(SESSION_KEY_NAME) || "").trim();
  } catch {
    return "";
  }
}

export function setApiKey(raw) {
  const clean = String(raw || "").trim();
  try {
    if (clean) {
      window.sessionStorage.setItem(SESSION_KEY_NAME, clean);
    } else {
      window.sessionStorage.removeItem(SESSION_KEY_NAME);
    }
  } catch {
    return false;
  }
  return Boolean(clean);
}

export function clearApiKey() {
  try {
    window.sessionStorage.removeItem(SESSION_KEY_NAME);
  } catch {
    return;
  }
}

export function hasApiKey() {
  return getApiKey().length > 0;
}

function pickMimeType() {
  if (typeof MediaRecorder === "undefined") return "";
  const candidates = [
    "audio/webm;codecs=opus",
    "audio/webm",
    "audio/mp4",
    "audio/ogg;codecs=opus",
  ];
  for (const type of candidates) {
    if (MediaRecorder.isTypeSupported(type)) return type;
  }
  return "";
}

function extensionForMime(mime) {
  if (mime.includes("mp4")) return "m4a";
  if (mime.includes("ogg")) return "ogg";
  return "webm";
}

export async function transcribeAudioBlob(blob, apiKey) {
  const key = String(apiKey || "").trim();
  const ext = extensionForMime(blob.type || "audio/webm");
  const form = new FormData();
  form.append("file", blob, `maya-mic.${ext}`);
  form.append("model", "saaras:v4");
  form.append("language_code", "unknown");
  form.append("mode", "codemix");

  const url = key ? SARVAM_STT_URL : `${MAYA_PROXY_BASE}/api/stt`;
  const headers = key ? { "api-subscription-key": key } : {};
  const res = await fetch(url, {
    method: "POST",
    headers,
    body: form,
  });

  if (!res.ok) {
    const detail = await res.text().catch(() => "");
    throw new Error(`Sarvam STT HTTP ${res.status}${detail ? `: ${detail.slice(0, 120)}` : ""}`);
  }

  const data = await res.json();
  return {
    transcript: String(data.transcript || "").trim(),
    languageCode: String(data.language_code || "unknown"),
    model: "saaras:v4",
    requestId: data.request_id || null,
  };
}

export async function synthesizeSpeech(text, apiKey, languageCode = "en-IN") {
  const key = String(apiKey || "").trim();
  const cleanText = String(text || "").trim();
  if (!cleanText) {
    return { audioDataUrl: null, error: "Skipped TTS (missing text)." };
  }
  const targetLang = /^[a-z]{2}-IN$/i.test(languageCode) ? languageCode : "en-IN";
  const url = key ? SARVAM_TTS_URL : `${MAYA_PROXY_BASE}/api/tts`;
  const headers = { "Content-Type": "application/json" };
  if (key) headers["api-subscription-key"] = key;
  try {
    const res = await fetch(url, {
      method: "POST",
      headers,
      body: JSON.stringify({
        inputs: [cleanText.slice(0, 200)],
        target_language_code: targetLang,
        speaker: "gokul_ta_narration",
        model: "bulbul:v4-flash",
        speech_sample_rate: 16000,
      }),
    });
    if (!res.ok) {
      return { audioDataUrl: null, error: `Sarvam TTS HTTP ${res.status}` };
    }
    const data = await res.json();
    const b64 = Array.isArray(data.audios) ? data.audios[0] : "";
    if (!b64) {
      return { audioDataUrl: null, error: "Sarvam TTS returned no audio." };
    }
    return { audioDataUrl: `data:audio/wav;base64,${b64}`, error: null };
  } catch (err) {
    return { audioDataUrl: null, error: err?.message || "Sarvam TTS request failed." };
  }
}

export function createMicSession({ onLevel, onStop, onError }) {
  let stream = null;
  let recorder = null;
  let chunks = [];
  let audioCtx = null;
  let analyser = null;
  let rafId = null;
  let timeoutId = null;
  let stopped = false;
  let cancelled = false;
  let startedAt = 0;

  function cleanup() {
    if (timeoutId !== null) {
      window.clearTimeout(timeoutId);
      timeoutId = null;
    }
    if (rafId !== null) {
      window.cancelAnimationFrame(rafId);
      rafId = null;
    }
    if (audioCtx) {
      audioCtx.close().catch(() => {});
      audioCtx = null;
      analyser = null;
    }
    if (stream) {
      for (const track of stream.getTracks()) {
        track.stop();
      }
      stream = null;
    }
    recorder = null;
  }

  function meterTick() {
    if (!analyser || stopped) return;
    const data = new Uint8Array(analyser.fftSize);
    analyser.getByteTimeDomainData(data);
    let sum = 0;
    for (let i = 0; i < data.length; i += 1) {
      const v = (data[i] - 128) / 128;
      sum += v * v;
    }
    const rms = Math.sqrt(sum / data.length);
    if (onLevel) onLevel(Math.min(1, rms * 3.5));
    rafId = window.requestAnimationFrame(meterTick);
  }

  async function start() {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      throw new Error("Microphone capture is not supported in this browser.");
    }
    if (typeof MediaRecorder === "undefined") {
      throw new Error("MediaRecorder is not supported in this browser.");
    }
    stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    const mimeType = pickMimeType();
    recorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);
    chunks = [];
    startedAt = performance.now();

    try {
      const AudioCtx = window.AudioContext || window.webkitAudioContext;
      if (AudioCtx) {
        audioCtx = new AudioCtx();
        const source = audioCtx.createMediaStreamSource(stream);
        analyser = audioCtx.createAnalyser();
        analyser.fftSize = 256;
        source.connect(analyser);
        meterTick();
      }
    } catch {
      analyser = null;
    }

    recorder.addEventListener("dataavailable", (e) => {
      if (e.data && e.data.size > 0) chunks.push(e.data);
    });

    recorder.addEventListener("stop", () => {
      const durationMs = Math.round(performance.now() - startedAt);
      const finalMime = recorder?.mimeType || mimeType || "audio/webm";
      const blob = new Blob(chunks, { type: finalMime });
      const wasCancelled = cancelled;
      cleanup();
      if (!wasCancelled && onStop) {
        onStop({ blob, durationMs, mimeType: finalMime });
      }
    });

    recorder.addEventListener("error", (e) => {
      const msg = e?.error?.message || "Microphone recording failed.";
      cleanup();
      if (onError) onError(new Error(msg));
    });

    recorder.start();
    timeoutId = window.setTimeout(() => {
      if (!stopped) stop();
    }, MAX_RECORD_MS);
  }

  function stop() {
    if (stopped) return;
    stopped = true;
    if (recorder && recorder.state !== "inactive") {
      recorder.stop();
    } else {
      cleanup();
    }
  }

  function cancel() {
    cancelled = true;
    stop();
  }

  return { start, stop, cancel };
}
