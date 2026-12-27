"""Offline tests for sarvam_mock.py, against a local fake of the API. Run:
    python3 -I testing/sarvam-mock/test_sarvam_mock.py
"""

import base64
import hashlib
import http.client
import importlib.util
import json
import os
import shutil
import socket
import tempfile
import threading
import time
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("sarvam_mock", os.path.join(HERE, "sarvam_mock.py"))
mock = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(mock)

REAL_KEY = "real-key-for-tests-0123456789"
SYSTEM = "You are Maya's planner. (test)"


def planner_body(command, foreground="com.google.android.apps.nexuslauncher", apps="- YouTube: com.google.android.youtube",
                 system=SYSTEM, temperature=0.0):
    user = ("Command (as spoken): %s\nForeground app: %s\n\nContacts that may be meant:\n1. Vikram\n\n"
            "Installed apps:\n%s" % (command, foreground, apps))
    return json.dumps({"model": "sarvam-105b-conversations", "temperature": temperature, "max_tokens": 350,
                       "reasoning_effort": "none", "response_format": {"type": "json_object"},
                       "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}).encode()


class FakeApi(BaseHTTPRequestHandler):
    """Stands in for api.sarvam.ai: checks the key and answers like the real endpoints."""
    protocol_version = "HTTP/1.1"
    seen_keys = []

    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.path.startswith(mock.WS_PATH):
            return self._realtime()
        body = b'{"object":"list","data":[{"id":"sarvam-m"}]}'
        self._reply(200, body)

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        self.rfile.read(length)
        FakeApi.seen_keys.append(self.headers.get("api-subscription-key"))
        if self.headers.get("api-subscription-key") != REAL_KEY:
            return self._reply(403, b'{"error":"bad key"}')
        if self.path == "/text-to-speech/stream":
            self.send_response(200)
            self.send_header("Content-Type", "audio/wav")
            self.send_header("Transfer-Encoding", "chunked")
            self.end_headers()
            for i in range(3):
                time.sleep(0.15)
                data = bytes([i + 1]) * 1000
                self.wfile.write(b"%x\r\n%s\r\n" % (len(data), data))
            self.wfile.write(b"0\r\n\r\n")
            return
        reply = {"choices": [{"finish_reason": "stop", "message": {"content": '{"say":"","steps":[]}'}}],
                 "usage": {"completion_tokens": 9}}
        self._reply(200, json.dumps(reply).encode())

    def _reply(self, status, body):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _realtime(self):
        if self.headers.get("API-SUBSCRIPTION-KEY") != REAL_KEY:
            return self._reply(403, b"{}")
        key = self.headers["Sec-WebSocket-Key"]
        accept = base64.b64encode(hashlib.sha1((key + mock.WS_GUID).encode()).digest()).decode()
        self.send_response(101)
        self.send_header("Upgrade", "websocket")
        self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", accept)
        self.end_headers()
        ws = mock.WebSocket(self.rfile, self.wfile, mask=False)
        received, started = 0, False
        while True:
            op, payload = ws.recv()
            if op == mock.OP_BINARY:
                received += len(payload)
                if received >= 6400 and not started:
                    started = True
                    ws.send_text('{"event":"vad.speech_start"}')
            elif op == mock.OP_TEXT and json.loads(payload).get("event") == "end":
                ws.send_text('{"event":"transcript.final","text":"vikram-kku message pannu","language":"ta-IN"}')
            elif op == mock.OP_CLOSE:
                ws.close(1000)
                return
        self.close_connection = True


def serve(server):
    threading.Thread(target=server.serve_forever, kwargs={"poll_interval": 0.05}, daemon=True).start()
    return server


class MockTestCase(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp(prefix="sarvam-mock-test-")
        self.api = serve(ThreadingHTTPServer(("127.0.0.1", 0), FakeApi))
        self.servers = []

    def tearDown(self):
        for server in self.servers + [self.api]:
            server.shutdown()
            server.server_close()
        shutil.rmtree(self.dir, ignore_errors=True)

    def start(self, mode, time_scale=0.0, strict=False, min_gap=0.0, budget=50):
        upstream = None
        if mode != "replay":
            upstream = mock.Upstream(REAL_KEY, min_gap, budget, host="127.0.0.1", port=self.api.server_address[1], tls=False)
        ctx = mock.Context(mode, mock.Store(self.dir), upstream, time_scale, strict)
        server = serve(mock.MockServer(("127.0.0.1", 0), ctx))
        self.servers.append(server)
        return server

    def request(self, server, method, path, body=b"", headers=None):
        conn = http.client.HTTPConnection("127.0.0.1", server.server_address[1], timeout=10)
        hdrs = {"Content-Type": "application/json", "api-subscription-key": "sarvam-mock"}
        hdrs.update(headers or {})
        conn.request(method, path, body=body or None, headers=hdrs)
        resp = conn.getresponse()
        data = resp.read()
        conn.close()
        return resp.status, dict((k.lower(), v) for k, v in resp.getheaders()), data

    def cassette_bytes(self):
        out = b""
        for root, _, files in os.walk(self.dir):
            for name in files:
                with open(os.path.join(root, name), "rb") as fh:
                    out += fh.read()
        return out


class NormalisationTest(unittest.TestCase):
    def test_android_and_python_json_spell_the_same_request_alike(self):
        a = mock.describe("POST", "/v2/chat/completions", [], "application/json", planner_body("x", temperature=0.0))
        android = json.loads(planner_body("x"))
        android["temperature"] = 0  # Android's org.json writes 0.0 as 0, with its own key order
        b = mock.describe("POST", "/v2/chat/completions", [], "application/json; charset=utf-8",
                          json.dumps(dict(reversed(list(android.items())))).encode())
        self.assertEqual(a.key, b.key)

    def test_env_key_ignores_device_parts_and_exact_key_does_not(self):
        a = mock.describe("POST", "/v2/chat/completions", [], "application/json", planner_body("call amma"))
        b = mock.describe("POST", "/v2/chat/completions", [], "application/json",
                          planner_body("call amma", foreground="com.android.chrome", apps="- Chrome: com.android.chrome\n- Maps: x"))
        c = mock.describe("POST", "/v2/chat/completions", [], "application/json", planner_body("call appa"))
        self.assertNotEqual(a.key, b.key)
        self.assertEqual(a.env_key, b.env_key)
        self.assertNotEqual(a.env_key, c.env_key)

    def test_multipart_key_ignores_boundary_and_env_key_ignores_keyterms(self):
        def body(boundary, keyterms):
            parts = [("file", b"RIFFaudio", 'filename="command.wav"'), ("model", b"saaras:v4", None), ("mode", b"codemix", None)]
            if keyterms:
                parts.append(("keyterms", keyterms.encode(), None))
            out = b""
            for name, data, extra in parts:
                out += b"--%s\r\nContent-Disposition: form-data; name=\"%s\"%s\r\n\r\n%s\r\n" % (
                    boundary.encode(), name.encode(), (b"; " + extra.encode()) if extra else b"", data)
            return out + b"--%s--\r\n" % boundary.encode()
        a = mock.describe("POST", "/speech-to-text", [], "multipart/form-data; boundary=aaa", body("aaa", '["Amma"]'))
        b = mock.describe("POST", "/speech-to-text", [], "multipart/form-data; boundary=bbb", body("bbb", '["Amma"]'))
        c = mock.describe("POST", "/speech-to-text", [], "multipart/form-data; boundary=ccc", body("ccc", '["Vikram"]'))
        self.assertEqual(a.key, b.key)
        self.assertNotEqual(a.key, c.key)
        self.assertEqual(a.env_key, c.env_key)


class RecordReplayTest(MockTestCase):
    def test_record_then_replay_without_network_and_without_the_key(self):
        recorder = self.start("record")
        status, headers, data = self.request(recorder, "POST", "/v2/chat/completions", planner_body("call amma"),
                                             {"X-Mock-Label": "plan call amma"})
        self.assertEqual((200, "recorded"), (status, headers["x-mock"]))
        self.assertIn(REAL_KEY, FakeApi.seen_keys)
        self.assertNotIn(REAL_KEY.encode(), self.cassette_bytes())
        self.assertNotIn(b"sarvam-mock\"", self.cassette_bytes().replace(b'"sarvam-mock-', b""))
        self.api.shutdown()
        replayer = self.start("replay")
        status, headers, replayed = self.request(replayer, "POST", "/v2/chat/completions", planner_body("call amma"))
        self.assertEqual((200, "replay-exact"), (status, headers["x-mock"]))
        self.assertEqual(json.loads(data), json.loads(replayed))
        status, headers, _ = self.request(replayer, "POST", "/v2/chat/completions",
                                          planner_body("call amma", foreground="com.android.chrome"))
        self.assertEqual((200, "replay-env"), (status, headers["x-mock"]))

    def test_changed_prompt_is_a_missing_cassette_marked_stale(self):
        self.request(self.start("record"), "POST", "/v2/chat/completions", planner_body("call amma"))
        replayer = self.start("replay")
        status, headers, data = self.request(replayer, "POST", "/v2/chat/completions",
                                             planner_body("call amma", system=SYSTEM + " New rule."))
        self.assertEqual((404, "missing"), (status, headers["x-mock"]))
        error = json.loads(data)["error"]
        self.assertEqual("mock_missing_cassette", error["code"])
        self.assertIn("stale", error["message"])
        missing = replayer.ctx.stats.snapshot()["missing"]
        self.assertEqual(1, len(missing))
        self.assertTrue(missing[0]["stale"])
        self.assertIn("messages.system", missing[0]["differs"])

    def test_hybrid_records_only_what_is_missing(self):
        hybrid = self.start("hybrid")
        self.request(hybrid, "POST", "/v2/chat/completions", planner_body("call amma"))
        self.request(hybrid, "POST", "/v2/chat/completions", planner_body("call amma"))
        counts = hybrid.ctx.stats.snapshot()["counts"]
        self.assertEqual({"recorded": 1, "hit_exact": 1}, counts)
        self.assertEqual(1, hybrid.ctx.upstream.used)

    def test_streamed_speech_replays_with_scaled_timing(self):
        body = json.dumps({"text": "sari", "language_code": "ta-IN", "model": "bulbul:v4-flash"}).encode()
        _, headers, recorded = self.request(self.start("record"), "POST", "/text-to-speech/stream", body)
        self.assertEqual(3000, len(recorded))
        real_time = self.start("replay", time_scale=1.0)
        t0 = time.monotonic()
        _, headers, replayed = self.request(real_time, "POST", "/text-to-speech/stream", body)
        elapsed = time.monotonic() - t0
        self.assertEqual(recorded, replayed)
        self.assertEqual("replay-exact", headers["x-mock"])
        self.assertGreater(elapsed, 0.35)
        fast = self.start("replay", time_scale=0.0)
        t0 = time.monotonic()
        self.request(fast, "POST", "/text-to-speech/stream", body)
        self.assertLess(time.monotonic() - t0, 0.3)

    def test_replay_answers_speech_without_a_cassette_with_silence_unless_strict(self):
        body = json.dumps({"text": "vanakkam", "target_language_code": "ta-IN", "speech_sample_rate": 24000}).encode()
        status, headers, data = self.request(self.start("replay"), "POST", "/text-to-speech", body)
        self.assertEqual((200, "synthetic"), (status, headers["x-mock"]))
        wav = base64.b64decode(json.loads(data)["audios"][0])
        self.assertTrue(wav.startswith(b"RIFF") and len(wav) > 44)
        status, _, _ = self.request(self.start("replay", strict=True), "POST", "/text-to-speech", body)
        self.assertEqual(404, status)

    def test_pacing_and_budget(self):
        server = self.start("record", min_gap=0.3, budget=2)
        t0 = time.monotonic()
        self.request(server, "POST", "/v2/chat/completions", planner_body("a"))
        self.request(server, "POST", "/v2/chat/completions", planner_body("b"))
        self.assertGreaterEqual(time.monotonic() - t0, 0.3)
        status, _, data = self.request(server, "POST", "/v2/chat/completions", planner_body("c"))
        self.assertEqual(503, status)
        self.assertEqual("mock_budget_exhausted", json.loads(data)["error"]["code"])

    def test_unknown_endpoints_are_not_proxied(self):
        status, _, data = self.request(self.start("record"), "POST", "/v1/anything", b"{}")
        self.assertEqual(404, status)
        self.assertEqual("mock_unknown_endpoint", json.loads(data)["error"]["code"])

    def test_refuses_to_bind_beyond_loopback(self):
        for host in ("0.0.0.0", "::", "192.168.1.10"):
            args = mock.parse_args(["--host", host, "--cassettes", self.dir])
            with self.assertRaises(SystemExit):
                mock.build(args)


class RealtimeTest(MockTestCase):
    QUERY = ("/speech-to-text-realtime/ws?model=saaras:v4&stream_type=fast&encoding=linear16&sample_rate=16000"
             "&language_code=auto&mode=codemix")

    def session(self, server, audio, path=None, end=True):
        sock = socket.create_connection(("127.0.0.1", server.server_address[1]), timeout=10)
        nonce = base64.b64encode(os.urandom(16)).decode()
        sock.sendall(("GET %s HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                      "Sec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\nAPI-SUBSCRIPTION-KEY: sarvam-mock\r\n\r\n"
                      % (path or self.QUERY, nonce)).encode())
        rfile = sock.makefile("rb")
        self.assertIn(b"101", rfile.readline())
        while rfile.readline() not in (b"\r\n", b""):
            pass
        ws = mock.WebSocket(rfile, mock._SocketWriter(sock), mask=True)
        events = []

        def read():
            try:
                while True:
                    op, payload = ws.recv()
                    if op == mock.OP_CLOSE:
                        return
                    events.append(json.loads(payload))
            except (mock.WsClosed, OSError):
                pass

        reader = threading.Thread(target=read, daemon=True)
        reader.start()
        try:
            for i in range(0, len(audio), 3200):
                ws.send(mock.OP_BINARY, audio[i:i + 3200])
                time.sleep(0.01)
            if end:
                ws.send_text('{"event":"end"}')
        except OSError:
            pass  # the mock may close first (missing cassette)
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline and not any(e.get("event") in ("transcript.final", "error") for e in events):
            time.sleep(0.02)
        try:
            ws.close(1000)
        except OSError:
            pass
        reader.join(timeout=3)
        sock.close()
        return [e.get("event") for e in events], events

    def wait_recorded(self, server, count=1, timeout=5.0):
        """The recorder saves a realtime session after the socket closes, which can be just after
        the client has its final transcript; replaying before then would miss the cassette."""
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if server.ctx.stats.snapshot()["counts"].get("recorded", 0) >= count:
                return
            time.sleep(0.02)
        self.fail("the recorder did not save the session")

    def test_record_then_replay_a_realtime_session(self):
        audio = b"\x00" * 3200 + bytes(range(256)) * 125  # leading digital silence, then 32000 bytes of "speech"
        recorder = self.start("record")
        names, events = self.session(recorder, audio)
        self.assertEqual(["vad.speech_start", "transcript.final"], names)
        self.wait_recorded(recorder)
        self.assertNotIn(REAL_KEY.encode(), self.cassette_bytes())
        replayer = self.start("replay")
        names, events = self.session(replayer, b"\x00" * 6400 + bytes(range(256)) * 125,
                                     path=self.QUERY + "&keyterms=%5B%22Amma%22%5D")
        self.assertEqual(["vad.speech_start", "transcript.final"], names)
        self.assertEqual("vikram-kku message pannu", events[-1]["text"])
        self.assertEqual({"hit_env": 1}, replayer.ctx.stats.snapshot()["counts"])

    def test_unknown_audio_gets_a_fatal_error_event(self):
        names, events = self.session(self.start("replay"), bytes(range(1, 200)) * 200)
        self.assertEqual(["error"], names)
        self.assertEqual("mock_missing_cassette", events[0]["code"])
        self.assertTrue(events[0]["is_fatal"])


if __name__ == "__main__":
    unittest.main(verbosity=1)
