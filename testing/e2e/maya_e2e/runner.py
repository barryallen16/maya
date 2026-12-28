"""Runs scenarios through Maya's debug hook and judges them from emulator state.

Behaviour verdicts come from emulator state only. Maya's logs are read for three harness duties:
  * synchronisation: the end-of-command line (`[result]`, `[quick] cmd=`, `[debug] ignored`), so
    the runner knows when to start judging state; a missing line is reported as a liveness failure;
  * hygiene: noticing commands that are not ours (other tools sharing the emulator) and counting
    Sarvam requests against the shared key's budget;
  * the log-check pass (`logcheck.py`): the privacy rules over the scenario's logcat lines from
    Maya's process and its `maya_raw.log` delta (a hard failure, never retried), and the log
    invariants (no action on Maya's own UI, no model request on instant paths, ...).
"""
import glob
import json
import os
import re
import time

from . import checks as C
from . import logcheck as L
from .device import PKG, DeviceError

ACTION = "app.maya.agent.DEBUG_RUN"
END = re.compile(r"\[result\] status=(\w+)|\[quick\] cmd=(\w+) status=(\w+)|\[debug\] ignored"
                 r"|\[call\] cmd=\w+ phase=\w+ path=\w+|\[call\] rejected")
START = re.compile(r"\[debug\] run confirm=\S+ dryrun=\S+ chars=(\d+)")
TASK = re.compile(r"\[task\] start chars=(\d+)")
FOREIGN = re.compile(r"\[voice_input\]|\[mic\] start|\[wake\]")
REQUESTS = [  # Maya log stages that mean one Sarvam request went out.
    re.compile(r"\[llm_req\]"),
    re.compile(r"\[plan_req\]"),
    re.compile(r"\[tts_req\] .*cacheHit=false"),
    re.compile(r"\[translate\] (?:ok|error)"),
    re.compile(r"\[prism\] (?:ms=|error)"),
    re.compile(r"\[stt\] (?:ok|error)"),
]
DEFAULTS = {"confirm": "no", "dryrun": True, "fresh": True, "speak": False, "timeout": 40, "settle": 6.0,
            "min_settle": 1.5, "model_calls": 0, "requires": [], "setup": ["home"], "cleanup": ["home"],
            "expect": [], "input": "broadcast"}


def utf16_len(text):
    return len(text.encode("utf-16-le")) // 2


def load_scenarios(paths):
    out, seen = [], set()
    files = []
    for p in paths:
        files += sorted(glob.glob(os.path.join(p, "*.json"))) if os.path.isdir(p) else [p]
    for f in files:
        with open(f, encoding="utf-8") as fh:
            doc = json.load(fh)
        base = dict(DEFAULTS, **doc.get("defaults", {}))
        for sc in doc["scenarios"]:
            s = dict(base, **sc)
            s.setdefault("category", doc.get("suite", os.path.splitext(os.path.basename(f))[0]))
            s["source"] = os.path.basename(f)
            if s["id"] in seen:
                raise ValueError(f"duplicate scenario id {s['id']} in {f}")
            for c in s["expect"]:
                if c["check"] not in C.CHECKS:
                    raise ValueError(f"{s['id']}: unknown check {c['check']}")
            seen.add(s["id"])
            out.append(s)
    return out


def shell_quote(text):
    return "'" + text.replace("'", "'\\''") + "'"


class SetupError(RuntimeError):
    """A precondition could not be established; the scenario is an error, not a Maya failure."""


class Ledger:
    """Counts Sarvam requests across runs so the shared, rate-limited key stays within budget."""

    def __init__(self, path, budget):
        self.path, self.budget = path, budget
        self.data = {"total": 0, "runs": []}
        if path and os.path.exists(path):
            with open(path, encoding="utf-8") as f:
                self.data = json.load(f)

    def allows(self, estimate):
        return self.budget is None or self.data["total"] + estimate <= self.budget

    def add(self, run_id, scenario_id, count):
        if count <= 0:
            return
        self.data["total"] += count
        self.data["runs"].append({"run": run_id, "scenario": scenario_id, "requests": count, "at": int(time.time())})
        if self.path:
            with open(self.path, "w", encoding="utf-8") as f:
                json.dump(self.data, f, indent=1)


class Runner:
    def __init__(self, dev, out_dir, caps, ledger, redact=(), pace=2.0, log=print, integrations=None, names=()):
        self.dev, self.out_dir, self.caps, self.ledger = dev, out_dir, caps, ledger
        self.redact = [r for r in redact if r]
        self.names = [n for n in names if n]  # seeded contact names: must never appear in Maya's logs
        self.pace, self.log = pace, log
        self.integrations = integrations or {}
        self.last_model_end = 0.0

    # ---- actions used by setup and cleanup -----------------------------------------------------
    def act(self, step):
        name, _, arg = (step if isinstance(step, str) else step["do"]).partition(":")
        d = self.dev
        if name == "home":
            d.home()
            time.sleep(0.8)
        elif name == "back":
            d.key("KEYCODE_BACK")
        elif name == "wait":
            time.sleep(float(arg or 1))
        elif name == "hang_up":
            d.hang_up_all()
            time.sleep(1.0)
        elif name == "clear_clock":
            d.sh("pm clear com.google.android.deskclock")
            time.sleep(0.8)
        elif name == "volume":
            d.set_music_volume(int(arg))
        elif name == "mute":
            d.sh("cmd media_session volume --stream 3 --adj mute")
        elif name == "launch":
            d.sh(f"monkey -p {arg} -c android.intent.category.LAUNCHER 1")
            time.sleep(2.0)
        elif name == "force_stop":
            d.sh(f"am force-stop {arg}")
        elif name == "torch":
            self.ensure_torch(arg == "on")
        elif name == "incoming_call":
            d.emu(f"gsm call {arg}")
            deadline = time.time() + 15
            while time.time() < deadline and d.call_state() != 1:
                time.sleep(0.5)
            if d.call_state() != 1:
                raise SetupError("incoming call did not ring on the emulator modem")
            time.sleep(1.5)
        elif name == "media_key":
            d.sh(f"cmd media_session dispatch {arg}")
        elif name == "stub_clear":
            d.stub_clear(arg)
        elif name == "shell":
            d.sh(arg)
        elif name == "maya":
            # A precondition driven through Maya itself (for state with no shell switch, or a
            # first turn of a conversation). Waits for Maya to finish; not judged.
            say = step["say"] if isinstance(step, dict) else arg
            t0 = d.epoch() - 0.5
            d.sh(f"am broadcast -a {ACTION} -p {PKG} --es goal {shell_quote(say)} --es confirm "
                 f"{step.get('confirm', 'no') if isinstance(step, dict) else 'no'} --ez dryrun true --ez speak false "
                 f"--ez fresh {str(step.get('fresh', True) if isinstance(step, dict) else True).lower()}")
            deadline = time.time() + 40
            while time.time() < deadline and not any(END.search(l) for l in self.maya_lines(t0)):
                time.sleep(0.5)
            time.sleep(1.0)
        else:
            raise ValueError(f"unknown setup/cleanup step: {name}")

    def ensure_torch(self, on):
        """Torch off without Maya: opening the camera turns the torch off (CameraManager contract).
        There is no shell switch for turning it on, so `torch:on` uses Maya (`maya:torch on`)."""
        if self.dev.torch_on() == on:
            return
        if on:
            self.act({"do": "maya", "say": "torch on"})
            return
        for perm in ("CAMERA", "RECORD_AUDIO", "ACCESS_FINE_LOCATION"):
            self.dev.sh(f"pm grant com.android.camera2 android.permission.{perm}")
        self.dev.sh("am start -W -a android.media.action.STILL_IMAGE_CAMERA")
        time.sleep(2.5)
        self.dev.sh("am force-stop com.android.camera2")
        time.sleep(0.5)

    # ---- helpers -----------------------------------------------------------------------------
    def maya_lines(self, since):
        return [l for l in self.dev.logcat_since(since, ("-s", "Maya:D")).splitlines() if " Maya" in l]

    def wait_quiet(self, quiet_s=6.0, max_wait=180.0):
        """Waits until nobody else is driving Maya (other tools share this emulator)."""
        start = time.time()
        while time.time() - start < max_wait:
            since = self.dev.epoch() - quiet_s
            if not self.maya_lines(since):
                return True
            time.sleep(2.0)
        return False

    def heal(self):
        from . import setup
        if not (self.dev.a11y_bound() and self.dev.pid()):
            self.log("  healing: re-enabling Maya's accessibility service")
            setup.enable_service(self.dev)
        self.dev.wake()

    def log_checks(self, sc, full, maya, raw, pids):
        """The log-check pass for one scenario: privacy over every logcat line from Maya's process
        and over the raw-log delta, then the log invariants over Maya's own lines."""
        own = L.process_lines(full, {p for p in pids if p})
        commands = [sc["say"]] + [st["say"] if isinstance(st, dict) else st.partition(":")[2]
                                  for st in sc["setup"] if (st["do"] if isinstance(st, dict) else st).startswith("maya")]
        findings = L.privacy_findings({"logcat": "\n".join(own), "maya_raw.log": raw}, secrets=commands, names=self.names)
        scanned = f"{len(own)} logcat and {raw.count(chr(10))} raw-log lines"
        out = [{"check": "privacy", "ok": not findings, "invariant": True, "judge": "log",
                "detail": (L.summarize(findings) + f" in {scanned}") if findings else f"metadata only ({scanned})"}]
        lines = raw.splitlines() or maya
        return out + L.invariant_outcomes(sc, lines)

    def scrub(self, text):
        for secret in self.redact:
            text = text.replace(secret, "<redacted>")
        return text

    def skip_reason(self, sc):
        missing = [r for r in sc["requires"] if not self.caps.get(r)]
        if sc["model_calls"] > 0 and not self.caps.get("key"):
            missing.append("key")
        if missing:
            return "needs " + ", ".join(sorted(set(missing)))
        if sc["input"] != "broadcast" and sc["input"] not in self.integrations:
            return f"input '{sc['input']}' needs the {sc['input']} integration"
        if sc["model_calls"] > 0 and not self.ledger.allows(sc["model_calls"]):
            return f"Sarvam budget reached ({self.ledger.data['total']}/{self.ledger.budget} requests used)"
        return None

    # ---- one scenario --------------------------------------------------------------------------
    def run(self, sc, attempt=1):
        res = {"id": sc["id"], "category": sc["category"], "say": sc["say"], "attempt": attempt,
               "flaky_known": bool(sc.get("flaky")), "weak": bool(sc.get("weak")), "checks": [], "reasons": []}
        reason = self.skip_reason(sc)
        if reason:
            res.update(verdict="skip", reasons=[reason], seconds=0, requests=0)
            return res
        art = os.path.join(self.out_dir, sc["id"] + ("" if attempt == 1 else f".try{attempt}"))
        os.makedirs(art, exist_ok=True)
        if sc["model_calls"] > 0:  # keep the shared key's requests at least `pace` seconds apart
            time.sleep(max(0.0, self.last_model_end + self.pace - time.time()))
        if not self.wait_quiet():
            res.update(verdict="error", reasons=["emulator busy: another tool kept Maya active for 3 min"], seconds=0, requests=0)
            return res
        self.heal()
        try:
            for step in sc["setup"]:
                self.act(step)
        except (SetupError, DeviceError) as e:
            for step in sc["cleanup"]:
                try:
                    self.act(step)
                except Exception:
                    pass
            res.update(verdict="error", reasons=[f"setup: {e}"], seconds=0, requests=0)
            return res
        all_checks = sc["expect"] + C.invariants(sc)
        stubs = sorted({c["pkg"] for c in all_checks if c["check"] == "stub_event"})
        before = C.Snapshot(self.dev).take(C.before_probes(all_checks) + [f"stub:{p}" for p in stubs] + ["a11y"])
        update_time = self.dev.app_update_time()
        raw_offset = self.dev.raw_log_size()
        t0 = before["epoch"] - 0.5
        goal = sc["say"]
        cmd = (f"am broadcast -a {ACTION} -p {PKG} --es goal {shell_quote(goal)} --es confirm {sc['confirm']} "
               f"--ez dryrun {str(bool(sc['dryrun'])).lower()} --ez fresh {str(bool(sc['fresh'])).lower()} "
               f"--ez speak {str(bool(sc['speak'])).lower()}")
        if sc.get("answers"):
            # Replies to questions a task asks on the way ("which ride?"), used in order by the debug hook.
            cmd += f" --es answers {shell_quote(';'.join(sc['answers']))}"
        start = time.time()
        if sc["input"] == "broadcast":
            sent = self.dev.sh(cmd)
            if "Broadcast completed" not in sent:
                res.update(verdict="error", reasons=["broadcast was not delivered: " + sent.strip()[-160:]], seconds=0, requests=0)
                return res
        else:
            self.integrations[sc["input"]](self.dev, sc)

        # Wait for the end-of-command line (synchronisation only; verdicts come from state).
        ended, lines, foreign = None, [], []
        want_chars = utf16_len(goal)
        while time.time() - start < sc["timeout"]:
            time.sleep(0.5)
            lines = self.maya_lines(t0)
            for l in lines:
                m = START.search(l) or TASK.search(l)
                if (m and int(m.group(1)) != want_chars) or FOREIGN.search(l):
                    foreign.append(l)
            ended = next((l for l in lines if END.search(l)), None)
            if ended:
                break
        took = round(time.time() - start, 1)
        res["seconds"] = took
        if ended and "[debug] ignored" in ended:
            res.update(verdict="error", reasons=["Maya ignored the command (service not connected)"], requests=0)
            return res
        if foreign:
            res["interference"] = len(foreign)

        # Judge state, polling until the positive checks pass or the settle window ends.
        settle_end = time.time() + sc["settle"]
        min_end = time.time() + sc["min_settle"]
        while True:
            after = C.Snapshot(self.dev)
            ctx = C.Ctx(self.dev, sc, before, after, t0)
            outcomes = []
            for c in all_checks:
                params = {k: v for k, v in c.items() if k not in ("check", "invariant")}
                try:
                    ok, detail = C.CHECKS[c["check"]](ctx, params)
                except DeviceError as e:
                    ok, detail = False, f"probe failed: {e}"
                outcomes.append({"check": c["check"], "ok": bool(ok), "detail": detail, "invariant": bool(c.get("invariant"))})
            if (all(o["ok"] for o in outcomes) and time.time() >= min_end) or time.time() >= settle_end:
                break
            time.sleep(0.7)
        res["checks"] = outcomes

        # Artifacts: full logcat for the window, Maya's lines, a screenshot and both snapshots.
        full = self.scrub(self.dev.logcat_since(t0, ("-b", "main", "-b", "system", "-b", "crash")))
        maya = [self.scrub(l) for l in self.maya_lines(t0)]
        with open(os.path.join(art, "logcat.txt"), "w", encoding="utf-8") as f:
            f.write(full)
        with open(os.path.join(art, "maya.log"), "w", encoding="utf-8") as f:
            f.write("\n".join(maya) + "\n")
        raw = self.scrub(self.dev.raw_log_since(raw_offset))
        with open(os.path.join(art, "maya_raw.log"), "w", encoding="utf-8") as f:
            f.write(raw)
        self.dev.screenshot(os.path.join(art, "screen.png"))
        outcomes += self.log_checks(sc, full, maya, raw, {before["pid"], after["pid"]})
        requests = sum(1 for l in maya for r in REQUESTS if r.search(l))
        res["requests"] = requests
        self.ledger.add(os.path.basename(self.out_dir), sc["id"], requests)
        if requests:
            self.last_model_end = time.time()
        crash = [l for l in full.splitlines() if "FATAL EXCEPTION" in l or (f"Process: {PKG}" in l)]

        failed = [o for o in outcomes if not o["ok"]]
        reasons = [f"{o['check']}: {o['detail']}" for o in failed]
        if not ended:
            reasons.append(f"liveness: Maya did not finish within {sc['timeout']}s")
        res["reasons"] = reasons
        res["completed"] = bool(ended)
        if any(o["check"] == "privacy" and not o["ok"] for o in outcomes):
            # A leak is Maya's, whoever sent the command: a hard failure that is never retried.
            res.update(verdict="fail", hard_fail=True)
        elif self.dev.app_update_time() != update_time:
            res.update(verdict="error", reasons=["Maya was reinstalled during the scenario (shared emulator)"] + reasons)
        elif foreign and reasons:
            res.update(verdict="error", reasons=[f"another tool drove Maya during the scenario ({len(foreign)} foreign line(s))"] + reasons)
        else:
            res["verdict"] = "fail" if reasons else "pass"
        if crash:
            res["crash_lines"] = len(crash)

        for step in sc["cleanup"]:
            try:
                self.act(step)
            except DeviceError as e:
                res.setdefault("cleanup_errors", []).append(str(e))
        with open(os.path.join(art, "state.json"), "w", encoding="utf-8") as f:
            json.dump({"before": before.as_dict(), "after": after.as_dict()}, f, indent=1, default=str)
        with open(os.path.join(art, "result.json"), "w", encoding="utf-8") as f:
            json.dump(res, f, indent=1, ensure_ascii=False)
        return res
