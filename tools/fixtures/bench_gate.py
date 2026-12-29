import argparse
import json
import math
import re
import sys

PATTERNS = {
    "stt_open_ms": re.compile(r"\[stt_stream\]\s+open\s+ms=(\d+)"),
    "sco_wait_ms": re.compile(r"\[mic_stats\].*?scoWaitMs=(\d+)"),
    "tts_first_audio_ms": re.compile(r"\[tts_stream\]\s+first_audio\s+ms=(\d+)"),
    "llm_ms": re.compile(r"\[llm_res\]\s+ms=(\d+)"),
}

COUNTERS = {
    "tts_err": re.compile(r"\[tts_err\]"),
    "parse_error": re.compile(r"status=parse_error\b"),
    "stuck": re.compile(r"status=stuck\b"),
    "max_steps": re.compile(r"status=max_steps\b"),
    "no_speech": re.compile(r"reason=no_speech\b"),
}


def percentile(values, pct):
    if not values:
        return None
    ordered = sorted(values)
    idx = max(0, min(len(ordered) - 1, math.ceil((pct / 100.0) * len(ordered)) - 1))
    return ordered[idx]


def summarize_log(text, max_tts_p95=None, max_sco_timeout_rate=None):
    series = {name: [] for name in PATTERNS}
    counts = {name: 0 for name in COUNTERS}
    sco_timeouts = 0
    for line in text.splitlines():
        for name, pattern in PATTERNS.items():
            match = pattern.search(line)
            if match:
                val = int(match.group(1))
                series[name].append(val)
                if name == "sco_wait_ms" and val >= 1200:
                    sco_timeouts += 1
        for name, pattern in COUNTERS.items():
            if pattern.search(line):
                counts[name] += 1

    latencies = {
        name: {
            "count": len(vals),
            "p50": percentile(vals, 50),
            "p95": percentile(vals, 95),
            "max": max(vals) if vals else None,
        }
        for name, vals in series.items()
    }
    sco_total = latencies["sco_wait_ms"]["count"]
    sco_timeout_rate = (sco_timeouts / sco_total) if sco_total else 0.0

    failures = []
    tts_p95 = latencies["tts_first_audio_ms"]["p95"]
    if max_tts_p95 is not None and tts_p95 is not None and tts_p95 > max_tts_p95:
        failures.append(f"tts_first_audio_ms p95 {tts_p95} > {max_tts_p95}")
    if max_sco_timeout_rate is not None and sco_timeout_rate > max_sco_timeout_rate:
        failures.append(f"sco_timeout_rate {sco_timeout_rate:.3f} > {max_sco_timeout_rate:.3f}")
    if counts["max_steps"] > 0:
        failures.append(f"max_steps {counts['max_steps']} > 0")

    return {
        "ok": len(failures) == 0,
        "latencies": latencies,
        "counts": {**counts, "sco_timeout": sco_timeouts},
        "scoTimeoutRate": round(sco_timeout_rate, 4),
        "failures": failures,
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description="Compute p50/p95 latency and flake metrics from maya_raw.log.")
    parser.add_argument("--input", required=True)
    parser.add_argument("--max-tts-p95", dest="max_tts_p95", type=int, default=None)
    parser.add_argument("--max-sco-timeout-rate", dest="max_sco_timeout_rate", type=float, default=None)
    args = parser.parse_args(argv)

    with open(args.input, encoding="utf-8", errors="replace") as handle:
        text = handle.read()
    report = summarize_log(
        text,
        max_tts_p95=args.max_tts_p95,
        max_sco_timeout_rate=args.max_sco_timeout_rate,
    )
    print(json.dumps(report, indent=2))
    return 0 if report["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
