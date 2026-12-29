#!/usr/bin/env python3
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import arch_android_guard
import arch_version_label_guard
import comments_guard
import deps_guard
import pii_guard
import priv1_guard
import size_guard
import speaker_literal_guard

GUARDS = [
    ("deps", deps_guard.findings),
    ("size", size_guard.findings),
    ("arch6_android_imports", arch_android_guard.findings),
    ("arch7_version_labels", arch_version_label_guard.findings),
    ("priv1_telemetry_and_logs", priv1_guard.findings),
    ("priv6_pii", pii_guard.findings),
    ("speaker_literals", speaker_literal_guard.findings),
    ("no_comments", comments_guard.findings),
]


def main():
    failed = False
    for name, guard in GUARDS:
        found = guard()
        if found:
            failed = True
            print(f"FAIL {name}")
            for line in found:
                print(f"  {line}")
        else:
            print(f"PASS {name}")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
