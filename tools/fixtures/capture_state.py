import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import fixture

LOCKSCREEN_IDS = ("keyguard_clock_container", "keyguard_bottom_area")
BOUNDS_RE = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
UNSAFE_WORDS = re.compile(
    r"\b(pay|book|send|delete|remove|call|dial|logout|log\s+out|sign\s+out|order|checkout|confirm|submit|discard|buy|transfer|upi|uninstall|reset|clear\s+data)\b",
    re.IGNORECASE,
)


def structural_hash(xml_text, target_pkg=None):
    root = ET.fromstring(xml_text)
    sig = []
    for node in root.iter("node"):
        pkg = node.attrib.get("package", "")
        if target_pkg and pkg != target_pkg:
            continue
        vid = node.attrib.get("resource-id", "")
        cls = node.attrib.get("class", "")
        flags = (
            node.attrib.get("clickable", ""),
            node.attrib.get("editable", ""),
            node.attrib.get("scrollable", ""),
            node.attrib.get("checkable", ""),
        )
        sig.append(f"{pkg}|{cls}|{vid}|{''.join(f[:1] for f in flags)}")
    return hashlib.sha256("\n".join(sig).encode("utf-8")).hexdigest()[:16]


def inspect_xml(xml_text, target_pkg=None):
    root = ET.fromstring(xml_text)
    pkgs = set()
    lockscreen = False
    total = 0
    unlabeled_clickable = 0
    non_editable_inputs = 0
    for node in root.iter("node"):
        pkg = node.attrib.get("package", "")
        if pkg:
            pkgs.add(pkg)
        vid = node.attrib.get("resource-id", "")
        if any(marker in vid for marker in LOCKSCREEN_IDS):
            lockscreen = True
        if target_pkg and pkg != target_pkg:
            continue
        total += 1
        cls = node.attrib.get("class", "")
        clickable = node.attrib.get("clickable") == "true"
        editable = node.attrib.get("editable") == "true"
        text = (node.attrib.get("text") or "").strip()
        desc = (node.attrib.get("content-desc") or "").strip()
        if clickable and not text and not desc and not vid:
            unlabeled_clickable += 1
        if "EditText" in cls and not editable:
            non_editable_inputs += 1
    return {
        "packages": sorted(pkgs),
        "lockscreen": lockscreen,
        "targetNodes": total,
        "unlabeledClickable": unlabeled_clickable,
        "nonEditableInputs": non_editable_inputs,
        "structuralHash": structural_hash(xml_text, target_pkg),
    }


def dump_from_adb(device):
    remote = "/sdcard/maya_capture_state.xml"
    cmd_base = ["adb"] + (["-s", device] if device else [])
    subprocess.check_call(cmd_base + ["shell", "uiautomator", "dump", remote], stdout=subprocess.DEVNULL)
    with tempfile.NamedTemporaryFile(delete=False, suffix=".xml") as tmp:
        local = tmp.name
    try:
        subprocess.check_call(cmd_base + ["pull", remote, local], stdout=subprocess.DEVNULL)
        with open(local, encoding="utf-8") as handle:
            return handle.read()
    finally:
        subprocess.call(cmd_base + ["shell", "rm", "-f", remote], stdout=subprocess.DEVNULL)
        if os.path.exists(local):
            os.unlink(local)


def parse_bounds(bounds_str):
    match = BOUNDS_RE.fullmatch((bounds_str or "").strip())
    if not match:
        return None
    left, top, right, bottom = map(int, match.groups())
    if right <= left or bottom <= top:
        return None
    return left, top, right, bottom


def is_safe_to_probe(text, desc, view_id):
    blob = " ".join(part for part in (text, desc, view_id) if part)
    return not UNSAFE_WORDS.search(blob)


def extract_probe_targets(xml_text, target_pkg, limit=12):
    root = ET.fromstring(xml_text)
    targets = []
    seen_coords = set()
    for node in root.iter("node"):
        if node.attrib.get("package", "") != target_pkg:
            continue
        if node.attrib.get("clickable") != "true":
            continue
        bounds = parse_bounds(node.attrib.get("bounds"))
        if not bounds:
            continue
        text = (node.attrib.get("text") or "").strip()
        desc = (node.attrib.get("content-desc") or "").strip()
        vid = (node.attrib.get("resource-id") or "").strip()
        if not is_safe_to_probe(text, desc, vid):
            continue
        left, top, right, bottom = bounds
        cx, cy = (left + right) // 2, (top + bottom) // 2
        if (cx, cy) in seen_coords:
            continue
        seen_coords.add((cx, cy))
        targets.append({
            "x": cx,
            "y": cy,
            "viewId": vid,
            "class": node.attrib.get("class", ""),
            "label": (text or desc)[:40],
        })
        if len(targets) >= limit:
            break
    return targets


def tap_device(device, x, y, settle_s=1.5):
    cmd_base = ["adb"] + (["-s", device] if device else [])
    subprocess.check_call(cmd_base + ["shell", "input", "tap", str(x), str(y)], stdout=subprocess.DEVNULL)
    time.sleep(settle_s)


def back_device(device, settle_s=1.0):
    cmd_base = ["adb"] + (["-s", device] if device else [])
    subprocess.check_call(cmd_base + ["shell", "input", "keyevent", "4"], stdout=subprocess.DEVNULL)
    time.sleep(settle_s)


def probe_node(device, target_pkg, x, y, settle_s=1.5):
    before_xml = dump_from_adb(device)
    before_info = inspect_xml(before_xml, target_pkg=target_pkg)
    tap_device(device, x, y, settle_s=settle_s)
    after_xml = dump_from_adb(device)
    after_info = inspect_xml(after_xml, target_pkg=target_pkg)
    return {
        "proxy": "touch_tap",
        "x": x,
        "y": y,
        "beforeHash": before_info["structuralHash"],
        "afterHash": after_info["structuralHash"],
        "changed": after_info["structuralHash"] != before_info["structuralHash"],
        "stayedInPackage": target_pkg in after_info["packages"],
        "afterPackages": after_info["packages"],
    }


def crawl_app(device, target_pkg, app, out_dir, max_steps=6, settle_s=1.5, oem=None, api=None, app_version=None):
    os.makedirs(out_dir, exist_ok=True)
    seen = {}
    tapped = set()
    captured = []
    oracle = []
    for step in range(max_steps):
        xml_text = dump_from_adb(device)
        info = inspect_xml(xml_text, target_pkg=target_pkg)
        if info["lockscreen"] or target_pkg not in info["packages"]:
            oracle.append({"step": step, "action": "back", "reason": "left_package_or_lockscreen"})
            back_device(device, settle_s=settle_s)
            continue
        shash = info["structuralHash"]
        if shash not in seen:
            state_name = f"auto_{len(seen) + 1:02d}"
            seen[shash] = state_name
            out_path = os.path.join(out_dir, f"{app}_{state_name}.json")
            with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", delete=False, suffix=".xml") as tmp:
                tmp.write(xml_text)
                tmp_path = tmp.name
            try:
                rc = fixture.main([
                    "--input", tmp_path,
                    "--app", app,
                    "--state", state_name,
                    "--out", out_path,
                    *(["--oem", oem] if oem else []),
                    *(["--api", str(api)] if api is not None else []),
                    *(["--app-version", app_version] if app_version else []),
                ])
            finally:
                if os.path.exists(tmp_path):
                    os.unlink(tmp_path)
            if rc == 0:
                captured.append({"state": state_name, "out": out_path, "structuralHash": shash})
        targets = [t for t in extract_probe_targets(xml_text, target_pkg) if (shash, t["x"], t["y"]) not in tapped]
        if not targets:
            break
        target = targets[0]
        tapped.add((shash, target["x"], target["y"]))
        tap_device(device, target["x"], target["y"], settle_s=settle_s)
        after_xml = dump_from_adb(device)
        after_info = inspect_xml(after_xml, target_pkg=target_pkg)
        changed = after_info["structuralHash"] != shash
        stayed = target_pkg in after_info["packages"]
        oracle.append({
            "step": step,
            "state": seen[shash],
            "x": target["x"],
            "y": target["y"],
            "viewId": target["viewId"],
            "changed": changed,
            "stayedInPackage": stayed,
            "afterHash": after_info["structuralHash"],
        })
        if not stayed or changed:
            back_device(device, settle_s=settle_s)
    return {"ok": True, "states": captured, "oracle": oracle}


def dump_from_probe(device, name="capture_state"):
    cmd_base = ["adb"] + (["-s", device] if device else [])
    subprocess.check_call(
        cmd_base + [
            "shell", "am", "broadcast",
            "-a", "app.maya.probe.CAPTURE",
            "-n", "app.maya.probe/.CaptureReceiver",
            "--es", "name", name,
        ],
        stdout=subprocess.DEVNULL,
    )
    time.sleep(0.3)
    raw = subprocess.check_output(
        cmd_base + ["shell", "run-as", "app.maya.probe", "cat", f"files/dumps/{name}.json"],
        text=True,
        encoding="utf-8",
    )
    return raw


def structural_hash_json(raw_json, target_pkg=None):
    data = json.loads(raw_json)
    nodes = data.get("nodes", [])
    sig = []
    for node in nodes:
        pkg = node.get("pkg") or node.get("packageName") or ""
        if target_pkg and pkg != target_pkg:
            continue
        vid = node.get("viewId") or ""
        cls = node.get("cls") or node.get("className") or ""
        flags = (
            "t" if node.get("clickable") else "f",
            "t" if node.get("editable") else "f",
            "t" if node.get("scrollable") else "f",
            "t" if node.get("checkable") else "f",
        )
        sig.append(f"{pkg}|{cls}|{vid}|{''.join(flags)}")
    return hashlib.sha256("\n".join(sig).encode("utf-8")).hexdigest()[:16]


def inspect_payload(raw_text, source="uiautomator", target_pkg=None):
    if source == "probe":
        data = json.loads(raw_text)
        pkgs = set()
        lockscreen = False
        total = 0
        unlabeled_clickable = 0
        non_editable_inputs = 0
        for node in data.get("nodes", []):
            pkg = node.get("pkg") or node.get("packageName") or ""
            if pkg:
                pkgs.add(pkg)
            vid = node.get("viewId") or ""
            if any(marker in vid for marker in LOCKSCREEN_IDS):
                lockscreen = True
            if target_pkg and pkg != target_pkg:
                continue
            total += 1
            cls = node.get("cls") or node.get("className") or ""
            text = (node.get("text") or "").strip()
            desc = (node.get("desc") or "").strip()
            if node.get("clickable") and not text and not desc and not vid:
                unlabeled_clickable += 1
            if "EditText" in cls and not node.get("editable"):
                non_editable_inputs += 1
        return {
            "packages": sorted(pkgs),
            "lockscreen": lockscreen,
            "targetNodes": total,
            "unlabeledClickable": unlabeled_clickable,
            "nonEditableInputs": non_editable_inputs,
            "structuralHash": structural_hash_json(raw_text, target_pkg),
        }
    return inspect_xml(raw_text, target_pkg=target_pkg)


def main(argv=None):
    parser = argparse.ArgumentParser(description="Capture and structurally dedupe an app screen into a redacted fixture.")
    parser.add_argument("--device", default=None)
    parser.add_argument("--input", default=None)
    parser.add_argument("--source", choices=("uiautomator", "probe"), default="uiautomator")
    parser.add_argument("--pkg", required=True)
    parser.add_argument("--app", required=True)
    parser.add_argument("--state", default=None)
    parser.add_argument("--out", default=None)
    parser.add_argument("--out-dir", dest="out_dir", default=None)
    parser.add_argument("--probe-xy", dest="probe_xy", nargs=2, type=int, default=None)
    parser.add_argument("--crawl", action="store_true")
    parser.add_argument("--max-steps", dest="max_steps", type=int, default=6)
    parser.add_argument("--oem", default=None)
    parser.add_argument("--api", type=int, default=None)
    parser.add_argument("--app-version", dest="app_version", default=None)
    parser.add_argument("--seen-file", default=None)
    args = parser.parse_args(argv)

    if args.probe_xy is not None:
        result = probe_node(args.device, args.pkg, args.probe_xy[0], args.probe_xy[1])
        print(json.dumps(result))
        return 0

    if args.crawl:
        out_dir = args.out_dir or os.path.dirname(os.path.abspath(args.out or "fixtures"))
        result = crawl_app(
            args.device, args.pkg, args.app, out_dir,
            max_steps=args.max_steps, oem=args.oem, api=args.api, app_version=args.app_version,
        )
        print(json.dumps(result))
        return 0

    if not args.state or not args.out:
        parser.error("--state and --out are required unless --probe-xy or --crawl is set")

    if args.input:
        raw_text = open(args.input, encoding="utf-8").read()
    elif args.source == "probe":
        raw_text = dump_from_probe(args.device)
    else:
        raw_text = dump_from_adb(args.device)
    info = inspect_payload(raw_text, source=args.source, target_pkg=args.pkg)
    if info["lockscreen"]:
        print(json.dumps({"ok": False, "reason": "lockscreen", **info}))
        return 2
    if args.pkg not in info["packages"]:
        print(json.dumps({"ok": False, "reason": "wrong_package", "expected": args.pkg, **info}))
        return 2

    seen = set()
    if args.seen_file and os.path.isfile(args.seen_file):
        with open(args.seen_file, encoding="utf-8") as handle:
            seen = {line.strip() for line in handle if line.strip()}
    if info["structuralHash"] in seen:
        print(json.dumps({"ok": True, "duplicate": True, **info}))
        return 0

    suffix = ".json" if args.source == "probe" else ".xml"
    fixture_source = "service" if args.source == "probe" else "uiautomator"
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", delete=False, suffix=suffix) as tmp:
        tmp.write(raw_text)
        tmp_path = tmp.name
    try:
        rc = fixture.main([
            "--input", tmp_path,
            "--app", args.app,
            "--state", args.state,
            "--source", fixture_source,
            "--out", args.out,
            *(["--oem", args.oem] if args.oem else []),
            *(["--api", str(args.api)] if args.api is not None else []),
            *(["--app-version", args.app_version] if args.app_version else []),
        ])
    finally:
        if os.path.exists(tmp_path):
            os.unlink(tmp_path)
    if rc != 0:
        return rc
    if args.seen_file:
        with open(args.seen_file, "a", encoding="utf-8") as handle:
            handle.write(info["structuralHash"] + "\n")
    print(json.dumps({"ok": True, "duplicate": False, "out": args.out, **info}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
