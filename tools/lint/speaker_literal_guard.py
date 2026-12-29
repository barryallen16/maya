#!/usr/bin/env python3
"""Speaker-literal lint: no string literal passed directly to Speaker.say / OverlayPort (K0.2).

Scope is the new code (core/**, platform/**); the legacy app/ is excluded. The phrase renderer
(`core/speech/`) is the sole place allowed to turn phrase ids into literals.
"""
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, read_text  # noqa: E402

SCOPE = ("core", "platform")
RENDERER_PREFIX = os.path.join("core", "speech") + os.sep
LEGACY_EXCLUDED = ("app/",)
RULES = [
    ("speaker_literal", re.compile(r"\b\w*[Ss]peaker\w*\s*\.\s*say\s*\([^)\n]*\"")),
    ("overlay_literal", re.compile(r"\b\w*[Oo]verlay[Pp]ort\w*\s*\.\s*\w+\s*\([^)\n]*\"")),
]


def findings(base=REPO):
    out = []
    for rel in iter_files(base, SCOPE, suffixes=(".kt",)):
        if rel.startswith(LEGACY_EXCLUDED) or rel.startswith(RENDERER_PREFIX):
            continue
        text = read_text(base, rel)
        for lineno, line in enumerate(text.splitlines(), start=1):
            for rule, pattern in RULES:
                if pattern.search(line):
                    out.append(f"{rel}:{lineno}: {rule}: string literal passed to Speaker/OverlayPort")
                    break
    return out


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
