import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bench_gate

SAMPLE_LOG = "\n".join([
    "2026-12-30 01:54:09.100 [stt_stream] open ms=180",
    "2026-12-30 01:54:16.187 [mic_stats] bt=true scoWaitMs=0 audioMs=6394",
    "2026-12-30 01:54:17.200 [tts_stream] first_audio ms=500 rate=22050",
    "2026-12-30 01:54:18.100 [llm_res] ms=200 chars=10 raw=tap 1",
    "2026-12-30 01:55:00.100 [stt_stream] open ms=240",
    "2026-12-30 01:55:06.187 [mic_stats] bt=true scoWaitMs=1200 audioMs=0 reason=no_speech",
    "2026-12-30 01:55:07.200 [tts_stream] first_audio ms=900 rate=22050",
    "2026-12-30 01:55:08.100 [llm_res] ms=400 chars=10 raw=done Ok",
    "2026-12-30 01:55:09.000 [result] status=parse_error steps=2 path=agent",
    "2026-12-30 01:55:10.000 [tts_err] type=IOException",
])


class BenchGateTest(unittest.TestCase):
    def test_computes_percentiles_and_counts(self):
        report = bench_gate.summarize_log(SAMPLE_LOG)
        self.assertTrue(report["ok"])
        self.assertEqual(2, report["latencies"]["tts_first_audio_ms"]["count"])
        self.assertEqual(500, report["latencies"]["tts_first_audio_ms"]["p50"])
        self.assertEqual(900, report["latencies"]["tts_first_audio_ms"]["p95"])
        self.assertEqual(1, report["counts"]["sco_timeout"])
        self.assertEqual(1, report["counts"]["no_speech"])
        self.assertEqual(1, report["counts"]["parse_error"])
        self.assertEqual(1, report["counts"]["tts_err"])
        self.assertAlmostEqual(0.5, report["scoTimeoutRate"])

    def test_fails_when_thresholds_exceeded(self):
        report = bench_gate.summarize_log(SAMPLE_LOG, max_tts_p95=800, max_sco_timeout_rate=0.2)
        self.assertFalse(report["ok"])
        self.assertEqual(2, len(report["failures"]))

    def test_fails_on_max_steps(self):
        log = SAMPLE_LOG + "\n2026-12-30 01:55:11.000 [result] status=max_steps steps=12 path=agent"
        report = bench_gate.summarize_log(log)
        self.assertFalse(report["ok"])
        self.assertEqual(1, report["counts"]["max_steps"])
        self.assertIn("max_steps 1 > 0", report["failures"])

    def test_passes_clean_log(self):
        clean_log = "\n".join([
            "2026-12-30 01:54:09.100 [stt_stream] open ms=180",
            "2026-12-30 01:54:16.187 [mic_stats] bt=true scoWaitMs=0 audioMs=3200",
            "2026-12-30 01:54:17.200 [tts_stream] first_audio ms=500 rate=22050",
            "2026-12-30 01:54:18.100 [llm_res] ms=200 chars=10 raw=done ok",
            "2026-12-30 01:54:19.000 [result] status=ok steps=1 path=agent",
        ])
        report = bench_gate.summarize_log(clean_log, max_tts_p95=800, max_sco_timeout_rate=0.2)
        self.assertTrue(report["ok"])
        self.assertEqual(0, report["counts"]["max_steps"])
        self.assertEqual([], report["failures"])


if __name__ == "__main__":
    unittest.main()
