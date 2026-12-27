#!/usr/bin/env python3
"""Single entry point for Maya's tests.

    python3 testing/run_tests.py                      # unit tests + emulator scenarios that need no Sarvam
    python3 testing/run_tests.py unit                 # JVM unit tests + harness self-tests (no emulator, no key)
    python3 testing/run_tests.py e2e --only call      # emulator scenarios whose id/category contains "call"
    python3 testing/run_tests.py e2e voice --sarvam replay   # model scenarios too, from recorded answers (free)
    python3 testing/run_tests.py ui                   # the live UI-driven suite (types into MainActivity)
    python3 testing/run_tests.py all --sarvam record  # everything; only new or changed requests cost credits
    python3 testing/run_tests.py --changed            # pick suites from the files changed since the base branch
    python3 testing/run_tests.py --list               # show what would run, run nothing

Suites
    unit     Android JVM unit tests (./gradlew :app:testDebugUnitTest, all of them, including
             RawLogReplayTest) and the harness self-tests (testing/e2e/test_harness.py)
    mock     the Sarvam mock's own tests
    stubs    the stub apps' unit tests (first run downloads one Gradle component)
    e2e      emulator scenario loop, judged from device state, plus the log-check pass (testing/e2e)
    voice    spoken scenarios through the real recognition path, plus the privacy rules (testing/voice)
    ui       live UI-driven suite: types goals into MainActivity, follows maya_raw.log, aborts on
             the abort rules, ends with the privacy audit (testing/ui); off/replay run its offline steps
    planner  planner prompt against the real model (research/evals); always spends credits
    all      every suite above except planner

Every on-device suite applies the same privacy rules (testing/e2e/maya_e2e/logcheck.py) to Maya's
logcat lines and maya_raw.log: a log line that carries user content fails the run.

Sarvam modes (--sarvam), for e2e and voice
    off      only scenarios that make no Sarvam request (default; free, no key)
    replay   Maya talks to the local mock, which answers from recorded cassettes (free, no key);
             a request with no cassette fails the run and names the stale cassette
    record   the mock replays what it has and records the rest from the real API (needs a key;
             spends credits only for requests that are new or changed since the last recording)
    live     Maya talks to the real API for every request (needs a key; spends credits every run)

The key comes from --key-file, $SARVAM_API_KEY or $SARVAM_API_KEY_FILE. It is never printed.
Exit code: 0 when every selected suite passed, 1 otherwise. A suite that selected scenarios
but ran none of them (all skipped, or all needing a Sarvam mode that was not chosen) fails.
"""
import argparse
import json
import os
import re
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
SUITES = ["unit", "mock", "stubs", "e2e", "voice", "ui", "planner"]
MOCK_PORT = 8787
MOCK_URL_FROM_EMULATOR = f"http://10.0.2.2:{MOCK_PORT}"

# Which suites a changed path calls for. First match wins; order from specific to general.
IMPACT = [
    (r"^docs/|^research/(?!evals/)|\.md$|^LICENSE$|^VISION\.md$", []),
    (r"^research/evals/", ["planner"]),
    (r"^testing/sarvam-mock/", ["mock", "e2e"]),
    (r"^testing/e2e/maya_e2e/logcheck\.py$", ["unit", "e2e", "voice", "ui"]),
    (r"^testing/[^/]+/test_[^/]*\.py$", ["unit"]),
    (r"^testing/stub-apps/", ["stubs", "e2e"]),
    (r"^testing/voice/", ["voice"]),
    (r"^testing/ui/", ["ui"]),
    (r"^testing/e2e/", ["e2e"]),
    (r"^tools/device-tests/", []),
    (r"/core/Planner\.kt$", ["unit", "e2e", "voice", "planner"]),
    (r"/voice/|/AudioIO\.kt$|/StreamingStt\.kt$|/StreamingTts\.kt$|/WakeWordDetector\.kt$", ["unit", "voice"]),
    (r"^app/src/test/", ["unit"]),
    (r"/MainActivity\.kt$", ["unit", "e2e", "ui"]),
    (r"^app/src/(main|debug)/", ["unit", "e2e"]),
    (r"^app/|\.gradle\.kts$|^gradle/", ["unit", "e2e"]),
]


def log(msg):
    print(f"[tests] {msg}", flush=True)


def run(cmd, cwd=REPO, env=None, quiet=False):
    """Runs a command, streaming its output unless quiet; returns the exit code."""
    if quiet:
        out = subprocess.run(cmd, cwd=cwd, env=env, capture_output=True, text=True)
        return out.returncode, out.stdout + out.stderr
    return subprocess.run(cmd, cwd=cwd, env=env).returncode, ""


def adb():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/Library/Android/sdk")
    path = os.path.join(sdk, "platform-tools", "adb")
    return path if os.path.exists(path) else "adb"


def first_emulator():
    out = subprocess.run([adb(), "devices"], capture_output=True, text=True).stdout
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) == 2 and parts[1] == "device" and parts[0].startswith("emulator-"):
            return parts[0]
    return ""


def java_env():
    env = dict(os.environ)
    if "JAVA_HOME" not in env and sys.platform == "darwin":
        jh = subprocess.run(["/usr/libexec/java_home", "-v", "17"], capture_output=True, text=True).stdout.strip()
        if jh:
            env["JAVA_HOME"] = jh
    return env


def ensure_local_properties(project_dir):
    """Gradle needs the SDK path; write local.properties from ANDROID_HOME if it is missing."""
    lp = os.path.join(project_dir, "local.properties")
    if os.path.exists(lp) or os.environ.get("ANDROID_HOME"):
        return
    sdk = os.path.expanduser("~/Library/Android/sdk")
    if os.path.isdir(sdk):
        with open(lp, "w", encoding="utf-8") as f:
            f.write(f"sdk.dir={sdk}\n")


def junit_counts(results_dir):
    total = failed = 0
    for root, _, files in os.walk(results_dir):
        for name in files:
            if name.endswith(".xml"):
                try:
                    node = ET.parse(os.path.join(root, name)).getroot()
                except ET.ParseError:
                    continue
                total += int(node.get("tests", 0))
                failed += int(node.get("failures", 0)) + int(node.get("errors", 0))
    return total, failed


def read_key(path):
    if os.environ.get("SARVAM_API_KEY"):
        return os.environ["SARVAM_API_KEY"].strip()
    path = path or os.environ.get("SARVAM_API_KEY_FILE", "")
    if path and os.path.exists(os.path.expanduser(path)):
        with open(os.path.expanduser(path), encoding="utf-8") as f:
            return f.read().strip()
    return ""


class KeyFile:
    """A private temporary copy of the key for tools that take --key-file; removed afterwards."""

    def __init__(self, key):
        self.path = ""
        if key:
            fd, self.path = tempfile.mkstemp(prefix="maya-key-")
            os.fchmod(fd, 0o600)
            with os.fdopen(fd, "w") as f:
                f.write(key)

    def close(self):
        if self.path and os.path.exists(self.path):
            os.remove(self.path)


class Mock:
    """The Sarvam mock on loopback, in replay or hybrid mode, for the duration of a suite."""

    def __init__(self, mode, key_path, out_dir, budget, suite):
        self.report = os.path.join(out_dir, f"sarvam-mock-report-{suite}.json")
        cmd = [sys.executable, "-I", os.path.join(HERE, "sarvam-mock", "sarvam_mock.py"), "--mode", mode,
               "--port", str(MOCK_PORT), "--time-scale", "1", "--report", self.report,
               "--log-file", os.path.join(out_dir, f"sarvam-mock-{suite}.jsonl"), "--max-upstream", str(budget)]
        if mode != "replay":
            cmd += ["--key-file", key_path]
        self.proc = subprocess.Popen(cmd, cwd=REPO, stdout=open(os.path.join(out_dir, f"sarvam-mock-{suite}.out"), "w"),
                                     stderr=subprocess.STDOUT)
        time.sleep(1.0)
        if self.proc.poll() is not None:
            raise RuntimeError("the Sarvam mock did not start; see sarvam-mock.out")

    def stop(self):
        """Stops the mock; returns (missing_count, upstream_used)."""
        if self.proc.poll() is None:
            self.proc.send_signal(signal.SIGTERM)
            try:
                self.proc.wait(timeout=10)
            except subprocess.TimeoutExpired:
                self.proc.kill()
        try:
            with open(self.report, encoding="utf-8") as f:
                rep = json.load(f)
            return len(rep.get("missing", [])), rep.get("upstream_used", rep.get("counts", {}).get("recorded", 0))
        except (OSError, ValueError):
            return 0, 0


def changed_suites(base):
    out = subprocess.run(["git", "diff", "--name-only", base], cwd=REPO, capture_output=True, text=True).stdout
    staged = subprocess.run(["git", "diff", "--name-only", "--cached", base], cwd=REPO, capture_output=True, text=True).stdout
    untracked = subprocess.run(["git", "ls-files", "--others", "--exclude-standard"], cwd=REPO, capture_output=True,
                               text=True).stdout
    files = sorted(set((out + staged + untracked).split()))
    picked, why = [], {}
    for f in files:
        for pattern, suites in IMPACT:
            if re.search(pattern, f):
                for s in suites:
                    if s not in picked:
                        picked.append(s)
                        why[s] = f
                break
    return [s for s in SUITES if s in picked], why, len(files)


def suite_unit(args, ctx):
    ensure_local_properties(REPO)
    results = os.path.join(REPO, "app", "build", "test-results", "testDebugUnitTest")
    shutil.rmtree(results, ignore_errors=True)  # count this run's results only
    code, _ = run(["sh", "./gradlew", ":app:testDebugUnitTest", "-q"] + (["--offline"] if args.offline_build else []),
                  env=java_env())
    total, failed = junit_counts(results)
    # The harness's own tests: log-check rules, the app's log templates, scenario files.
    hcode, out = run([sys.executable, "-B", "-m", "unittest", "discover", "-s", ".", "-p", "test_*.py"],
                     cwd=os.path.join(HERE, "e2e"), quiet=True)
    m = re.search(r"Ran (\d+) tests", out)
    if hcode != 0:
        print(out[-3000:])
    return (code == 0 and failed == 0 and hcode == 0,
            f"JVM {total - failed}/{total} passed; harness {m.group(1) if m else '?'} tests {'OK' if hcode == 0 else 'FAILED'}")


def suite_mock(args, ctx):
    code, out = run([sys.executable, "-B", "-m", "unittest", "discover", "-s", ".", "-p", "test_*.py"],
                    cwd=os.path.join(HERE, "sarvam-mock"), quiet=True)
    m = re.search(r"Ran (\d+) tests", out)
    return code == 0, f"{m.group(1) if m else '?'} tests, {'OK' if code == 0 else 'FAILED'}"


def suite_stubs(args, ctx):
    project = os.path.join(HERE, "stub-apps")
    ensure_local_properties(project)
    code, _ = run(["sh", "./gradlew", "test", "-q"], cwd=project, env=java_env())
    total, failed = junit_counts(project)
    return code == 0 and failed == 0, f"{total - failed}/{total} passed"


def prepare_device(args, ctx, sarvam_url):
    if ctx.get("prepared") == (sarvam_url, args.sarvam):
        return True
    if not ctx["serial"]:
        log("no emulator found (adb devices); start one, e.g. emulator -avd <name> -no-window &")
        return False
    if not args.no_setup:
        apk = os.path.join(REPO, "app", "build", "outputs", "apk", "debug", "app-debug.apk")
        if not os.path.exists(apk) or args.rebuild:
            ensure_local_properties(REPO)
            code, _ = run(["sh", "./gradlew", ":app:assembleDebug", "-q"], env=java_env())
            if code != 0:
                return False
        env = dict(os.environ)
        key_path = ctx["key_file"].path
        if args.sarvam == "replay":
            # The mock ignores keys; Maya only needs one present to run model commands, so a
            # placeholder (not a secret) keeps replay runs keyless.
            key_path = ctx.setdefault("placeholder", KeyFile("sarvam-mock")).path
        if key_path:
            env["SARVAM_API_KEY_FILE"] = key_path
        cmd = [sys.executable, "-I", os.path.join(HERE, "e2e", "bootstrap.py"), "--serial", ctx["serial"],
               "--apk", apk, "--out", os.path.join(ctx["out"], "bootstrap"), "--sarvam-mock", sarvam_url]
        if not key_path:
            cmd.append("--no-key")
        code, _ = run(cmd, env=env)
        if code != 0:
            return False
        stubs = os.path.join(HERE, "stub-apps")
        if not os.path.exists(os.path.join(stubs, "whatsapp", "build", "outputs", "apk", "debug", "whatsapp-debug.apk")):
            ensure_local_properties(stubs)
            run(["bash", os.path.join(stubs, "scripts", "build.sh")], cwd=stubs, env=java_env())
        run(["bash", os.path.join(stubs, "scripts", "install.sh"), ctx["serial"]], cwd=stubs)
    ctx["prepared"] = (sarvam_url, args.sarvam)
    return True


def with_sarvam(args, ctx, body, suite):
    """Runs body(extra_args) with Maya pointed at the right Sarvam endpoint for the chosen mode."""
    mode = args.sarvam
    if mode in ("record", "live") and not ctx["key"]:
        return False, f"--sarvam {mode} needs a key (--key-file or $SARVAM_API_KEY)"
    mock = None
    if mode in ("replay", "record"):
        mock = Mock("replay" if mode == "replay" else "hybrid", ctx["key_file"].path, ctx["out"], args.budget, suite)
        url = MOCK_URL_FROM_EMULATOR
    else:
        url = "public"
    try:
        if not prepare_device(args, ctx, url):
            return False, "emulator setup failed"
        ok, detail = body(mode)
    finally:
        if mock:
            missing, used = mock.stop()
            if mock is not None and missing:
                ok, detail = False, f"{detail}; {missing} request(s) had no cassette (see sarvam-mock-report-{suite}.json)"
            if mode == "record":
                detail = f"{detail}; recorded {used} new request(s)"
    return ok, detail


def suite_e2e(args, ctx):
    def body(mode):
        cmd = [sys.executable, "-I", os.path.join(HERE, "e2e", "run.py"), "--serial", ctx["serial"],
               "--out", os.path.join(ctx["out"], "e2e"), "--retries", str(args.retries)]
        if args.only:
            cmd += ["--only", args.only]
        if mode == "off":
            cmd.append("--offline")
        elif mode in ("replay", "record"):
            cmd.append("--mock")
        else:
            cmd += ["--budget", str(args.budget)]
        env = dict(os.environ)
        if ctx["key_file"].path:
            env["SARVAM_API_KEY_FILE"] = ctx["key_file"].path
        runs_dir = os.path.join(ctx["out"], "e2e")
        earlier = run_dirs(runs_dir)
        code, _ = run(cmd, env=env)
        summary = latest_summary(runs_dir, ignore=earlier)
        if mode in ("replay", "record"):
            # Every request went to the local mock; only "recorded" ones (record mode) reached Sarvam.
            summary = summary.replace("Sarvam requests", "requests answered by the mock")
        return code == 0, summary or ("passed" if code == 0 else "failed")
    return with_sarvam(args, ctx, body, "e2e")


def run_dirs(out_dir):
    try:
        return {d for d in os.listdir(out_dir) if os.path.isdir(os.path.join(out_dir, d))}
    except OSError:
        return set()


def latest_summary(out_dir, ignore=()):
    """Summary line of the newest run in out_dir, skipping runs that existed before this one
    started (a runner that stops before its run begins must not report an older run)."""
    try:
        runs = sorted(run_dirs(out_dir) - set(ignore))
        with open(os.path.join(out_dir, runs[-1], "summary.json"), encoding="utf-8") as f:
            c = json.load(f)["summary"]
        return (f"{c['pass']}/{c['total']} passed, {c['fail']} failed, {c['error']} errors, {c['skip']} skipped, "
                f"{c.get('requests', 0)} Sarvam requests")
    except (OSError, ValueError, IndexError):
        return ""


def suite_voice(args, ctx):
    if args.sarvam == "off":
        return True, "skipped: voice scenarios always need Sarvam (use --sarvam replay, record or live)"

    def body(mode):
        cmd = [sys.executable, os.path.join(HERE, "voice", "run_voice.py"), "--serial", ctx["serial"], "--push"]
        os.environ["MAYA_SARVAM_MODE"] = mode
        for name in (args.only.split(",") if args.only else []):
            cmd += ["--only", name.strip()]
        code, out = run(cmd, quiet=True)
        print(out[-4000:])
        m = re.search(r"(\d+)/(\d+) passed", out)
        return code == 0, (m.group(0) if m else ("passed" if code == 0 else "failed"))
    return with_sarvam(args, ctx, body, "voice")


def suite_ui(args, ctx):
    """The live UI-driven suite. Its model steps have no recorded cassettes yet, so off and
    replay run the offline steps (quick intents, cancel, payment refusal); record and live run all."""
    def body(mode):
        out_dir = os.path.join(ctx["out"], "ui", time.strftime("%Y%m%d-%H%M%S"))
        cmd = [sys.executable, "-I", os.path.join(HERE, "ui", "run_ui.py"), "--serial", ctx["serial"], "--out", out_dir]
        for name in (args.only.split(",") if args.only else []):
            cmd += ["--only", name.strip()]
        if mode in ("off", "replay"):
            cmd.append("--offline")
        code, _ = run(cmd)
        try:
            with open(os.path.join(out_dir, "report.json"), encoding="utf-8") as f:
                rep = json.load(f)
            detail = (f"{rep['passed']}/{rep['total']} steps passed, {rep['failed']} failed, {rep['skipped']} skipped; "
                      f"privacy {'OK' if all(r['status'] != 'FAIL' for r in rep['results'] if r['name'].endswith('privacy_audit')) else 'FAILED'}")
        except (OSError, ValueError, KeyError):
            detail = "passed" if code == 0 else "failed"
        return code == 0, detail
    return with_sarvam(args, ctx, body, "ui")


def suite_planner(args, ctx):
    if not ctx["key"]:
        return False, "needs a key (--key-file or $SARVAM_API_KEY)"
    env = dict(os.environ)
    env["SARVAM_API_KEY"] = ctx["key"]
    script = "planner_eval_extended.py" if args.planner_set == "extended" else "planner_eval.py"
    cmd = [sys.executable, "-I", os.path.join(REPO, "research", "evals", script)]
    if script == "planner_eval.py" and args.only:
        cmd += [os.path.join(REPO, "app", "src", "main", "java", "app", "maya", "agent", "core", "Planner.kt"), args.only]
    code, out = run(cmd, env=env, quiet=True)
    print(out[-3000:])
    m = re.search(r"(\d+)/(\d+) passed[^\n]*", out)
    return code == 0, (m.group(0) if m else "finished")


RUNNERS = {"unit": suite_unit, "mock": suite_mock, "stubs": suite_stubs, "e2e": suite_e2e, "voice": suite_voice,
           "ui": suite_ui, "planner": suite_planner}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("suites", nargs="*", help="unit, mock, stubs, e2e, voice, ui, planner, all (default: unit e2e)")
    ap.add_argument("--sarvam", choices=("off", "replay", "record", "live"), default="off")
    ap.add_argument("--only", default="", help="comma-separated scenario ids/categories (e2e), names (voice), step-name "
                    "substrings (ui) or a filter (planner)")
    ap.add_argument("--changed", nargs="?", const="origin/fix/maya-combined", default=None, metavar="BASE",
                    help="pick suites from files changed since BASE (default origin/fix/maya-combined)")
    ap.add_argument("--serial", default="", help="emulator serial (default: the first running emulator)")
    ap.add_argument("--key-file", default="", help="file holding the Sarvam key")
    ap.add_argument("--budget", type=int, default=60, help="max real Sarvam requests (live and record)")
    ap.add_argument("--retries", type=int, default=1, help="re-runs of failed e2e scenarios")
    ap.add_argument("--planner-set", choices=("core", "extended"), default="core", help="215 or 340 planner cases")
    ap.add_argument("--no-setup", action="store_true", help="skip emulator setup (APK, key, stubs, contacts)")
    ap.add_argument("--rebuild", action="store_true", help="rebuild the debug APK before installing")
    ap.add_argument("--offline-build", action="store_true", help="pass --offline to Gradle")
    ap.add_argument("--out", default=os.path.join(HERE, "e2e", "artifacts", "runs"))
    ap.add_argument("--list", action="store_true", help="print the plan and exit")
    args = ap.parse_args()

    if args.changed is not None:
        suites, why, n = changed_suites(args.changed)
        log(f"{n} changed file(s) since {args.changed}")
        for s in suites:
            log(f"  {s:<8} because of {why[s]}")
        if "planner" in suites and "planner" not in args.suites:
            suites.remove("planner")
            log("  planner  left out: it always spends credits; name it to run it (--changed planner)")
        for extra in args.suites:
            if extra in SUITES and extra not in suites:
                suites.append(extra)
        suites = [s for s in SUITES if s in suites]
    elif not args.suites:
        suites = ["unit", "e2e"]
    elif "all" in args.suites:
        suites = ["unit", "mock", "stubs", "e2e", "voice", "ui"]
    else:
        unknown = [s for s in args.suites if s not in SUITES]
        if unknown:
            ap.error(f"unknown suite(s): {', '.join(unknown)}")
        suites = [s for s in SUITES if s in args.suites]

    log(f"plan: {', '.join(suites) or 'nothing to run'} | sarvam={args.sarvam}" + (f" | only={args.only}" if args.only else ""))
    if args.list or not suites:
        return 0

    os.makedirs(args.out, exist_ok=True)
    key = read_key(args.key_file)
    ctx = {"serial": args.serial or first_emulator(), "key": key, "key_file": KeyFile(key), "out": args.out}
    results = []
    try:
        for name in suites:
            log(f"=== {name}")
            start = time.time()
            try:
                ok, detail = RUNNERS[name](args, ctx)
            except Exception as exc:  # a broken suite must not hide the others' results
                ok, detail = False, f"error: {exc}"
            results.append((name, ok, detail, time.time() - start))
    finally:
        ctx["key_file"].close()
        if ctx.get("placeholder"):
            ctx["placeholder"].close()

    print()
    log("summary")
    for name, ok, detail, secs in results:
        print(f"  {'PASS' if ok else 'FAIL':<5} {name:<8} {secs:6.0f}s  {detail}")
    return 0 if all(ok for _, ok, _, _ in results) else 1


if __name__ == "__main__":
    sys.exit(main())
