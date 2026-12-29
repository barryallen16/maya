import json
import os
import sys
import threading
import time
import urllib.error
import urllib.request
from collections import deque
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SARVAM_BASE = os.environ.get("SARVAM_BASE_URL", "https://api.sarvam.ai").rstrip("/")
MAX_BODY_BYTES = int(os.environ.get("MAX_BODY_BYTES", str(2 * 1024 * 1024)))
MAX_TEXT_CHARS = int(os.environ.get("MAX_TEXT_CHARS", "200"))
PER_IP_PER_HOUR = int(os.environ.get("PER_IP_PER_HOUR", "10"))
DAILY_MAX_CALLS = int(os.environ.get("DAILY_MAX_CALLS", "200"))
BIND_HOST = os.environ.get("BIND_HOST", "127.0.0.1")
BIND_PORT = int(os.environ.get("BIND_PORT", "8787"))
ALLOWED_ORIGINS = {
    o.strip()
    for o in os.environ.get(
        "ALLOWED_ORIGINS",
        "https://barryallen16.github.io,http://localhost:8080,http://127.0.0.1:8080",
    ).split(",")
    if o.strip()
}
ALLOWED_LANGS = {
    "en-IN", "ta-IN", "hi-IN", "te-IN", "kn-IN", "ml-IN",
    "bn-IN", "gu-IN", "mr-IN", "od-IN", "pa-IN",
}


class RateLimiter:
    def __init__(self, per_ip_per_hour: int, daily_max_calls: int):
        self.per_ip_per_hour = per_ip_per_hour
        self.daily_max_calls = daily_max_calls
        self._lock = threading.Lock()
        self._hits: dict[str, deque[float]] = {}
        self._day = self._today()
        self._daily_count = 0

    @staticmethod
    def _today() -> str:
        return datetime.now(timezone.utc).strftime("%Y-%m-%d")

    def allow(self, ip: str, now: float | None = None) -> tuple[bool, str]:
        ts = time.time() if now is None else now
        today = self._today()
        with self._lock:
            if today != self._day:
                self._day = today
                self._daily_count = 0
                self._hits.clear()
            if self._daily_count >= self.daily_max_calls:
                return False, "daily_limit"
            q = self._hits.setdefault(ip, deque())
            cutoff = ts - 3600.0
            while q and q[0] < cutoff:
                q.popleft()
            if len(q) >= self.per_ip_per_hour:
                return False, "ip_rate_limit"
            q.append(ts)
            self._daily_count += 1
            return True, ""

    def daily_remaining(self) -> int:
        with self._lock:
            if self._today() != self._day:
                return self.daily_max_calls
            return max(0, self.daily_max_calls - self._daily_count)


def validate_tts_payload(raw: dict) -> tuple[dict | None, str]:
    inputs = raw.get("inputs")
    if not isinstance(inputs, list) or len(inputs) != 1 or not isinstance(inputs[0], str):
        return None, "inputs must be a single string"
    text = inputs[0].strip()
    if not text or len(text) > MAX_TEXT_CHARS:
        return None, f"text length must be 1..{MAX_TEXT_CHARS}"
    lang = str(raw.get("target_language_code", "en-IN")).strip()
    if lang not in ALLOWED_LANGS:
        lang = "en-IN"
    return {
        "inputs": [text],
        "target_language_code": lang,
        "speaker": "gokul_ta_narration",
        "model": "bulbul:v4-flash",
        "speech_sample_rate": 16000,
    }, ""


def validate_plan_payload(raw: dict) -> tuple[dict | None, str]:
    prompt = raw.get("prompt")
    if not isinstance(prompt, str):
        return None, "prompt must be a string"
    text = prompt.strip()
    if not text or len(text) > MAX_TEXT_CHARS:
        return None, f"prompt length must be 1..{MAX_TEXT_CHARS}"
    return {
        "model": "sarvam-105b-conversations",
        "messages": [
            {
                "role": "system",
                "content": (
                    "Return JSON only: {\"say\":\"short reply\",\"steps\":[{\"tool\":\"...\"}]}. "
                    "Never send money or book payments."
                ),
            },
            {"role": "user", "content": text},
        ],
        "temperature": 0.0,
        "max_tokens": 180,
    }, ""


def make_handler(api_key: str, limiter: RateLimiter, allowed_origins: set[str], forward_fn=None):
    class ProxyHandler(BaseHTTPRequestHandler):
        def log_message(self, format, *args):
            return

        def _client_ip(self) -> str:
            forwarded = self.headers.get("X-Forwarded-For", "").split(",")[0].strip()
            return forwarded or (self.client_address[0] if self.client_address else "unknown")

        def _cors_headers(self) -> tuple[bool, dict[str, str]]:
            origin = self.headers.get("Origin", "").strip()
            if not origin:
                return True, {}
            if origin not in allowed_origins:
                return False, {}
            return True, {
                "Access-Control-Allow-Origin": origin,
                "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
                "Access-Control-Allow-Headers": "Content-Type",
                "Vary": "Origin",
            }

        def _send_json(self, code: int, payload: dict, extra_headers: dict[str, str] | None = None):
            body = json.dumps(payload).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            for k, v in (extra_headers or {}).items():
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(body)

        def _forward(self, path: str, body: bytes, content_type: str) -> tuple[int, bytes, str]:
            if forward_fn is not None:
                return forward_fn(path, body, content_type)
            req = urllib.request.Request(
                f"{SARVAM_BASE}{path}",
                data=body,
                headers={
                    "Content-Type": content_type,
                    "api-subscription-key": api_key,
                },
                method="POST",
            )
            try:
                with urllib.request.urlopen(req, timeout=25) as resp:
                    return resp.status, resp.read(), resp.headers.get("Content-Type", "application/json")
            except urllib.error.HTTPError as err:
                return err.code, json.dumps({"error": f"upstream_{err.code}"}).encode("utf-8"), "application/json"
            except Exception:
                return 502, json.dumps({"error": "upstream_error"}).encode("utf-8"), "application/json"

        def do_OPTIONS(self):
            ok, cors = self._cors_headers()
            if not ok:
                self._send_json(403, {"error": "origin_forbidden"})
                return
            self.send_response(204)
            for k, v in cors.items():
                self.send_header(k, v)
            self.end_headers()

        def do_GET(self):
            ok, cors = self._cors_headers()
            if not ok:
                self._send_json(403, {"error": "origin_forbidden"})
                return
            if self.path == "/health":
                self._send_json(200, {"ok": True, "daily_remaining": limiter.daily_remaining()}, cors)
                return
            self._send_json(404, {"error": "not_found"}, cors)

        def do_POST(self):
            ok, cors = self._cors_headers()
            if not ok:
                self._send_json(403, {"error": "origin_forbidden"})
                return
            if self.path not in ("/api/tts", "/api/plan", "/api/stt"):
                self._send_json(404, {"error": "not_found"}, cors)
                return
            length_raw = self.headers.get("Content-Length", "0")
            try:
                length = int(length_raw)
            except ValueError:
                self._send_json(400, {"error": "invalid_content_length"}, cors)
                return
            if length <= 0 or length > MAX_BODY_BYTES:
                self._send_json(400, {"error": "body_size_out_of_range"}, cors)
                return
            raw_body = self.rfile.read(length)
            allowed, reason = limiter.allow(self._client_ip())
            if not allowed:
                self._send_json(429, {"error": reason}, cors)
                return
            if self.path == "/api/stt":
                ctype = self.headers.get("Content-Type", "application/octet-stream")
                status, data, resp_ctype = self._forward("/speech-to-text", raw_body, ctype)
            else:
                try:
                    parsed = json.loads(raw_body.decode("utf-8"))
                except Exception:
                    self._send_json(400, {"error": "invalid_json"}, cors)
                    return
                if self.path == "/api/tts":
                    checked, err = validate_tts_payload(parsed)
                    upstream = "/text-to-speech"
                else:
                    checked, err = validate_plan_payload(parsed)
                    upstream = "/v1/chat/completions"
                if checked is None:
                    self._send_json(400, {"error": err}, cors)
                    return
                status, data, resp_ctype = self._forward(
                    upstream,
                    json.dumps(checked).encode("utf-8"),
                    "application/json",
                )
            self.send_response(status)
            self.send_header("Content-Type", resp_ctype)
            self.send_header("Content-Length", str(len(data)))
            for k, v in cors.items():
                self.send_header(k, v)
            self.end_headers()
            self.wfile.write(data)

    return ProxyHandler


def main():
    api_key = os.environ.get("SARVAM_API_KEY", "").strip()
    if not api_key and "--dry-run" not in sys.argv:
        sys.stderr.write("SARVAM_API_KEY is required\n")
        sys.exit(1)
    limiter = RateLimiter(PER_IP_PER_HOUR, DAILY_MAX_CALLS)
    server = ThreadingHTTPServer((BIND_HOST, BIND_PORT), make_handler(api_key, limiter, ALLOWED_ORIGINS))
    server.serve_forever()


if __name__ == "__main__":
    main()
