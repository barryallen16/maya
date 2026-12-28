#!/usr/bin/env python3
"""Capture and navigate Android view hierarchies over ADB for a11y studies.

Usage:
  python a11y.py launch <package>
  python a11y.py dump <appdir> <label>          saves captures/<label>.xml, prints summary
  python a11y.py shot <appdir> <label>          saves captures/<label>.png
  python a11y.py tap-text <appdir> <substring>  tap first node whose text/desc contains it
  python a11y.py tap-id <appdir> <substring>    tap first node whose resource-id contains it
  python a11y.py tap-row <appdir> <n>           tap n-th clickable node with bounds (0-based)
  python a11y.py back
  python a11y.py keyevent <code>
  python a11y.py input <text>
  python a11y.py swipe-up | swipe-down
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

REMOTE = "/sdcard/a11y-study-dump.xml"


def adb(*args, capture=False):
    cmd = ["adb", *args]
    if capture:
        return subprocess.run(cmd, capture_output=True)
    r = subprocess.run(cmd, capture_output=True, text=True)
    return r.stdout.strip()


def dump_xml(appdir: str) -> ET.Element:
    adb("shell", f"uiautomator dump {REMOTE}", capture=True)
    out = adb("exec-out", "cat", REMOTE, capture=True)
    data = out.stdout
    end = data.rindex(b"</hierarchy>") + len(b"</hierarchy>")
    xml_bytes = data[:end]
    dest = Path(appdir) / "captures" / (Path(appdir).name + ".xml")
    dest.parent.mkdir(parents=True, exist_ok=True)
    dest.write_bytes(xml_bytes)
    return ET.fromstring(xml_bytes)


def center(bounds: str):
    m = re.findall(r"\d+", bounds)
    x1, y1, x2, y2 = map(int, m[:4])
    return (x1 + x2) // 2, (y1 + y2) // 2


def short_id(rid: str) -> str:
    return rid.split("/")[-1] if "/" in rid else rid


def summarize(root) -> str:
    lines = []

    def walk(node, depth):
        text = node.get("text") or ""
        desc = node.get("content-desc") or ""
        rid = short_id(node.get("resource-id") or "")
        cls = (node.get("class") or "").split(".")[-1]
        flags = ""
        if node.get("clickable") == "true":
            flags += " click"
        if node.get("scrollable") == "true":
            flags += " scroll"
        if node.get("selected") == "true":
            flags += " sel"
        label = text or desc
        if label or rid or flags:
            lines.append(
                f"{'  ' * depth}{cls} id={rid} {label!r}{flags} {node.get('bounds')}"
            )
        for ch in node:
            walk(ch, depth + 1)

    walk(root, 0)
    return "\n".join(lines)


def find(root, key, substr):
    hits = []
    for n in root.iter("node"):
        val = (n.get(key) or "") + " " + (n.get("content-desc") or "")
        if substr.lower() in val.lower() and n.get("bounds"):
            hits.append(n)
    hits.sort(key=lambda n: n.get("clickable") != "true")
    return hits[0] if hits else None


def tap_node(n):
    x, y = center(n.get("bounds"))
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(1.2)


def main():
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return
    cmd = args[0]
    if cmd == "launch":
        adb("shell", "monkey", "-p", args[1], "-c", "android.intent.category.LAUNCHER", "1", capture=True)
        time.sleep(2.5)
    elif cmd == "dump":
        appdir, label = args[1], args[2]
        root = dump_xml(appdir)
        cap = Path(appdir) / "captures"
        cap.mkdir(parents=True, exist_ok=True)
        (cap / f"{label}.xml").write_bytes(ET.tostring(root))
        text = summarize(root)
        (cap / f"{label}.txt").write_text(text, encoding="utf-8")
        print(text)
    elif cmd == "shot":
        appdir, label = args[1], args[2]
        cap = Path(appdir) / "captures"
        cap.mkdir(parents=True, exist_ok=True)
        out = adb("exec-out", "screencap", "-p", capture=True)
        (cap / f"{label}.png").write_bytes(out.stdout)
        print(f"saved {label}.png {len(out.stdout)} bytes")
    elif cmd == "tap-text":
        root = dump_xml(args[1])
        n = find(root, "text", args[2])
        print("tap", n.get("text") or n.get("content-desc"), n.get("bounds")) if n else print("NOT FOUND", args[2])
        if n:
            tap_node(n)
    elif cmd == "tap-id":
        root = dump_xml(args[1])
        n = None
        for cand in root.iter("node"):
            if args[2] in (cand.get("resource-id") or "") and cand.get("bounds"):
                n = cand
                break
        print("tap", n.get("resource-id"), n.get("bounds")) if n else print("NOT FOUND", args[2])
        if n:
            tap_node(n)
    elif cmd == "tap-row":
        root = dump_xml(args[1])
        rows = [n for n in root.iter("node") if n.get("clickable") == "true" and n.get("bounds") not in (None, "")]
        idx = int(args[2])
        n = rows[idx] if idx < len(rows) else None
        print("tap-row", idx, (n.get("text") or n.get("content-desc") or short_id(n.get("resource-id") or "")), n.get("bounds")) if n else print("NO ROW", idx)
        if n:
            tap_node(n)
    elif cmd == "back":
        adb("shell", "input", "keyevent", "4")
        time.sleep(1.2)
    elif cmd == "keyevent":
        adb("shell", "input", "keyevent", args[1])
        time.sleep(0.8)
    elif cmd == "input":
        adb("shell", "input", "text", args[1].replace(" ", "%s"))
        time.sleep(1.0)
    elif cmd in ("swipe-up", "swipe-down"):
        if cmd == "swipe-up":
            adb("shell", "input", "swipe", "540", "1800", "540", "800", "300")
        else:
            adb("shell", "input", "swipe", "540", "800", "540", "1800", "300")
        time.sleep(1.2)
    elif cmd == "focus":
        print(adb("shell", "dumpsys", "activity", "activities")[:0] or "")
        out = adb("shell", "dumpsys activity activities")
        for line in out.splitlines():
            if "topResumedActivity" in line or "ResumedActivity" in line:
                print(line.strip())
                break


if __name__ == "__main__":
    main()
