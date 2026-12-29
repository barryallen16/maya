import json
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer

import server


class ProxyServerTest(unittest.TestCase):
    def setUp(self):
        self.forwarded = []

        def fake_forward(path, body, ctype):
            self.forwarded.append((path, json.loads(body.decode("utf-8")), ctype))
            return 200, json.dumps({"ok": True, "path": path}).encode("utf-8"), "application/json"

        self.limiter = server.RateLimiter(per_ip_per_hour=2, daily_max_calls=3)
        handler = server.make_handler(
            api_key="test-key",
            limiter=self.limiter,
            allowed_origins={"https://barryallen16.github.io"},
            forward_fn=fake_forward,
        )
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        self.port = self.httpd.server_address[1]
        self.thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.httpd.shutdown()
        self.httpd.server_close()

    def _req(self, path, payload=None, origin="https://barryallen16.github.io", ip=None):
        headers = {}
        if origin is not None:
            headers["Origin"] = origin
        if ip is not None:
            headers["X-Forwarded-For"] = ip
        data = None
        if payload is not None:
            data = json.dumps(payload).encode("utf-8")
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(
            f"http://127.0.0.1:{self.port}{path}",
            data=data,
            headers=headers,
            method="POST" if payload is not None else "GET",
        )
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                return resp.status, json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as err:
            return err.code, json.loads(err.read().decode("utf-8"))

    def test_health_and_cors_rejection(self):
        code, body = self._req("/health")
        self.assertEqual(code, 200)
        self.assertTrue(body["ok"])
        self.assertEqual(body["daily_remaining"], 3)

        bad_code, bad_body = self._req("/health", origin="https://evil.example")
        self.assertEqual(bad_code, 403)
        self.assertEqual(bad_body["error"], "origin_forbidden")

    def test_tts_validation_and_forced_model(self):
        too_long = "x" * 201
        code, _ = self._req("/api/tts", {"inputs": [too_long], "target_language_code": "en-IN"})
        self.assertEqual(code, 400)

        code, body = self._req("/api/tts", {"inputs": ["Hello Maya"], "target_language_code": "ta-IN", "model": "bad"})
        self.assertEqual(code, 200)
        self.assertEqual(body["path"], "/text-to-speech")
        self.assertEqual(self.forwarded[-1][1]["model"], "bulbul:v4-flash")
        self.assertEqual(self.forwarded[-1][1]["speaker"], "gokul_ta_narration")

    def test_per_ip_and_daily_rate_limits(self):
        self.assertEqual(self._req("/api/plan", {"prompt": "hi"}, ip="1.1.1.1")[0], 200)
        self.assertEqual(self._req("/api/plan", {"prompt": "hi"}, ip="1.1.1.1")[0], 200)
        code, body = self._req("/api/plan", {"prompt": "hi"}, ip="1.1.1.1")
        self.assertEqual(code, 429)
        self.assertEqual(body["error"], "ip_rate_limit")

        self.assertEqual(self._req("/api/plan", {"prompt": "hi"}, ip="2.2.2.2")[0], 200)
        code, body = self._req("/api/plan", {"prompt": "hi"}, ip="3.3.3.3")
        self.assertEqual(code, 429)
        self.assertEqual(body["error"], "daily_limit")


if __name__ == "__main__":
    unittest.main()
