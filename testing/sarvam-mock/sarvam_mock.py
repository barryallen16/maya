#!/usr/bin/env python3
"""Record/replay mock of the Sarvam AI API for Maya's end-to-end tests.

Modes
  replay  Serve recorded cassettes only, with no network. A request without a cassette gets
          HTTP 404 with code "mock_missing_cassette" and is logged and counted as missing.
  record  Proxy every request to the real API, paced for the shared key, and save it.
  hybrid  Replay when a cassette exists, otherwise record.

Every endpoint Maya uses is served: chat, REST and realtime (WebSocket) speech-to-text,
REST and streamed text-to-speech, translate, Prism and the model list. Streamed speech and
realtime events are replayed with their recorded timing, scaled by --time-scale.

The server binds to loopback only. The subscription key is read from a file, sent only to
api.sarvam.ai, and never logged or written to a cassette. Logs carry metadata only: endpoint,
key digest, result, status, sizes and timings, never bodies, prompts, transcripts or queries.

Python 3.9+ standard library only. Run with `python3 -I sarvam_mock.py --help`.
"""

import argparse
import base64
import contextlib
import hashlib
import http.client
import json
import os
import re
import signal
import socket
import ssl
import struct
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SCHEMA = 1
UPSTREAM_HOST = "api.sarvam.ai"
WS_PATH = "/speech-to-text-realtime/ws"
GROUPS = {
    "/v2/chat/completions": "chat",
    "/speech-to-text": "stt",
    "/text-to-speech": "tts",
    "/text-to-speech/stream": "tts-stream",
    "/translate": "translate",
    "/v2/systemone": "prism",
    "/v2/models": "models",
    WS_PATH: "stt-realtime",
}
STREAMED_GROUPS = {"tts-stream"}
# Answers that carry no test meaning (audio, the pre-warm model list). On a miss in replay they
# get deterministic stand-ins (silence, an empty list) unless --strict is given.
SYNTHETIC_GROUPS = {"tts", "tts-stream", "models"}
LOOPBACK_BINDS = {"127.0.0.1", "::1"}
SECRET_HEADER = "api-subscription-key"
MAX_BODY_BYTES = 25 * 1024 * 1024
INLINE_LIMIT = 64 * 1024
MAX_UPSTREAM_ATTEMPTS = 4
# Half a second of 16 kHz PCM16 audio, after any leading digital silence, identifies a realtime clip.
WS_PREFIX_BYTES = 16000
WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
MAX_WS_MESSAGE = 4 * 1024 * 1024

# Parts of a request that depend on the device, not on the test: the app in front, the installed
# apps, the speech keyterms (built from recently used contacts). The env key ignores them, so a
# cassette recorded on one emulator image still serves another; the exact key includes them.
CHAT_ENV_MASKS = [
    (re.compile(r"^Foreground app: .*$", re.M), "Foreground app: *"),
    (re.compile(r"^Installed apps:\n(?:- .*(?:\n|$))*", re.M), "Installed apps:\n*"),
]
ENV_DROPPED_FIELDS = {"keyterms"}


def recordable(status):
    """Success and deterministic client errors the app reacts to. 429 and 5xx are transient;
    401 and 403 are key problems, not API behaviour."""
    return 200 <= status < 300 or status in (400, 404, 413, 422)


# ---------------------------------------------------------------------------------------------
# Logging: metadata only

_log_lock = threading.Lock()
_log_file = None


def log(event, **fields):
    """One line per event. Callers pass metadata only (never bodies, prompts, queries or keys)."""
    stamp = time.strftime("%H:%M:%S")
    parts = ["%s=%s" % (k, str(v).replace(" ", "_")) for k, v in fields.items() if v is not None]
    line = "%s sarvam-mock %s %s" % (stamp, event, " ".join(parts))
    with _log_lock:
        print(line.rstrip(), file=sys.stderr, flush=True)
        if _log_file is not None:
            record = {"ts": time.time(), "event": event}
            record.update({k: v for k, v in fields.items() if v is not None})
            _log_file.write(json.dumps(record, ensure_ascii=False) + "\n")
            _log_file.flush()


# ---------------------------------------------------------------------------------------------
# Request normalisation


def sha256(data):
    if isinstance(data, str):
        data = data.encode("utf-8")
    return hashlib.sha256(data).hexdigest()


def _ints(value):
    if isinstance(value, float) and value.is_integer() and abs(value) < 2 ** 53:
        return int(value)
    if isinstance(value, dict):
        return {k: _ints(v) for k, v in value.items()}
    if isinstance(value, list):
        return [_ints(v) for v in value]
    return value


def canonical(value):
    """One spelling per JSON value: sorted keys, no spaces, and 0.0 equal to 0 (Android's
    org.json writes 0.0 as 0, the JVM and Python write 0.0)."""
    return json.dumps(_ints(value), sort_keys=True, separators=(",", ":"), ensure_ascii=False)


def parse_multipart(content_type, body):
    """Parts of a multipart/form-data body as dicts (name, filename, data); None if unparseable."""
    match = re.search(r'boundary="?([^";]+)"?', content_type or "")
    if not match:
        return None
    boundary = b"--" + match.group(1).encode("latin-1")
    parts = []
    for chunk in body.split(boundary)[1:]:
        if chunk.startswith(b"--"):
            break
        if chunk.startswith(b"\r\n"):
            chunk = chunk[2:]
        head, sep, data = chunk.partition(b"\r\n\r\n")
        if not sep:
            continue
        if data.endswith(b"\r\n"):
            data = data[:-2]
        disposition = ""
        for line in head.decode("utf-8", "replace").split("\r\n"):
            name, _, value = line.partition(":")
            if name.strip().lower() == "content-disposition":
                disposition = value
        name = re.search(r'\bname="([^"]*)"', disposition)
        filename = re.search(r'\bfilename="([^"]*)"', disposition)
        parts.append({
            "name": name.group(1) if name else "",
            "filename": filename.group(1) if filename else None,
            "data": data,
        })
    return parts


def mask_env(group, obj):
    if group != "chat" or not isinstance(obj, dict) or not isinstance(obj.get("messages"), list):
        return obj
    messages = []
    for message in obj["messages"]:
        if isinstance(message, dict) and message.get("role") == "user" and isinstance(message.get("content"), str):
            text = message["content"]
            for pattern, replacement in CHAT_ENV_MASKS:
                text = pattern.sub(replacement, text)
            message = dict(message, content=text)
        messages.append(message)
    return dict(obj, messages=messages)


def short(digest):
    return digest[:12]


def json_fingerprint(group, obj, env_obj):
    """Digests of each part of a JSON body, so a miss can say which part changed."""
    if not isinstance(obj, dict):
        return {"body": short(sha256(canonical(obj)))}
    fp = {}
    for key, value in obj.items():
        if key != "messages":
            fp[key] = short(sha256(canonical(value)))
    messages = obj.get("messages")
    if isinstance(messages, list):
        for role in ("system", "assistant", "user"):
            texts = [canonical(m.get("content")) for m in messages if isinstance(m, dict) and m.get("role") == role]
            if texts:
                fp["messages." + role] = short(sha256("\n".join(texts)))
        env_users = [canonical(m.get("content")) for m in env_obj.get("messages", [])
                     if isinstance(m, dict) and m.get("role") == "user"]
        if env_users:
            fp["messages.user.env"] = short(sha256("\n".join(env_users)))
        for m in messages:
            if not isinstance(m, dict):
                continue
            content = m.get("content")
            if m.get("role") == "user" and isinstance(content, str) and content.startswith("Command"):
                fp["command"] = short(sha256(content.split("\n", 1)[0]))
                break
    return fp


class Described:
    """A request as the cassette index sees it."""

    def __init__(self, group, method, path, query, key, env_key, fingerprint, request_record):
        self.group = group
        self.method = method
        self.path = path
        self.query = query
        self.key = key
        self.env_key = env_key
        self.fingerprint = fingerprint
        self.request_record = request_record


def describe(method, path, query, content_type, body):
    group = GROUPS.get(path)
    query = sorted([list(kv) for kv in query])
    env_query = [kv for kv in query if kv[0] not in ENV_DROPPED_FIELDS]
    record = {"method": method, "path": path}
    if query:
        record["query"] = query
    fp = {}
    if not body:
        exact = env = ""
    elif (content_type or "").lower().startswith("multipart/"):
        items = []
        for part in parse_multipart(content_type, body) or []:
            data = part["data"]
            if part["filename"] is not None or len(data) > 256:
                items.append([part["name"], "sha256:%s:%d" % (sha256(data), len(data))])
            else:
                items.append([part["name"], data.decode("utf-8", "replace")])
        items.sort()
        exact = items
        env = [item for item in items if item[0] not in ENV_DROPPED_FIELDS]
        fp = {name: short(sha256(value)) for name, value in items}
        record["parts"] = items
    else:
        try:
            obj = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, ValueError):
            digest = "sha256:%s:%d" % (sha256(body), len(body))
            exact = env = digest
            fp = {"body": short(sha256(body))}
            record["body"] = digest
        else:
            env_obj = mask_env(group, obj)
            exact, env = obj, env_obj
            fp = json_fingerprint(group, obj, env_obj if isinstance(env_obj, dict) else {})
            record["json"] = obj
    if query:
        fp["query"] = short(sha256(canonical(query)))
    key = sha256(canonical({"m": method, "p": path, "q": query, "b": exact}))
    env_key = sha256(canonical({"m": method, "p": path, "q": env_query, "b": env}))
    return Described(group, method, path, query, key, env_key, fp, record)


def realtime_keys(query, audio_prefix_digest):
    query = sorted([list(kv) for kv in query])
    env_query = [kv for kv in query if kv[0] not in ENV_DROPPED_FIELDS]
    audio = "sha256:" + audio_prefix_digest
    key = sha256(canonical({"p": WS_PATH, "q": query, "audio": audio}))
    env_key = sha256(canonical({"p": WS_PATH, "q": env_query, "audio": audio}))
    fp = {"query": short(sha256(canonical(query))), "query.env": short(sha256(canonical(env_query))),
          "audio": short(audio_prefix_digest)}
    return key, env_key, fp


# ---------------------------------------------------------------------------------------------
# Cassettes


def slug(text):
    text = re.sub(r"[^a-z0-9]+", "-", (text or "").lower()).strip("-")
    return text[:40].strip("-")


class Store:
    """Cassettes on disk, indexed by exact key, env key and name."""

    def __init__(self, root):
        self.root = os.path.abspath(root)
        self.lock = threading.Lock()
        self.exact, self.env, self.names, self.groups = {}, {}, {}, {}
        self.reload()

    def reload(self):
        exact, env, names, groups = {}, {}, {}, {}
        for dirpath, _, files in os.walk(self.root):
            for filename in sorted(files):
                if not filename.endswith(".json"):
                    continue
                path = os.path.join(dirpath, filename)
                try:
                    with open(path, encoding="utf-8") as fh:
                        cassette = json.load(fh)
                except (OSError, ValueError) as err:
                    log("cassette_unreadable", file=os.path.relpath(path, self.root), error=type(err).__name__)
                    continue
                if not isinstance(cassette, dict) or cassette.get("schema") != SCHEMA or "key" not in cassette:
                    continue
                self._index(cassette, path, exact, env, names, groups)
        with self.lock:
            self.exact, self.env, self.names, self.groups = exact, env, names, groups
        return len(names)

    def _index(self, cassette, path, exact, env, names, groups):
        name = os.path.relpath(path, self.root)[:-len(".json")].replace(os.sep, "/")
        cassette["_name"] = name
        cassette["_dir"] = os.path.dirname(path)
        exact[cassette["key"]] = cassette
        env.setdefault(cassette.get("env_key"), cassette)
        names[name] = cassette
        groups.setdefault(cassette.get("group"), []).append(cassette)

    def count(self):
        with self.lock:
            return len(self.names)

    def lookup(self, key, env_key):
        with self.lock:
            if key in self.exact:
                return self.exact[key], "exact"
            if env_key in self.env:
                return self.env[env_key], "env"
        return None, None

    def by_name(self, name):
        with self.lock:
            return self.names.get(name)

    def closest(self, group, fingerprint):
        """The cassette of the same endpoint that shares the most request parts, and the parts
        that differ. A shared command with a different prompt means a stale cassette."""
        with self.lock:
            candidates = list(self.groups.get(group, []))
        best, best_same = None, -1
        for cassette in candidates:
            fp = cassette.get("fingerprint") or {}
            keys = set(fp) | set(fingerprint)
            same = sum(1 for k in keys if fp.get(k) == fingerprint.get(k))
            if same > best_same:
                best, best_same = cassette, same
        if best is None:
            return None
        fp = best.get("fingerprint") or {}
        differs = sorted(k for k in set(fp) | set(fingerprint) if fp.get(k) != fingerprint.get(k))
        stale = "command" in fingerprint and fp.get("command") == fingerprint.get("command")
        return {"cassette": best["_name"], "differs": differs, "stale": stale}

    def body(self, cassette):
        response = cassette.get("response", {})
        if "body_file" in response:
            with open(os.path.join(cassette["_dir"], response["body_file"]), "rb") as fh:
                return fh.read()
        if "json" in response:
            return json.dumps(response["json"], ensure_ascii=False).encode("utf-8")
        if "text" in response:
            return response["text"].encode("utf-8")
        if "base64" in response:
            return base64.b64decode(response["base64"])
        return b""

    def save(self, cassette, body=None):
        """Writes a cassette (and its body, when large or binary) atomically; returns its name."""
        group = cassette["group"]
        label = slug(cassette.get("label"))
        stem = ("%s-%s" % (label, cassette["key"][:10])) if label else cassette["key"][:16]
        folder = os.path.join(self.root, group)
        os.makedirs(folder, exist_ok=True)
        response = cassette.get("response")
        if response is not None and body is not None:
            text = None
            try:
                text = body.decode("utf-8")
            except UnicodeDecodeError:
                pass
            parsed = None
            if text is not None and len(body) <= INLINE_LIMIT and not response.get("chunks"):
                try:
                    parsed = json.loads(text) if text.strip() else None
                except ValueError:
                    parsed = None
            if parsed is not None:
                response["json"] = parsed
            elif text is not None and len(body) <= INLINE_LIMIT and not response.get("chunks"):
                response["text"] = text
            else:
                response["body_file"] = stem + ".bin"
                self._atomic_write(os.path.join(folder, stem + ".bin"), body)
            response["size"] = len(body)
        cassette = {k: v for k, v in cassette.items() if not k.startswith("_")}
        data = json.dumps(cassette, ensure_ascii=False, indent=1, sort_keys=False).encode("utf-8") + b"\n"
        path = os.path.join(folder, stem + ".json")
        self._atomic_write(path, data)
        with self.lock:
            for old_key in [k for k, c in self.exact.items() if c.get("_name") == "%s/%s" % (group, stem)]:
                self.exact.pop(old_key, None)
            self._index(cassette, path, self.exact, self.env, self.names, self.groups)
            self.env[cassette.get("env_key")] = cassette
        return cassette["_name"]

    @staticmethod
    def _atomic_write(path, data):
        tmp = path + ".tmp"
        with open(tmp, "wb") as fh:
            fh.write(data)
        os.replace(tmp, path)


# ---------------------------------------------------------------------------------------------
# Upstream: the real API, paced for a rate-limited key that other clients may share


class BudgetExhausted(Exception):
    pass


class Upstream:
    """One request at a time, at least min_gap seconds after the previous one ended, never more
    than budget requests per process. The key is held here and nowhere else."""

    def __init__(self, key, min_gap, budget, host=UPSTREAM_HOST, port=443, tls=True):
        self._key = key
        self.min_gap = min_gap
        self.budget = budget
        self.host = host
        self.port = port
        self.tls = tls
        self.used = 0
        self._lock = threading.Lock()
        self._ready_at = 0.0

    @contextlib.contextmanager
    def slot(self):
        with self._lock:
            if self.used >= self.budget:
                raise BudgetExhausted()
            wait = self._ready_at - time.monotonic()
            if wait > 0:
                time.sleep(wait)
            self.used += 1
            try:
                yield
            finally:
                self._ready_at = max(self._ready_at, time.monotonic() + self.min_gap)

    def hold_off(self, seconds):
        """After a 429: no request before `seconds` from now."""
        self._ready_at = max(self._ready_at, time.monotonic() + seconds)

    def headers(self, content_type, with_key):
        headers = {"Accept-Encoding": "identity", "User-Agent": "sarvam-mock-recorder"}
        if content_type:
            headers["Content-Type"] = content_type
        if with_key:
            headers[SECRET_HEADER] = self._key
        return headers

    def open_http(self, method, target, body, headers):
        if self.tls:
            conn = http.client.HTTPSConnection(self.host, self.port, timeout=60, context=ssl.create_default_context())
        else:  # tests only: a local fake of the API
            conn = http.client.HTTPConnection(self.host, self.port, timeout=60)
        conn.request(method, target, body=body if body else None, headers=headers)
        return conn, conn.getresponse()

    def open_ws(self, target):
        raw = socket.create_connection((self.host, self.port), timeout=15)
        sock = ssl.create_default_context().wrap_socket(raw, server_hostname=self.host) if self.tls else raw
        nonce = base64.b64encode(os.urandom(16)).decode()
        request = (
            "GET %s HTTP/1.1\r\nHost: %s\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
            "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n%s: %s\r\n"
            "User-Agent: sarvam-mock-recorder\r\n\r\n" % (target, self.host, nonce, SECRET_HEADER, self._key)
        )
        sock.sendall(request.encode("utf-8"))
        rfile = sock.makefile("rb")
        status_line = rfile.readline(65537).decode("latin-1")
        headers = {}
        while True:
            line = rfile.readline(65537)
            if line in (b"\r\n", b"\n", b""):
                break
            name, _, value = line.decode("latin-1").partition(":")
            headers[name.strip().lower()] = value.strip()
        parts = status_line.split()
        status = int(parts[1]) if len(parts) > 1 and parts[1].isdigit() else 0
        expected = base64.b64encode(hashlib.sha1((nonce + WS_GUID).encode()).digest()).decode()
        if status != 101 or headers.get("sec-websocket-accept") != expected:
            sock.close()
            return None, status
        sock.settimeout(None)
        return (WebSocket(rfile, _SocketWriter(sock), mask=True), sock), status


class _SocketWriter:
    def __init__(self, sock):
        self.sock = sock

    def write(self, data):
        self.sock.sendall(data)

    def flush(self):
        pass


# ---------------------------------------------------------------------------------------------
# WebSocket framing (RFC 6455), both ends

OP_CONT, OP_TEXT, OP_BINARY, OP_CLOSE, OP_PING, OP_PONG = 0x0, 0x1, 0x2, 0x8, 0x9, 0xA


class WsClosed(Exception):
    pass


def _mask(data, key):
    if not data:
        return data
    n = len(data)
    pad = (key * (n // 4 + 1))[:n]
    return (int.from_bytes(data, "little") ^ int.from_bytes(pad, "little")).to_bytes(n, "little")


class WebSocket:
    """Frames over a connected stream. mask=True on the client side, as the RFC requires."""

    def __init__(self, rfile, wfile, mask):
        self.rfile = rfile
        self.wfile = wfile
        self.mask = mask
        self.send_lock = threading.Lock()
        self.close_sent = False

    def _read(self, n):
        buf = b""
        while len(buf) < n:
            chunk = self.rfile.read(n - len(buf))
            if not chunk:
                raise WsClosed("eof")
            buf += chunk
        return buf

    def recv(self):
        """The next message as (opcode, payload). Pings are answered here; a close frame is
        returned as (OP_CLOSE, payload)."""
        message, message_op = b"", None
        while True:
            b1, b2 = self._read(2)
            fin, op, length = b1 & 0x80, b1 & 0x0F, b2 & 0x7F
            if length == 126:
                length = struct.unpack("!H", self._read(2))[0]
            elif length == 127:
                length = struct.unpack("!Q", self._read(8))[0]
            if length > MAX_WS_MESSAGE:
                raise WsClosed("frame too large")
            key = self._read(4) if b2 & 0x80 else None
            payload = self._read(length) if length else b""
            if key:
                payload = _mask(payload, key)
            if op == OP_PING:
                self.send(OP_PONG, payload)
                continue
            if op == OP_PONG:
                continue
            if op == OP_CLOSE:
                return OP_CLOSE, payload
            if op == OP_CONT:
                message += payload
            else:
                message_op, message = op, payload
            if len(message) > MAX_WS_MESSAGE:
                raise WsClosed("message too large")
            if fin:
                return message_op, message

    def send(self, op, payload=b""):
        header = bytearray([0x80 | op])
        n = len(payload)
        bit = 0x80 if self.mask else 0
        if n < 126:
            header.append(bit | n)
        elif n < 65536:
            header.append(bit | 126)
            header += struct.pack("!H", n)
        else:
            header.append(bit | 127)
            header += struct.pack("!Q", n)
        if self.mask:
            key = os.urandom(4)
            header += key
            payload = _mask(payload, key)
        with self.send_lock:
            if self.close_sent:
                return
            if op == OP_CLOSE:
                self.close_sent = True
            self.wfile.write(bytes(header) + payload)
            if hasattr(self.wfile, "flush"):
                self.wfile.flush()

    def send_text(self, text):
        self.send(OP_TEXT, text.encode("utf-8"))

    def close(self, code=1000, reason=""):
        self.send(OP_CLOSE, struct.pack("!H", code) + reason.encode("utf-8")[:120])


def close_code(payload):
    return struct.unpack("!H", payload[:2])[0] if len(payload) >= 2 else 1005


# ---------------------------------------------------------------------------------------------
# Synthetic stand-ins


def wav_bytes(pcm, sample_rate):
    header = b"RIFF" + struct.pack("<I", 36 + len(pcm)) + b"WAVE"
    header += b"fmt " + struct.pack("<IHHIIHH", 16, 1, 1, sample_rate, sample_rate * 2, 2, 16)
    header += b"data" + struct.pack("<I", len(pcm))
    return header + pcm


def silence_for(text, pace, sample_rate):
    seconds = min(4.0, max(0.3, 0.06 * len(text or "") / max(0.5, float(pace or 1.0))))
    return b"\x00\x00" * int(sample_rate * seconds)


# ---------------------------------------------------------------------------------------------
# Server


class Stats:
    def __init__(self):
        self.lock = threading.Lock()
        self.reset()

    def reset(self):
        with getattr(self, "lock", threading.Lock()):
            self.counts = {}
            self.groups = {}
            self.missing = []

    def add(self, result, group):
        with self.lock:
            self.counts[result] = self.counts.get(result, 0) + 1
            per = self.groups.setdefault(group or "unknown", {})
            per[result] = per.get(result, 0) + 1

    def miss(self, entry):
        with self.lock:
            self.missing.append(entry)

    def snapshot(self):
        with self.lock:
            return {"counts": dict(self.counts), "groups": {g: dict(c) for g, c in self.groups.items()},
                    "missing": list(self.missing)}


class Context:
    def __init__(self, mode, store, upstream, time_scale, strict):
        self.mode = mode
        self.store = store
        self.upstream = upstream
        self.time_scale = max(0.0, time_scale)
        self.strict = strict
        self.stats = Stats()
        self.scripts = {}
        self.scripts_lock = threading.Lock()

    def pop_script(self, group):
        with self.scripts_lock:
            queue = self.scripts.get(group)
            return queue.pop(0) if queue else None

    def sleep_scaled(self, seconds, cap=30.0):
        delay = min(cap, seconds * self.time_scale)
        if delay > 0:
            time.sleep(delay)


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "sarvam-mock"
    sys_version = ""

    def log_message(self, fmt, *args):
        # The default access log prints query strings, and realtime keyterms carry contact names.
        pass

    def do_GET(self):
        self._dispatch("GET")

    def do_POST(self):
        self._dispatch("POST")

    # -- plumbing ---------------------------------------------------------------------------

    @property
    def ctx(self):
        return self.server.ctx

    def _read_body(self):
        if "chunked" in self.headers.get("Transfer-Encoding", "").lower():
            out = bytearray()
            while True:
                line = self.rfile.readline(65537)
                size = int(line.split(b";")[0].strip() or b"0", 16)
                if size == 0:
                    while self.rfile.readline(65537) not in (b"\r\n", b"\n", b""):
                        pass
                    return bytes(out)
                out += self.rfile.read(size)
                self.rfile.readline(65537)
                if len(out) > MAX_BODY_BYTES:
                    raise ValueError("body too large")
        length = int(self.headers.get("Content-Length") or 0)
        if length > MAX_BODY_BYTES:
            raise ValueError("body too large")
        return self.rfile.read(length) if length > 0 else b""

    def _send(self, status, body, content_type="application/json", tag=None, extra=None):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        if tag:
            self.send_header("X-Mock", tag)
        for name, value in (extra or {}).items():
            self.send_header(name, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def _send_json(self, status, obj, tag=None):
        self._send(status, json.dumps(obj, ensure_ascii=False).encode("utf-8"), tag=tag)

    def _start_chunked(self, status, content_type, tag):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Transfer-Encoding", "chunked")
        if tag:
            self.send_header("X-Mock", tag)
        self.end_headers()

    def _chunk(self, data):
        self.wfile.write(b"%x\r\n%s\r\n" % (len(data), data))

    # -- routing ----------------------------------------------------------------------------

    def _dispatch(self, method):
        started = time.monotonic()
        split = urllib.parse.urlsplit(self.path)
        path = split.path.rstrip("/") or "/"
        query = urllib.parse.parse_qsl(split.query, keep_blank_values=True)
        try:
            if path.startswith("/__mock/"):
                return self._control(method, path, self._read_body())
            if path == WS_PATH and self.headers.get("Upgrade", "").lower() == "websocket":
                return RealtimeSession(self, query).run()
            body = self._read_body()
        except ValueError:
            self.close_connection = True
            return self._send_json(413, {"error": {"code": "mock_body_too_large"}}, tag="rejected")
        group = GROUPS.get(path)
        if group is None or group == "stt-realtime":
            self.ctx.stats.add("unknown_endpoint", None)
            log("unknown_endpoint", method=method, path=path[:80])
            return self._send_json(404, {"error": {"code": "mock_unknown_endpoint",
                                                   "message": "not an endpoint the Sarvam mock serves"}}, tag="unknown")
        d = describe(method, path, query, self.headers.get("Content-Type"), body)
        label = self.headers.get("X-Mock-Label")
        try:
            self._interaction(d, body, label, started)
        except (BrokenPipeError, ConnectionResetError):
            log("client_gone", group=d.group, key=short(d.key))

    def _interaction(self, d, body, label, started):
        ctx = self.ctx
        scripted = ctx.pop_script(d.group)
        if scripted:
            cassette = ctx.store.by_name(scripted)
            if cassette is not None:
                return self._replay(cassette, d, "scripted", started)
            log("script_unknown", group=d.group, cassette=scripted)
        if ctx.mode != "record":
            cassette, how = ctx.store.lookup(d.key, d.env_key)
            if cassette is not None:
                return self._replay(cassette, d, how, started)
        if ctx.mode == "replay":
            if d.group in SYNTHETIC_GROUPS and not ctx.strict:
                return self._synthetic(d, body, started)
            return self._missing(d, started)
        return self._record(d, body, label, started)

    # -- replay -----------------------------------------------------------------------------

    def _replay(self, cassette, d, how, started):
        ctx = self.ctx
        response = cassette["response"]
        status = response.get("status", 200)
        content_type = response.get("content_type") or "application/json"
        data = ctx.store.body(cassette)
        tag = "replay-" + how
        if response.get("chunks"):
            self._start_chunked(status, content_type, tag)
            t0 = time.monotonic()
            offset = 0
            for at_ms, size in response["chunks"]:
                wait = t0 + at_ms * ctx.time_scale / 1000.0 - time.monotonic()
                if wait > 0:
                    time.sleep(wait)
                self._chunk(data[offset:offset + size])
                offset += size
            self._chunk(b"")
        else:
            ctx.sleep_scaled(response.get("latency_ms", 0) / 1000.0)
            extra = {"Retry-After": response["retry_after"]} if response.get("retry_after") else None
            self._send(status, data, content_type, tag=tag, extra=extra)
        ctx.stats.add("hit_" + how, d.group)
        log("served", result="hit_" + how, group=d.group, key=short(d.key), cassette=cassette["_name"],
            status=status, bytes=len(data), ms=int((time.monotonic() - started) * 1000))

    def _synthetic(self, d, body, started):
        ctx = self.ctx
        req = d.request_record.get("json") if isinstance(d.request_record.get("json"), dict) else {}
        rate = int(req.get("speech_sample_rate") or 24000)
        if d.group == "models":
            data = json.dumps({"object": "list", "data": []}).encode()
            self._send(200, data, tag="synthetic")
        elif d.group == "tts":
            wav = wav_bytes(silence_for(req.get("text"), req.get("pace"), rate), rate)
            data = json.dumps({"request_id": "mock-synthetic", "audios": [base64.b64encode(wav).decode()]}).encode()
            self._send(200, data, tag="synthetic")
        else:
            data = silence_for(req.get("text"), req.get("pace"), rate)
            self._start_chunked(200, "audio/wav", "synthetic")
            step = max(2, (rate // 10) * 2)
            for offset in range(0, len(data), step):
                ctx.sleep_scaled(0.1)
                self._chunk(data[offset:offset + step])
            self._chunk(b"")
        ctx.stats.add("synthetic", d.group)
        log("served", result="synthetic", group=d.group, key=short(d.key), status=200, bytes=len(data),
            ms=int((time.monotonic() - started) * 1000))

    def _missing(self, d, started):
        ctx = self.ctx
        near = ctx.store.closest(d.group, d.fingerprint)
        entry = {"group": d.group, "method": d.method, "path": d.path, "key": short(d.key),
                 "env_key": short(d.env_key)}
        if near:
            entry.update(closest=near["cassette"], differs=near["differs"], stale=near["stale"])
        ctx.stats.add("missing", d.group)
        ctx.stats.miss(entry)
        log("missing_cassette", group=d.group, key=short(d.key), env_key=short(d.env_key),
            closest=near and near["cassette"], differs=near and ",".join(near["differs"]),
            stale=near and ("yes" if near["stale"] else "no"))
        message = "no cassette for %s %s key=%s" % (d.method, d.path, short(d.key))
        if near and near["stale"]:
            message += " (stale: %s changed)" % ",".join(near["differs"])
        self._send_json(404, {"error": {"code": "mock_missing_cassette", "message": message}}, tag="missing")

    # -- record -----------------------------------------------------------------------------

    def _record(self, d, body, label, started):
        ctx = self.ctx
        up = ctx.upstream
        content_type = self.headers.get("Content-Type")
        with_key = self.headers.get(SECRET_HEADER) is not None
        target = d.path + ("?" + urllib.parse.urlencode([tuple(kv) for kv in d.query]) if d.query else "")
        streamed = d.group in STREAMED_GROUPS
        name = None
        for attempt in range(1, MAX_UPSTREAM_ATTEMPTS + 1):
            try:
                with up.slot():
                    t0 = time.monotonic()
                    try:
                        conn, resp = up.open_http(d.method, target, body, up.headers(content_type, with_key))
                    except (OSError, http.client.HTTPException) as err:
                        ctx.stats.add("upstream_error", d.group)
                        log("upstream_error", group=d.group, key=short(d.key), error=type(err).__name__)
                        return self._send_json(502, {"error": {"code": "mock_upstream_unreachable"}}, tag="upstream-error")
                    status = resp.status
                    if status == 429 and attempt < MAX_UPSTREAM_ATTEMPTS:
                        retry_after = resp.getheader("Retry-After") or ""
                        resp.read()
                        conn.close()
                        wait = float(retry_after) if re.fullmatch(r"\d+(\.\d+)?", retry_after) else 2.0 * 2 ** (attempt - 1)
                        up.hold_off(min(30.0, max(up.min_gap, wait)))
                        log("upstream_throttled", group=d.group, attempt=attempt, wait_s=round(wait, 1))
                        continue
                    response_type = resp.getheader("Content-Type") or "application/json"
                    retry_header = resp.getheader("Retry-After")

                    def cassette_for(data, chunks, latency):
                        cassette = {
                            "schema": SCHEMA, "group": d.group, "label": label, "key": d.key, "env_key": d.env_key,
                            "fingerprint": d.fingerprint,
                            "recorded_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
                            "request": d.request_record,
                            "response": {"status": status, "content_type": response_type, "latency_ms": latency},
                        }
                        if chunks:
                            cassette["response"]["chunks"] = chunks
                        return ctx.store.save(cassette, data)

                    if streamed and status == 200:
                        data, latency, name = self._relay_stream(resp, response_type, t0, cassette_for)
                    else:
                        data = resp.read()
                        latency = int((time.monotonic() - t0) * 1000)
                        if recordable(status):
                            name = cassette_for(data, None, latency)
                        extra = {"Retry-After": retry_header} if retry_header else None
                        self._send(status, data, response_type, tag="recorded" if name else "passthrough", extra=extra)
                    conn.close()
                break
            except BudgetExhausted:
                ctx.stats.add("budget_exhausted", d.group)
                log("budget_exhausted", group=d.group, key=short(d.key), used=up.used)
                return self._send_json(503, {"error": {"code": "mock_budget_exhausted"}}, tag="budget")
        ctx.stats.add("recorded" if name else "upstream_status_%d" % status, d.group)
        log("recorded" if name else "passthrough", group=d.group, key=short(d.key), cassette=name, status=status,
            bytes=len(data), upstream_ms=latency, used=up.used)

    def _relay_stream(self, resp, content_type, t0, save):
        """Forwards a streamed body as it arrives, noting when each chunk came; the cassette is
        saved before the final chunk, so the client never finishes before the cassette exists."""
        self._start_chunked(200, content_type, "recorded")
        data, chunks, client_gone = bytearray(), [], False
        while True:
            piece = resp.read1(65536) if hasattr(resp, "read1") else resp.read(4096)
            if not piece:
                break
            chunks.append([int((time.monotonic() - t0) * 1000), len(piece)])
            data += piece
            if not client_gone:
                try:
                    self._chunk(piece)
                except (BrokenPipeError, ConnectionResetError):
                    client_gone = True
        latency = int((time.monotonic() - t0) * 1000)
        name = save(bytes(data), chunks, latency)
        if not client_gone:
            with contextlib.suppress(BrokenPipeError, ConnectionResetError):
                self._chunk(b"")
        return bytes(data), latency, name

    # -- control ----------------------------------------------------------------------------

    def _control(self, method, path, body):
        ctx = self.ctx
        if path == "/__mock/health":
            return self._send_json(200, {"ok": True, "mode": ctx.mode, "cassettes": ctx.store.count()})
        if path == "/__mock/stats":
            snapshot = ctx.stats.snapshot()
            if ctx.upstream is not None:
                snapshot["upstream_used"] = ctx.upstream.used
            return self._send_json(200, snapshot)
        if method == "POST" and path == "/__mock/reset":
            ctx.stats.reset()
            return self._send_json(200, {"ok": True})
        if method == "POST" and path == "/__mock/reload":
            return self._send_json(200, {"ok": True, "cassettes": ctx.store.reload()})
        if method == "POST" and path == "/__mock/script":
            # {"stt-realtime": ["stt-realtime/<name>"], "stt": [...]}: the next requests of that
            # endpoint get these cassettes whatever their audio, for voice tests on silent emulators.
            try:
                plan = json.loads(body.decode("utf-8") or "{}")
            except ValueError:
                return self._send_json(400, {"error": {"code": "mock_bad_script"}})
            with ctx.scripts_lock:
                for group, names in plan.items():
                    ctx.scripts.setdefault(group, []).extend(names if isinstance(names, list) else [names])
            return self._send_json(200, {"ok": True})
        return self._send_json(404, {"error": {"code": "mock_unknown_control"}})


class RealtimeSession:
    """One realtime speech-to-text WebSocket session."""

    def __init__(self, handler, query):
        self.h = handler
        self.ctx = handler.server.ctx
        self.query = sorted([list(kv) for kv in query])
        self.label = handler.headers.get("X-Mock-Label")
        self.t0 = time.monotonic()
        self.cond = threading.Condition()
        self.audio_bytes = 0
        self.end_at = None
        self.client_closed = False
        self.leading_silence = True
        self.prefix = hashlib.sha256()
        self.prefix_len = 0
        self.whole = hashlib.sha256()
        self.client = None

    def now_ms(self):
        return int((time.monotonic() - self.t0) * 1000)

    def _handshake(self):
        key = self.h.headers.get("Sec-WebSocket-Key")
        if not key:
            self.h._send_json(400, {"error": {"code": "mock_bad_websocket"}})
            return False
        accept = base64.b64encode(hashlib.sha1((key.strip() + WS_GUID).encode()).digest()).decode()
        self.h.send_response(101, "Switching Protocols")
        self.h.send_header("Upgrade", "websocket")
        self.h.send_header("Connection", "Upgrade")
        self.h.send_header("Sec-WebSocket-Accept", accept)
        self.h.end_headers()
        self.client = WebSocket(self.h.rfile, self.h.wfile, mask=False)
        return True

    def _account(self, op, payload):
        """Counts audio and notes the end event; called for every client message."""
        with self.cond:
            if op == OP_BINARY:
                self.audio_bytes += len(payload)
                self.whole.update(payload)
                data = payload
                if self.leading_silence:
                    stripped = len(data) - len(data.lstrip(b"\x00"))
                    stripped -= stripped % 2
                    data = data[stripped:]
                    if data:
                        self.leading_silence = False
                if data and self.prefix_len < WS_PREFIX_BYTES:
                    take = data[:WS_PREFIX_BYTES - self.prefix_len]
                    self.prefix.update(take)
                    self.prefix_len += len(take)
            elif op == OP_TEXT:
                try:
                    event = json.loads(payload.decode("utf-8")).get("event")
                except (ValueError, AttributeError, UnicodeDecodeError):
                    event = None
                if event == "end" and self.end_at is None:
                    self.end_at = time.monotonic()
            elif op == OP_CLOSE:
                self.client_closed = True
            self.cond.notify_all()

    def _keys(self):
        return realtime_keys(self.query, self.prefix.copy().hexdigest())

    def run(self):
        self.h.close_connection = True
        if not self._handshake():
            return
        ctx = self.ctx
        try:
            scripted = ctx.pop_script("stt-realtime")
            if scripted:
                cassette = ctx.store.by_name(scripted)
                if cassette is not None:
                    return self._replay(cassette, "scripted")
                log("script_unknown", group="stt-realtime", cassette=scripted)
            if ctx.mode == "record":
                return self._record([])
            pending = []
            while self.prefix_len < WS_PREFIX_BYTES and self.end_at is None and not self.client_closed:
                op, payload = self.client.recv()
                self._account(op, payload)
                pending.append((op, payload))
            key, env_key, fp = self._keys()
            cassette, how = ctx.store.lookup(key, env_key)
            if cassette is not None:
                return self._replay(cassette, how)
            if ctx.mode == "hybrid":
                return self._record(pending)
            return self._missing(key, env_key, fp)
        except (WsClosed, OSError):
            log("realtime_closed", by="client_eof", audio_bytes=self.audio_bytes, ms=self.now_ms())

    def _replay(self, cassette, how):
        ctx = self.ctx
        session = cassette["session"]
        scale = ctx.time_scale
        sent = [0]

        def emit():
            try:
                for event in session.get("events", []):
                    with self.cond:
                        while not self.client_closed:
                            after_end = event.get("after_end", False)
                            bytes_ready = self.end_at is not None or self.audio_bytes >= event.get("after_bytes", 0)
                            if bytes_ready and (not after_end or self.end_at is not None):
                                break
                            self.cond.wait(0.05)
                        if self.client_closed:
                            return
                        if event.get("after_end") and self.end_at is not None and "since_end_ms" in event:
                            due = self.end_at + event["since_end_ms"] * scale / 1000.0
                        else:
                            due = self.t0 + event.get("t_ms", 0) * scale / 1000.0
                    wait = due - time.monotonic()
                    if wait > 0:
                        time.sleep(wait)
                    self.client.send_text(event["text"])
                    sent[0] += 1
                close = session.get("close") or {}
                if close.get("by") == "server":
                    ctx.sleep_scaled(max(0, close.get("t_ms", 0) - session["events"][-1].get("t_ms", 0)) / 1000.0
                                     if session.get("events") else 0)
                    self.client.close(close.get("code", 1000))
            except OSError:
                pass

        emitter = threading.Thread(target=emit, name="realtime-replay", daemon=True)
        emitter.start()
        try:
            while True:
                op, payload = self.client.recv()
                self._account(op, payload)
                if op == OP_CLOSE:
                    self.client.close(close_code(payload))
                    break
        except (WsClosed, OSError):
            with self.cond:
                self.client_closed = True
                self.cond.notify_all()
        emitter.join(timeout=2)
        ctx.stats.add("hit_" + how, "stt-realtime")
        log("served", result="hit_" + how, group="stt-realtime", cassette=cassette["_name"],
            events=sent[0], audio_bytes=self.audio_bytes, ms=self.now_ms())

    def _missing(self, key, env_key, fp):
        ctx = self.ctx
        near = ctx.store.closest("stt-realtime", fp)
        entry = {"group": "stt-realtime", "method": "GET", "path": WS_PATH, "key": short(key), "env_key": short(env_key)}
        if near:
            entry.update(closest=near["cassette"], differs=near["differs"], stale=False)
        ctx.stats.add("missing", "stt-realtime")
        ctx.stats.miss(entry)
        log("missing_cassette", group="stt-realtime", key=short(key), env_key=short(env_key),
            closest=near and near["cassette"], differs=near and ",".join(near["differs"]))
        self.client.send_text(json.dumps({"event": "error", "code": "mock_missing_cassette", "is_fatal": True,
                                          "message": "no realtime cassette key=%s" % short(key)}))
        self.client.close(1011, "missing cassette")

    def _record(self, pending):
        ctx = self.ctx
        up = ctx.upstream
        target = WS_PATH + "?" + urllib.parse.urlencode([tuple(kv) for kv in self.query])
        try:
            with up.slot():
                opened, status = up.open_ws(target)
        except BudgetExhausted:
            ctx.stats.add("budget_exhausted", "stt-realtime")
            log("budget_exhausted", group="stt-realtime", used=up.used)
            self.client.send_text(json.dumps({"event": "error", "code": "mock_budget_exhausted", "is_fatal": True}))
            self.client.close(1011)
            return
        except OSError as err:
            opened, status = None, type(err).__name__
        if opened is None:
            ctx.stats.add("upstream_error", "stt-realtime")
            log("upstream_error", group="stt-realtime", status=status)
            self.client.send_text(json.dumps({"event": "error", "code": "mock_upstream_%s" % status, "is_fatal": True}))
            self.client.close(1011)
            return
        upstream, sock = opened
        events, close = [], {}

        def pump():
            try:
                while True:
                    op, payload = upstream.recv()
                    if op == OP_CLOSE:
                        close.setdefault("by", "server")
                        close.setdefault("code", close_code(payload))
                        close.setdefault("t_ms", self.now_ms())
                        self.client.send(OP_CLOSE, payload)
                        return
                    if op != OP_TEXT:
                        continue
                    text = payload.decode("utf-8", "replace")
                    with self.cond:
                        event = {"t_ms": self.now_ms(), "after_bytes": self.audio_bytes,
                                 "after_end": self.end_at is not None}
                        if self.end_at is not None:
                            event["since_end_ms"] = int((time.monotonic() - self.end_at) * 1000)
                    event["text"] = text
                    events.append(event)
                    self.client.send_text(text)
            except (WsClosed, OSError):
                close.setdefault("by", "upstream_eof")

        pumper = threading.Thread(target=pump, name="realtime-record", daemon=True)
        pumper.start()

        def forward(op, payload):
            if op in (OP_BINARY, OP_TEXT):
                upstream.send(op, payload)
            elif op == OP_CLOSE:
                close.setdefault("by", "client")
                close.setdefault("code", close_code(payload))
                close.setdefault("t_ms", self.now_ms())
                upstream.send(OP_CLOSE, payload)

        try:
            for op, payload in pending:
                forward(op, payload)
            while not self.client_closed:
                op, payload = self.client.recv()
                self._account(op, payload)
                forward(op, payload)
            self.client.close(close.get("code", 1000))
        except (WsClosed, OSError):
            close.setdefault("by", "client_eof")
        pumper.join(timeout=5)
        with contextlib.suppress(OSError):
            sock.close()
        key, env_key, fp = self._keys()
        cassette = {
            "schema": SCHEMA, "group": "stt-realtime", "label": self.label, "key": key, "env_key": env_key,
            "fingerprint": fp, "recorded_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
            "request": {"method": "GET", "path": WS_PATH, "query": self.query},
            "session": {
                "audio_bytes": self.audio_bytes, "audio_prefix_sha256": self.prefix.copy().hexdigest(),
                "audio_sha256": self.whole.hexdigest(),
                "end_ms": int((self.end_at - self.t0) * 1000) if self.end_at else None,
                "duration_ms": self.now_ms(), "events": events, "close": close,
            },
        }
        name = ctx.store.save(cassette)
        ctx.stats.add("recorded", "stt-realtime")
        log("recorded", group="stt-realtime", key=short(key), cassette=name, events=len(events),
            audio_bytes=self.audio_bytes, ms=self.now_ms(), used=up.used)


class MockServer(ThreadingHTTPServer):
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, address, ctx):
        if ":" in address[0]:
            self.address_family = socket.AF_INET6
        super().__init__(address, Handler)
        self.ctx = ctx


def read_key(path):
    if not path:
        raise SystemExit("record and hybrid modes need --key-file (or SARVAM_KEY_FILE)")
    try:
        with open(path, encoding="utf-8") as fh:
            key = fh.read().strip()
    except OSError:
        raise SystemExit("cannot read the key file")
    if not key or "\n" in key:
        raise SystemExit("the key file must hold one key on one line")
    return key


def build(args):
    """The server for parsed arguments, not yet serving."""
    global _log_file
    if args.host not in LOOPBACK_BINDS:
        raise SystemExit("refusing to bind %s: the mock listens on loopback only (127.0.0.1 or ::1)" % args.host)
    if args.log_file:
        _log_file = open(args.log_file, "a", encoding="utf-8")
    upstream = None
    if args.mode in ("record", "hybrid"):
        upstream = Upstream(read_key(args.key_file or os.environ.get("SARVAM_KEY_FILE")), args.min_gap, args.max_upstream)
    store = Store(args.cassettes)
    ctx = Context(args.mode, store, upstream, args.time_scale, args.strict)
    return MockServer((args.host, args.port), ctx)


def parse_args(argv=None):
    here = os.path.dirname(os.path.abspath(__file__))
    p = argparse.ArgumentParser(description="Record/replay mock of the Sarvam AI API.")
    p.add_argument("--mode", choices=("replay", "record", "hybrid"), default="replay")
    p.add_argument("--cassettes", default=os.path.join(here, "cassettes"))
    p.add_argument("--host", default="127.0.0.1", help="loopback only: 127.0.0.1 (default) or ::1")
    p.add_argument("--port", type=int, default=8787)
    p.add_argument("--key-file", help="file holding the Sarvam key (record and hybrid only)")
    p.add_argument("--time-scale", type=float, default=1.0,
                   help="1 replays recorded timing, 0.25 four times faster, 0 without delays")
    p.add_argument("--min-gap", type=float, default=1.5, help="seconds between real API requests")
    p.add_argument("--max-upstream", type=int, default=60, help="real API requests allowed per run")
    p.add_argument("--strict", action="store_true", help="no synthetic audio or model list on a replay miss")
    p.add_argument("--log-file", help="also append metadata log lines as JSON")
    p.add_argument("--report", help="write the final counts and missing cassettes as JSON")
    return p.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    server = build(args)
    ctx = server.ctx
    host, port = server.server_address[:2]
    log("listening", host=host, port=port, mode=ctx.mode, cassettes=ctx.store.count(), time_scale=ctx.time_scale)

    def stop(*_):
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    try:
        server.serve_forever(poll_interval=0.2)
    finally:
        server.server_close()
        snapshot = ctx.stats.snapshot()
        if ctx.upstream is not None:
            snapshot["upstream_used"] = ctx.upstream.used
        counts = snapshot["counts"]
        log("summary", **{k: counts[k] for k in sorted(counts)}, missing_total=len(snapshot["missing"]))
        if args.report:
            with open(args.report, "w", encoding="utf-8") as fh:
                json.dump(snapshot, fh, indent=1, ensure_ascii=False)
    return 1 if snapshot["missing"] and ctx.mode == "replay" else 0


if __name__ == "__main__":
    sys.exit(main())
