#!/usr/bin/env python3
"""Size guard: no Kotlin file over 1,000 lines in core/, platform/, build-logic/ (§3.2, K0.2).

The legacy app/ sources are excluded: they pre-date this cap and already contain files over 1,000
lines (MainActivity.kt 2328, AgentLoopTest.kt 1923, AudioIO.kt 1072).
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, read_text  # noqa: E402

MAX_LINES = 1000
SCOPE = ("core", "platform", "build-logic")
LEGACY_EXCLUDED = ("app/",)


def findings(base=REPO, max_lines=MAX_LINES):
    out = []
    for rel in iter_files(base, SCOPE, suffixes=(".kt",)):
        if rel.startswith(LEGACY_EXCLUDED):
            continue
        lines = len(read_text(base, rel).splitlines())
        if lines > max_lines:
            out.append(f"{rel}: {lines} lines exceeds the {max_lines}-line cap")
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
