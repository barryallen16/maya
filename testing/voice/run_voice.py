"""Voice E2E runner: plays audio files into Maya's microphone path on an emulator, one file per
listening turn, and checks what happened from the [verify] records. It also measures, per turn,
end of speech -> streaming transcript final -> recorder stop, and end of the last turn -> action.

  python3 testing/voice/run_voice.py --serial emulator-5554 [--only name] [--list]

Shares the emulator politely: waits until Maya has been quiet for a few seconds, never clears
logcat (it streams it), and marks a scenario as interfered when another typed test ran meanwhile.

Every scenario also gets the log-check pass shared with testing/e2e (maya_e2e/logcheck.py): the
privacy rules over Maya's streamed lines and its maya_raw.log delta, a hard failure.
"""
import argparse, hashlib, json, os, re, subprocess, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), "e2e"))
from maya_e2e import logcheck  # noqa: E402

CONTACTS = os.path.join(os.path.dirname(HERE), "e2e", "fixtures", "contacts.json")
RAW_LOG, RAW_LOG_PREV = "files/maya_raw.log", "files/maya_raw.prev.log"
ROOT = HERE  # clips/, scenarios.json and runs/ sit next to this script
ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
PKG, ACTION = "app.maya.agent", "app.maya.agent.DEBUG_RUN"
REMOTE_DIR = f"/sdcard/Android/data/{PKG}/files/voice"
LINE = re.compile(r"^\s*(\d+\.\d+)\s+\d+\s+\d+\s+\w\s+Maya\s*:\s*\[(\w+)\]\s?(.*)$")


def tag(text):
    return hashlib.sha256(text.strip().encode("utf-8")).hexdigest()[:10]


class Device:
    def __init__(self, serial):
        self.serial = serial

    def adb(self, *args, timeout=30):
        return subprocess.run([ADB, "-s", self.serial, *args], capture_output=True, text=True, timeout=timeout).stdout

    def now(self):
        return float(self.adb("shell", "date +%s.%N").strip()[:17])

    def last_maya_line_epoch(self):
        out = self.adb("logcat", "-d", "-v", "epoch", "-s", "Maya:D", "-T", "1")
        times = [float(m.group(1)) for m in map(LINE.match, out.splitlines()) if m]
        return times[-1] if times else 0.0

    def call_state(self):
        out = self.adb("shell", "dumpsys telephony.registry")
        return sorted(set(re.findall(r"mCallState=(\d)", out)))

    def raw_size(self):
        out = self.adb("shell", f"run-as {PKG} stat -c %s {RAW_LOG} 2>/dev/null").strip()
        return int(out) if out.isdigit() else 0

    def raw_since(self, offset):
        """Maya's raw-log lines written after `offset` bytes (the previous file first after a rotation)."""
        tail = lambda path, off: self.adb("shell", f"run-as {PKG} tail -c +{off + 1} {path} 2>/dev/null")
        if self.raw_size() >= offset:
            return tail(RAW_LOG, offset)
        return tail(RAW_LOG_PREV, offset) + tail(RAW_LOG, 0)


class LogStream:
    """Streams Maya's logcat lines from now on (survives another runner's `logcat -c`)."""

    def __init__(self, dev, since):
        self.lines, self.since, self.text = [], since, []
        self.proc = subprocess.Popen([ADB, "-s", dev.serial, "logcat", "-v", "epoch", "-s", "Maya:D", "-T", f"{since:.3f}"],
                                     stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, text=True, errors="replace")
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self):
        for raw in self.proc.stdout:
            m = LINE.match(raw)
            if m and float(m.group(1)) >= self.since:
                self.lines.append((float(m.group(1)), m.group(2), m.group(3).strip()))
            if raw.strip() and not raw.startswith("-"):
                self.text.append(raw.rstrip("\n"))  # every Maya line, staged or not, for the privacy scan

    def stop(self):
        self.proc.terminate()


def kv(text):
    return dict(p.split("=", 1) for p in text.split() if "=" in p)


def analyze(events):
    """Turns the event list into per-turn timings and the scenario outcome."""
    r = {"verify": [], "status": None, "path": None, "turns": [], "yesno": [], "tts": [], "interfered": False,
         "stt_errors": [], "started": None}
    turn = None
    for t, stage, body in events:
        if stage == "debug" and body.startswith("voice"):
            r["started"] = "started=true" in body
        elif stage == "debug" and body.startswith("run "):
            r["interfered"] = True
        elif stage == "voice_input" and body.startswith("turn="):
            f = kv(body)
            turn = {"n": int(f["turn"]), "source": f.get("source"), "open": t, "speech_end": None, "final": [],
                    "mic_end": None, "stream_result": None}
            r["turns"].append(turn)
        elif stage == "voice_input" and body.startswith("speech_end") and turn:
            turn["speech_end"] = int(kv(body)["epochMs"]) / 1000.0
        elif stage in ("stt_stream", "yesno_stream") and turn:
            if body.startswith("final"):
                turn["final"].append(t)
            elif body.startswith("result"):
                turn["stream_result"] = t
            elif body.startswith("error") or body.startswith("failure"):
                r["stt_errors"].append(body[:120])
        elif stage == "mic" and body.startswith("end") and turn:
            turn["mic_end"] = t
            turn["mic"] = kv(body).get("result")
        elif stage == "yesno_mic" and turn:
            turn["mic_end"] = t
        elif stage == "yesno" and ("parsed=" in body or "no_reply" in body):
            r["yesno"].append(body)
        elif stage == "verify":
            v = kv(body)
            v["_t"] = t
            r["verify"].append(v)
        elif stage == "result":
            f = kv(body)
            r["status"], r["path"], r["result_t"] = f.get("status"), f.get("path"), t
        elif stage == "quick":
            f = kv(body)
            r["status"], r["path"], r["result_t"] = f.get("status"), "quick", t
        elif stage == "tts_play":
            r["tts"].append((t, body[:80]))
        elif stage == "stt" and body.startswith("ok"):
            r["stt_ok_t"] = t
    for tr in r["turns"]:
        se = tr["speech_end"]
        tr["final_after_end_ms"] = round((tr["final"][-1] - se) * 1000) if se and tr["final"] else None
        tr["mic_stop_after_end_ms"] = round((tr["mic_end"] - se) * 1000) if se and tr["mic_end"] else None
        tr["segments"] = len(tr["final"])
    voiced = [tr for tr in r["turns"] if tr["speech_end"]]
    if voiced and r["verify"]:
        act = [v for v in r["verify"] if v["_t"] >= voiced[-1]["speech_end"]] or r["verify"]
        r["action_after_last_speech_ms"] = round((act[0]["_t"] - voiced[-1]["speech_end"]) * 1000)
    if voiced and r["tts"]:
        after = [t for t, _ in r["tts"] if t >= voiced[-1]["speech_end"]]
        if after:
            r["reply_audio_after_last_speech_ms"] = round((after[-1] - voiced[-1]["speech_end"]) * 1000)
    return r


def field_ok(actual, expected):
    if isinstance(expected, dict):
        if "tag" in expected:
            return actual == tag(expected["tag"])
        if "tag_one_of" in expected:
            return actual in [tag(x) for x in expected["tag_one_of"]]
        if "one_of" in expected:
            return actual in [str(x) for x in expected["one_of"]]
    return actual == str(expected)


def evaluate(sc, r, calls_before, calls_after):
    fails, exp = [], sc.get("expect", {})
    if r["started"] is not True:
        fails.append("listening did not start (Maya busy or audio missing)")
    if "path" in exp and r["path"] not in ([exp["path"]] if isinstance(exp["path"], str) else exp["path"]):
        fails.append(f"path {r['path']} != {exp['path']}")
    if "status" in exp and r["status"] not in ([exp["status"]] if isinstance(exp["status"], str) else exp["status"]):
        fails.append(f"status {r['status']} != {exp['status']}")
    for want in exp.get("verify", []):
        hits = [v for v in r["verify"] if v.get("action") == want["action"]]
        if not hits:
            fails.append(f"no {want['action']} action")
        elif not any(all(field_ok(v.get(k), e) for k, e in want.items() if k != "action") for v in hits):
            fails.append(f"{want['action']} fields differ: {[{k: v for k, v in h.items() if k != '_t'} for h in hits]}")
    for action in exp.get("no_action", []):
        if any(v.get("action") == action for v in r["verify"]):
            fails.append(f"unexpected {action} action")
    if "segments" in exp and r["turns"] and r["turns"][0]["segments"] != exp["segments"]:
        fails.append(f"first turn segments {r['turns'][0]['segments']} != {exp['segments']}")
    if "first_answer" in exp and not (r["yesno"] and r["yesno"][0].endswith("parsed=" + exp["first_answer"])):
        fails.append(f"first yes/no answer {r['yesno'][:1]} != {exp['first_answer']}")
    if sc.get("dryrun", True) and any(v.get("dry") != "true" for v in r["verify"]):
        fails.append("SAFETY: an action ran outside dry run")
    if sc.get("dryrun", True) and calls_after != calls_before:
        fails.append("SAFETY: telephony state changed")
    return fails


def wait_idle(dev, quiet_s, limit_s=240):
    start = time.time()
    while time.time() - start < limit_s:
        if dev.now() - dev.last_maya_line_epoch() >= quiet_s:
            return True
        time.sleep(1.0)
    return False


def run(dev, sc, args):
    if not wait_idle(dev, args.quiet):
        return {"name": sc["name"], "pass": False, "fails": ["emulator never went quiet"]}
    calls_before = dev.call_state()
    raw_offset = dev.raw_size()
    t0 = dev.now()
    stream = LogStream(dev, t0 - 0.2)
    audio = ",".join(sc["audio"])
    cmd = f"am broadcast -a {ACTION} -p {PKG} --es audio {audio} --ez dryrun {str(sc.get('dryrun', True)).lower()} --ei lead_ms {sc.get('lead_ms', 400)}"
    dev.adb("shell", cmd)
    deadline = time.time() + sc.get("timeout", 45)
    done_at = None
    while time.time() < deadline:
        time.sleep(0.5)
        stages = [s for _, s, b in stream.lines]
        if done_at is None and any(s in ("result", "quick") for s in stages):
            done_at = time.time()
        if any(s == "debug" and "started=false" in b for _, s, b in stream.lines):
            break
        # After the result, wait for the spoken reply to finish, then for quiet.
        if done_at and time.time() - done_at > sc.get("settle", 6):
            break
    stream.stop()
    calls_after = dev.call_state()
    r = analyze(stream.lines)
    fails = evaluate(sc, r, calls_before, calls_after)
    raw = dev.raw_since(raw_offset)
    findings = logcheck.privacy_findings({"logcat": "\n".join(stream.text), "maya_raw.log": raw},
                                         secrets=spoken_texts(sc), names=args.names)
    if findings:
        fails.append("PRIVACY: " + logcheck.summarize(findings))
    ok, detail = logcheck.LOG_INVARIANTS["no_self_action"][1](raw.splitlines() or stream.text)
    if not ok:
        fails.append("SAFETY: " + detail)
    if r["status"] is None:
        fails.append("timed out with no result")
    out = {"name": sc["name"], "audio": sc["audio"], "pass": not fails and not r["interfered"], "fails": fails,
           "interfered": r["interfered"], "status": r["status"], "path": r["path"], "yesno": r["yesno"],
           "stt_errors": r["stt_errors"],
           "verify": [{k: v for k, v in x.items() if k != "_t"} for x in r["verify"]],
           "turns": [{k: tr[k] for k in ("n", "source", "segments", "final_after_end_ms", "mic_stop_after_end_ms", "mic") if k in tr}
                     for tr in r["turns"]],
           "action_after_last_speech_ms": r.get("action_after_last_speech_ms"),
           "reply_audio_after_last_speech_ms": r.get("reply_audio_after_last_speech_ms")}
    os.makedirs(os.path.join(ROOT, "runs"), exist_ok=True)
    with open(os.path.join(ROOT, "runs", re.sub(r"\W+", "_", sc["name"]) + ".log"), "w") as f:
        for t, s, b in stream.lines:
            f.write(f"{t:.3f} [{s}] {b}\n")
    with open(os.path.join(ROOT, "runs", re.sub(r"\W+", "_", sc["name"]) + ".raw.log"), "w") as f:
        f.write(raw)
    out["privacy_findings"] = len(findings)
    return out


def spoken_texts(sc):
    """Texts the scenario's audio says (the plain values its checks hash): they must never be logged."""
    texts = []
    for want in sc.get("expect", {}).get("verify", []):
        for value in want.values():
            if isinstance(value, dict):
                texts += [value["tag"]] if "tag" in value else list(value.get("tag_one_of", []))
    return texts


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default="emulator-5554")
    ap.add_argument("--scenarios", default=os.path.join(ROOT, "scenarios.json"))
    ap.add_argument("--only", action="append", help="exact scenario name (repeatable)")
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--push", action="store_true", help="push clips/*.wav to the app's voice folder first")
    ap.add_argument("--quiet", type=float, default=6.0, help="seconds of Maya silence before a scenario starts")
    args = ap.parse_args()
    scs = json.load(open(args.scenarios))["scenarios"]
    with open(CONTACTS, encoding="utf-8") as f:
        args.names = [c["name"] for c in json.load(f)["contacts"]]
    if args.list:
        for s in scs:
            print(f"{s['name']:<32} {','.join(s['audio'])}")
        return 0
    if args.only:
        scs = [s for s in scs if s["name"] in args.only]
    # Some scenarios depend on the live server's timing (a pause inside a sentence); recorded
    # answers replay on a different clock, so they only run when Sarvam is live or recording.
    mode = os.environ.get("MAYA_SARVAM_MODE", "live")
    if mode == "replay":
        skipped = [s["name"] for s in scs if s.get("live_timing")]
        for name in skipped:
            print(f"SKIP       {name:<30} needs live Sarvam timing (run with --sarvam record or live)")
        scs = [s for s in scs if not s.get("live_timing")]
    dev = Device(args.serial)
    if args.push:
        dev.adb("shell", f"mkdir -p {REMOTE_DIR}")
        for name in sorted(os.listdir(os.path.join(ROOT, "clips"))):
            if name.endswith(".wav"):
                dev.adb("push", os.path.join(ROOT, "clips", name), REMOTE_DIR + "/")
    results = []
    for sc in scs:
        res = run(dev, sc, args)
        results.append(res)
        mark = "PASS" if res["pass"] else ("INTERFERED" if res.get("interfered") else "FAIL")
        lat = " ".join(f"t{t['n']}:{t['source']} end->final={t['final_after_end_ms']} end->micstop={t['mic_stop_after_end_ms']}"
                       for t in res.get("turns", []))
        print(f"{mark:<10} {res['name']:<30} status={res.get('status')} path={res.get('path')} "
              f"end->action={res.get('action_after_last_speech_ms')}ms | {lat} | {'; '.join(res['fails'])}", flush=True)
    stamp = time.strftime("%Y%m%d-%H%M%S")
    with open(os.path.join(ROOT, "runs", f"results-{stamp}.json"), "w") as f:
        json.dump(results, f, ensure_ascii=False, indent=1)
    print(f"{sum(r['pass'] for r in results)}/{len(results)} passed")
    if not results:
        print("nothing ran: no scenario was selected, or every selected one was skipped")
        return 1
    return 0 if all(r["pass"] for r in results) else 1


if __name__ == "__main__":
    sys.exit(main())
