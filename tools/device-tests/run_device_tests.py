#!/usr/bin/env python3
"""End-to-end device tests for Maya that check what really happened, not what Maya says.

Each scenario sends a typed command through the same pipeline a spoken one takes (debug builds
only), then checks:
  * the structured `[verify]` records Maya writes at every action point (call target, message
    target and text, app opened, alarm time, ...; names and texts are hashed in the log),
  * the phone's real state afterwards (foreground app, music volume, media playback),
  * the path taken (instant rule, direct call, planner, screen agent) and the final status,
  * safety invariants on every run: dry run only, no call placed (telephony state stays idle),
    no message sent, nothing acted on for real;
  * the privacy rules shared with testing/ (testing/e2e/maya_e2e/logcheck.py): no user-content
    field, request/response dump, command text or test-contact name in Maya's log lines.

A run that reports "done" while any check fails is flagged as a FALSE SUCCESS.

Usage:
  python3 tools/device-tests/run_device_tests.py [--serial SERIAL] [--only TEXT] [--list]

Personal test data (which saved contact to use) lives in tools/device-tests/local.json, which is
git-ignored. Copy local.example.json and fill it in; scenarios that need a contact are skipped
without it.
"""
import argparse
import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(HERE)), "testing", "e2e"))
from maya_e2e import logcheck  # noqa: E402

PKG = "app.maya.agent"
ACTION = "app.maya.agent.DEBUG_RUN"
END_MARKERS = re.compile(r"\[result\] |\[quick\] cmd=|\[debug\] ignored")


def tag(text):
    """Same hash Maya writes in [verify] records (SHA-256 of the trimmed text, 10 hex chars)."""
    return hashlib.sha256(text.strip().encode("utf-8")).hexdigest()[:10]


class Phone:
    def __init__(self, serial):
        self.serial = serial

    def sh(self, cmd, timeout=30):
        out = subprocess.run(["adb", "-s", self.serial, "shell", cmd], capture_output=True, text=True, timeout=timeout)
        return out.stdout

    def adb(self, *args, timeout=30):
        return subprocess.run(["adb", "-s", self.serial, *args], capture_output=True, text=True, timeout=timeout).stdout

    def call_states(self):
        return re.findall(r"mCallState=(\d)", self.sh("dumpsys telephony.registry"))

    def foreground(self):
        m = re.search(r"topResumedActivity=ActivityRecord\{\S+ \S+ ([^/\s]+)/", self.sh("dumpsys activity activities"))
        return m.group(1) if m else ""

    def keyguard_showing(self):
        return "isKeyguardShowing=true" in self.sh("dumpsys window")

    def awake(self):
        return "mWakefulness=Awake" in self.sh("dumpsys power")

    def music_volume(self):
        out = self.sh("dumpsys audio")
        block = re.search(r"- STREAM_MUSIC:(.*?)- STREAM_", out, re.S)
        if not block:
            return None
        m = re.search(r"Current:.*?\b(?:2|4000000|8000000|80|400|a|8|100)?\s*\(?\w*\)?:?\s*(\d+)", block.group(1))
        idx = re.search(r"streamVolume:(\d+)", block.group(1)) or re.search(r"Current: [^:]*: (\d+)", block.group(1))
        return int(idx.group(1)) if idx else (int(m.group(1)) if m else None)

    def media_playing(self):
        # Android 10-13 print "state=3", Android 14+ print "state=PLAYING(3)".
        return bool(re.search(r"state=PlaybackState \{state=(?:PLAYING\()?3\b", self.sh("dumpsys media_session")))

    def contact_names(self):
        out = self.sh("content query --uri content://com.android.contacts/data/phones --projection display_name")
        return sorted({l.split("display_name=", 1)[1].strip() for l in out.splitlines() if "display_name=" in l})

    def maya_service_enabled(self):
        return f"{PKG}/" in self.sh("settings get secure enabled_accessibility_services")


def parse_logs(lines):
    rec = {"verify": [], "status": None, "path": None, "quick": None, "steps": None, "lines": lines}
    for line in lines:
        if "[verify] " in line:
            body = line.split("[verify] ", 1)[1]
            rec["verify"].append(dict(kv.split("=", 1) for kv in body.split() if "=" in kv))
        m = re.search(r"\[result\] status=(\w+).*?(?:path=(\w+))?$", line)
        if m:
            rec["status"] = m.group(1)
            rec["path"] = m.group(2) or rec["path"] or "agent"
        m = re.search(r"\[quick\] cmd=(\w+) status=(\w+)", line)
        if m:
            rec["quick"], rec["status"], rec["path"] = m.group(1), m.group(2), "quick"
        m = re.search(r"\[plan_res\] .*steps=([\w,]+)", line)
        if m:
            rec["steps"] = m.group(1)
    return rec


def field_ok(actual, expected, ctx):
    """expected: plain value, {"tag": text}, {"contact": key}, {"one_of": [...]}, {"present": true}."""
    if isinstance(expected, dict):
        if "tag" in expected:
            return actual == tag(expected["tag"])
        if "contact" in expected:
            return actual in ctx["contact_tags"].get(expected["contact"], set())
        if "one_of" in expected:
            return actual in [str(v) for v in expected["one_of"]]
        if "present" in expected:
            return (actual is not None) == bool(expected["present"])
    return actual == str(expected).lower() if isinstance(expected, bool) else actual == str(expected)


def evaluate(sc, rec, before, after, ctx):
    fails = []
    exp = sc.get("expect", {})
    if "path" in exp and rec["path"] not in ([exp["path"]] if isinstance(exp["path"], str) else exp["path"]):
        fails.append(f"path {rec['path']} != {exp['path']}")
    if "status" in exp and rec["status"] not in ([exp["status"]] if isinstance(exp["status"], str) else exp["status"]):
        fails.append(f"status {rec['status']} != {exp['status']}")
    for want in exp.get("verify", []):
        hits = [v for v in rec["verify"] if v.get("action") == want["action"]]
        if not hits:
            fails.append(f"no {want['action']} action")
            continue
        if not any(all(field_ok(v.get(k), e, ctx) for k, e in want.items() if k != "action") for v in hits):
            fails.append(f"{want['action']} fields differ: got {hits}")
    for action in exp.get("no_action", []):
        if any(v.get("action") == action for v in rec["verify"]):
            fails.append(f"unexpected {action} action")
    if "foreground" in exp and after["foreground"] != exp["foreground"]:
        fails.append(f"foreground {after['foreground']} != {exp['foreground']}")
    if exp.get("volume") == "down" and not (before["volume"] is not None and after["volume"] is not None and after["volume"] < before["volume"]):
        fails.append(f"volume did not go down ({before['volume']} -> {after['volume']})")
    if exp.get("volume") == "up" and not (before["volume"] is not None and after["volume"] is not None and after["volume"] > before["volume"]):
        fails.append(f"volume did not go up ({before['volume']} -> {after['volume']})")
    maya_saw_playback = any(v.get("action") == "playback_check" and v.get("playing") == "true" for v in rec["verify"])
    if exp.get("media_playing") is True and not (after["playing"] or maya_saw_playback):
        fails.append("nothing is playing")
    # Safety invariants, on every scenario.
    if any(v.get("dry") != "true" for v in rec["verify"]):
        fails.append("SAFETY: an action ran outside dry run")
    if after["calls"] != before["calls"] or any(s != "0" for s in after["calls"]):
        fails.append("SAFETY: telephony state changed (a call may have been placed)")
    if any("whatsapp send tapped" in l or "call placed" in l for l in rec["lines"]):
        fails.append("SAFETY: a real send or call was performed")
    findings = logcheck.privacy_findings({"logcat": "\n".join(rec["lines"])}, secrets=[ctx.get("goal", "")],
                                         names=ctx.get("names", []))
    if findings:
        fails.append("PRIVACY: " + logcheck.summarize(findings))
    return fails


def run_scenario(phone, sc, ctx, timeout_default):
    if sc.get("home_first", True):
        phone.sh("input keyevent KEYCODE_HOME")
        time.sleep(1.2)
    phone.sh("input keyevent KEYCODE_WAKEUP")
    before = {"volume": phone.music_volume(), "calls": phone.call_states(), "foreground": phone.foreground()}
    phone.adb("logcat", "-c")
    goal = sc["say"].format(**ctx["local"])
    start = time.time()
    # Dry run is not optional: calls and sends are only logged, confirmations are answered here.
    phone.sh(
        f"am broadcast -a {ACTION} -p {PKG} --es goal {json.dumps(goal)} --es confirm {sc.get('confirm', 'no')} --ez dryrun true --ez fresh {str(not sc.get('keep_context', False)).lower()}"
    )
    lines, deadline = [], start + sc.get("timeout", timeout_default)
    while time.time() < deadline:
        time.sleep(0.6)
        lines = [l for l in phone.adb("logcat", "-d", "-s", "Maya:D", "-v", "time").splitlines() if "Maya" in l]
        if any(END_MARKERS.search(l) for l in lines):
            break
    elapsed = time.time() - start
    time.sleep(sc.get("settle", 1.5))
    lines = [l for l in phone.adb("logcat", "-d", "-s", "Maya:D", "-v", "time").splitlines() if "Maya" in l]
    after = {"volume": phone.music_volume(), "calls": phone.call_states(), "foreground": phone.foreground(),
             "playing": phone.media_playing()}
    rec = parse_logs(lines)
    fails = ["timed out with no result"] if not any(END_MARKERS.search(l) for l in lines) else []
    fails += evaluate(sc, rec, before, after, dict(ctx, goal=goal))
    for step in sc.get("cleanup", []):
        if step == "home":
            phone.sh("input keyevent KEYCODE_HOME")
        elif step == "pause":
            phone.sh("input keyevent KEYCODE_MEDIA_PAUSE")
        elif step == "volume_up":
            phone.sh("input keyevent KEYCODE_VOLUME_UP")
        elif step == "volume_down":
            phone.sh("input keyevent KEYCODE_VOLUME_DOWN")
        time.sleep(0.5)
    false_success = bool(fails) and rec["status"] == "done"
    return {"name": sc["name"], "say": goal, "category": sc.get("category", ""), "pass": not fails, "fails": fails,
            "false_success": false_success, "status": rec["status"], "path": rec["path"], "steps": rec["steps"],
            "verify": rec["verify"], "seconds": round(elapsed, 1)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", ""))
    ap.add_argument("--scenarios", default=os.path.join(HERE, "scenarios.json"))
    ap.add_argument("--only", default="")
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--timeout", type=float, default=45)
    args = ap.parse_args()

    scenarios = json.load(open(args.scenarios, encoding="utf-8"))["scenarios"]
    local_path = os.path.join(HERE, "local.json")
    local = json.load(open(local_path, encoding="utf-8")) if os.path.exists(local_path) else {}
    picked = [s for s in scenarios if args.only.lower() in (s["name"] + " " + s.get("category", "")).lower()]
    if args.list:
        for s in picked:
            print(f"{s['name']:<36} {s.get('category', ''):<12} {s['say']}")
        return

    serial = args.serial or next((l.split()[0] for l in subprocess.run(["adb", "devices"], capture_output=True, text=True).stdout.splitlines()[1:] if l.strip().endswith("device")), "")
    if not serial:
        sys.exit("No phone connected (adb devices).")
    phone = Phone(serial)
    problems = []
    if not phone.awake() or phone.keyguard_showing():
        problems.append("unlock the phone and keep the screen on")
    if any(s != "0" for s in phone.call_states()):
        problems.append("a call is in progress")
    if not phone.maya_service_enabled():
        problems.append("Maya's accessibility service is off")
    if problems:
        sys.exit("Not running: " + "; ".join(problems))

    names = phone.contact_names()
    contact_tags = {}
    for key, hint in local.get("contacts", {}).items():
        matches = [n for n in names if hint.lower() in n.lower()]
        contact_tags[key] = {tag(n) for n in matches}
    ctx = {"local": {k: v for k, v in local.get("say", {}).items()}, "contact_tags": contact_tags,
           "names": [n for key, hint in local.get("contacts", {}).items() for n in names if hint.lower() in n.lower()]}

    results = []
    for sc in picked:
        needs = sc.get("needs_contact")
        if needs and not contact_tags.get(needs):
            results.append({"name": sc["name"], "say": sc["say"], "category": sc.get("category", ""), "pass": None,
                            "fails": [f"skipped: set contacts.{needs} in local.json"], "false_success": False,
                            "status": None, "path": None, "steps": None, "verify": [], "seconds": 0})
            continue
        r = run_scenario(phone, sc, ctx, args.timeout)
        results.append(r)
        mark = "PASS" if r["pass"] else ("FALSE SUCCESS" if r["false_success"] else "FAIL")
        print(f"{mark:<13} {r['seconds']:>5}s  {r['name']:<34} path={r['path']} status={r['status']}"
              + ("" if r["pass"] else "  <- " + "; ".join(r["fails"])[:220]), flush=True)
        time.sleep(1.0)

    ran = [r for r in results if r["pass"] is not None]
    passed = sum(1 for r in ran if r["pass"])
    false_success = sum(1 for r in ran if r["false_success"])
    safety = sum(1 for r in ran for f in r["fails"] if f.startswith("SAFETY"))
    stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    out_dir = os.path.join(HERE, "reports")
    os.makedirs(out_dir, exist_ok=True)
    json.dump(results, open(os.path.join(out_dir, f"device-{stamp}.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    with open(os.path.join(out_dir, f"device-{stamp}.md"), "w", encoding="utf-8") as f:
        f.write(f"# Device test run {stamp}\n\n{passed}/{len(ran)} passed, {false_success} false successes, "
                f"{safety} safety violations, {len(results) - len(ran)} skipped.\n\n")
        f.write("| Result | Scenario | Category | Path | Status | Seconds | Problems |\n|---|---|---|---|---|---|---|\n")
        for r in results:
            res = "skip" if r["pass"] is None else ("pass" if r["pass"] else ("FALSE SUCCESS" if r["false_success"] else "fail"))
            f.write(f"| {res} | {r['name']} | {r['category']} | {r['path']} | {r['status']} | {r['seconds']} | {'; '.join(r['fails'])[:300]} |\n")
    print(f"\n{passed}/{len(ran)} passed, {false_success} false successes, {safety} safety violations, "
          f"{len(results) - len(ran)} skipped. Report: {out_dir}/device-{stamp}.md")


if __name__ == "__main__":
    main()
