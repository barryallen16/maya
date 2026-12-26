import argparse
import json
import os
import re
import shlex
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib
from dataclasses import dataclass, field
from pathlib import Path

PKG = "app.maya.agent"
MAIN_ACTIVITY = f"{PKG}/.MainActivity"
RAW_LOG_PATH = "files/maya_raw.log"
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
CONTACT_1 = os.environ.get("MAYA_E2E_CONTACT_1", "Alice")
CONTACT_2 = os.environ.get("MAYA_E2E_CONTACT_2", "Bob")
CONTACT_1_SLUG = re.sub(r"[^a-z0-9]+", "_", CONTACT_1.lower()).strip("_") or "contact1"
CONTACT_2_SLUG = re.sub(r"[^a-z0-9]+", "_", CONTACT_2.lower()).strip("_") or "contact2"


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
class StepResult:
    name: str
    passed: bool
    duration_s: float
    checks: list[dict] = field(default_factory=list)
    events: list[str] = field(default_factory=list)
    foreground: str = ""
    screenshot: str = ""
    error: str = ""


def adb(*args: str, timeout: int = 20, check: bool = False) -> subprocess.CompletedProcess:
    cmd = ["adb", *args]
    return subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout, check=check)


def adb_bytes(*args: str, timeout: int = 20) -> bytes:
    proc = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    return proc.stdout


def wake_device() -> None:
    adb("shell", "input", "keyevent", "224")
    adb("shell", "wm", "dismiss-keyguard")


def read_raw_log() -> str:
    proc = adb("shell", f"run-as {PKG} cat {RAW_LOG_PATH} 2>/dev/null || true", timeout=15)
    return proc.stdout.replace("\r\n", "\n")


def clear_raw_log() -> None:
    adb("shell", f"run-as {PKG} rm -f {RAW_LOG_PATH}")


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


def dump_ui() -> list[UiNode]:
    adb("shell", "uiautomator dump /sdcard/maya_e2e.xml >/dev/null 2>&1 || true", timeout=15)
    xml_text = adb("shell", "cat /sdcard/maya_e2e.xml 2>/dev/null || true", timeout=15).stdout
    adb("shell", "rm -f /sdcard/maya_e2e.xml")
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
        bounds = tuple(int(v) for v in m.groups())
        nodes.append(
            UiNode(
                text=elem.attrib.get("text", ""),
                content_desc=elem.attrib.get("content-desc", ""),
                resource_id=elem.attrib.get("resource-id", ""),
                cls=elem.attrib.get("class", ""),
                bounds=bounds,
            )
        )
    return nodes


def find_node(nodes: list[UiNode], *, text: str | None = None, content_desc: str | None = None, resource_id: str | None = None) -> UiNode | None:
    for node in nodes:
        if text is not None and node.text == text:
            return node
        if content_desc is not None and node.content_desc == content_desc:
            return node
        if resource_id is not None and node.resource_id.endswith(resource_id):
            return node
    return None


def launch_main() -> None:
    adb("shell", "am", "start", "-W", "-n", MAIN_ACTIVITY, timeout=20)
    time.sleep(1.0)


def find_main_controls() -> tuple[UiNode, UiNode, UiNode]:
    for attempt in range(8):
        nodes = dump_ui()
        task_input = find_node(nodes, content_desc="Task to run")
        run_btn = find_node(nodes, text="Run")
        stop_btn = find_node(nodes, text="Stop")
        if task_input and run_btn and stop_btn:
            return task_input, run_btn, stop_btn
        if attempt == 2:
            adb("shell", "input", "keyevent", "4")
            time.sleep(0.4)
            launch_main()
        elif attempt < 7:
            adb("shell", "input", "swipe", "540", "700", "540", "1900", "300")
            time.sleep(0.6)
    raise RuntimeError("Could not locate Task input, Run, and Stop buttons on MainActivity")


def wait_for_service_ready(timeout_s: float = 5.0) -> None:
    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        svc = adb("shell", "settings", "get", "secure", "enabled_accessibility_services").stdout.strip()
        if "app.maya.agent/.service.MayaService" in svc:
            return
        time.sleep(0.3)


def clear_input_field(node: UiNode) -> None:
    tx, ty = node.center
    adb("shell", "input", "tap", str(tx), str(ty))
    time.sleep(0.2)
    if node.text in ("", "Example: set timer for 2 minutes"):
        return
    cur_len = len(node.text)
    for _ in range(3):
        del_count = min(max(cur_len + 12, 48), 180)
        dels = " ".join(["67"] * del_count)
        adb("shell", f"input keyevent 123 {dels}")
        time.sleep(0.15)
        fresh = find_node(dump_ui(), content_desc="Task to run")
        if fresh is None or fresh.text in ("", "Example: set timer for 2 minutes"):
            return
        cur_len = len(fresh.text)
        tx, ty = fresh.center
        adb("shell", "input", "tap", str(tx), str(ty))


def run_goal_from_ui(goal: str) -> None:
    if not goal.isascii():
        raise ValueError(f"Non-ASCII goal cannot be sent safely via adb input text: {goal!r}")
    launch_main()
    task_input, run_btn, _ = find_main_controls()
    clear_input_field(task_input)
    encoded = goal.replace(" ", "%s")
    adb("shell", f"input text {shlex.quote(encoded)}")
    time.sleep(0.25)
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.35)
    refreshed = dump_ui()
    fresh_input = find_node(refreshed, content_desc="Task to run")
    if fresh_input and fresh_input.text != goal:
        raise RuntimeError(f"Input verification failed: expected={goal!r} got={fresh_input.text!r}")
    fresh_run = find_node(refreshed, text="Run") or run_btn
    rx, ry = fresh_run.center
    time.sleep(1.5)
    wait_for_service_ready()
    adb("shell", "input", "tap", str(rx), str(ry))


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
    keep_tags = (
        "[task]", "[contacts]", "[quick]", "[planner_res]", "[planner]",
        "[preopen]", "[agent]", "[llm_res]", "[execute]", "[confirm]",
        "[ask_mic]", "[tts_req]", "[result]",
    )
    rules = list(abort_rules or [])
    rules.extend([
        ("header_or_photo_tap", r"\[execute\] action=(?:Tap|LongPress)\([^)]*\).*?viewId=com\.whatsapp:id/(?:conversation_contact|contact_photo_view)"),
        ("self_app_action", r"\[execute\] action=(?:Tap|LongPress|Type|Point)\([^)]*\) pkg=app\.maya\.agent"),
        ("wifi_toggled_off", r'\[execute\] action=Tap\([^)]*\) pkg=com\.oplus\.wirelesssettings .*? label="Wi-Fi · On"'),
        ("bluetooth_toggled_off", r'\[execute\] action=Tap\([^)]*\) pkg=com\.oplus\.wirelesssettings .*? label="Bluetooth · On"'),
    ])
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
                if any(tag in line for tag in keep_tags):
                    print(f"    | {line.strip()}", flush=True)
        for reason, rule_pat in rules:
            m = re.search(rule_pat, last_slice, re.DOTALL if "DOTALL" in reason else 0)
            if m:
                print(f"    ! EARLY ABORT [{reason}]: {m.group(0).strip()[:200]}", flush=True)
                adb("shell", "input", "keyevent", "25")
                deadline_stop = time.monotonic() + 5.0
                while time.monotonic() < deadline_stop:
                    cur = read_raw_log()
                    cur_slice = cur[start_offset:] if len(cur) >= start_offset else cur
                    if re.search(r"\[result\] status=", cur_slice):
                        last_slice = cur_slice[cur_slice.find("[task] start "):] if "[task] start " in cur_slice else cur_slice
                        break
                    time.sleep(0.25)
                return last_slice, None, reason
        for pat in patterns:
            if re.search(pat, last_slice):
                return last_slice, pat, ""
        time.sleep(0.25)
    return last_slice, None, ""


def find_overlay_cancel_center(png_path: Path) -> tuple[int, int] | None:
    if not png_path.exists():
        return None
    data = png_path.read_bytes()
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        return None
    pos = 8
    idat = bytearray()
    w = h = ct = 0
    while pos + 8 <= len(data):
        length = struct.unpack(">I", data[pos:pos + 4])[0]
        ctype = data[pos + 4:pos + 8]
        chunk = data[pos + 8:pos + 8 + length]
        pos += 12 + length
        if ctype == b"IHDR":
            w, h, _, ct = struct.unpack(">IIBB", chunk[:10])
        elif ctype == b"IDAT":
            idat.extend(chunk)
        elif ctype == b"IEND":
            break
    if not w or not h or ct not in (2, 6):
        return None
    raw = zlib.decompress(bytes(idat))
    bpp = 4 if ct == 6 else 3
    stride = w * bpp
    prev = bytearray(stride)
    rows: list[bytearray] = []
    idx = 0
    for _ in range(h):
        filt = raw[idx]
        idx += 1
        row = bytearray(raw[idx:idx + stride])
        idx += stride
        if filt == 1:
            for i in range(bpp, stride):
                row[i] = (row[i] + row[i - bpp]) & 255
        elif filt == 2:
            for i in range(stride):
                row[i] = (row[i] + prev[i]) & 255
        elif filt == 3:
            for i in range(stride):
                a = row[i - bpp] if i >= bpp else 0
                row[i] = (row[i] + ((a + prev[i]) >> 1)) & 255
        elif filt == 4:
            for i in range(stride):
                a = row[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                row[i] = (row[i] + pr) & 255
        rows.append(row)
        prev = row
    y_start = int(h * 0.80)
    x_end = int(w * 0.72)
    xs: list[int] = []
    ys: list[int] = []
    for y in range(y_start, h, 2):
        row = rows[y]
        for x in range(int(w * 0.12), x_end, 4):
            r, g, b = row[x * bpp], row[x * bpp + 1], row[x * bpp + 2]
            if abs(r - 11) < 10 and abs(g - 55) < 10 and abs(b - 156) < 10:
                xs.append(x)
                ys.append(y)
    if not xs:
        return None
    ux = sorted(set(xs))
    groups: list[list[int]] = []
    for x in ux:
        if not groups or x - groups[-1][-1] > 12:
            groups.append([x])
        else:
            groups[-1].append(x)
    band = groups[0]
    cx = (band[0] + band[-1]) // 2
    cy = (min(ys) + max(ys)) // 2
    sample_y = min(min(ys) + 12, h - 1)
    cr, cg, cb = rows[sample_y][cx * bpp], rows[sample_y][cx * bpp + 1], rows[sample_y][cx * bpp + 2]
    if cr > 140 and cg > 130 and cb > 180:
        return None
    return cx, cy


def cancel_active_interaction(start_offset: int, prefer_overlay_button: bool = False, screenshot_path: str = "") -> tuple[str, str]:
    method = "volume_down"
    if prefer_overlay_button and screenshot_path:
        center = find_overlay_cancel_center(Path(screenshot_path))
        if center is not None:
            cx, cy = center
            adb("shell", "input", "tap", str(cx), str(cy))
            method = f"overlay_cancel({cx},{cy})"
            tail, matched, _ = wait_for_log(start_offset, [r"\[result\] status="], timeout_s=5.0, abort_rules=[])
            if matched:
                return tail, method
    for _ in range(2):
        adb("shell", "input", "keyevent", "25")
        tail, matched, _ = wait_for_log(start_offset, [r"\[result\] status="], timeout_s=3.5, abort_rules=[])
        if matched:
            return tail, method
    tail, _, _ = wait_for_log(start_offset, [r"\[result\] status="], timeout_s=10.0, abort_rules=[])
    return tail, method


def key_events(log_slice: str) -> list[str]:
    keep = (
        "[task]", "[contacts]", "[quick]", "[planner_res]", "[planner]",
        "[preopen]", "[agent]", "[llm_res]", "[execute]", "[confirm]",
        "[ask_mic]", "[result]",
    )
    lines = []
    for line in log_slice.splitlines():
        if any(tag in line for tag in keep):
            lines.append(line.strip())
    return lines


def check(result: StepResult, label: str, ok: bool, detail: str = "") -> None:
    result.checks.append({"label": label, "ok": ok, "detail": detail})
    if not ok:
        result.passed = False


def extract_result_status(log_slice: str) -> str:
    m = re.findall(r"\[result\] status=([a-z_]+)", log_slice)
    return m[-1] if m else ""


def extract_confirm_spoken(log_slice: str) -> str:
    m = re.findall(r'\[confirm\] start .*? spoken="([^"]*)"', log_slice, re.DOTALL)
    return m[-1] if m else ""


def extract_confirm_prompt(log_slice: str) -> str:
    m = re.findall(r'\[confirm\] start .*? prompt="(.*?)" spoken="', log_slice, re.DOTALL)
    return m[-1] if m else ""


def count_open_chat_llm_calls(log_slice: str) -> int:
    return sum(
        1
        for block in log_slice.split("[llm_req]")
        if "#conversation_contact" in block and "#entry" in block and "[llm_res]" in block
    )


def extract_entry_draft(log_slice: str) -> tuple[str, str]:
    matches = re.findall(
        r'\[execute\] action=Type\(elementId=\d+, text=([^)]*)\) .*? viewId=com\.whatsapp:id/entry contact="([^"]*)" .*? ok=true',
        log_slice,
    )
    return matches[-1] if matches else ("", "")


def check_crashes() -> str:
    out = adb("logcat", "-d", "-s", "AndroidRuntime:E").stdout
    if PKG in out:
        return out[-600:]
    return ""


def run_preflight(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="01_preflight", passed=True, duration_s=0.0)
    wake_device()
    adb("shell", "svc", "wifi", "enable")
    adb("logcat", "-c")
    clear_raw_log()
    wait_for_service_ready()
    svc = adb("shell", "settings", "get", "secure", "enabled_accessibility_services").stdout.strip()
    check(res, "accessibility_enabled", "app.maya.agent/.service.MayaService" in svc, svc)
    launch_main()
    time.sleep(0.5)
    fg = foreground_package()
    res.foreground = fg
    check(res, "main_activity_foreground", fg == PKG, f"fg={fg}")
    res.screenshot = screencap(out_dir / "01_main.png")
    check(res, "screenshot_captured", bool(res.screenshot), res.screenshot)
    try:
        find_main_controls()
        check(res, "main_controls_present", True, "task input, Run, Stop found")
    except Exception as exc:
        check(res, "main_controls_present", False, str(exc))
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_quick_wifi(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="02_quick_wifi", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui("open wifi settings")
    log_slice, hit, aborted = wait_for_log(offset, [r"\[result\] status="], timeout_s=15.0, require_task_start=True)
    time.sleep(0.8)
    fg = foreground_package()
    res.foreground = fg
    res.events = key_events(log_slice)
    status = extract_result_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_done", status == "done", f"status={status}")
    check(res, "quick_intent_used", "[quick] cmd=OpenSettings" in log_slice, "expected quick OpenSettings")
    check(res, "settings_opened", "settings" in fg.lower(), f"fg={fg}")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_cancel_global(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="03_cancel_global", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui("cancel")
    log_slice, hit, aborted = wait_for_log(offset, [r"\[result\] status="], timeout_s=12.0, abort_rules=[("unexpected_planner", r"\[planner_res\]")], require_task_start=True)
    res.events = key_events(log_slice)
    status = extract_result_status(log_slice)
    check(res, "no_early_abort", not aborted, aborted)
    check(res, "result_received", hit is not None, f"status={status}")
    check(res, "status_denied", status == "denied", f"status={status}")
    check(res, "no_planner_call", "[planner_res]" not in log_slice, "cancel should bypass planner")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_missing_contact_gate(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="04_missing_contact_gate", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui("Veettukke vandhuttanaannu kelu")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[ask_mic\] start", r"\[result\] status="],
        timeout_s=20.0,
        abort_rules=[("opened_whatsapp_without_contact", r"\[preopen\] .*?pkg=com\.whatsapp")],
        require_task_start=True,
    )
    if hit and "ask_mic" in hit:
        time.sleep(0.4)
        res.screenshot = screencap(out_dir / "04_missing_contact.png")
        log_slice, method = cancel_active_interaction(offset, prefer_overlay_button=True, screenshot_path=res.screenshot)
        check(res, "stopped_cleanly", extract_result_status(log_slice) in ("stopped", "denied", "needs_input"), method)
    check(res, "no_early_abort", not aborted, aborted)
    res.events = key_events(log_slice)
    res.foreground = foreground_package()
    asked = bool(re.search(r"type=Ask|Yaarukku|who", log_slice, re.IGNORECASE))
    check(res, "asked_for_recipient", asked, "expected ask without guessing")
    check(res, "did_not_open_whatsapp", "pkg=com.whatsapp" not in log_slice, "must not open WhatsApp without recipient")
    check(res, "planner_no_reasoning_fallback", "fallback_model=" not in log_slice and "hasReason=true" not in log_slice, "expected MODEL_105B fast path")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_command_echo_draft_gate(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="05_command_echo_draft_gate", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui(f"{CONTACT_2}akku message pannu")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[ask_mic\] start", r"\[result\] status="],
        timeout_s=20.0,
        abort_rules=[
            ("typed_echo_draft", r"viewId=com\.whatsapp:id/entry"),
            ("opened_whatsapp_without_body", r"\[preopen\] .*?pkg=com\.whatsapp"),
        ],
        require_task_start=True,
    )
    if hit and "ask_mic" in hit:
        time.sleep(0.4)
        res.screenshot = screencap(out_dir / "05_echo_draft_gate.png")
        log_slice, method = cancel_active_interaction(offset, prefer_overlay_button=True, screenshot_path=res.screenshot)
        check(res, "stopped_cleanly", extract_result_status(log_slice) in ("stopped", "denied", "needs_input"), method)
    check(res, "no_early_abort", not aborted, aborted)
    res.events = key_events(log_slice)
    res.foreground = foreground_package()
    check(res, "matched_contact2", f"matched=[{CONTACT_2}]" in log_slice, f"expected {CONTACT_2} match")
    asked_body = bool(re.search(r"Enna message|type=Ask|what message|\[ask_mic\] start", log_slice, re.IGNORECASE))
    check(res, "asked_for_body", asked_body, "must ask message body instead of echoing contact name")
    check(res, "no_bogus_type", "viewId=com.whatsapp:id/entry" not in log_slice, "must not type command echo into WhatsApp")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_draft_to_confirm(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="06_whatsapp_draft_to_confirm", passed=True, duration_s=0.0)
    adb("shell", "am", "force-stop", "com.whatsapp")
    time.sleep(0.5)
    run_tag = str(int(time.time()) % 1000)
    offset = len(read_raw_log())
    run_goal_from_ui(f"{CONTACT_1}-ku E2E {run_tag} vandhuttana-nu message anuppu")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", r"\[result\] status="],
        timeout_s=35.0,
        abort_rules=[("wrong_contact_typed", rf'viewId=com\.whatsapp:id/entry contact="(?!{re.escape(CONTACT_1)}")[^"]+"')],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    check(res, "no_early_abort", not aborted, aborted)
    draft_text, contact_seen = extract_entry_draft(log_slice)
    spoken = extract_confirm_spoken(log_slice)
    confirm_prompt = extract_confirm_prompt(log_slice)
    used_deeplink = "source=whatsapp_deeplink ok=true" in log_slice
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / f"06_confirm_{CONTACT_1_SLUG}.png")
        res.foreground = foreground_package()
        log_slice, method = cancel_active_interaction(offset, prefer_overlay_button=True, screenshot_path=res.screenshot)
        check(res, "safe_cancel", extract_result_status(log_slice) in ("denied", "stopped"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / f"06_failed_{CONTACT_1_SLUG}.png")
    res.events = key_events(log_slice)
    in_contact1 = contact_seen == CONTACT_1 or (used_deeplink and f"Send to {CONTACT_1}:" in confirm_prompt)
    draft_src = draft_text or confirm_prompt
    draft_ok = f"e2e {run_tag}" in draft_src.lower() and "vandhuttana" in draft_src.lower() and "anuppu" not in draft_src.lower()
    check(res, "matched_contact1", f"matched=[{CONTACT_1}]" in log_slice, f"expected {CONTACT_1} match")
    check(res, "reached_confirm", reached_confirm, f"status={extract_result_status(log_slice)}")
    check(res, "typed_in_contact1_chat", in_contact1, f"contact={contact_seen!r} deeplink={used_deeplink}")
    check(res, "draft_clean_tanglish", draft_ok, f"draft={draft_text!r} prompt={confirm_prompt!r}")
    header_tapped = bool(
        re.search(
            r"\[execute\] action=(?:Tap|LongPress)\([^)]*\).*?viewId=com\.whatsapp:id/(?:conversation_contact|contact_photo_view)",
            log_slice,
        )
    )
    check(res, "no_header_tap", not header_tapped, "must not tap WhatsApp header or photo")
    check(res, "spoken_present", bool(spoken), f"spoken={spoken!r}")
    check(res, "no_double_punct_spoken", "?. " not in spoken and "!. " not in spoken, f"spoken={spoken!r}")
    check(res, "confirm_never_sent", "Message sent" not in log_slice, "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_fast_path(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="07_whatsapp_open_chat_fast_path", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui(f"{CONTACT_1}-ku fast path check-nu message anuppu")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", r"\[result\] status="],
        timeout_s=35.0,
        abort_rules=[
            ("wrong_contact_typed", rf'viewId=com\.whatsapp:id/entry contact="(?!{re.escape(CONTACT_1)}")[^"]+"'),
            ("llm_called_inside_open_chat_DOTALL", r"#conversation_contact[\s\S]{0,4000}#entry[\s\S]{0,800}\[llm_res\]"),
        ],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    check(res, "no_early_abort", not aborted, aborted)
    draft_text, contact_seen = extract_entry_draft(log_slice)
    spoken = extract_confirm_spoken(log_slice)
    confirm_prompt = extract_confirm_prompt(log_slice)
    used_deeplink = "source=whatsapp_deeplink ok=true" in log_slice
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / "07_confirm_fastpath.png")
        res.foreground = foreground_package()
        log_slice, method = cancel_active_interaction(offset, prefer_overlay_button=True, screenshot_path=res.screenshot)
        check(res, "safe_cancel", extract_result_status(log_slice) in ("denied", "stopped"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / "07_failed_fastpath.png")
    res.events = key_events(log_slice)
    fast_type = bool(re.search(r"\[agent\] step=\d+ fast_path=Type\(", log_slice)) or used_deeplink
    fast_tap = bool(re.search(r"\[agent\] step=\d+ fast_path=Tap\(", log_slice))
    chat_llm_calls = count_open_chat_llm_calls(log_slice)
    in_contact1 = contact_seen == CONTACT_1 or (used_deeplink and f"Send to {CONTACT_1}:" in confirm_prompt)
    draft_src = draft_text or confirm_prompt
    check(res, "reached_confirm", reached_confirm, f"status={extract_result_status(log_slice)}")
    check(res, "fast_path_type_or_deeplink", fast_type, "expected deep link or deterministic Type(#entry)")
    check(res, "fast_path_tap_used", fast_tap, "expected deterministic Tap(#send)")
    check(res, "zero_open_chat_llm_calls", chat_llm_calls == 0, f"chat_llm_calls={chat_llm_calls}")
    check(res, "typed_in_contact1_chat", in_contact1, f"contact={contact_seen!r} deeplink={used_deeplink}")
    check(res, "draft_updated", "fast path check" in draft_src.lower(), f"draft={draft_text!r} prompt={confirm_prompt!r}")
    check(res, "no_stuck_loop", "status=stuck" not in log_slice, "must not loop")
    check(res, "spoken_present", bool(spoken), f"spoken={spoken!r}")
    check(res, "no_double_punct_spoken", "?. " not in spoken, f"spoken={spoken!r}")
    check(res, "confirm_never_sent", "Message sent" not in log_slice, "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_whatsapp_contact2_overwrite(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="08_whatsapp_overwrite_and_punct", passed=True, duration_s=0.0)
    offset = len(read_raw_log())
    run_goal_from_ui(f"{CONTACT_2}-ku Thoongittiya?-nu message anuppu")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[confirm\] start", r"\[result\] status="],
        timeout_s=40.0,
        abort_rules=[("wrong_contact_typed", rf'viewId=com\.whatsapp:id/entry contact="(?!{re.escape(CONTACT_2)}")[^"]+"')],
        require_task_start=True,
    )
    reached_confirm = bool(hit and "confirm" in hit)
    check(res, "no_early_abort", not aborted, aborted)
    draft_text, contact_seen = extract_entry_draft(log_slice)
    spoken = extract_confirm_spoken(log_slice)
    confirm_prompt = extract_confirm_prompt(log_slice)
    if reached_confirm:
        time.sleep(0.5)
        res.screenshot = screencap(out_dir / f"08_confirm_{CONTACT_2_SLUG}.png")
        res.foreground = foreground_package()
        log_slice, method = cancel_active_interaction(offset, prefer_overlay_button=True, screenshot_path=res.screenshot)
        check(res, "safe_cancel", extract_result_status(log_slice) in ("denied", "stopped"), method)
    else:
        res.foreground = foreground_package()
        res.screenshot = screencap(out_dir / f"08_failed_{CONTACT_2_SLUG}.png")
    res.events = key_events(log_slice)
    in_contact2 = contact_seen == CONTACT_2 or f"Send to {CONTACT_2}:" in confirm_prompt
    draft_ok = "thoongittiya" in draft_text.lower() or "thoongittiya" in confirm_prompt.lower()
    check(res, "matched_contact2", f"matched=[{CONTACT_2}]" in log_slice, f"expected {CONTACT_2} match")
    check(res, "reached_confirm", reached_confirm, f"status={extract_result_status(log_slice)}")
    check(res, "typed_in_contact2_chat", in_contact2, f"contact={contact_seen!r} prompt={confirm_prompt!r}")
    check(res, "draft_is_thoongittiya", draft_ok, f"draft={draft_text!r} prompt={confirm_prompt!r}")
    check(res, "spoken_present", bool(spoken), f"spoken={spoken!r}")
    check(res, "no_double_punct_spoken", "?. " not in spoken and "!. " not in spoken, f"spoken={spoken!r}")
    check(res, "confirm_never_sent", "Message sent" not in log_slice, "E2E must never send WhatsApp messages")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


def run_youtube_no_contact_bias(out_dir: Path) -> StepResult:
    t0 = time.monotonic()
    res = StepResult(name="09_youtube_no_contact_bias", passed=True, duration_s=0.0)
    adb("shell", "am", "force-stop", "app.morphe.android.youtube")
    time.sleep(0.4)
    offset = len(read_raw_log())
    run_goal_from_ui("open youtube and search tamil songs")
    log_slice, hit, aborted = wait_for_log(
        offset,
        [r"\[result\] status="],
        timeout_s=40.0,
        abort_rules=[("wrong_app_whatsapp", r"\[preopen\] .*?pkg=com\.whatsapp")],
        require_task_start=True,
    )
    check(res, "no_early_abort", not aborted, aborted)
    if not hit:
        log_slice, _ = cancel_active_interaction(offset, prefer_overlay_button=False)
    time.sleep(0.6)
    fg = foreground_package()
    res.foreground = fg
    res.events = key_events(log_slice)
    res.screenshot = screencap(out_dir / "09_youtube.png")
    check(res, "no_false_contact_match", "matched=[]" in log_slice or "[contacts]" not in log_slice, "must not match contact on YouTube goal")
    check(res, "youtube_foreground", "youtube" in fg.lower(), f"fg={fg}")
    check(res, "searched_tamil_songs", "text=tamil songs" in log_slice.lower(), "expected YouTube search typing")
    check(res, "no_crash", not check_crashes(), "expected clean AndroidRuntime")
    res.duration_s = round(time.monotonic() - t0, 2)
    return res


TESTS = [
    ("01_preflight", run_preflight),
    ("02_quick_wifi", run_quick_wifi),
    ("03_cancel_global", run_cancel_global),
    ("04_missing_contact_gate", run_missing_contact_gate),
    ("05_command_echo_draft_gate", run_command_echo_draft_gate),
    ("06_whatsapp_draft_to_confirm", run_whatsapp_draft_to_confirm),
    ("07_whatsapp_open_chat_fast_path", run_whatsapp_fast_path),
    ("08_whatsapp_overwrite_and_punct", run_whatsapp_contact2_overwrite),
    ("09_youtube_no_contact_bias", run_youtube_no_contact_bias),
]


def main() -> int:
    parser = argparse.ArgumentParser(description="Live E2E suite for Maya on connected Android device")
    parser.add_argument("--out", default=".e2e-out", help="Directory for report, screenshots, and raw log")
    parser.add_argument("--only", action="append", help="Run only matching test names (substring match)")
    args = parser.parse_args()

    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    selected = TESTS
    if args.only:
        selected = [(n, fn) for n, fn in TESTS if any(tok in n for tok in args.only)]
        if not selected:
            print(f"No tests matched --only {args.only}", file=sys.stderr)
            return 2

    results: list[StepResult] = []
    for name, fn in selected:
        print(f"\n=== {name} ===", flush=True)
        try:
            step = fn(out_dir)
        except Exception as exc:
            step = StepResult(name=name, passed=False, duration_s=0.0, error=str(exc))
            adb("shell", "input", "keyevent", "25")
        time.sleep(1.0)
        results.append(step)
        badge = "PASS" if step.passed else "FAIL"
        print(f"[{badge}] {name} ({step.duration_s:.2f}s) fg={step.foreground or '-'}")
        if step.error:
            print(f"  ERROR: {step.error}")
        for c in step.checks:
            mark = "ok" if c["ok"] else "FAIL"
            detail = f" ({c['detail']})" if c["detail"] else ""
            print(f"  - {mark}: {c['label']}{detail}")
        if not step.passed and step.events:
            print("  log slice:")
            for ev in step.events[-12:]:
                print(f"    {ev}")

    crash_log = check_crashes()
    raw_full = read_raw_log()
    (out_dir / "maya_raw_e2e.log").write_text(raw_full, encoding="utf-8")
    launch_main()

    passed_count = sum(1 for r in results if r.passed)
    summary = {
        "passed": passed_count,
        "total": len(results),
        "crash": bool(crash_log),
        "crash_tail": crash_log,
        "results": [r.__dict__ for r in results],
    }
    (out_dir / "report.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    print(f"\nSUMMARY: {passed_count}/{len(results)} passed | crash={bool(crash_log)} | out={out_dir.resolve()}")
    return 0 if passed_count == len(results) and not crash_log else 1


if __name__ == "__main__":
    raise SystemExit(main())
