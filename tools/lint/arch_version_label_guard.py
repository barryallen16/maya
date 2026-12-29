#!/usr/bin/env python3
"""ARCH-7 guard: no version labels in Maya-owned identifiers, keys or file names (§3.5, K0.2).

Scope is the new code: core/**, platform/** and build-logic/**. External ids are allowed only in
`ExternalIds.kt` (any package) and in the literal allowlist `tools/lint/external_ids.txt`.
"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, read_text  # noqa: E402

SCOPE = ("core", "platform", "build-logic")
ALLOWLIST = os.path.join("tools", "lint", "external_ids.txt")
EXEMPT_BASENAME = "ExternalIds.kt"
# A token carrying a version label, e.g. v2, ModelV2, flow_v1_0, v2.5, model-v2.
VERSION_LABEL = re.compile(r"[A-Za-z0-9_]*[vV]\d+(?:[._]\d+)*[A-Za-z0-9_]*|\b[vV]\d+(?:\.\d+)*\b")
WORD = re.compile(r"[A-Za-z0-9_.:-]+")


def load_allowlist(base):
    path = os.path.join(base, ALLOWLIST)
    if not os.path.isfile(path):
        return set()
    entries = set()
    for line in read_text(base, ALLOWLIST).splitlines():
        value = line.split("#", 1)[0].strip()
        if value:
            entries.add(value)
    return entries


def _tokens(text):
    for match in VERSION_LABEL.finditer(text):
        start = match.start()
        while start > 0 and WORD.fullmatch(text[start - 1]):
            start -= 1
        end = match.end()
        while end < len(text) and WORD.fullmatch(text[end]):
            end += 1
        yield match.group(0), text[start:end]


def findings(base=REPO):
    out = []
    allow = load_allowlist(base)
    files = list(iter_files(base, SCOPE))
    for rel in files:
        name = os.path.basename(rel)
        if name != EXEMPT_BASENAME:
            for token, word in _tokens(name):
                if word not in allow:
                    out.append(f"{rel}: file name carries version label {token}")
        if not rel.endswith(".kt") or name == EXEMPT_BASENAME:
            continue
        text = read_text(base, rel)
        for lineno, line in enumerate(text.splitlines(), start=1):
            for token, word in _tokens(line):
                if word not in allow:
                    out.append(f"{rel}:{lineno}: version label {token} in Maya-owned identifier/key")
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
