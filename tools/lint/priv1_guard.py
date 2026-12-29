#!/usr/bin/env python3
"""PRIV-1 harness: telemetry schema and content-bearing log calls (§8 PRIV-1, K0.2).

Telemetry field types are limited to enum|int|long|bool|hash|closed-id. Log calls in the new code
(core/**, platform/**, build-logic/**) may not interpolate variables or concatenate strings, because
a log line must carry metadata only.
"""
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from common import REPO, iter_files, read_text  # noqa: E402

ALLOWED_FIELD_TYPES = {"enum", "int", "long", "bool", "hash", "closed-id"}
TELEMETRY_EVENTS = os.path.join("telemetry", "events.json")
NEW_CODE_ROOTS = ("core", "platform", "build-logic")
LOG_CALL = re.compile(r"\b(?:Log\.[vdiwe]|RawLog\.[A-Za-z_]\w*)\s*\(")
INTERPOLATION = re.compile(r'"[^"\n]*\$(?:[A-Za-z_{])')


def telemetry_findings(data):
    out = []
    if not isinstance(data, list):
        return ["telemetry/events.json: expected a JSON array"]
    for index, entry in enumerate(data):
        event = entry.get("event") if isinstance(entry, dict) else None
        if not isinstance(entry, dict):
            out.append(f"telemetry/events.json[{index}]: expected an object")
            continue
        if not isinstance(event, str) or not event:
            out.append(f"telemetry/events.json[{index}]: missing event name")
        for key in ("fields", "owner"):
            if key not in entry:
                out.append(f"telemetry/events.json[{index}]: missing {key}")
        fields = entry.get("fields")
        if not isinstance(fields, dict):
            out.append(f"telemetry/events.json[{index}]: fields must be an object")
            continue
        for name, field_type in fields.items():
            if field_type not in ALLOWED_FIELD_TYPES:
                out.append(
                    f"telemetry/events.json: event {event} field {name} has forbidden type {field_type!r}; "
                    f"allowed: {sorted(ALLOWED_FIELD_TYPES)}"
                )
    return out


def log_findings(base):
    out = []
    for rel in iter_files(base, NEW_CODE_ROOTS, suffixes=(".kt",)):
        text = read_text(base, rel)
        for lineno, line in enumerate(text.splitlines(), start=1):
            if LOG_CALL.search(line) and INTERPOLATION.search(line):
                out.append(f"{rel}:{lineno}: PRIV-1 content-bearing log call with string interpolation")
    return out


def findings(base=REPO):
    path = os.path.join(base, TELEMETRY_EVENTS)
    if os.path.isfile(path):
        with open(path, encoding="utf-8") as f:
            out = telemetry_findings(json.load(f))
    else:
        out = [f"{TELEMETRY_EVENTS}: missing"]
    return out + log_findings(base)


def main():
    found = findings()
    for line in found:
        print(line)
    sys.exit(1 if found else 0)


if __name__ == "__main__":
    main()
