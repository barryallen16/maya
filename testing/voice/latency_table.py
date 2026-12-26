"""Per-scenario latency table from runs/*.log (device-clock epoch seconds)."""
import glob, os, re, statistics, sys
sys.path.insert(0, os.path.dirname(__file__))
from run_voice import analyze

rows, finals, stops = [], [], []
for path in sorted(glob.glob(os.path.join(os.path.dirname(__file__), "..", "runs", "*.log"))):
    ev = []
    for line in open(path):
        m = re.match(r"(\d+\.\d+) \[(\w+)\] (.*)", line.rstrip("\n"))
        if m:
            ev.append((float(m.group(1)), m.group(2), m.group(3)))
    r = analyze(ev)
    last = [t for t in r["turns"] if t["speech_end"]]
    reply = None
    if last:
        se = last[-1]["speech_end"]
        firsts = [t for t, s, b in ev if t >= se and ((s == "tts_stream" and "first_audio" in b) or (s == "tts_req" and "cacheHit=true" in b))]
        reply = round((firsts[0] - se) * 1000) if firsts else None
    q = None
    if len(r["turns"]) > 1 and r["turns"][0]["speech_end"]:
        se0 = r["turns"][0]["speech_end"]
        firsts = [t for t, s, b in ev if t >= se0 and s == "tts_stream" and "first_audio" in b]
        q = round((firsts[0] - se0) * 1000) if firsts else None
    for t in r["turns"]:
        if t["final_after_end_ms"] is not None:
            finals.append(t["final_after_end_ms"])
        if t["mic_stop_after_end_ms"] is not None:
            stops.append(t["mic_stop_after_end_ms"])
    rows.append((os.path.basename(path)[:-4], r["status"], r["path"],
                 " / ".join(f"{t['final_after_end_ms']}" for t in r["turns"]),
                 " / ".join(f"{t['mic_stop_after_end_ms']}" for t in r["turns"]), q, r.get("action_after_last_speech_ms"), reply,
                 "interfered" if r["interfered"] else ""))
print("| scenario | status | path | end->final ms (per turn) | end->mic stop ms | end->question audio | last end->action | last end->reply audio | note |")
for row in rows:
    print("| " + " | ".join("" if v is None else str(v) for v in row) + " |")
if finals:
    print(f"\nend->final: n={len(finals)} median={statistics.median(finals)} min={min(finals)} max={max(finals)}")
    print(f"end->mic stop: n={len(stops)} median={statistics.median(stops)} min={min(stops)} max={max(stops)}")
