#!/usr/bin/env python3
"""Records the starter cassettes from a laptop, built exactly as the app builds its requests.

Starts the mock in-process in hybrid mode, so cassettes that already exist are replayed and only
missing ones cost real requests (paced and capped by the mock). Planner prompts come from
starter/planner_requests.json, which the app's own Kotlin code writes (see README.md).

    python3 -I testing/sarvam-mock/record_starter.py --key-file ~/.config/maya/sarvam.key

Prints metadata only: endpoint, cassette, status and the tool names of each recorded plan.
"""

import argparse
import array
import base64
import http.client
import importlib.util
import json
import os
import socket
import struct
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("sarvam_mock", os.path.join(HERE, "sarvam_mock.py"))
mock = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(mock)

# Request shapes copied from the app: SarvamClient.synthesize/transcribe/chat, StreamingTts.buildPayload,
# StreamingStt.realtimeUrl and MayaService (FIXED_PHRASES, WAKE_CUE_TEXT, CONFIRM_TTS_PACE, PLAN_MAX_TOKENS).
TTS_MODEL, SPEAKER, TTS_LANGUAGE = "bulbul:v4-flash", "gokul_ta_narration", "ta-IN"
FIXED_PHRASES = [
    ("no_audio", "கேக்கல, திரும்ப சொல்லுங்க."), ("no_hear", "புரியல, திரும்ப சொல்லுங்க."),
    ("stt_err", "Voice error வந்துச்சு."), ("cancelled", "சரி, cancel பண்ணிட்டேன்."), ("on_it", "சரி, பண்றேன்."),
    ("msg_sent", "Message அனுப்பியாச்சு."), ("step_failed", "அது முடியல."),
]
WAKE_CUE = ("wake_ack", "சொல்லுங்க?", 1.2)
CLIP_TEXT = "விக்ரம்-க்கு message பண்ணு, நான் late-ஆ வரேன்"
STREAM_TEXT = "சரி, alarm வச்சிட்டேன்."
REALTIME_QUERY = ("model=saaras:v4&stream_type=fast&encoding=linear16&sample_rate=16000&language_code=auto"
                  "&mode=codemix&endpointing=vad&silence_duration_ms=1000&min_speech_duration_ms=200")
SKIP_PLANNER = {"calendar-meetings", "photos-yesterday", "office-traffic", "gmail-search"}


def tts_body(text, pace=1.0):
    return {"text": text, "target_language_code": TTS_LANGUAGE, "model": TTS_MODEL, "pace": pace,
            "speech_sample_rate": 24000, "speaker": SPEAKER}


class Client:
    def __init__(self, port):
        self.port = port

    def call(self, method, path, body=b"", content_type="application/json", label=None, key=True):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=120)
        headers = {"Content-Type": content_type} if body else {}
        if key:
            headers["api-subscription-key"] = "sarvam-mock"  # the mock adds the real key upstream
        if label:
            headers["X-Mock-Label"] = label
        conn.request(method, path, body=body or None, headers=headers)
        resp = conn.getresponse()
        data = resp.read()
        conn.close()
        print("  %-24s %-28s status=%d via=%s bytes=%d" % (path, label or "", resp.status, resp.getheader("X-Mock"), len(data)))
        return resp.status, data

    def post_json(self, path, obj, label):
        return self.call("POST", path, json.dumps(obj, ensure_ascii=False).encode("utf-8"), label=label)


def wav_pcm(wav):
    """(sample_rate, PCM16 mono bytes) of a WAV file."""
    if wav[:4] != b"RIFF":
        raise ValueError("not a WAV")
    pos, rate = 12, 24000
    while pos + 8 <= len(wav):
        tag, size = wav[pos:pos + 4], struct.unpack("<I", wav[pos + 4:pos + 8])[0]
        if tag == b"fmt ":
            rate = struct.unpack("<I", wav[pos + 12:pos + 16])[0]
        if tag == b"data":
            return rate, wav[pos + 8:pos + 8 + size]
        pos += 8 + size + (size & 1)
    raise ValueError("no data chunk")


def resample(pcm, src, dst):
    """Linear resampling of PCM16 mono; enough for speech recognition input."""
    samples = array.array("h")
    samples.frombytes(pcm[:len(pcm) - len(pcm) % 2])
    n_out = len(samples) * dst // src
    out = array.array("h", [0] * n_out)
    step = src / dst
    for i in range(n_out):
        pos = i * step
        j = int(pos)
        frac = pos - j
        a = samples[j]
        b = samples[j + 1] if j + 1 < len(samples) else a
        out[i] = int(a + (b - a) * frac)
    return out.tobytes()


def multipart(fields, file_name, file_bytes):
    boundary = "maya-starter-" + os.urandom(8).hex()
    out = b""
    out += (b"--%s\r\nContent-Disposition: form-data; name=\"file\"; filename=\"%s\"\r\nContent-Type: audio/wav\r\n\r\n"
            % (boundary.encode(), file_name.encode())) + file_bytes + b"\r\n"
    for name, value in fields:
        out += b"--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n" % (boundary.encode(), name.encode(), value.encode())
    out += b"--%s--\r\n" % boundary.encode()
    return out, "multipart/form-data; boundary=" + boundary


def realtime(port, pcm, label):
    """One app-like session: 100 ms chunks in real time, 1.2 s of silence, end if no final yet."""
    sock = socket.create_connection(("127.0.0.1", port), timeout=30)
    nonce = base64.b64encode(os.urandom(16)).decode()
    sock.sendall(("GET %s?%s HTTP/1.1\r\nHost: 127.0.0.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                  "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\nAPI-SUBSCRIPTION-KEY: sarvam-mock\r\n"
                  "X-Mock-Label: %s\r\n\r\n" % (mock.WS_PATH, REALTIME_QUERY, nonce, label)).encode())
    rfile = sock.makefile("rb")
    status = rfile.readline()
    while rfile.readline() not in (b"\r\n", b""):
        pass
    if b" 101 " not in status:
        print("  realtime handshake failed")
        return []
    sock.settimeout(None)
    ws = mock.WebSocket(rfile, mock._SocketWriter(sock), mask=True)
    events, final = [], threading.Event()

    def read():
        try:
            while True:
                op, payload = ws.recv()
                if op == mock.OP_CLOSE:
                    break
                if op == mock.OP_TEXT:
                    name = json.loads(payload.decode("utf-8")).get("event", "?")
                    events.append(name)
                    if name in ("transcript.final", "error"):
                        final.set()
        except (mock.WsClosed, OSError, ValueError):
            pass
        final.set()

    reader = threading.Thread(target=read, daemon=True)
    reader.start()
    try:
        for i in range(0, len(pcm), 3200):
            ws.send(mock.OP_BINARY, pcm[i:i + 3200])
            time.sleep(0.1)
        for _ in range(12):
            ws.send(mock.OP_BINARY, b"\x00" * 3200)
            time.sleep(0.1)
        if not final.wait(2.0):
            ws.send_text('{"event":"end"}')
            final.wait(6.0)
        ws.close(1000, "done")
    except OSError:
        pass
    reader.join(timeout=5)
    sock.close()
    print("  %-24s %-28s events=%s" % (mock.WS_PATH, label, ",".join(events)))
    return events


def plan_tools(data):
    try:
        content = json.loads(data)["choices"][0]["message"]["content"] or ""
        plan = json.loads(content[content.index("{"):content.rindex("}") + 1])
        return ",".join(str(step.get("tool")) for step in plan.get("steps", []))
    except (ValueError, KeyError, IndexError, TypeError, AttributeError):
        return "?"


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--key-file", help="record what is missing; without it, replay only and fail on any miss")
    p.add_argument("--cassettes", default=os.path.join(HERE, "cassettes"))
    p.add_argument("--requests", default=os.path.join(HERE, "starter", "planner_requests.json"))
    p.add_argument("--budget", type=int, default=55)
    p.add_argument("--steps", default="models,clip,stt,realtime,stream,phrases,planner")
    args = p.parse_args()
    steps = set(args.steps.split(","))

    mode = ["--mode", "hybrid", "--key-file", args.key_file] if args.key_file else ["--mode", "replay", "--strict"]
    server = mock.build(mock.parse_args(mode + ["--port", "0", "--cassettes", args.cassettes,
                                                "--max-upstream", str(args.budget), "--time-scale", "0"]))
    threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.1}, daemon=True).start()
    client = Client(server.server_address[1])
    fixtures = os.path.join(HERE, "fixtures")
    os.makedirs(fixtures, exist_ok=True)
    clip_path = os.path.join(fixtures, "vikram_message_16k.wav")
    try:
        if "models" in steps:
            client.call("GET", "/v2/models", label="prewarm models", key=False)
        if "clip" in steps or not os.path.exists(clip_path):
            status, data = client.post_json("/text-to-speech", tts_body(CLIP_TEXT), "clip vikram message")
            if status == 200:
                rate, pcm = wav_pcm(base64.b64decode(json.loads(data)["audios"][0]))
                pcm16k = resample(pcm, rate, 16000) if rate != 16000 else pcm
                with open(clip_path, "wb") as fh:
                    fh.write(mock.wav_bytes(pcm16k, 16000))
        with open(clip_path, "rb") as fh:
            clip_wav = fh.read()
        _, clip_pcm = wav_pcm(clip_wav)
        if "stt" in steps:
            body, ctype = multipart([("model", "saaras:v4"), ("mode", "codemix")], "command.wav", clip_wav)
            client.call("POST", "/speech-to-text", body, content_type=ctype, label="stt vikram message")
        if "realtime" in steps:
            realtime(server.server_address[1], clip_pcm, "realtime vikram message")
        if "stream" in steps:
            body = {"text": STREAM_TEXT, "language_code": TTS_LANGUAGE, "model": TTS_MODEL, "pace": 1.0,
                    "speech_sample_rate": 24000, "output_audio_codec": "linear16", "speaker": SPEAKER}
            client.post_json("/text-to-speech/stream", body, "stream alarm set")
        if "phrases" in steps:
            for key, text in FIXED_PHRASES:
                client.post_json("/text-to-speech", tts_body(text), "phrase " + key)
            client.post_json("/text-to-speech", tts_body(WAKE_CUE[1], WAKE_CUE[2]), "phrase " + WAKE_CUE[0])
        if "planner" in steps:
            with open(args.requests, encoding="utf-8") as fh:
                requests = [r for r in json.load(fh)["requests"] if r["route"] == "planner" and r["id"] not in SKIP_PLANNER]
            for r in requests:
                body = {"model": "sarvam-105b-conversations", "temperature": 0.0, "max_tokens": 350,
                        "reasoning_effort": "none", "response_format": {"type": "json_object"},
                        "messages": [{"role": "system", "content": r["system"]}, {"role": "user", "content": r["user"]}]}
                status, data = client.post_json("/v2/chat/completions", body, "plan " + r["id"])
                if status == 400:  # SarvamClient.chat retries JSON mode without response_format
                    body.pop("response_format")
                    status, data = client.post_json("/v2/chat/completions", body, "plan " + r["id"] + " plain")
                print("    tools=%s" % (plan_tools(data) if status == 200 else "-"))
    finally:
        snapshot = server.ctx.stats.snapshot()
        used = server.ctx.upstream.used if server.ctx.upstream else 0
        print("counts=%s upstream_used=%d" % (json.dumps(snapshot["counts"], sort_keys=True), used))
        for miss in snapshot["missing"]:
            print("MISSING %s key=%s closest=%s differs=%s stale=%s" % (miss["group"], miss["key"], miss.get("closest"),
                                                                     ",".join(miss.get("differs", [])), miss.get("stale")))
        server.shutdown()
        server.server_close()
    return 1 if snapshot["missing"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
