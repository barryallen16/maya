import argparse
import os
import subprocess
from pathlib import Path

import numpy as np
import onnxruntime as ort

SAMPLE_RATE = 16000
WINDOW_SAMPLES = 32000
STEP_SAMPLES = 1280
MEL_BINS = 32
EMB_WINDOW = 76
EMB_STRIDE = 8
EMB_DIM = 96
WAKE_FRAMES = 16


def decode_16k(path: Path) -> np.ndarray:
    proc = subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-i", str(path), "-f", "s16le", "-ac", "1", "-ar", str(SAMPLE_RATE), "pipe:1"],
        capture_output=True,
    )
    if proc.returncode != 0 or not proc.stdout:
        raise RuntimeError(f"failed to decode {path}")
    return np.frombuffer(proc.stdout, dtype=np.int16)


def score_stream(wav: np.ndarray, mel_s, emb_s, wake_s):
    mel_in = mel_s.get_inputs()[0].name
    emb_in = emb_s.get_inputs()[0].name
    wake_in = wake_s.get_inputs()[0].name
    if len(wav) < WINDOW_SAMPLES:
        wav = np.pad(wav, (WINDOW_SAMPLES - len(wav), 0))
    scores = []
    for end in range(WINDOW_SAMPLES, len(wav) + 1, STEP_SAMPLES):
        seg = wav[end - WINDOW_SAMPLES:end].astype(np.float32)[None, :]
        mels = mel_s.run(None, {mel_in: seg})[0].squeeze() / 10.0 + 2.0
        if mels.ndim != 2 or mels.shape[0] < EMB_WINDOW:
            continue
        frames = [mels[s:s + EMB_WINDOW, :] for s in range(0, mels.shape[0] - EMB_WINDOW + 1, EMB_STRIDE)]
        if len(frames) < WAKE_FRAMES:
            continue
        batch = np.stack(frames, axis=0)[:, :, :, None].astype(np.float32)
        embs = emb_s.run(None, {emb_in: batch})[0].reshape(-1, EMB_DIM)
        inp = embs[-WAKE_FRAMES:, :][None, :, :].astype(np.float32)
        sc = float(wake_s.run(None, {wake_in: inp})[0].squeeze())
        scores.append((end / SAMPLE_RATE, sc))
    return scores


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--onnx-dir", default="app/src/main/assets/onnx")
    ap.add_argument("--threshold", type=float, default=0.65)
    ap.add_argument("--streak", type=int, default=3)
    ap.add_argument("files", nargs="+")
    args = ap.parse_args()

    onnx_dir = Path(args.onnx_dir)
    mel_s = ort.InferenceSession(str(onnx_dir / "melspectrogram.onnx"), providers=["CPUExecutionProvider"])
    emb_s = ort.InferenceSession(str(onnx_dir / "embedding_model.onnx"), providers=["CPUExecutionProvider"])
    wake_s = ort.InferenceSession(str(onnx_dir / "hey_maya.onnx"), providers=["CPUExecutionProvider"])

    for fp in args.files:
        p = Path(fp)
        wav = decode_16k(p)
        scores = score_stream(wav, mel_s, emb_s, wake_s)
        best_t, best_s = max(scores, key=lambda x: x[1]) if scores else (0.0, 0.0)
        hit_t = None
        run = 0
        for t, s in scores:
            if s >= args.threshold:
                run += 1
                if run >= args.streak:
                    hit_t = t
                    break
            else:
                run = 0
        status = f"HIT@{hit_t:.2f}s" if hit_t is not None else "MISS"
        print(f"{p.name}: {status} max={best_s:.3f} at {best_t:.2f}s ({len(scores)} steps)")


if __name__ == "__main__":
    main()
