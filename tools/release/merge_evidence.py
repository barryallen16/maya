#!/usr/bin/env python3
"""Merge per-run gate evidence into release/capabilities.json (base design §2.2, K0.6).

Evidence files live at release/evidence/<feature>_<runId>.json and carry:

    {
      "feature": "A1", "runId": "run-001", "tier": "A",
      "gates": {"tests": "green", "probes": "green", "leg1": "green", ...},
      "intents": ["CALL"],
      "scenarios": [{"id": "s1", "feature": "A1", "intent": "CALL", "result": "pass"}]
    }

A capability becomes shipped only when every gate item required for its feature/tier is green.
Merges never downgrade shipped and append an audit record; scenario rows need a feature tag.
"""
import argparse
import glob
import json
import os
import sys

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
BASE_GATES = ("tests", "probes", "leg1", "leg2", "bt_checklist")
LEG3_FEATURES = {"A1", "A2", "A3", "A4", "B5", "B8"}


def required_gates(feature, tier):
    gates = list(BASE_GATES)
    if feature in LEG3_FEATURES:
        gates.append("leg3")
    if tier in {"B", "C"}:
        gates.extend(["model_lint", "unknown_state"])
    return tuple(gates)


def is_green(value):
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        return value.lower() == "green"
    if isinstance(value, dict):
        return str(value.get("status", "")).lower() == "green"
    return False


def load_json(path, label):
    try:
        with open(path, encoding="utf-8") as handle:
            return json.load(handle)
    except (OSError, json.JSONDecodeError) as error:
        raise ValueError(f"{label}: cannot read JSON ({error})") from error


def validate_evidence(data, filename, intent_ids, errors):
    if not isinstance(data, dict):
        errors.append(f"{filename}: expected JSON object")
        return None
    feature = data.get("feature")
    if not isinstance(feature, str) or not feature:
        feature = os.path.splitext(os.path.basename(filename))[0].split("_")[0]
    if not isinstance(feature, str) or not feature:
        errors.append(f"{filename}: missing feature name")
    tier = data.get("tier")
    if tier not in {"A", "B", "C"}:
        errors.append(f"{filename}: tier must be A, B or C")
    intents = data.get("intents")
    if not isinstance(intents, list) or not intents:
        errors.append(f"{filename}: intents must be a non-empty list")
        intents = []
    for intent in intents:
        if intent not in intent_ids:
            errors.append(f"{filename}: unknown intent id {intent!r}")
    scenarios = data.get("scenarios", [])
    if not isinstance(scenarios, list):
        errors.append(f"{filename}: scenarios must be a list")
        scenarios = []
    for index, row in enumerate(scenarios):
        if not isinstance(row, dict):
            errors.append(f"{filename}: scenario[{index}] must be an object")
            continue
        if not isinstance(row.get("feature"), str) or not row["feature"]:
            errors.append(f"{filename}: scenario[{index}] has no feature tag")
        intent = row.get("intent")
        if intent is not None and intent not in intent_ids:
            errors.append(f"{filename}: scenario[{index}] names unknown intent id {intent!r}")
    gates = data.get("gates")
    if not isinstance(gates, dict):
        errors.append(f"{filename}: gates must be an object")
        gates = {}
    green = all(is_green(gates.get(item)) for item in required_gates(feature, tier))
    run_id = data.get("runId") or os.path.splitext(os.path.basename(filename))[0]
    return {
        "feature": feature,
        "runId": run_id,
        "file": os.path.basename(filename),
        "green": green,
        "intents": sorted(set(intents)),
    }


def write_release(data, path):
    rows = data["capabilities"]
    merges = data.get("merges", [])
    lines = ["{", '  "capabilities": [']
    for index, row in enumerate(rows):
        comma = "," if index < len(rows) - 1 else ""
        lines.append("    " + json.dumps(row, ensure_ascii=False) + comma)
    lines.append("  ],")
    lines.append('  "merges": [')
    for index, record in enumerate(merges):
        comma = "," if index < len(merges) - 1 else ""
        lines.append("    " + json.dumps(record, ensure_ascii=False) + comma)
    lines.append("  ]")
    lines.append("}")
    with open(path, "w", encoding="utf-8") as handle:
        handle.write("\n".join(lines) + "\n")


def merge(evidence_dir, release_path, policy_path, intents_path):
    intents_data = load_json(intents_path, "policy/intents.json")
    intent_ids = {row["id"] for row in intents_data["intents"]}
    policy = load_json(policy_path, "policy/capabilities.json")
    release = load_json(release_path, "release/capabilities.json")
    policy_ids = [row["intent"] for row in policy["capabilities"]]
    release_ids = [row["intent"] for row in release.get("capabilities", [])]
    if policy_ids != release_ids:
        raise ValueError("release/capabilities.json rows do not match policy/capabilities.json")
    files = sorted(glob.glob(os.path.join(evidence_dir, "*.json"))) if os.path.isdir(evidence_dir) else []
    records, errors = [], []
    for path in files:
        result = validate_evidence(load_json(path, path), path, intent_ids, errors)
        if result is not None:
            records.append(result)
    if errors:
        raise ValueError("\n".join(errors))
    by_intent = {row["intent"]: row for row in release["capabilities"]}
    merges = release.setdefault("merges", [])
    for record in records:
        if record["green"]:
            for intent in record["intents"]:
                by_intent[intent]["shipped"] = True
        merges.append({
            "feature": record["feature"],
            "runId": record["runId"],
            "file": record["file"],
            "gatesGreen": record["green"],
            "intents": record["intents"],
        })
    write_release(release, release_path)
    return records


def main(argv=None):
    parser = argparse.ArgumentParser(description="Merge Maya release evidence into release/capabilities.json")
    parser.add_argument("--evidence-dir", default=os.path.join(REPO, "release", "evidence"))
    parser.add_argument("--release", default=os.path.join(REPO, "release", "capabilities.json"))
    parser.add_argument("--policy", default=os.path.join(REPO, "policy", "capabilities.json"))
    parser.add_argument("--intents", default=os.path.join(REPO, "policy", "intents.json"))
    args = parser.parse_args(argv)
    try:
        records = merge(args.evidence_dir, args.release, args.policy, args.intents)
    except ValueError as error:
        print(f"FAIL merge_evidence: {error}", file=sys.stderr)
        return 1
    shipped = sum(1 for record in records if record["green"])
    print(f"merged {len(records)} evidence files ({shipped} green)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
