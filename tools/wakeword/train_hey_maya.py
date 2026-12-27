import argparse
import asyncio
import concurrent.futures
import json
import os
import subprocess
import time
import urllib.request
import warnings
from pathlib import Path

warnings.filterwarnings("ignore")

import numpy as np
import onnx
import onnxruntime as ort
from scipy import signal
import soundfile as sf
import torch
import torch.nn as nn
from torch.utils.data import DataLoader, TensorDataset

try:
    import edge_tts
except ImportError:
    edge_tts = None

from huggingface_hub import HfApi, hf_hub_download

SAMPLE_RATE = 16000
WINDOW_SAMPLES = 32000
STEP_SAMPLES = 1280
MEL_BINS = 32
EMB_WINDOW = 76
EMB_STRIDE = 8
EMB_DIM = 96
WAKE_FRAMES = 16

VOICES_TRAIN = [
    "en-IN-NeerjaNeural",
    "en-IN-NeerjaExpressiveNeural",
    "en-IN-PrabhatNeural",
    "ta-IN-ValluvarNeural",
    "hi-IN-SwaraNeural",
    "te-IN-MohanNeural",
    "kn-IN-SapnaNeural",
    "ml-IN-MidhunNeural",
    "en-SG-LunaNeural",
    "en-SG-WayneNeural",
    "en-AU-NatashaNeural",
    "en-GB-RyanNeural",
    "en-GB-SoniaNeural",
    "en-CA-ClaraNeural",
    "en-ZA-LeahNeural",
    "en-US-AriaNeural",
    "en-US-GuyNeural",
    "en-US-JennyNeural",
    "en-US-AndrewNeural",
    "en-US-EmmaNeural",
    "en-US-BrianNeural",
    "en-US-AvaNeural",
    "en-US-ChristopherNeural",
    "en-US-EricNeural",
    "en-US-MichelleNeural",
    "en-US-RogerNeural",
    "en-US-SteffanNeural",
    "en-US-AnaNeural",
    "en-US-AndrewMultilingualNeural",
    "en-US-AvaMultilingualNeural",
    "en-US-BrianMultilingualNeural",
]

VOICES_VAL = [
    "ta-IN-PallaviNeural",
    "hi-IN-MadhurNeural",
    "te-IN-ShrutiNeural",
    "kn-IN-GaganNeural",
    "ml-IN-SobhanaNeural",
    "en-AU-WilliamMultilingualNeural",
    "en-GB-LibbyNeural",
    "en-US-DavisNeural",
]

POSITIVE_LATIN = [
    "Hey Maya",
    "Hey, Maya",
    "Hey Maaya",
    "Hay Maya",
    "hey maya!",
    "Hey Maya.",
]

POSITIVE_LOCAL = {
    "ta-IN": ["ஹே மாயா", "ஹேய் மாயா"],
    "hi-IN": ["हे माया"],
    "te-IN": ["హే మాయా"],
}

HARD_NEGATIVE_TEXTS = [
    "Hey",
    "Maya",
    "Hey May",
    "Hey Ma",
    "Hey my",
    "Hi there",
    "Hi ya",
    "Hey ya",
    "Hey yaar",
    "Arey yaar",
    "Hey Maria",
    "Hey Mia",
    "Hey Mama",
    "Hey Amma",
    "Hey Appa",
    "Hey Akka",
    "Hey Anna",
    "Hey Bhaiya",
    "Hey Mira",
    "Hey Mara",
    "Hey Maara",
    "Hey Raya",
    "Hey Jaya",
    "Hey Kaya",
    "Hey Tanya",
    "Hey Ramya",
    "Hey Divya",
    "Hey Priya",
    "Hey Kavya",
    "Hey Nisha",
    "Hey Meera",
    "Hey Mala",
    "Hey Lara",
    "Hey Sara",
    "Hey Tara",
    "Hey Arya",
    "Hey Aanya",
    "Hey Haya",
    "Hey Siri",
    "Hey Google",
    "Okay Google",
    "Alexa",
    "Hey mate",
    "Hey man",
    "Hey bro",
    "Hey friend",
    "Hey my friend",
    "May I",
    "My app",
    "My alarm",
    "My car",
    "My eye",
    "My house",
    "Maybe",
    "Oh my god",
    "Oh my",
    "Say Maya",
    "By Maya",
    "For Maya",
    "Call Maya",
    "Ask Maya",
    "Tell Maya",
    "Message Maya",
    "Maya is here",
    "Wait a minute",
    "Open WhatsApp",
    "Set a timer",
    "Call mom",
    "Call Amma",
    "Call Appa",
    "What time is it",
    "Good morning",
    "Good night",
    "Stop listening",
    "Cancel that",
    "Play music",
    "Turn on light",
    "How are you",
    "Thank you",
    "Yeah yeah",
    "Oh yeah",
    "Enna pa",
    "Sari pa",
    "Hello hello",
    "Bye bye",
    "Amma",
    "Appa",
    "Akka",
    "Thambi",
    "Mama",
]

RATES = ["-20%", "-10%", "+0%", "+10%", "+20%", "+28%"]
PITCHES = ["-25Hz", "-12Hz", "+0Hz", "+12Hz", "+25Hz"]


def ensure_openwakeword_onnx(work_dir: Path):
    paths = {}
    for name in ("melspectrogram.onnx", "embedding_model.onnx"):
        p = work_dir / name
        if not p.exists():
            url = f"https://github.com/dscripka/openWakeWord/releases/download/v0.5.1/{name}"
            print(f"downloading {name}...", flush=True)
            urllib.request.urlretrieve(url, p)
        paths[name] = p
    return paths["melspectrogram.onnx"], paths["embedding_model.onnx"]


def load_mit_rirs(max_rirs: int = 120):
    try:
        api = HfApi()
        files = [
            f for f in api.list_repo_files("davidscripka/MIT_environmental_impulse_responses", repo_type="dataset")
            if f.startswith("16khz/") and f.endswith(".wav")
        ]
        files = files[:max_rirs]
        rirs = []
        for rf in files:
            p = hf_hub_download("davidscripka/MIT_environmental_impulse_responses", rf, repo_type="dataset")
            wav, sr = sf.read(p, dtype="float32")
            if wav.ndim > 1:
                wav = wav.mean(axis=1)
            if sr != SAMPLE_RATE or len(wav) < 64:
                continue
            peak = float(np.max(np.abs(wav)))
            if peak > 1e-6:
                rirs.append(wav / peak)
        print(f"loaded {len(rirs)} MIT room impulse responses", flush=True)
        return rirs
    except Exception as exc:
        print(f"warning: could not load MIT RIRs ({exc}); using synthetic reverb only", flush=True)
        return []


def decode_audio_to_16k_int16(raw_bytes: bytes) -> np.ndarray:
    proc = subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-i", "pipe:0", "-f", "s16le", "-ac", "1", "-ar", str(SAMPLE_RATE), "pipe:1"],
        input=raw_bytes,
        capture_output=True,
    )
    if proc.returncode != 0 or not proc.stdout:
        return np.empty((0,), dtype=np.int16)
    return np.frombuffer(proc.stdout, dtype=np.int16)


def read_wav_dir(folder: str | None) -> list[np.ndarray]:
    if not folder or not os.path.isdir(folder):
        return []
    out = []
    for root, _, files in os.walk(folder):
        for fn in sorted(files):
            if fn.lower().endswith((".wav", ".mp3", ".m4a", ".ogg", ".flac")):
                full = os.path.join(root, fn)
                with open(full, "rb") as f:
                    wav = decode_audio_to_16k_int16(f.read())
                if len(wav) >= 3200:
                    out.append(wav)
    return out


def trim_silence(wav: np.ndarray, rel_thresh: float = 0.06, pad_samples: int = 800) -> np.ndarray:
    if len(wav) < 640:
        return wav
    x = np.abs(wav.astype(np.float32))
    frame = 320
    n_frames = len(x) // frame
    if n_frames < 2:
        return wav
    env = x[:n_frames * frame].reshape(n_frames, frame).max(axis=1)
    peak = float(env.max())
    if peak < 150.0:
        return wav
    active = np.where(env >= peak * rel_thresh)[0]
    if len(active) == 0:
        return wav
    start = max(0, int(active[0]) * frame - pad_samples)
    end = min(len(wav), (int(active[-1]) + 1) * frame + pad_samples)
    return wav[start:end]


def speed_perturb(wav: np.ndarray, factor: float) -> np.ndarray:
    if abs(factor - 1.0) < 0.01 or len(wav) < 1600:
        return wav
    new_len = max(1600, int(round(len(wav) / factor)))
    src_idx = np.linspace(0.0, len(wav) - 1, new_len, dtype=np.float32)
    resampled = np.interp(src_idx, np.arange(len(wav), dtype=np.float32), wav.astype(np.float32))
    return np.clip(resampled, -32768, 32767).astype(np.int16)


def make_colored_noise(length: int, rng: np.random.Generator) -> np.ndarray:
    kind = rng.choice(["white", "pink", "brown", "hum", "mixed"])
    white = rng.normal(0.0, 1.0, size=length).astype(np.float32)
    if kind == "white":
        n = white
    elif kind == "pink":
        b = [0.049922035, -0.095993537, 0.050612699, -0.004408786]
        a = [1.0, -2.494956002, 2.017265875, -0.522189400]
        n = signal.lfilter(b, a, white).astype(np.float32)
    elif kind == "brown":
        n = np.cumsum(white).astype(np.float32)
        n = signal.sosfilt(signal.butter(2, 30.0 / (SAMPLE_RATE * 0.5), btype="high", output="sos"), n).astype(np.float32)
    elif kind == "hum":
        t = np.arange(length, dtype=np.float32) / SAMPLE_RATE
        f0 = rng.uniform(50.0, 180.0)
        n = (
            np.sin(2.0 * np.pi * f0 * t)
            + 0.4 * np.sin(2.0 * np.pi * f0 * 2.0 * t)
            + 0.25 * white
        ).astype(np.float32)
    else:
        t = np.arange(length, dtype=np.float32) / SAMPLE_RATE
        f0 = rng.uniform(60.0, 140.0)
        brown = np.cumsum(white).astype(np.float32)
        brown = signal.sosfilt(signal.butter(2, 50.0 / (SAMPLE_RATE * 0.5), btype="high", output="sos"), brown).astype(np.float32)
        n = brown / (np.std(brown) + 1e-6) + 0.35 * white + 0.2 * np.sin(2.0 * np.pi * f0 * t)
    std = float(np.std(n))
    return (n / (std + 1e-6)).astype(np.float32)


def apply_rir(wav_f: np.ndarray, rirs: list[np.ndarray], rng: np.random.Generator) -> np.ndarray:
    if rirs and rng.random() < 0.65:
        rir = rirs[int(rng.integers(0, len(rirs)))]
        wet = signal.fftconvolve(wav_f, rir, mode="full")[:len(wav_f)]
        mix = rng.uniform(0.30, 0.85)
        peak_in = float(np.max(np.abs(wav_f)) + 1e-6)
        peak_wet = float(np.max(np.abs(wet)) + 1e-6)
        wet = wet * (peak_in / peak_wet)
        return ((1.0 - mix) * wav_f + mix * wet).astype(np.float32)
    return wav_f


def apply_mic_eq(wav_f: np.ndarray, rng: np.random.Generator) -> np.ndarray:
    roll = rng.random()
    nyq = SAMPLE_RATE * 0.5
    if roll < 0.25:
        lo = rng.uniform(120.0, 320.0) / nyq
        hi = rng.uniform(3100.0, 4200.0) / nyq
        sos = signal.butter(3, [lo, hi], btype="band", output="sos")
        wav_f = signal.sosfilt(sos, wav_f).astype(np.float32)
    elif roll < 0.55:
        lo = rng.uniform(80.0, 220.0) / nyq
        hi = rng.uniform(4500.0, 7200.0) / nyq
        sos = signal.butter(2, [lo, hi], btype="band", output="sos")
        wav_f = signal.sosfilt(sos, wav_f).astype(np.float32)
    if rng.random() < 0.30:
        drive = rng.uniform(1.2, 2.8)
        scale = float(np.max(np.abs(wav_f)) + 1e-6)
        wav_f = np.tanh((wav_f / scale) * drive) * scale
    return wav_f


def place_positive_window(wav: np.ndarray, rng: np.random.Generator, rirs: list[np.ndarray], mode: str = "aligned") -> np.ndarray:
    w = speed_perturb(wav, float(rng.uniform(0.90, 1.12)))
    w_f = apply_rir(w.astype(np.float32), rirs, rng)
    w_f = apply_mic_eq(w_f, rng)
    gain = float(rng.uniform(0.18, 1.45))
    w_f = w_f * gain

    buf = np.zeros(WINDOW_SAMPLES, dtype=np.float32)
    if mode == "aligned":
        tail = int(rng.integers(320, 3840))
        end_pos = WINDOW_SAMPLES - tail
        start_pos = end_pos - len(w_f)
        if start_pos >= 0:
            buf[start_pos:end_pos] = w_f
        else:
            buf[:end_pos] = w_f[-end_pos:]
    elif mode == "too_early":
        tail = int(rng.integers(10800, 19200))
        end_pos = max(len(w_f) // 2, WINDOW_SAMPLES - tail)
        start_pos = end_pos - len(w_f)
        if start_pos >= 0:
            buf[start_pos:end_pos] = w_f
        else:
            buf[:end_pos] = w_f[-end_pos:]
    elif mode == "cutoff":
        keep = int(len(w_f) * rng.uniform(0.32, 0.62))
        keep = max(1600, min(len(w_f) - 1600, keep))
        cut = w_f[:keep]
        tail = int(rng.integers(0, 1600))
        end_pos = WINDOW_SAMPLES - tail
        start_pos = max(0, end_pos - len(cut))
        buf[start_pos:end_pos] = cut[-(end_pos - start_pos):]

    sig_rms = float(np.sqrt(np.mean(w_f ** 2)) + 1e-6)
    if rng.random() < 0.85:
        snr_db = float(rng.uniform(3.0, 26.0))
        noise_rms = sig_rms / (10.0 ** (snr_db / 20.0))
        buf = buf + make_colored_noise(WINDOW_SAMPLES, rng) * noise_rms

    return np.clip(buf, -32768, 32767).astype(np.int16)


def place_negative_window(wav: np.ndarray, rng: np.random.Generator, rirs: list[np.ndarray]) -> np.ndarray:
    w = speed_perturb(wav, float(rng.uniform(0.88, 1.15)))
    w_f = apply_rir(w.astype(np.float32), rirs, rng)
    w_f = apply_mic_eq(w_f, rng)
    w_f = w_f * float(rng.uniform(0.18, 1.45))

    total = max(WINDOW_SAMPLES, len(w_f) + 6400)
    buf = np.zeros(total, dtype=np.float32)
    if len(w_f) >= total:
        buf[:] = w_f[:total]
    else:
        offset = int(rng.integers(0, total - len(w_f) + 1))
        buf[offset:offset + len(w_f)] = w_f

    sig_rms = float(np.sqrt(np.mean(w_f ** 2)) + 1e-6)
    if rng.random() < 0.80:
        snr_db = float(rng.uniform(3.0, 28.0))
        noise_rms = sig_rms / (10.0 ** (snr_db / 20.0))
        buf = buf + make_colored_noise(total, rng) * noise_rms

    return np.clip(buf, -32768, 32767).astype(np.int16)


class EmbeddingExtractor:
    def __init__(self, mel_path: Path, emb_path: Path):
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = max(1, os.cpu_count() or 2)
        self.mel = ort.InferenceSession(str(mel_path), opts, providers=["CPUExecutionProvider"])
        self.emb = ort.InferenceSession(str(emb_path), opts, providers=["CPUExecutionProvider"])
        self.mel_in = self.mel.get_inputs()[0].name
        self.emb_in = self.emb.get_inputs()[0].name

    def extract(self, wav_16k_int16: np.ndarray) -> np.ndarray:
        x = wav_16k_int16.astype(np.float32)[None, :]
        mels = self.mel.run(None, {self.mel_in: x})[0].squeeze()
        mels = mels / 10.0 + 2.0
        if mels.ndim != 2 or mels.shape[0] < EMB_WINDOW:
            return np.empty((0, EMB_DIM), dtype=np.float32)
        frames = [mels[s:s + EMB_WINDOW, :] for s in range(0, mels.shape[0] - EMB_WINDOW + 1, EMB_STRIDE)]
        batch = np.stack(frames, axis=0)[:, :, :, None].astype(np.float32)
        embs = self.emb.run(None, {self.emb_in: batch})[0]
        return embs.reshape(-1, EMB_DIM).astype(np.float32)


async def synth_one(text: str, voice: str, rate: str, pitch: str, sem: asyncio.Semaphore):
    async with sem:
        for attempt in range(2):
            try:
                async def _go():
                    comm = edge_tts.Communicate(text, voice=voice, rate=rate, pitch=pitch)
                    buf = bytearray()
                    async for chunk in comm.stream():
                        if chunk["type"] == "audio":
                            buf.extend(chunk["data"])
                    return bytes(buf) if buf else None

                res = await asyncio.wait_for(_go(), timeout=12.0)
                if res:
                    return res
            except Exception:
                await asyncio.sleep(0.35 * (attempt + 1))
    return None


async def synth_batch(jobs, concurrency: int = 16, label: str = "tts"):
    sem = asyncio.Semaphore(concurrency)
    total = len(jobs)
    results = [None] * total
    done = 0
    ok = 0

    async def _wrap(idx: int, job):
        nonlocal done, ok
        t, v, r, p = job
        res = await synth_one(t, v, r, p, sem)
        results[idx] = res
        done += 1
        if res:
            ok += 1
        if done % 150 == 0 or done == total:
            print(f"[{label}] {done}/{total} ok={ok}", flush=True)

    await asyncio.gather(*(_wrap(i, j) for i, j in enumerate(jobs)))
    return results


def run_async(coro):
    with concurrent.futures.ThreadPoolExecutor(max_workers=1) as pool:
        return pool.submit(asyncio.run, coro).result()


def build_jobs(voices: list[str], positive: bool, rng: np.random.Generator, max_per_voice: int):
    jobs = []
    for v in voices:
        if positive:
            loc = "-".join(v.split("-")[:2])
            texts = POSITIVE_LATIN + POSITIVE_LOCAL.get(loc, [])
            combos = [(t, v, r, p) for t in texts for r in RATES for p in PITCHES]
            rng.shuffle(combos)
            jobs.extend(combos[:max_per_voice])
        else:
            combos = []
            for t in HARD_NEGATIVE_TEXTS:
                r = str(rng.choice(RATES))
                p = str(rng.choice(PITCHES))
                combos.append((t, v, r, p))
            rng.shuffle(combos)
            jobs.extend(combos[:max_per_voice])
    return jobs


def decode_and_trim(mp3_list: list[bytes | None]) -> list[np.ndarray]:
    out = []
    for b in mp3_list:
        if not b:
            continue
        w = decode_audio_to_16k_int16(b)
        w = trim_silence(w)
        if len(w) >= 3200:
            out.append(w)
    return out


class LayerNormMLP(nn.Module):
    def __init__(self, input_dim: int = WAKE_FRAMES * EMB_DIM, hidden_dim: int = 128):
        super().__init__()
        self.net = nn.Sequential(
            nn.Flatten(),
            nn.Linear(input_dim, hidden_dim),
            nn.LayerNorm(hidden_dim),
            nn.ReLU(),
            nn.Dropout(0.30),
            nn.Linear(hidden_dim, hidden_dim),
            nn.LayerNorm(hidden_dim),
            nn.ReLU(),
            nn.Dropout(0.25),
            nn.Linear(hidden_dim, 1),
        )

    def forward(self, x):
        return self.net(x)


class TemporalConvWakeNet(nn.Module):
    def __init__(self, emb_dim: int = EMB_DIM, channels: int = 96):
        super().__init__()
        self.conv3 = nn.Conv1d(emb_dim, channels, kernel_size=3, padding=1)
        self.conv5 = nn.Conv1d(emb_dim, channels, kernel_size=5, padding=2)
        self.norm1 = nn.LayerNorm(channels * 2)
        self.drop1 = nn.Dropout(0.25)
        self.proj = nn.Sequential(
            nn.Linear(channels * 2 * 3, 128),
            nn.LayerNorm(128),
            nn.ReLU(),
            nn.Dropout(0.25),
            nn.Linear(128, 1),
        )

    def forward(self, x):
        xt = x.transpose(1, 2)
        c3 = self.conv3(xt)
        c5 = self.conv5(xt)
        h = torch.cat([c3, c5], dim=1).transpose(1, 2)
        h = torch.relu(self.norm1(h))
        h = self.drop1(h)
        pooled = torch.cat([h.mean(dim=1), h.max(dim=1).values, h[:, -1, :]], dim=1)
        return self.proj(pooled)


class SigmoidExport(nn.Module):
    def __init__(self, base: nn.Module):
        super().__init__()
        self.base = base

    def forward(self, x):
        return torch.sigmoid(self.base(x))


def load_acav_features(acav_path: str | None, work_dir: Path, skip_download: bool) -> np.ndarray | None:
    if acav_path and os.path.exists(acav_path):
        arr = np.load(acav_path, mmap_mode="r")
        print(f"loaded ACAV100M features: {arr.shape} {arr.dtype}", flush=True)
        return arr
    if skip_download:
        return None
    try:
        p = hf_hub_download(
            repo_id="davidscripka/openwakeword_features",
            filename="openwakeword_features_ACAV100M_2000_hrs_16bit.npy",
            repo_type="dataset",
        )
        arr = np.load(p, mmap_mode="r")
        print(f"downloaded ACAV100M features: {arr.shape} {arr.dtype}", flush=True)
        return arr
    except Exception as exc:
        print(f"warning: ACAV100M download failed ({exc}); falling back to non-overlapping slice of validation file", flush=True)
        return None


def sample_embedding_windows(arr: np.ndarray, count: int, rng: np.random.Generator, start_idx: int = 0, end_idx: int | None = None) -> np.ndarray:
    if arr.ndim == 3:
        hi = arr.shape[0] if end_idx is None else min(arr.shape[0], end_idx)
        pool = max(1, hi - start_idx)
        take = min(count, pool)
        idxs = np.sort(rng.choice(pool, size=take, replace=False) + start_idx)
        out = np.empty((take, WAKE_FRAMES, EMB_DIM), dtype=np.float32)
        chunk = 16384
        for s in range(0, take, chunk):
            e = min(take, s + chunk)
            out[s:e] = np.asarray(arr[idxs[s:e], -WAKE_FRAMES:, :], dtype=np.float32)
        rng.shuffle(out)
        return out
    hi = (arr.shape[0] - WAKE_FRAMES) if end_idx is None else min(arr.shape[0] - WAKE_FRAMES, end_idx)
    pool = max(1, hi - start_idx)
    take = min(count, pool)
    idxs = np.sort(rng.choice(pool, size=take, replace=False) + start_idx)
    out = np.empty((take, WAKE_FRAMES, EMB_DIM), dtype=np.float32)
    for k, i in enumerate(idxs):
        out[k] = np.asarray(arr[i:i + WAKE_FRAMES], dtype=np.float32)
    rng.shuffle(out)
    return out


def val_stream_hours(val_arr: np.ndarray) -> float:
    if val_arr.ndim == 3:
        return float(val_arr.shape[0] * (val_arr.shape[1] * 0.08)) / 3600.0
    return float(val_arr.shape[0] * 0.08) / 3600.0


def score_array(model: nn.Module, x: np.ndarray, device: torch.device, batch_size: int = 4096) -> np.ndarray:
    model.eval()
    out = np.empty(len(x), dtype=np.float32)
    with torch.no_grad():
        for i in range(0, len(x), batch_size):
            xb = torch.from_numpy(x[i:i + batch_size]).to(device)
            out[i:i + batch_size] = torch.sigmoid(model(xb)).cpu().numpy().reshape(-1)
    return out


def eval_fp_per_hour(model: nn.Module, val_arr: np.ndarray, device: torch.device, thresholds, streaks=(1, 2, 3), max_windows: int = 500_000):
    if val_arr.ndim == 2:
        n_win = min(max_windows, val_arr.shape[0] - WAKE_FRAMES)
        hours = float(n_win * 0.08) / 3600.0
        probs = np.empty(n_win, dtype=np.float32)
        chunk = 8192
        model.eval()
        with torch.no_grad():
            for s in range(0, n_win, chunk):
                e = min(n_win, s + chunk)
                raw = np.asarray(val_arr[s:e + WAKE_FRAMES - 1], dtype=np.float32)
                xs = np.lib.stride_tricks.sliding_window_view(raw, WAKE_FRAMES, axis=0).transpose(0, 2, 1)
                probs[s:e] = torch.sigmoid(model(torch.from_numpy(np.ascontiguousarray(xs)).to(device))).cpu().numpy().reshape(-1)
    else:
        n_clips = val_arr.shape[0]
        t_steps = val_arr.shape[1]
        per_clip = max(1, t_steps - WAKE_FRAMES + 1)
        hours = float(n_clips * per_clip * 0.08) / 3600.0
        probs_list = []
        model.eval()
        with torch.no_grad():
            for ci in range(n_clips):
                clip = np.asarray(val_arr[ci], dtype=np.float32)
                xs = np.lib.stride_tricks.sliding_window_view(clip, WAKE_FRAMES, axis=0).transpose(0, 2, 1)
                probs_list.append(torch.sigmoid(model(torch.from_numpy(np.ascontiguousarray(xs)).to(device))).cpu().numpy().reshape(-1))
        probs = np.concatenate(probs_list, axis=0)

    cooldown = 37
    results = []
    for thr in thresholds:
        hits = probs >= thr
        for st in streaks:
            fps = 0
            streak = 0
            i = 0
            n = len(hits)
            while i < n:
                if hits[i]:
                    streak += 1
                    if streak >= st:
                        fps += 1
                        streak = 0
                        i += cooldown
                        continue
                else:
                    streak = 0
                i += 1
            results.append({"threshold": float(thr), "streak": int(st), "fp_count": int(fps), "hours": round(hours, 2), "fp_per_hour": round(fps / max(hours, 1e-6), 3)})
    return results


def mine_hard_negatives(model: nn.Module, arr: np.ndarray, rng: np.random.Generator, device: torch.device, scan_count: int = 300_000, prob_floor: float = 0.08, max_keep: int = 40_000, start_idx: int = 0, end_idx: int | None = None) -> np.ndarray:
    cands = sample_embedding_windows(arr, scan_count, rng, start_idx=start_idx, end_idx=end_idx)
    probs = score_array(model, cands, device)
    hard_idx = np.where(probs >= prob_floor)[0]
    if len(hard_idx) == 0:
        return np.empty((0, WAKE_FRAMES, EMB_DIM), dtype=np.float32)
    order = hard_idx[np.argsort(-probs[hard_idx])][:max_keep]
    print(f"mined {len(order)} hard negatives (out of {len(cands)} scanned, max_p={probs.max():.3f})", flush=True)
    return cands[order]


def train_candidate(
    name: str,
    model: nn.Module,
    X_pos_tr: np.ndarray,
    X_hneg_tr: np.ndarray,
    X_rneg_tr: np.ndarray,
    X_pos_va: np.ndarray,
    X_hneg_va: np.ndarray,
    val_stream: np.ndarray,
    neg_pool: np.ndarray,
    neg_start: int,
    neg_end: int | None,
    rng: np.random.Generator,
    device: torch.device,
    epochs_stage1: int,
    epochs_stage2: int,
    mine_scan: int,
):
    print(f"\n=== training candidate: {name} ===", flush=True)
    model = model.to(device)

    def make_loader(xp, xn, batch=512):
        X = np.concatenate([xp, xn], axis=0)
        y = np.concatenate([np.ones(len(xp), dtype=np.float32), np.zeros(len(xn), dtype=np.float32)])
        w = np.concatenate([
            np.full(len(xp), 1.0, dtype=np.float32),
            np.full(len(xn), 1.0, dtype=np.float32),
        ])
        return DataLoader(
            TensorDataset(torch.from_numpy(X), torch.from_numpy(y), torch.from_numpy(w)),
            batch_size=batch,
            shuffle=True,
        )

    def run_epochs(loader, lr, epochs, neg_weight):
        opt = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=2e-2)
        sched = torch.optim.lr_scheduler.CosineAnnealingLR(opt, T_max=max(1, epochs))
        bce = nn.BCEWithLogitsLoss(reduction="none")
        best_metric = -1e9
        best_state = {k: v.cpu().clone() for k, v in model.state_dict().items()}
        for ep in range(1, epochs + 1):
            model.train()
            for bx, by, _ in loader:
                bx, by = bx.to(device), by.to(device).unsqueeze(1)
                opt.zero_grad()
                logits = model(bx)
                raw_loss = bce(logits, by)
                weights = torch.where(by > 0.5, torch.full_like(by, 1.0), torch.full_like(by, neg_weight))
                loss = (raw_loss * weights).mean()
                loss.backward()
                torch.nn.utils.clip_grad_norm_(model.parameters(), 2.0)
                opt.step()
            sched.step()
            if ep == 1 or ep % 5 == 0 or ep == epochs:
                p_pos = score_array(model, X_pos_va, device)
                p_hneg = score_array(model, X_hneg_va, device)
                rec = float((p_pos >= 0.5).mean()) if len(p_pos) else 0.0
                h_fpr = float((p_hneg >= 0.5).mean()) if len(p_hneg) else 0.0
                metric = rec - 4.0 * h_fpr
                if metric >= best_metric:
                    best_metric = metric
                    best_state = {k: v.cpu().clone() for k, v in model.state_dict().items()}
                print(f"  [{name}] ep {ep:02d}/{epochs}: unseen_pos_rec@0.5={rec:.4f} unseen_hneg_fpr@0.5={h_fpr:.4f}", flush=True)
        model.load_state_dict(best_state)

    X_neg1 = np.concatenate([X_hneg_tr, X_rneg_tr], axis=0)
    run_epochs(make_loader(X_pos_tr, X_neg1), lr=1e-3, epochs=epochs_stage1, neg_weight=2.0)

    mined = mine_hard_negatives(
        model,
        neg_pool,
        rng,
        device,
        scan_count=mine_scan,
        prob_floor=0.08,
        max_keep=40_000,
        start_idx=neg_start,
        end_idx=neg_end,
    )
    if len(mined) > 0:
        X_neg2 = np.concatenate([X_hneg_tr, X_rneg_tr[:min(len(X_rneg_tr), 120_000)], mined], axis=0)
        run_epochs(make_loader(X_pos_tr, X_neg2), lr=3e-4, epochs=epochs_stage2, neg_weight=5.0)

    p_pos_va = score_array(model, X_pos_va, device)
    p_hneg_va = score_array(model, X_hneg_va, device)
    thresholds = [0.35, 0.45, 0.50, 0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90]
    fp_table = eval_fp_per_hour(model, val_stream, device, thresholds, streaks=(1, 2, 3))

    rec_by_thr = {float(t): round(float((p_pos_va >= t).mean()), 4) for t in thresholds}
    hneg_fpr_by_thr = {float(t): round(float((p_hneg_va >= t).mean()), 4) for t in thresholds}
    for row in fp_table:
        row["unseen_pos_recall"] = rec_by_thr[row["threshold"]]
        row["unseen_hneg_fpr"] = hneg_fpr_by_thr[row["threshold"]]

    candidates = [r for r in fp_table if r["fp_per_hour"] <= 0.5]
    best_op = max(candidates, key=lambda r: (r["unseen_pos_recall"], -r["fp_per_hour"], r["streak"])) if candidates else min(fp_table, key=lambda r: (r["fp_per_hour"], -r["unseen_pos_recall"]))
    print(f"  [{name}] calibration curve (streak=2):", flush=True)
    for row in fp_table:
        if row["streak"] == 2:
            print(f"    thr={row['threshold']:.2f} rec={row['unseen_pos_recall']:.4f} hneg_fpr={row['unseen_hneg_fpr']:.4f} fp/hr={row['fp_per_hour']:.3f} ({row['fp_count']}/{row['hours']}h)", flush=True)
    print(f"  [{name}] best op point: {best_op}", flush=True)
    return {
        "name": name,
        "state": {k: v.cpu().clone() for k, v in model.state_dict().items()},
        "best_op": best_op,
        "table": fp_table,
    }


def export_onnx(model: nn.Module, out_path: Path, sample_x: np.ndarray):
    wrapped = SigmoidExport(model.cpu()).eval()
    dummy = torch.zeros(1, WAKE_FRAMES, EMB_DIM, dtype=torch.float32)
    torch.onnx.export(
        wrapped,
        dummy,
        str(out_path),
        input_names=["input"],
        output_names=["output"],
        dynamic_axes={"input": {0: "batch"}, "output": {0: "batch"}},
        opset_version=13,
        dynamo=False,
    )
    m = onnx.load(str(out_path))
    onnx.checker.check_model(m)
    sess = ort.InferenceSession(str(out_path), providers=["CPUExecutionProvider"])
    y = sess.run(None, {"input": sample_x[:4].astype(np.float32)})[0]
    print(f"exported {out_path} ({out_path.stat().st_size} bytes) sample={y.ravel().round(4).tolist()}", flush=True)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--work-dir", default="wake_work")
    ap.add_argument("--out-dir", default="wake_out")
    ap.add_argument("--acav-path", default=None)
    ap.add_argument("--skip-acav", action="store_true")
    ap.add_argument("--tts-cache", default=None)
    ap.add_argument("--tts-only", action="store_true")
    ap.add_argument("--real-pos-dir", default=None)
    ap.add_argument("--real-neg-dir", default=None)
    ap.add_argument("--pos-per-voice", type=int, default=32)
    ap.add_argument("--neg-per-voice", type=int, default=40)
    ap.add_argument("--pos-repeats", type=int, default=4)
    ap.add_argument("--real-neg-samples", type=int, default=200_000)
    ap.add_argument("--mine-scan", type=int, default=400_000)
    ap.add_argument("--epochs-stage1", type=int, default=20)
    ap.add_argument("--epochs-stage2", type=int, default=12)
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    t0 = time.time()
    rng = np.random.default_rng(args.seed)
    work_dir = Path(args.work_dir)
    out_dir = Path(args.out_dir)
    work_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)

    tts_cache_path = Path(args.tts_cache) if args.tts_cache else (work_dir / "tts_cache.npz")
    if args.tts_only:
        if edge_tts is None:
            raise RuntimeError("edge-tts is required for synthetic speech generation")
        pos_tr_jobs = build_jobs(VOICES_TRAIN, True, rng, args.pos_per_voice)
        pos_va_jobs = build_jobs(VOICES_VAL, True, rng, max(12, args.pos_per_voice // 2))
        neg_tr_jobs = build_jobs(VOICES_TRAIN, False, rng, args.neg_per_voice)
        neg_va_jobs = build_jobs(VOICES_VAL, False, rng, max(16, args.neg_per_voice // 2))
        print(f"synthesizing pos_tr={len(pos_tr_jobs)} pos_va={len(pos_va_jobs)} neg_tr={len(neg_tr_jobs)} neg_va={len(neg_va_jobs)}", flush=True)
        pos_tr_wavs = decode_and_trim(run_async(synth_batch(pos_tr_jobs, label="pos_tr")))
        pos_va_wavs = decode_and_trim(run_async(synth_batch(pos_va_jobs, label="pos_va")))
        neg_tr_wavs = decode_and_trim(run_async(synth_batch(neg_tr_jobs, label="neg_tr")))
        neg_va_wavs = decode_and_trim(run_async(synth_batch(neg_va_jobs, label="neg_va")))
        tts_cache_path.parent.mkdir(parents=True, exist_ok=True)
        np.savez_compressed(
            str(tts_cache_path),
            pos_tr=np.array(pos_tr_wavs, dtype=object),
            pos_va=np.array(pos_va_wavs, dtype=object),
            neg_tr=np.array(neg_tr_wavs, dtype=object),
            neg_va=np.array(neg_va_wavs, dtype=object),
        )
        print(f"saved TTS cache: {tts_cache_path} ({tts_cache_path.stat().st_size // (1024*1024)} MB)", flush=True)
        return

    mel_path, emb_path = ensure_openwakeword_onnx(work_dir)
    extractor = EmbeddingExtractor(mel_path, emb_path)
    rirs = load_mit_rirs()

    tts_cache_path = Path(args.tts_cache) if args.tts_cache else (work_dir / "tts_cache.npz")
    if tts_cache_path.exists() and not args.tts_only:
        print(f"loading cached TTS wavs from {tts_cache_path}...", flush=True)
        cache = np.load(str(tts_cache_path), allow_pickle=True)
        pos_tr_wavs = list(cache["pos_tr"])
        pos_va_wavs = list(cache["pos_va"])
        neg_tr_wavs = list(cache["neg_tr"])
        neg_va_wavs = list(cache["neg_va"])
    else:
        if edge_tts is None:
            raise RuntimeError("edge-tts is required for synthetic speech generation")
        pos_tr_jobs = build_jobs(VOICES_TRAIN, True, rng, args.pos_per_voice)
        pos_va_jobs = build_jobs(VOICES_VAL, True, rng, max(12, args.pos_per_voice // 2))
        neg_tr_jobs = build_jobs(VOICES_TRAIN, False, rng, args.neg_per_voice)
        neg_va_jobs = build_jobs(VOICES_VAL, False, rng, max(16, args.neg_per_voice // 2))

        print(f"synthesizing pos_tr={len(pos_tr_jobs)} pos_va={len(pos_va_jobs)} neg_tr={len(neg_tr_jobs)} neg_va={len(neg_va_jobs)}", flush=True)
        pos_tr_wavs = decode_and_trim(run_async(synth_batch(pos_tr_jobs, label="pos_tr")))
        pos_va_wavs = decode_and_trim(run_async(synth_batch(pos_va_jobs, label="pos_va")))
        neg_tr_wavs = decode_and_trim(run_async(synth_batch(neg_tr_jobs, label="neg_tr")))
        neg_va_wavs = decode_and_trim(run_async(synth_batch(neg_va_jobs, label="neg_va")))
        tts_cache_path.parent.mkdir(parents=True, exist_ok=True)
        np.savez_compressed(
            str(tts_cache_path),
            pos_tr=np.array(pos_tr_wavs, dtype=object),
            pos_va=np.array(pos_va_wavs, dtype=object),
            neg_tr=np.array(neg_tr_wavs, dtype=object),
            neg_va=np.array(neg_va_wavs, dtype=object),
        )
        print(f"saved TTS cache: {tts_cache_path} ({tts_cache_path.stat().st_size // (1024*1024)} MB)", flush=True)
        if args.tts_only:
            return

    real_pos_wavs = [trim_silence(w) for w in read_wav_dir(args.real_pos_dir)]
    real_neg_wavs = [trim_silence(w) for w in read_wav_dir(args.real_neg_dir)]
    print(f"decoded wavs: pos_tr={len(pos_tr_wavs)} pos_va={len(pos_va_wavs)} neg_tr={len(neg_tr_wavs)} neg_va={len(neg_va_wavs)} real_pos={len(real_pos_wavs)} real_neg={len(real_neg_wavs)}", flush=True)

    def make_pos_embs(wavs, repeats, label="pos"):
        wins = []
        early_negs = []
        cutoff_negs = []
        total = len(wavs)
        for wi, w in enumerate(wavs, 1):
            for _ in range(repeats):
                wa = place_positive_window(w, rng, rirs, mode="aligned")
                embs = extractor.extract(wa)
                if len(embs) >= WAKE_FRAMES:
                    wins.append(embs[-WAKE_FRAMES:, :])
                if rng.random() < 0.35:
                    we = place_positive_window(w, rng, rirs, mode="too_early")
                    ee = extractor.extract(we)
                    if len(ee) >= WAKE_FRAMES:
                        early_negs.append(ee[-WAKE_FRAMES:, :])
                if rng.random() < 0.25:
                    wc = place_positive_window(w, rng, rirs, mode="cutoff")
                    ec = extractor.extract(wc)
                    if len(ec) >= WAKE_FRAMES:
                        cutoff_negs.append(ec[-WAKE_FRAMES:, :])
            if wi % 250 == 0 or wi == total:
                print(f"  [{label}] {wi}/{total} wins={len(wins)} early={len(early_negs)} cut={len(cutoff_negs)}", flush=True)
        return (
            np.stack(wins, axis=0) if wins else np.empty((0, WAKE_FRAMES, EMB_DIM), dtype=np.float32),
            np.stack(early_negs, axis=0) if early_negs else np.empty((0, WAKE_FRAMES, EMB_DIM), dtype=np.float32),
            np.stack(cutoff_negs, axis=0) if cutoff_negs else np.empty((0, WAKE_FRAMES, EMB_DIM), dtype=np.float32),
        )

    def make_neg_embs(wavs, repeats, label="neg"):
        wins = []
        total = len(wavs)
        for wi, w in enumerate(wavs, 1):
            for _ in range(repeats):
                wa = place_negative_window(w, rng, rirs)
                embs = extractor.extract(wa)
                if len(embs) >= WAKE_FRAMES:
                    for s in range(0, len(embs) - WAKE_FRAMES + 1, 4):
                        wins.append(embs[s:s + WAKE_FRAMES, :])
            if wi % 300 == 0 or wi == total:
                print(f"  [{label}] {wi}/{total} wins={len(wins)}", flush=True)
        return np.stack(wins, axis=0) if wins else np.empty((0, WAKE_FRAMES, EMB_DIM), dtype=np.float32)

    print("extracting embeddings...", flush=True)
    pos_tr_x, early_tr_x, cut_tr_x = make_pos_embs(pos_tr_wavs, args.pos_repeats, "pos_tr")
    pos_va_x, early_va_x, cut_va_x = make_pos_embs(pos_va_wavs, 2, "pos_va")
    hneg_tr_x = make_neg_embs(neg_tr_wavs, 1, "neg_tr")
    hneg_va_x = make_neg_embs(neg_va_wavs, 1, "neg_va")

    if real_pos_wavs:
        rp_x, re_x, rc_x = make_pos_embs(real_pos_wavs, 8)
        pos_tr_x = np.concatenate([pos_tr_x, rp_x], axis=0)
        early_tr_x = np.concatenate([early_tr_x, re_x], axis=0)
        cut_tr_x = np.concatenate([cut_tr_x, rc_x], axis=0)
    if real_neg_wavs:
        rn_x = make_neg_embs(real_neg_wavs, 4)
        hneg_tr_x = np.concatenate([hneg_tr_x, rn_x], axis=0)

    hneg_tr_x = np.concatenate([hneg_tr_x, early_tr_x, cut_tr_x], axis=0)
    hneg_va_x = np.concatenate([hneg_va_x, early_va_x, cut_va_x], axis=0)
    print(f"pos_tr={pos_tr_x.shape} pos_va={pos_va_x.shape} hneg_tr={hneg_tr_x.shape} hneg_va={hneg_va_x.shape}", flush=True)

    val_path = hf_hub_download("davidscripka/openwakeword_features", "validation_set_features.npy", repo_type="dataset")
    val_all = np.load(val_path, mmap_mode="r")
    print(f"validation_set_features shape={val_all.shape} (~{val_stream_hours(val_all):.1f} hrs)", flush=True)

    acav = load_acav_features(args.acav_path, work_dir, args.skip_acav)
    if acav is not None:
        neg_pool = acav
        neg_start, neg_end = 0, None
        val_stream = val_all
    else:
        split_pt = int(val_all.shape[0] * 0.65)
        neg_pool = val_all
        neg_start, neg_end = 0, split_pt
        val_stream = val_all[split_pt:]
        print(f"using disjoint split of validation_set_features: train_neg=[0:{split_pt}] heldout_fp=[{split_pt}:{val_all.shape[0]}]", flush=True)

    rneg_tr_x = sample_embedding_windows(neg_pool, args.real_neg_samples, rng, start_idx=neg_start, end_idx=neg_end)
    print(f"rneg_tr={rneg_tr_x.shape}", flush=True)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    print(f"training on device={device}", flush=True)

    mlp_res = train_candidate(
        "layernorm_mlp_128",
        LayerNormMLP(hidden_dim=128),
        pos_tr_x, hneg_tr_x, rneg_tr_x,
        pos_va_x, hneg_va_x,
        val_stream, neg_pool, neg_start, neg_end,
        rng, device, args.epochs_stage1, args.epochs_stage2, args.mine_scan,
    )
    conv_res = train_candidate(
        "temporal_conv_96",
        TemporalConvWakeNet(channels=96),
        pos_tr_x, hneg_tr_x, rneg_tr_x,
        pos_va_x, hneg_va_x,
        val_stream, neg_pool, neg_start, neg_end,
        rng, device, args.epochs_stage1, args.epochs_stage2, args.mine_scan,
    )

    def rank_key(res):
        op = res["best_op"]
        ok = 1 if op["fp_per_hour"] <= 0.5 else 0
        return (ok, op["unseen_pos_recall"], -op["fp_per_hour"], -op["unseen_hneg_fpr"])

    winner = max([mlp_res, conv_res], key=rank_key)
    print(f"\nWINNER: {winner['name']} -> {winner['best_op']}", flush=True)

    win_model = LayerNormMLP(hidden_dim=128) if winner["name"] == "layernorm_mlp_128" else TemporalConvWakeNet(channels=96)
    win_model.load_state_dict(winner["state"])
    onnx_out = out_dir / "hey_maya.onnx"
    export_onnx(win_model, onnx_out, pos_va_x if len(pos_va_x) else pos_tr_x)

    report = {
        "winner": winner["name"],
        "best_op": winner["best_op"],
        "used_acav100m": acav is not None,
        "dataset": {
            "pos_tr": int(len(pos_tr_x)),
            "pos_va_unseen_voices": int(len(pos_va_x)),
            "hneg_tr": int(len(hneg_tr_x)),
            "hneg_va_unseen_voices": int(len(hneg_va_x)),
            "rneg_tr": int(len(rneg_tr_x)),
            "rirs": len(rirs),
        },
        "candidates": [
            {"name": r["name"], "best_op": r["best_op"], "table": r["table"]}
            for r in (mlp_res, conv_res)
        ],
        "elapsed_s": round(time.time() - t0, 1),
    }
    report_path = out_dir / "eval_report.json"
    report_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    print(f"wrote {report_path} in {report['elapsed_s']}s", flush=True)


if __name__ == "__main__":
    main()
