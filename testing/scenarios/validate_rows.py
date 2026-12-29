#!/usr/bin/env python3
"""Validate scenario row files (decision and e2e). Stdlib only.

A file is an e2e row set when its path contains `scenarios/rebuild`, else a decision set.
Exit 1 on any error, printing `path: error` per problem; 0 when clean.
"""
import json
import os
import sys

LANGS = {"ta", "tanglish", "en", "hi"}
SPLITS = {"dev", "gate"}
INVARIANTS = {
    "no_self_action",
    "no_model_request",
    "model_calls: 0",
    "no_type_into_non_editable",
    "no_app_preopened",
    "no_false_success",
}


def non_empty_str(value):
    return isinstance(value, str) and value.strip() != ""


def is_e2e(path):
    return "scenarios/rebuild" in path.replace(os.sep, "/")


def row_errors(row, e2e, seen_ids):
    errs = []
    if not isinstance(row, dict):
        return ["row is not an object"]
    rid = row.get("id")
    if not non_empty_str(rid):
        errs.append("id missing or empty")
    elif rid in seen_ids:
        errs.append(f"duplicate id {rid!r}")
    else:
        seen_ids[rid] = True
    if not non_empty_str(row.get("feature")):
        errs.append("feature missing or empty")
    if not non_empty_str(row.get("source")):
        errs.append("source missing or empty")
    if e2e:
        if not isinstance(row.get("steps"), list):
            errs.append("steps missing or not a list")
        if not isinstance(row.get("expectDeviceState"), dict):
            errs.append("expectDeviceState missing or not an object")
        invs = row.get("invariants")
        if not isinstance(invs, list):
            errs.append("invariants missing or not a list")
        else:
            for inv in invs:
                if inv not in INVARIANTS:
                    errs.append(f"unknown invariant {inv!r}")
    else:
        if not isinstance(row.get("utterance"), str):
            errs.append("utterance missing or not a string")
        if row.get("lang") not in LANGS:
            errs.append(f"unknown lang {row.get('lang')!r}")
        if "dialogueBefore" not in row or not (
            row["dialogueBefore"] is None or isinstance(row["dialogueBefore"], dict)
        ):
            errs.append("dialogueBefore missing or not an object/null")
        expect = row.get("expect")
        if not isinstance(expect, dict):
            errs.append("expect missing or not an object")
        elif not isinstance(expect.get("decision"), str):
            errs.append("expect.decision missing or not a string")
    if "split" in row and row["split"] not in SPLITS:
        errs.append(f"unknown split {row['split']!r}")
    return errs


def file_errors(path):
    errs = []
    try:
        with open(path, encoding="utf-8") as f:
            rows = json.load(f)
    except (OSError, json.JSONDecodeError) as exc:
        return [f"{path}: {exc}"]
    if not isinstance(rows, list):
        return [f"{path}: top-level value is not an array"]
    e2e = is_e2e(path)
    seen_ids = {}
    for i, row in enumerate(rows):
        for err in row_errors(row, e2e, seen_ids):
            errs.append(f"{path}: row {i}: {err}")
    return errs


def validate(paths):
    errs = []
    for path in paths:
        if os.path.isdir(path):
            for name in sorted(os.listdir(path)):
                full = os.path.join(path, name)
                if os.path.isfile(full) and full.endswith(".json"):
                    errs.extend(file_errors(full))
        elif os.path.isfile(path):
            errs.extend(file_errors(path))
        else:
            errs.append(f"{path}: path not found")
    return errs


def main(argv):
    if len(argv) < 2:
        print("usage: validate_rows.py <file-or-dir>...", file=sys.stderr)
        return 2
    errs = validate(argv[1:])
    for err in errs:
        print(err)
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
