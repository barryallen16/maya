#!/usr/bin/env python3
"""Single entry point for Maya's static guards (base design §11.1 K0.2). Standard library only."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import arch_android_guard  # noqa: E402
import arch_version_label_guard  # noqa: E402
import deps_guard  # noqa: E402
import pii_guard  # noqa: E402
import priv1_guard  # noqa: E402
import size_guard  # noqa: E402
import speaker_literal_guard  # noqa: E402

GUARDS = [
    ("deps", deps_guard.findings),
    ("size", size_guard.findings),
    ("arch6_android_imports", arch_android_guard.findings),
    ("arch7_version_labels", arch_version_label_guard.findings),
    ("priv1_telemetry_and_logs", priv1_guard.findings),
    ("priv6_pii", pii_guard.findings),
    ("speaker_literals", speaker_literal_guard.findings),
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
