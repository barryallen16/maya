#!/usr/bin/env python3
"""ARCH-6 guard: no android.* import in core/** sources (§3.5, K0.2)."""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, line_findings, read_text  # noqa: E402

ANDROID_IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?android\.")


def findings(base=REPO):
    out = []
    for rel in iter_files(base, ("core",), suffixes=(".kt", ".java")):
        out.extend(line_findings(rel, ANDROID_IMPORT, read_text(base, rel), "ARCH-6: android.* import in core"))
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
