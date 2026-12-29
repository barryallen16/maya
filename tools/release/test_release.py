#!/usr/bin/env python3
"""Schema and merge tests for K0.6 capability data (base design §11.1 K0.6)."""
import contextlib
import copy
import io
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
import merge_evidence  # noqa: E402
import validate_capabilities  # noqa: E402


def make_repo(tmp):
    shutil.copytree(os.path.join(REPO, "policy"), os.path.join(tmp, "policy"))
    os.makedirs(os.path.join(tmp, "release"), exist_ok=True)
    shutil.copy(os.path.join(REPO, "release", "capabilities.json"), os.path.join(tmp, "release", "capabilities.json"))
    return tmp


def write_json(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(data, handle, ensure_ascii=False)


def read_json(path):
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


def merge_paths(tmp):
    return (
        os.path.join(tmp, "release", "evidence"),
        os.path.join(tmp, "release", "capabilities.json"),
        os.path.join(tmp, "policy", "capabilities.json"),
        os.path.join(tmp, "policy", "intents.json"),
    )


def green_gates(feature, tier, skip=None):
    gates = {name: "green" for name in merge_evidence.required_gates(feature, tier)}
    if skip:
        gates.pop(skip, None)
    return gates


class CapabilitySchemaTest(unittest.TestCase):
    def test_schema_passes_and_release_skeleton_is_unshipped(self):
        self.assertEqual(validate_capabilities.validate_repo(REPO), [])
        with open(os.path.join(REPO, "release", "capabilities.json"), encoding="utf-8") as handle:
            release = json.load(handle)
        self.assertEqual(len(release["capabilities"]), 53)
        self.assertTrue(all(row["shipped"] is False for row in release["capabilities"]))

    def test_unknown_intent_id_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            make_repo(tmp)
            path = os.path.join(tmp, "policy", "capabilities.json")
            data = read_json(path)
            row = copy.deepcopy(data["capabilities"][0])
            row["intent"] = "NOT_AN_INTENT"
            data["capabilities"].append(row)
            write_json(path, data)
            errors = validate_capabilities.validate_repo(tmp)
            self.assertTrue(any("unknown intent id 'NOT_AN_INTENT'" in error for error in errors))

    def test_duplicate_intent_id_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            make_repo(tmp)
            path = os.path.join(tmp, "policy", "capabilities.json")
            data = read_json(path)
            data["capabilities"].append(copy.deepcopy(data["capabilities"][0]))
            write_json(path, data)
            errors = validate_capabilities.validate_repo(tmp)
            self.assertTrue(any("duplicate intent id 'CALL'" in error for error in errors))


class MergeEvidenceTest(unittest.TestCase):
    def test_shipped_true_only_on_all_green_gates(self):
        with tempfile.TemporaryDirectory() as tmp:
            make_repo(tmp)
            evidence_dir, release_path, policy_path, intents_path = merge_paths(tmp)
            write_json(os.path.join(evidence_dir, "A1_001.json"), {
                "feature": "A1", "runId": "001", "tier": "A",
                "gates": green_gates("A1", "A"),
                "intents": ["CALL"],
                "scenarios": [{"id": "s1", "feature": "A1", "intent": "CALL", "result": "pass"}],
            })
            write_json(os.path.join(evidence_dir, "B5_002.json"), {
                "feature": "B5", "runId": "002", "tier": "B",
                "gates": green_gates("B5", "B", skip="unknown_state"),
                "intents": ["WHATSAPP_CALL"],
                "scenarios": [{"id": "s2", "feature": "B5", "intent": "WHATSAPP_CALL", "result": "pass"}],
            })
            merge_evidence.merge(evidence_dir, release_path, policy_path, intents_path)
            release = read_json(release_path)
            shipped = {row["intent"]: row["shipped"] for row in release["capabilities"]}
            self.assertTrue(shipped["CALL"])
            self.assertFalse(shipped["WHATSAPP_CALL"])
            self.assertEqual(len(release["merges"]), 2)
            self.assertTrue(any(record["gatesGreen"] for record in release["merges"]))

    def test_scenario_row_without_feature_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            make_repo(tmp)
            evidence_dir, release_path, policy_path, intents_path = merge_paths(tmp)
            write_json(os.path.join(evidence_dir, "A1_003.json"), {
                "feature": "A1", "runId": "003", "tier": "A",
                "gates": green_gates("A1", "A"),
                "intents": ["CALL"],
                "scenarios": [{"id": "s3", "intent": "CALL", "result": "pass"}],
            })
            with self.assertRaises(ValueError) as caught:
                merge_evidence.merge(evidence_dir, release_path, policy_path, intents_path)
            self.assertIn("no feature tag", str(caught.exception))
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(
                    merge_evidence.main([
                        "--evidence-dir", evidence_dir, "--release", release_path,
                        "--policy", policy_path, "--intents", intents_path,
                    ]),
                    1,
                )

    def test_unknown_intent_in_evidence_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            make_repo(tmp)
            evidence_dir, release_path, policy_path, intents_path = merge_paths(tmp)
            write_json(os.path.join(evidence_dir, "A1_004.json"), {
                "feature": "A1", "runId": "004", "tier": "A",
                "gates": green_gates("A1", "A"),
                "intents": ["NOT_AN_INTENT"],
                "scenarios": [{"id": "s4", "feature": "A1", "intent": "NOT_AN_INTENT"}],
            })
            with self.assertRaises(ValueError) as caught:
                merge_evidence.merge(evidence_dir, release_path, policy_path, intents_path)
            self.assertIn("unknown intent id 'NOT_AN_INTENT'", str(caught.exception))


if __name__ == "__main__":
    unittest.main()
