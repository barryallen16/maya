"""Builds the voice E2E clips: reuses the STT benchmark clips and synthesizes the rest with Sarvam TTS
(bulbul:v4-flash, 16 kHz mono PCM16). One request at a time, >= 1.6 s apart, backoff on 429.
The key is read from $SARVAM_API_KEY (or the file in $SARVAM_API_KEY_FILE) and never printed. Existing clips are not re-synthesized.
"""
import base64, json, os, shutil, struct, sys, time, urllib.error, urllib.request, wave

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "clips")
# Optional: a folder of extra 16 kHz clips to reuse (for example from the STT benchmark).
BENCH = os.environ.get("MAYA_BENCH_CLIPS", "")
KEY_FILE = os.environ.get("SARVAM_API_KEY_FILE", "")
GAP_S = 1.6
M, F = "arun_ta_customer", "nila_ta_customer"

# name -> (language, speaker, text)
SYNTH = {
    "timer_2min_en": ("en-IN", F, "set a timer for 2 minutes"),
    "time_en": ("en-IN", M, "what time is it"),
    "call_jaya_tanglish": ("ta-IN", F, "Jaya-kku call pannu"),
    "yes_en": ("en-IN", M, "yes"),
    "no_en": ("en-IN", F, "no"),
    "yes_ta": ("ta-IN", F, "ஆமா"),
    "no_ta": ("ta-IN", M, "வேண்டாம்"),
    "part_msg_vikram_a": ("en-IN", M, "send a message to Vikram saying"),
    "part_msg_vikram_b": ("en-IN", M, "I will be late"),
}
# Reused from the STT benchmark (research/05).
REUSE = {
    "t06_nila": "call_jaya_tamil",       # ஜெயாவுக்கு கால் பண்ணு
    "t01_arun": "msg_jaya_late_ta",      # ஜெயாக்கு message பண்ணு, நான் லேட்டா வரேன்
    "pause1s": "msg_jaya_pause1s_ta",    # same message, 1.0 s pause after "message பண்ணு"
    "e02_arun": "alarm_630_en",          # set an alarm for 6:30 am
}

_last = [0.0]


def tts(key, lang, speaker, text):
    payload = {"text": text, "language_code": lang, "speaker": speaker, "model": "bulbul:v4-flash",
               "speech_sample_rate": 16000}
    delay = 3.0
    for _ in range(5):
        wait = _last[0] + GAP_S - time.time()
        if wait > 0:
            time.sleep(wait)
        req = urllib.request.Request("https://api.sarvam.ai/text-to-speech", data=json.dumps(payload).encode(),
                                     headers={"api-subscription-key": key, "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                body = r.read()
            _last[0] = time.time()
            return base64.b64decode(json.loads(body)["audios"][0])
        except urllib.error.HTTPError as e:
            _last[0] = time.time()
            if e.code == 429 or e.code >= 500:
                print(f"http {e.code}, backoff {delay:.0f}s", flush=True)
                time.sleep(delay)
                delay *= 2
                continue
            raise RuntimeError(f"tts http {e.code}: {e.read()[:200]!r}")
    raise RuntimeError("tts gave up after retries")


def pcm16k_mono(wav_bytes):
    import io
    with wave.open(io.BytesIO(wav_bytes)) as w:
        ch, sw, sr, frames = w.getnchannels(), w.getsampwidth(), w.getframerate(), w.readframes(w.getnframes())
    assert sw == 2, "expected 16-bit"
    s = struct.unpack("<%dh" % (len(frames) // 2), frames)
    if ch > 1:
        s = [sum(s[i:i + ch]) // ch for i in range(0, len(s), ch)]
    if sr != 16000:
        r = sr / 16000.0
        s = [int(s[int(j * r)]) for j in range(int(len(s) / r))]
    return struct.pack("<%dh" % len(s), *s)


def trim(pcm, thr=300, margin=800):
    s = struct.unpack("<%dh" % (len(pcm) // 2), pcm)
    idx = [i for i, v in enumerate(s) if abs(v) > thr]
    if not idx:
        return pcm
    a, b = max(0, idx[0] - margin), min(len(s), idx[-1] + margin)
    return pcm[a * 2:b * 2]


def write(path, pcm):
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(16000)
        w.writeframes(pcm)


def read_pcm(path):
    with wave.open(path) as w:
        return w.readframes(w.getnframes())


def main():
    os.makedirs(OUT, exist_ok=True)
    key = os.environ.get("SARVAM_API_KEY", "").strip()
    if not key and KEY_FILE:
        with open(KEY_FILE, encoding="utf-8") as f:
            key = f.read().strip()
    manifest = {}
    for src, name in REUSE.items():
        dst = os.path.join(OUT, name + ".wav")
        if not os.path.exists(dst):
            if not BENCH:
                sys.exit(f"{name}.wav is missing; set MAYA_BENCH_CLIPS to a folder holding {src}.wav")
            shutil.copyfile(os.path.join(BENCH, src + ".wav"), dst)
        manifest[name] = {"source": f"stt-bench/{src}.wav", "s": round(len(read_pcm(dst)) / 32000, 2)}
    for name, (lang, spk, text) in SYNTH.items():
        dst = os.path.join(OUT, name + ".wav")
        if not os.path.exists(dst):
            write(dst, trim(pcm16k_mono(tts(key, lang, spk, text))))
            print(f"tts {name} ok", flush=True)
        manifest[name] = {"lang": lang, "speaker": spk, "text": text, "s": round(len(read_pcm(dst)) / 32000, 2)}
    # A command with exactly 1.0 s of silence in the middle, after an unfinished "... saying".
    a, b = read_pcm(os.path.join(OUT, "part_msg_vikram_a.wav")), read_pcm(os.path.join(OUT, "part_msg_vikram_b.wav"))
    write(os.path.join(OUT, "msg_vikram_pause1s_en.wav"), a + b"\x00\x00" * 16000 + b)
    manifest["msg_vikram_pause1s_en"] = {"parts": ["part_msg_vikram_a", "1.0 s silence", "part_msg_vikram_b"],
                                         "s": round((len(a) + 32000 + len(b)) / 32000, 2)}
    json.dump(manifest, open(os.path.join(OUT, "manifest.json"), "w"), ensure_ascii=False, indent=1)
    for k, v in manifest.items():
        print(k, v["s"], "s")


if __name__ == "__main__":
    sys.exit(main())
