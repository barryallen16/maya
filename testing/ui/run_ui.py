"""Live UI-driven suite: types goals into MainActivity like a user, taps Run and Stop, follows
maya_raw.log in real time and aborts a step as soon as an abort rule matches.

  python3 testing/ui/run_ui.py --serial emulator-5554            # every step
  python3 testing/ui/run_ui.py --serial emulator-5554 --offline  # only steps with no model request
  python3 testing/ui/run_ui.py --only quick --only cancel        # steps whose name contains the text
  python3 testing/ui/run_ui.py --list

Works on an emulator or a phone with a debug build (the raw log is read through run-as). The
WhatsApp steps need two saved test contacts (--contact1/--contact2 or MAYA_E2E_CONTACT_1/_2) and
never send: each one stops at Maya's confirmation.

UiAutomation: the controls are located once with `uiautomator dump`, which connects UiAutomation
with flags 0 and so unbinds every accessibility service, Maya included, for about a second (Maya
logs `[stop] requested`, then `[service] connected`). The suite therefore dumps only while Maya is
idle, waits until the service is bound again after each dump, and does not count the rebinds it
caused as service restarts. Taps and typing go through `adb shell input`, which leaves
accessibility alone.

The run ends with the privacy audit shared with the e2e and voice runners (testing/e2e/maya_e2e/
logcheck.py) over maya_raw.log and every logcat line from Maya's process since the run started.
"""
import argparse
import datetime as dt
try:
    import fcntl
except ImportError:
    fcntl = None
    import msvcrt
import json
import os
import re
import shlex
import shutil
import statistics
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from pathlib import Path

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), "e2e"))
from maya_e2e import logcheck  # noqa: E402
from maya_e2e.device import DENY_SERIALS  # noqa: E402

PKG = "app.maya.agent"
MAIN_ACTIVITY = f"{PKG}/.MainActivity"
RAW_LOG_PATH = "files/maya_raw.log"
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
FORBIDDEN_LOG_PATTERNS = logcheck.FORBIDDEN_LOG_PATTERNS
INPUT_HINT = "Example: set timer for 2 minutes"
# End of a command: the turn's result, or an instant rule's own status line (instant rules write
# only [quick]).
RESULT_RE = r"\[result\] status=|\[quick\] cmd=\w+ status="
# A planner or screen-agent model request. Spoken outcomes (TTS) are expected.
PLANNER_RE = r"\[plan_req\]|\[llm_req\]"
KEEP_TAGS = (
    "[task]", "[contacts]", "[quick]", "[quick_fail]", "[plan_req]", "[plan_res]", "[flow]", "[preopen]",
    "[agent]", "[llm_res]", "[llm_meta]", "[prism]", "[execute]",
    "[confirm]", "[ask_mic]", "[tap_abort]", "[type_abort]",
    "[scroll_abort]", "[gesture_abort]", "[tap_refind]", "[result]",
    "[app_link]", "[tts_stream]", "[stt_stream]",
)
ABORT_RULES = logcheck.ABORT_RULES
# Steps that make no model request (their checks assert it), so they run with --offline.
OFFLINE_STEPS = ("02_quick_wifi", "03_cancel_global", "04_payment_refusal", "10b_quick_time", "10c_quick_math",
                 "10d_quick_timer")


class Session:
    """Per-run device state: the serial, where the run started, and the rebinds the suite caused."""
    serial = ""
    adb_path = "adb"
    start_epoch = 0.0
    task_started = False
    rebinds_after_first_task = 0


@dataclass
class UiNode:
    text: str
    content_desc: str
    resource_id: str
    cls: str
    bounds: tuple[int, int, int, int]

    @property
    def center(self) -> tuple[int, int]:
        x1, y1, x2, y2 = self.bounds
        return (x1 + x2) // 2, (y1 + y2) // 2


@dataclass
class CachedControls:
    input_center: tuple[int, int]
    run_center: tuple[int, int]
    stop_center: tuple[int, int]
    last_len: int = 0


@dataclass
class StepResult:
    name: str
    status: str
    duration_s: float
    checks: list[dict] = field(default_factory=list)
    events: list[str] = field(default_factory=list)
    foreground: str = ""
    screenshot: str = ""
    error: str = ""

    @property
    def passed(self) -> bool:
        return self.status in ("PASS", "SKIP")


def adb(*args: str, timeout: int = 20) -> subprocess.CompletedProcess:
    return subprocess.run(
        [Session.adb_path, "-s", Session.serial, *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
    )


def adb_bytes(*args: str, timeout: int = 20) -> bytes:
    return subprocess.run([Session.adb_path, "-s", Session.serial, *args], capture_output=True, timeout=timeout).stdout


def device_epoch() -> float:
    raw = adb("shell", "date +%s.%N", timeout=10).stdout.strip()
    try:
        return float(raw)
    except ValueError:
        return time.time()


def maya_pids() -> set[str]:
    return set(adb("shell", f"pidof {PKG}").stdout.split())


def wake_device() -> None:
    adb("shell", "input", "keyevent", "224")
    adb("shell", "wm", "dismiss-keyguard")


def read_raw_log() -> str:
    proc = adb("shell", f"run-as {PKG} cat {RAW_LOG_PATH} 2>/dev/null || true", timeout=15)
    return proc.stdout.replace("\r\n", "\n")


def read_logcat() -> str:
    """Every line Maya's process logged since the run started (the suite never clears logcat, so
    other runners sharing the device keep their history)."""
    out = adb("logcat", "-d", "-v", "threadtime", "-T", f"{Session.start_epoch:.3f}", timeout=30).stdout
    return "\n".join(logcheck.process_lines(out.replace("\r\n", "\n"), maya_pids()))


def clear_raw_log() -> None:
    adb("shell", f"run-as {PKG} rm -f {RAW_LOG_PATH} files/maya_raw.prev.log")


def screencap(dest: Path) -> str:
    data = adb_bytes("exec-out", "screencap", "-p", timeout=15)
    if data.startswith(b"\x89PNG"):
        dest.write_bytes(data)
        return str(dest)
    return ""


def foreground_package() -> str:
    out = adb("shell", "dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | head -n 4").stdout
    m = re.search(r"\s([a-zA-Z0-9._]+)/[a-zA-Z0-9._$]+", out)
    return m.group(1) if m else ""


def service_bound() -> bool:
    out = adb("shell", "dumpsys accessibility", timeout=20).stdout
    m = re.search(r"Bound services:\{(.*)", out)
    return bool(m and "label=Maya," in m.group(1))


def dump_ui() -> list[UiNode]:
    """One UI hierarchy dump. UiAutomation unbinds Maya while it is connected, so wait until
    Maya is bound again before anything else talks to it."""
    adb("shell", "uiautomator dump /sdcard/maya_e2e.xml >/dev/null 2>&1 || true", timeout=15)
    xml_text = adb("shell", "cat /sdcard/maya_e2e.xml 2>/dev/null || true", timeout=15).stdout
    adb("shell", "rm -f /sdcard/maya_e2e.xml")
    if Session.task_started:
        Session.rebinds_after_first_task += 1
    wait_for_service_ready()
    start = xml_text.find("<?xml")
    if start < 0:
        return []
    try:
        root = ET.fromstring(xml_text[start:])
    except ET.ParseError:
        return []
    nodes: list[UiNode] = []
    for elem in root.iter("node"):
        m = BOUNDS_RE.match(elem.attrib.get("bounds", ""))
        if not m:
            continue
        nodes.append(
            UiNode(
                text=elem.attrib.get("text", ""),
                content_desc=elem.attrib.get("content-desc", ""),
                resource_id=elem.attrib.get("resource-id", ""),
                cls=elem.attrib.get("class", ""),
                bounds=tuple(int(v) for v in m.groups()),
            )
        )
    return nodes


def find_node(nodes: list[UiNode], *, text: str | None = None, content_desc: str | None = None) -> UiNode | None:
    for node in nodes:
        if text is not None and node.text == text:
            return node
        if content_desc is not None and node.content_desc == content_desc:
            return node
    return None


def find_task_input(nodes: list[UiNode]) -> UiNode | None:
    """The goal field: by its content description, else the editable field showing the hint (builds
    whose field has no content description)."""
    return (find_node(nodes, content_desc="Task to run")
            or next((n for n in nodes if n.cls.endswith("EditText") and n.text in ("", INPUT_HINT)), None)
            or next((n for n in nodes if n.cls.endswith("EditText")), None))


def launch_main() -> None:
    adb("shell", "am", "start", "-W", "-n", MAIN_ACTIVITY, timeout=20)
    time.sleep(0.8)


def screen_height() -> int:
    m = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size").stdout)
    return int(m.group(2)) if m else 2400


def scroll_content(delta_px: int) -> None:
    """Moves the page content up by about [delta_px] (down when negative), slowly, so it barely flings."""
    start = 1500 if delta_px > 0 else 700
    end = max(300, min(2000, start - delta_px))
    adb("shell", "input", "swipe", "540", str(start), "540", str(end), "700")
    time.sleep(0.6)


def wait_for_service_ready(timeout_s: float = 8.0) -> bool:
    """Maya's service is enabled in settings and actually bound by the system (the setting alone
    stays on while UiAutomation has the service unbound)."""
    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        svc = adb("shell", "settings", "get", "secure", "enabled_accessibility_services").stdout.strip()
        if f"{PKG}/" in svc and service_bound():
            return True
        time.sleep(0.3)
    return False


def locate_main_controls() -> CachedControls:
    """Finds the task field, Run and Stop, scrolled to mid-screen: a button at the bottom edge sits
    under the gesture bar, where a tap reaches the system instead of the app."""
    launch_main()
    height = screen_height()
    for attempt in range(8):
        nodes = dump_ui()
        task_input = find_node(nodes, content_desc="Task to run") or find_task_input(nodes)
        run_btn = find_node(nodes, text="Run")
        stop_btn = find_node(nodes, text="Stop")
        if task_input and run_btn and stop_btn:
            if task_input.bounds[1] >= height // 8 and run_btn.bounds[3] <= height - height // 8:
                initial_len = 0 if task_input.text in ("", INPUT_HINT) else len(task_input.text)
                return CachedControls(task_input.center, run_btn.center, stop_btn.center, initial_len)
            scroll_content(run_btn.center[1] - height // 2)
        elif attempt == 4:
            adb("shell", "input", "keyevent", "4")
            time.sleep(0.4)
            launch_main()
        else:
            # The task card is below the setup card: bring the lower part of the page up.
            scroll_content(height // 3)
    raise RuntimeError("Could not locate Task input, Run, and Stop controls on MainActivity")


def submit_goal(goal: str, controls: CachedControls, sent_goals: list[str]) -> int:
    if not goal.isascii():
        raise ValueError(f"Non-ASCII goal cannot be typed via adb input text: {goal!r}")
    launch_main()
    offset = len(read_raw_log())
    tx, ty = controls.input_center
    adb("shell", "input", "tap", str(tx), str(ty))
    time.sleep(0.35)
    adb("shell", "input", "keyevent", "123")
    time.sleep(0.1)
    total_dels = max(controls.last_len + 24, 80)
    while total_dels > 0:
        chunk = min(total_dels, 40)
        adb("shell", "input keyevent " + " ".join(["67"] * chunk))
        total_dels -= chunk
    time.sleep(0.15)
    encoded = goal.replace(" ", "%s")
    adb("shell", f"input text {shlex.quote(encoded)}")
    time.sleep(0.25)
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.5)
    rx, ry = controls.run_center
    adb("shell", "input", "tap", str(rx), str(ry))
    controls.last_len = len(goal)
    sent_goals.append(goal)
    Session.task_started = True
    deadline = time.monotonic() + 3.5
    while time.monotonic() < deadline:
        full = read_raw_log()
        if "[task] start " in (full[offset:] if len(full) >= offset else full):
            return offset
        time.sleep(0.2)
    adb("shell", "input", "tap", str(rx), str(ry))
    deadline = time.monotonic() + 2.5
    while time.monotonic() < deadline:
        full = read_raw_log()
        if "[task] start " in (full[offset:] if len(full) >= offset else full):
            return offset
        time.sleep(0.2)
    refreshed = locate_main_controls()
    controls.input_center = refreshed.input_center
    controls.run_center = refreshed.run_center
    controls.stop_center = refreshed.stop_center
    controls.last_len = refreshed.last_len
    rx, ry = controls.run_center
    adb("shell", "input", "tap", str(rx), str(ry))
    return offset


def wait_for_log(
    start_offset: int,
    patterns: list[str],
    timeout_s: float = 25.0,
    abort_rules: list[tuple[str, str]] | None = None,
    require_task_start: bool = False,
) -> tuple[str, str | None, str]:
    deadline = time.monotonic() + timeout_s
    last_slice = ""
    printed_len = 0
    rules = list(ABORT_RULES) + list(abort_rules or [])
    while time.monotonic() < deadline:
        full = read_raw_log()
        raw_slice = full[start_offset:] if len(full) >= start_offset else full
        if require_task_start:
            idx = raw_slice.find("[task] start ")
            if idx < 0:
                time.sleep(0.2)
                continue
            line_start = raw_slice.rfind("\n", 0, idx)
            last_slice = raw_slice[line_start + 1:] if line_start >= 0 else raw_slice
        else:
            last_slice = raw_slice
        if len(last_slice) > printed_len:
            chunk = last_slice[printed_len:]
            printed_len = len(last_slice)
            for line in chunk.splitlines():
                if any(tag in line for tag in KEEP_TAGS):
                    print(f"    | {line.strip()}", flush=True)
        for reason, pat in rules:
            m = re.search(pat, last_slice, re.DOTALL if "DOTALL" in reason else 0)
            if m:
                print(f"    ! EARLY ABORT [{reason}]: {m.group(0).strip()[:160]}", flush=True)
                adb("shell", "input", "keyevent", "25")
                stop_deadline = time.monotonic() + 5.0
                while time.monotonic() < stop_deadline:
                    cur = read_raw_log()
                    cur_slice = cur[start_offset:] if len(cur) >= start_offset else cur
                    if re.search(RESULT_RE, cur_slice):
                        last_slice = cur_slice[cur_slice.find("[task] start "):] if "[task] start " in cur_slice else cur_slice
                        break
                    time.sleep(0.2)
                return last_slice, None, reason
        for pat in patterns:
            if re.search(pat, last_slice):
                return last_slice, pat, ""
        time.sleep(0.2)
    return last_slice, None, ""


def stop_via_main_button(start_offset: int, controls: CachedControls) -> tuple[str, str]:
    launch_main()
    sx, sy = controls.stop_center
    adb("shell", "input", "tap", str(sx), str(sy))
    tail, matched, _ = wait_for_log(start_offset, [RESULT_RE], timeout_s=6.0, abort_rules=[])
    if matched:
        return tail, "main_stop_button"
    adb("shell", "input", "tap", str(sx), str(sy))
    tail, matched, _ = wait_for_log(start_offset, [RESULT_RE], timeout_s=6.0, abort_rules=[])
    return tail, "main_stop_retry" if matched else "main_stop_timeout"


def key_events(log_slice: str) -> list[str]:
    return [line.strip() for line in log_slice.splitlines() if any(tag in line for tag in KEEP_TAGS)]


def check(result: StepResult, label: str, ok: bool, detail: str = "") -> None:
    result.checks.append({"label": label, "ok": ok, "detail": detail})
    if not ok:
        result.status = "FAIL"


def skip_step(name: str, reason: str) -> StepResult:
    return StepResult(name=name, status="SKIP", duration_s=0.0, checks=[{"label": "skipped", "ok": True, "detail": reason}])


def extract_status(log_slice: str) -> str:
    m = re.findall(r"\[result\] status=([a-z_]+)|\[quick\] cmd=\w+ status=([a-z_]+)", log_slice)
    return (m[-1][0] or m[-1][1]) if m else ""


def extract_task_chars(log_slice: str) -> int | None:
    m = re.findall(r"\[task\] start chars=(\d+)", log_slice)
    return int(m[-1]) if m else None


def extract_matched_count(log_slice: str) -> int | None:
    """Contacts matched to the command: offered to the planner, or matched for the screen agent."""
    m = re.findall(r"\[(?:contacts\] localCount=\d+ matched|plan_contacts\] candidates)=(\d+)", log_slice)
    return int(m[-1]) if m else None


def count_open_chat_llm_calls(log_slice: str) -> int:
    in_chat = False
    calls = 0
    for line in log_slice.splitlines():
        if re.search(r"\[agent\] step=\d+ pkg=com\.whatsapp\b", line):
            in_chat = True
        elif re.search(r"\[agent\] step=\d+ pkg=", line):
            in_chat = False
        elif in_chat and "[agent] step=" in line and "fast_path=" in line:
            continue
        elif in_chat and "[llm_res]" in line:
            calls += 1
    return calls


def check_crashes() -> str:
    out = adb("logcat", "-d", "-T", f"{Session.start_epoch:.3f}", "-s", "AndroidRuntime:E").stdout
    return out[-600:] if PKG in out else ""


def collect_metrics(raw_log: str) -> dict:
    planner_ms = [int(v) for v in re.findall(r"\[planner\] ms=(\d+)", raw_log)]
    llm_ms = [int(v) for v in re.findall(r"\[llm_res\] ms=(\d+)", raw_log)]
    prism_ms = [int(v) for v in re.findall(r"\[prism\] ms=(\d+)", raw_log)]
    tts_stream_first_audio_ms = [int(v) for v in re.findall(r"\[tts_stream\] first_audio ms=(\d+)", raw_log)]
    def stats(vals: list[int]) -> dict:
        if not vals:
            return {"n": 0, "p50": 0, "max": 0}
        return {"n": len(vals), "p50": int(statistics.median(vals)), "max": max(vals)}
    first_task = raw_log.find("[task] start ")
    during_tasks = raw_log[first_task:] if first_task >= 0 else ""
    return {
        "planner_ms": stats(planner_ms),
        "llm_ms": stats(llm_ms),
        "prism_ms": stats(prism_ms),
        "tts_stream_first_audio_ms": stats(tts_stream_first_audio_ms),
        "app_link_ok_count": len(re.findall(r"\[app_link\][^\n]*ok=true", raw_log)),
        "stt_stream_ok_count": len(re.findall(r"\[stt\] ok [^\n]*stream=true", raw_log)),
        # Rebinds after the suite's own UI dumps are not service restarts.
        "service_restarts_during_tasks": max(0, during_tasks.count("[service] connected") - Session.rebinds_after_first_task),
        "harness_rebinds": Session.rebinds_after_first_task,
        "reasoning_true_count": raw_log.count("hasReason=true"),
        "truncate_retries": raw_log.count("truncate_retry"),
        "finish_length_count": raw_log.count("finish=length"),
        "aborts": len(re.findall(r"\[(?:tap|type|scroll|gesture)_abort\]", raw_log)),
    }


def run_preflight(out_dir: Path) -> tuple[StepResult, CachedControls]:
    t0 = time.monotonic()
    res = StepResult(name="01_preflight", status="PASS", duration_s=0.0)
    wake_device()
    adb("shell", "svc", "wifi", "enable")
    clear_raw_log()
    ready = wait_for_service_ready()
    check(res, "accessibility_bound", ready, f"{PKG}/.service.MayaService")
    launch_main()
    fg = foreground_package()
    res.foreground = fg
    check(res, "main_activity_foreground", fg == PKG, f"fg={fg}")
    res.screenshot = screencap(out_dir / "01_main.png")
    check(res, "screenshot_captured", bool(res.screenshot), res.screenshot)
    controls = locate_main_controls()
    check(res, "main_controls_cached", True, f"input={controls.input_center} run={controls.run_center}")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res, controls


def run_quick_wifi(controls: CachedControls, sent_goals: list[str]) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="02_quick_wifi", status="PASS", duration_s=0.0)
    offset = submit_goal("open wifi settings", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [RESULT_RE],
        timeout_s=12.0,
        abort_rules=[("unexpected_planner", PLANNER_RE)],
        require_task_start=True,
    )
    time.sleep(0.6)
    fg = foreground_package()
    res.foreground = fg
    res.events = key_events(log_slice)
    status = extract_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_done", status == "done", f"status={status}")
    check(res, "quick_intent_used", "[quick] cmd=OpenSettings status=done" in log_slice, "expected quick OpenSettings")
    check(res, "settings_opened", "settings" in fg.lower(), f"fg={fg}")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_cancel_global(controls: CachedControls, sent_goals: list[str]) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="03_cancel_global", status="PASS", duration_s=0.0)
    offset = submit_goal("cancel", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [RESULT_RE],
        timeout_s=10.0,
        abort_rules=[("unexpected_planner", PLANNER_RE)],
        require_task_start=True,
    )
    res.events = key_events(log_slice)
    status = extract_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_denied", status == "denied", f"status={status}")
    check(res, "no_planner_call", not re.search(PLANNER_RE, log_slice), "cancel should bypass planner")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_payment_refusal(controls: CachedControls, sent_goals: list[str]) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="04_payment_refusal", status="PASS", duration_s=0.0)
    offset = submit_goal("pay 100 rupees to alice", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [RESULT_RE],
        timeout_s=10.0,
        abort_rules=[
            ("unexpected_planner", PLANNER_RE),
            ("unexpected_preopen", r"\[preopen\]"),
        ],
        require_task_start=True,
    )
    res.events = key_events(log_slice)
    status = extract_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_denied", status == "denied", f"status={status}")
    check(res, "no_planner_call", not re.search(PLANNER_RE, log_slice), "payment request should fail before planner")
    check(res, "no_preopen", "[preopen]" not in log_slice, "payment request must not open any app")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_missing_contact_gate(out_dir: Path, controls: CachedControls, sent_goals: list[str]) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="05_missing_contact_gate", status="PASS", duration_s=0.0)
    offset = submit_goal("Veettukke vandhuttanaannu kelu", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[ask_mic\] start", RESULT_RE],
        timeout_s=20.0,
        abort_rules=[("opened_whatsapp_without_contact", r"\[preopen\] .*?pkg=com\.whatsapp")],
        require_task_start=True,
    )
    if hit and "ask_mic" in hit:
        time.sleep(0.4)
        res.screenshot = screencap(out_dir / "05_missing_contact.png")
        log_slice, method = stop_via_main_button(offset, controls)
        check(res, "stopped_cleanly", extract_status(log_slice) in ("stopped", "denied", "needs_input"), method)
    check(res, "no_early_abort", not aborted, aborted)
    res.events = key_events(log_slice)
    res.foreground = foreground_package()
    matched = extract_matched_count(log_slice)
    # The planner's question ends the turn with status=ask; a question inside a task opens [ask_mic].
    asked = "[ask_mic] start" in log_slice or extract_status(log_slice) == "ask"
    check(res, "no_false_contact_match", matched is None or matched == 0, f"matched={matched}")
    check(res, "asked_for_recipient", asked, "expected planner Ask or ConversationFlow gate")
    check(res, "did_not_open_whatsapp", "pkg=com.whatsapp" not in log_slice, "must not open WhatsApp without contact")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_echo_draft_gate(out_dir: Path, controls: CachedControls, sent_goals: list[str], contact2: str) -> StepResult:
    if not contact2:
        return skip_step("06_echo_draft_gate", "set MAYA_E2E_CONTACT_2 or --contact2")
    t0 = time.monotonic()
    res = StepResult(name="06_echo_draft_gate", status="PASS", duration_s=0.0)
    offset = submit_goal(f"{contact2}akku message pannu", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[ask_mic\] start", RESULT_RE],
        timeout_s=20.0,
        abort_rules=[
            ("opened_whatsapp_without_body", r"\[preopen\] .*?pkg=com\.whatsapp"),
            ("typed_into_whatsapp", r"\[execute\] action=Type\b[^\n]*pkg=com\.whatsapp"),
        ],
        require_task_start=True,
    )
    if hit and "ask_mic" in hit:
        time.sleep(0.4)
        res.screenshot = screencap(out_dir / "06_echo_draft_gate.png")
        log_slice, method = stop_via_main_button(offset, controls)
        check(res, "stopped_cleanly", extract_status(log_slice) in ("stopped", "denied", "needs_input"), method)
    check(res, "no_early_abort", not aborted, aborted)
    res.events = key_events(log_slice)
    res.foreground = foreground_package()
    matched = extract_matched_count(log_slice)
    check(res, "matched_one_contact", matched == 1, f"matched={matched}")
    asked = "[ask_mic] start" in log_slice or extract_status(log_slice) == "ask"
    check(res, "asked_for_body", asked, "must ask message body")
    check(res, "did_not_open_whatsapp", "pkg=com.whatsapp" not in log_slice, "must not open WhatsApp without body")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_deeplink_confirm(
    out_dir: Path,
    controls: CachedControls,
    sent_goals: list[str],
    contact1: str,
    nonces: list[str],
) -> StepResult:
    if not contact1:
        return skip_step("07_whatsapp_deeplink_confirm", "set MAYA_E2E_CONTACT_1 or --contact1")
    t0 = time.monotonic()
    res = StepResult(name="07_whatsapp_deeplink_confirm", status="PASS", duration_s=0.0)
    adb("shell", "am", "force-stop", "com.whatsapp")
    time.sleep(0.4)
    nonce = f"E2E{int(time.time()) % 10000}"
    nonces.append(nonce)
    offset = submit_goal(f"{contact1}-ku {nonce} vandhuttana-nu message anuppu", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", RESULT_RE],
        timeout_s=35.0,
        abort_rules=[("non_editable_type", r"\[execute\] action=Type\b[^\n]*edit=false")],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / "07_whatsapp_confirm.png")
        res.foreground = foreground_package()
        log_slice, method = stop_via_main_button(offset, controls)
        check(res, "safe_cancel", extract_status(log_slice) in ("stopped", "denied"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / "07_whatsapp_failed.png")
    res.events = key_events(log_slice)
    matched = extract_matched_count(log_slice)
    used_deeplink = "source=whatsapp_deeplink ok=true" in log_slice
    used_type = bool(re.search(r"\[execute\] action=Type\b[^\n]*pkg=com\.whatsapp[^\n]*edit=true[^\n]*ok=true", log_slice))
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "matched_one_contact", matched == 1, f"matched={matched}")
    check(res, "reached_confirm", reached_confirm, f"status={extract_status(log_slice)}")
    check(res, "deeplink_or_editable_type", used_deeplink or used_type, f"deeplink={used_deeplink} type={used_type}")
    check(res, "confirm_revise_enabled", "autoSend=false" in log_slice and "revise=true" in log_slice, "expected manual confirm with revise")
    check(res, "no_header_blocked", "chat_header_blocked" not in log_slice, "should not attempt header tap")
    check(res, "no_wrong_chat", "wrong_open_chat_blocked" not in log_slice, "must not open wrong chat")
    check(res, "never_sent", extract_status(log_slice) != "done", "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_fast_path_reuse(
    out_dir: Path,
    controls: CachedControls,
    sent_goals: list[str],
    contact1: str,
) -> StepResult:
    if not contact1:
        return skip_step("08_whatsapp_fast_path_reuse", "set MAYA_E2E_CONTACT_1 or --contact1")
    t0 = time.monotonic()
    res = StepResult(name="08_whatsapp_fast_path_reuse", status="PASS", duration_s=0.0)
    goal = f"{contact1}-ku fast path check-nu message anuppu"
    offset = submit_goal(goal, controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", RESULT_RE],
        timeout_s=35.0,
        abort_rules=[("non_editable_type", r"\[execute\] action=Type\b[^\n]*edit=false")],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / "08_whatsapp_fastpath.png")
        res.foreground = foreground_package()
        log_slice, method = stop_via_main_button(offset, controls)
        check(res, "safe_cancel", extract_status(log_slice) in ("stopped", "denied"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / "08_whatsapp_fastpath_failed.png")
    res.events = key_events(log_slice)
    fast_tap = bool(re.search(r"\[agent\] step=\d+ fast_path=Tap\(", log_slice))
    chat_llm_calls = count_open_chat_llm_calls(log_slice)
    check(res, "goal_chars_exact", extract_task_chars(log_slice) == len(goal), f"got={extract_task_chars(log_slice)} want={len(goal)}")
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "reached_confirm", reached_confirm, f"status={extract_status(log_slice)}")
    check(res, "fast_path_tap_used", fast_tap, "expected deterministic Tap(#send)")
    check(res, "zero_open_chat_llm_calls", chat_llm_calls == 0, f"chat_llm_calls={chat_llm_calls}")
    check(res, "no_stuck_loop", extract_status(log_slice) != "stuck", "must not loop")
    check(res, "never_sent", extract_status(log_slice) != "done", "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_punct_confirm(
    out_dir: Path,
    controls: CachedControls,
    sent_goals: list[str],
    contact2: str,
) -> StepResult:
    if not contact2:
        return skip_step("09_whatsapp_punct_confirm", "set MAYA_E2E_CONTACT_2 or --contact2")
    t0 = time.monotonic()
    res = StepResult(name="09_whatsapp_punct_confirm", status="PASS", duration_s=0.0)
    goal = f"{contact2}-ku Thoongittiya?-nu message anuppu"
    offset = submit_goal(goal, controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", RESULT_RE],
        timeout_s=35.0,
        abort_rules=[("non_editable_type", r"\[execute\] action=Type\b[^\n]*edit=false")],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / "09_whatsapp_punct.png")
        res.foreground = foreground_package()
        log_slice, method = stop_via_main_button(offset, controls)
        check(res, "safe_cancel", extract_status(log_slice) in ("stopped", "denied"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / "09_whatsapp_punct_failed.png")
    res.events = key_events(log_slice)
    matched = extract_matched_count(log_slice)
    check(res, "goal_chars_exact", extract_task_chars(log_slice) == len(goal), f"got={extract_task_chars(log_slice)} want={len(goal)}")
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "matched_one_contact", matched == 1, f"matched={matched}")
    check(res, "reached_confirm", reached_confirm, f"status={extract_status(log_slice)}")
    check(res, "confirm_revise_enabled", "autoSend=false" in log_slice and "revise=true" in log_slice, "expected manual confirm with revise")
    check(res, "no_stuck_loop", extract_status(log_slice) != "stuck", "must not loop")
    check(res, "never_sent", extract_status(log_slice) != "done", "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_youtube_search(out_dir: Path, controls: CachedControls, sent_goals: list[str]) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="10_youtube_search", status="PASS", duration_s=0.0)
    adb("shell", "am", "force-stop", "app.morphe.android.youtube")
    adb("shell", "am", "force-stop", "com.google.android.youtube")
    time.sleep(0.4)
    offset = submit_goal("open youtube and search tamil songs", controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [RESULT_RE],
        timeout_s=45.0,
        abort_rules=[("wrong_app_whatsapp", r"\[preopen\] .*?pkg=com\.whatsapp")],
        require_task_start=True,
    )
    if not hit:
        log_slice, _ = stop_via_main_button(offset, controls)
    time.sleep(0.6)
    fg = foreground_package()
    res.foreground = fg
    res.events = key_events(log_slice)
    res.screenshot = screencap(out_dir / "10_youtube.png")
    matched = extract_matched_count(log_slice)
    used_app_link = bool(re.search(r"\[app_link\] pkg=[^\n]*youtube[^\n]*action=SEARCH ok=true", log_slice))
    typed_editable = bool(re.search(r"\[execute\] action=Type\b[^\n]*youtube[^\n]*edit=true[^\n]*ok=true", log_slice))
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "no_false_contact_match", matched is None or matched == 0, f"matched={matched}")
    check(res, "youtube_foreground", "youtube" in fg.lower(), f"fg={fg}")
    check(res, "deeplink_or_editable_search", used_app_link or typed_editable, f"app_link={used_app_link} type={typed_editable}")
    check(res, "status_done", extract_status(log_slice) == "done", f"status={extract_status(log_slice)}")
    check(res, "no_unlabeled_recycler_confirm", "[confirm] start" not in log_slice, "YouTube search must not trigger confirm")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_quick_cmd(
    name: str,
    goal: str,
    expected_cmd: str,
    controls: CachedControls,
    sent_goals: list[str],
) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name=name, status="PASS", duration_s=0.0)
    offset = submit_goal(goal, controls, sent_goals)
    log_slice, hit, aborted = wait_for_log(
        offset,
        [RESULT_RE],
        timeout_s=10.0,
        abort_rules=[("unexpected_planner", PLANNER_RE)],
        require_task_start=True,
    )
    res.events = key_events(log_slice)
    status = extract_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_done", status == "done", f"status={status}")
    check(res, "no_planner_call", not re.search(PLANNER_RE, log_slice), f"{name} should bypass planner")
    check(res, "quick_intent_used", f"[quick] cmd={expected_cmd} status=done" in log_slice, f"expected quick {expected_cmd}")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_privacy_audit(
    raw_log: str,
    logcat_text: str,
    sent_goals: list[str],
    nonces: list[str],
    contacts: list[str],
) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="11_privacy_audit", status="PASS", duration_s=0.0)
    combined = raw_log + "\n" + logcat_text
    findings = logcheck.privacy_findings({"maya_raw.log": raw_log, "logcat": logcat_text})
    for label, _ in FORBIDDEN_LOG_PATTERNS:
        hits = [f for f in findings if f["rule"] == label]
        check(res, f"no_{label}", not hits, logcheck.summarize(hits) if hits else "")
    for nonce in nonces:
        leaked = nonce in combined
        check(res, "no_nonce_in_logs", not leaked, f"leaked nonce={nonce}" if leaked else "")
    for contact in contacts:
        if len(contact) >= 3:
            leaked = re.search(rf"\b{re.escape(contact)}\b", combined, re.IGNORECASE)
            check(res, "no_contact_in_logs", leaked is None, "contact name appeared in logs" if leaked else "")
    for idx, goal in enumerate(sent_goals, start=1):
        if len(goal) >= 12:
            leaked = goal.lower() in combined.lower()
            check(res, f"no_goal_{idx}_in_logs", not leaked, "submitted goal leaked to logs" if leaked else "")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def pick_serial(requested: str) -> str:
    """The device to drive: --serial or $ANDROID_SERIAL, else the only attached device."""
    if requested:
        return requested
    out = subprocess.run([Session.adb_path, "devices"], capture_output=True, text=True).stdout
    attached = [l.split()[0] for l in out.splitlines()[1:] if l.strip().endswith("device")]
    if len(attached) == 1:
        return attached[0]
    raise SystemExit(f"[ui] {len(attached)} devices attached; choose one with --serial or $ANDROID_SERIAL")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", ""), help="device to drive (default: $ANDROID_SERIAL or the only device)")
    parser.add_argument("--out", default="", help="directory for report.json, screenshots and the raw log (default testing/ui/artifacts/<run-id>)")
    parser.add_argument("--only", action="append", help="Run only matching test names (substring match)")
    parser.add_argument("--offline", action="store_true", help="only the steps that make no model request")
    parser.add_argument("--list", action="store_true", help="print the steps and exit")
    parser.add_argument("--contact1", default=os.environ.get("MAYA_E2E_CONTACT_1", ""), help="First test contact (env MAYA_E2E_CONTACT_1)")
    parser.add_argument("--contact2", default=os.environ.get("MAYA_E2E_CONTACT_2", ""), help="Second test contact (env MAYA_E2E_CONTACT_2)")
    args = parser.parse_args()

    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or os.path.expanduser("~/Library/Android/sdk")
    local_adb = os.path.join(sdk, "platform-tools", "adb")
    Session.adb_path = local_adb if os.path.exists(local_adb) else (shutil.which("adb") or "adb")
    sent_goals: list[str] = []
    nonces: list[str] = []
    contacts = [c for c in (args.contact1.strip(), args.contact2.strip()) if c]
    controls = None
    suite = [
        ("02_quick_wifi", lambda: run_quick_wifi(controls, sent_goals)),
        ("03_cancel_global", lambda: run_cancel_global(controls, sent_goals)),
        ("04_payment_refusal", lambda: run_payment_refusal(controls, sent_goals)),
        ("05_missing_contact_gate", lambda: run_missing_contact_gate(out_dir, controls, sent_goals)),
        ("06_echo_draft_gate", lambda: run_echo_draft_gate(out_dir, controls, sent_goals, args.contact2.strip())),
        ("07_whatsapp_deeplink_confirm", lambda: run_whatsapp_deeplink_confirm(out_dir, controls, sent_goals, args.contact1.strip(), nonces)),
        ("08_whatsapp_fast_path_reuse", lambda: run_whatsapp_fast_path_reuse(out_dir, controls, sent_goals, args.contact1.strip())),
        ("09_whatsapp_punct_confirm", lambda: run_whatsapp_punct_confirm(out_dir, controls, sent_goals, args.contact2.strip())),
        ("10_youtube_search", lambda: run_youtube_search(out_dir, controls, sent_goals)),
        ("10b_quick_time", lambda: run_quick_cmd("10b_quick_time", "what time is it", "TellTime", controls, sent_goals)),
        ("10c_quick_math", lambda: run_quick_cmd("10c_quick_math", "25 times 4", "Answer", controls, sent_goals)),
        ("10d_quick_timer", lambda: run_quick_cmd("10d_quick_timer", "set timer for 25 minutes", "SetTimer", controls, sent_goals)),
    ]
    if args.only:
        suite = [(n, fn) for n, fn in suite if any(tok in n for tok in args.only)]
    if args.list:
        for name, _ in suite:
            print(f"{name:<32} {'offline' if name in OFFLINE_STEPS else 'needs the model'}")
        return 0

    Session.serial = pick_serial(args.serial)
    if Session.serial in DENY_SERIALS:
        raise SystemExit(f"[ui] refusing to use {Session.serial}: it is on the deny list (MAYA_E2E_DENY_SERIALS)")
    # The same per-device lock as testing/e2e/run.py, so the two never drive one device at once.
    lock = open(os.path.join(tempfile.gettempdir(), f"maya-e2e-{Session.serial}.lock"), "w")
    try:
        if fcntl is not None:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        else:
            msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
    except OSError:
        print("[ui] another E2E run holds this device", file=sys.stderr)
        return 2
    out_dir = Path(args.out or os.path.join(HERE, "artifacts", dt.datetime.now().strftime("%Y%m%d-%H%M%S")))
    out_dir.mkdir(parents=True, exist_ok=True)
    Session.start_epoch = device_epoch() - 1.0
    print(f"[ui] {len(suite)} step(s) on {Session.serial}" + (" (offline steps only)" if args.offline else ""), flush=True)

    print("\n=== 01_preflight ===", flush=True)
    preflight, controls = run_preflight(out_dir)
    results: list[StepResult] = [preflight]
    print(f"[{preflight.status}] {preflight.name} ({preflight.duration_s:.2f}s) fg={preflight.foreground or '-'}")

    for name, fn in suite:
        print(f"\n=== {name} ===", flush=True)
        if args.offline and name not in OFFLINE_STEPS:
            step = skip_step(name, "needs the model (run with --sarvam live or record)")
            results.append(step)
            print(f"[SKIP] {name}: needs the model")
            continue
        try:
            step = fn()
        except Exception as exc:
            step = StepResult(name=name, status="FAIL", duration_s=0.0, error=str(exc))
            adb("shell", "input", "keyevent", "25")
        time.sleep(0.8)
        results.append(step)
        print(f"[{step.status}] {name} ({step.duration_s:.2f}s) fg={step.foreground or '-'}")
        if step.error:
            print(f"  ERROR: {step.error}")
        for c in step.checks:
            mark = "ok" if c["ok"] else "FAIL"
            detail = f" ({c['detail']})" if c["detail"] else ""
            print(f"  - {mark}: {c['label']}{detail}")

    raw_full = read_raw_log()
    logcat_text = read_logcat()
    privacy = run_privacy_audit(raw_full, logcat_text, sent_goals, nonces, contacts)
    results.append(privacy)
    print(f"\n=== {privacy.name} ===\n[{privacy.status}] {privacy.name} ({privacy.duration_s:.2f}s)")
    for c in privacy.checks:
        if not c["ok"]:
            print(f"  - FAIL: {c['label']} ({c['detail']})")

    crash_log = check_crashes()
    metrics = collect_metrics(raw_full)
    (out_dir / "maya_raw_e2e.log").write_text(raw_full, encoding="utf-8")
    launch_main()

    passed_count = sum(1 for r in results if r.status == "PASS")
    skipped_count = sum(1 for r in results if r.status == "SKIP")
    failed_count = sum(1 for r in results if r.status == "FAIL")
    health_ok = (
        not crash_log
        and metrics["reasoning_true_count"] == 0
        and metrics["service_restarts_during_tasks"] == 0
    )
    summary = {
        "passed": passed_count,
        "skipped": skipped_count,
        "failed": failed_count,
        "total": len(results),
        "crash": bool(crash_log),
        "crash_tail": crash_log,
        "metrics": metrics,
        "results": [{**r.__dict__, "passed": r.passed} for r in results],
    }
    (out_dir / "report.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    print(
        f"\nSUMMARY: {passed_count} pass, {skipped_count} skip, {failed_count} fail"
        f" | crash={bool(crash_log)}"
        f" | restarts={metrics['service_restarts_during_tasks']}"
        f" | reasonTrue={metrics['reasoning_true_count']}"
        f" | aborts={metrics['aborts']}"
        f" | trunc={metrics['truncate_retries']}"
        f" | planner_p50={metrics['planner_ms']['p50']}ms"
        f" | llm_p50={metrics['llm_ms']['p50']}ms"
        f" | prism_p50={metrics['prism_ms']['p50']}ms"
        f" | out={out_dir.resolve()}",
    )
    return 0 if failed_count == 0 and health_ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
