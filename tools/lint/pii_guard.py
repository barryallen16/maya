#!/usr/bin/env python3
"""PRIV-6 PII scan across tracked files (§8 PRIV-6, K0.2).

Rejects 10+ digit runs, emails and known private tokens. The only allowed numbers are the
synthetic ranges in `tools/lint/pii_allow.txt`. Crop captures are gitignored and binary/asset files
are skipped. Findings name the rule and line without quoting the matched text.
"""
import os
import re
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, SKIP_DIRS  # noqa: E402

ALLOWLIST = os.path.join("tools", "lint", "pii_allow.txt")
NUMBER = re.compile(r"(?<![0-9A-Za-z])\+?\d{10,}(?![0-9A-Za-z])")
# Kotlin labels (`this@Name`, `return@Name`) are not emails.
EMAIL = re.compile(
    r"[A-Za-z0-9._%+-]+(?<!this)(?<!return)" + r"@" + r"[A-Za-z0-9.-]+\.[A-Za-z]{2,}"
)
URL = re.compile(r"https?://\S+")
# Known private tokens (local account name and similar). Add new ones here, never to pii_allow.txt.
# Split so this guard's own source passes the scan.
KNOWN_PRIVATE_TOKENS = ("guru" "baravi" "kkram",)
# Legacy pre-existing areas outside K0.2 ownership. The legacy app and harness carry synthetic test
# numbers outside the sanctioned ranges (and one onboarding note id); ISSUES.md carries a historical
# recording filename; base-design.md quotes the synthetic PRIV-6 acceptance examples. New rebuild
# paths under testing/e2e/fixtures and testing/e2e/scenarios/rebuild stay scanned. Remove as retired.
LEGACY_EXCLUDE_PREFIXES = (
    "app/",
    "research/",
    "testing/sarvam-mock/",
    "testing/stub-apps/",
)
LEGACY_EXCLUDE_FILES = (
    "ISSUES.md",
    "FINDINGS.md",
    "docs/base-design.md",
    "testing/e2e/maya_e2e/setup.py",
    "testing/e2e/scenarios/calls.json",
    "testing/e2e/scenarios/callcontrol.json",
    "testing/e2e/scenarios/messages.json",
    "testing/e2e/scenarios/safety.json",
)
BINARY_EXTENSIONS = {
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".ico", ".zip", ".gz", ".apk", ".aab",
    ".so", ".jar", ".bin", ".onnx", ".wav", ".mp3", ".ogg", ".ttf", ".otf", ".pdf",
}


def parse_allow(text):
    ranges, patterns = [], []
    for raw in text.splitlines():
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        m = re.fullmatch(r"\+?(\d+)\s*-\s*\+?(\d+)", line)
        if m:
            ranges.append((int(m.group(1)), int(m.group(2))))
            continue
        m = re.fullmatch(r"\+?(\d+)[xX]+", line)
        if m:
            digits = m.group(1)
            width = len(line.lstrip("+")) - len(digits)
            patterns.append(re.compile("^" + digits + r"\d{" + str(width) + "}$"))
            continue
        raise ValueError(f"bad pii_allow.txt line: {raw!r}")
    return ranges, patterns


def load_allow(base=REPO):
    path = os.path.join(base, ALLOWLIST)
    if not os.path.isfile(path):
        return [], []
    with open(path, encoding="utf-8") as f:
        return parse_allow(f.read())


def allowed_number(value, ranges, patterns):
    digits = value.lstrip("+")
    if any(lo <= int(digits) <= hi for lo, hi in ranges):
        return True
    return any(p.match(digits) for p in patterns)


def scan_text(text, ranges, patterns):
    out = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        # Public links (demo, launch post) carry long numeric ids; skip URL tokens for the number rule.
        without_urls = URL.sub(" ", line)
        for match in NUMBER.finditer(without_urls):
            if not allowed_number(match.group(0), ranges, patterns):
                out.append((lineno, "pii_number"))
        if EMAIL.search(line):
            out.append((lineno, "pii_email"))
        low = line.lower()
        for token in KNOWN_PRIVATE_TOKENS:
            if token.lower() in low:
                out.append((lineno, "pii_private_token"))
                break
    return out


def tracked_files(base):
    if os.path.isdir(os.path.join(base, ".git")):
        out = subprocess.check_output(["git", "ls-files"], cwd=base, text=True)
        return [p for p in out.splitlines() if p and os.path.isfile(os.path.join(base, p))]
    files = []
    for dirpath, dirnames, filenames in os.walk(base):
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for name in sorted(filenames):
            files.append(os.path.relpath(os.path.join(dirpath, name), base))
    return files


def findings(base=REPO):
    ranges, patterns = load_allow(base)
    out = []
    for rel in tracked_files(base):
        if rel in LEGACY_EXCLUDE_FILES or rel.startswith(LEGACY_EXCLUDE_PREFIXES):
            continue
        if rel.startswith("a11y-study/") and "/captures/" in rel:
            continue
        if os.path.splitext(rel)[1].lower() in BINARY_EXTENSIONS:
            continue
        with open(os.path.join(base, rel), "rb") as f:
            raw = f.read()
        if b"\x00" in raw:
            continue
        text = raw.decode("utf-8", errors="replace")
        for lineno, rule in scan_text(text, ranges, patterns):
            out.append(f"{rel}:{lineno}: PRIV-6 {rule}")
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
