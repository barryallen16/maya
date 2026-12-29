#!/usr/bin/env python3
"""Scenario row guard tests (base design §9 T0-eval).

Validates the committed decision and e2e rebuild row sets, scans them for PRIV-6 PII,
and asserts the validator rejects each malformed shape.
"""
import json
import os
import sys
import tempfile
import unittest

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(REPO, "testing", "scenarios"))
sys.path.insert(0, os.path.join(REPO, "tools", "lint"))
import pii_guard  # noqa: E402
import validate_rows  # noqa: E402

DECISION_DIR = os.path.join(REPO, "testing", "scenarios", "decision", "rows")
E2E_DIR = os.path.join(REPO, "testing", "e2e", "scenarios", "rebuild", "common")


def rows_of(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def decision_row(**over):
    row = {
        "id": "x",
        "feature": "CALL",
        "utterance": "call Amma",
        "lang": "en",
        "dialogueBefore": None,
        "expect": {"decision": "CONFIRM_EACH"},
        "source": "synthetic",
    }
    row.update(over)
    return row


def e2e_row(**over):
    row = {
        "id": "x",
        "feature": "CALL",
        "steps": ["wake"],
        "expectDeviceState": {},
        "invariants": ["no_false_success"],
        "source": "synthetic",
    }
    row.update(over)
    return row


class ScenarioRowsTest(unittest.TestCase):
    def write_rows(self, rows, sub="decision"):
        path = os.path.join(
            tempfile.mkdtemp(), "scenarios", "rebuild" if sub == "e2e" else "decision", "rows.json"
        )
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(rows, f)
        return path

    def errs(self, rows, sub="decision"):
        return " ".join(validate_rows.file_errors(self.write_rows(rows, sub)))

    def test_committed_rows_validate(self):
        self.assertEqual(validate_rows.validate([DECISION_DIR, E2E_DIR]), [])

    def test_committed_rows_are_arrays(self):
        for directory in (DECISION_DIR, E2E_DIR):
            for name in sorted(os.listdir(directory)):
                if name.endswith(".json"):
                    rows = rows_of(os.path.join(directory, name))
                    self.assertIsInstance(rows, list, name)
                    self.assertTrue(rows, name)

    def test_committed_rows_pass_pii_scan(self):
        ranges, patterns = pii_guard.load_allow()
        found = []
        for directory in (DECISION_DIR, E2E_DIR):
            for name in sorted(os.listdir(directory)):
                if not name.endswith(".json"):
                    continue
                path = os.path.join(directory, name)
                with open(path, encoding="utf-8") as f:
                    text = f.read()
                for lineno, rule in pii_guard.scan_text(text, ranges, patterns):
                    found.append(f"{path}:{lineno}: {rule}")
        self.assertEqual(found, [])

    def test_committed_rows_unique_ids_across_files(self):
        ids = []
        for directory in (DECISION_DIR, E2E_DIR):
            for name in sorted(os.listdir(directory)):
                if name.endswith(".json"):
                    ids.extend(row["id"] for row in rows_of(os.path.join(directory, name)))
        self.assertEqual(len(ids), len(set(ids)))

    def test_rejects_missing_feature(self):
        row = decision_row()
        del row["feature"]
        self.assertIn("feature missing", self.errs([row]))

    def test_rejects_duplicate_id(self):
        self.assertIn("duplicate id", self.errs([decision_row(id="d"), decision_row(id="d")]))

    def test_rejects_unknown_lang(self):
        self.assertIn("unknown lang", self.errs([decision_row(lang="fr")]))

    def test_rejects_unknown_invariant(self):
        self.assertIn("unknown invariant", self.errs([e2e_row(invariants=["no_such"])], "e2e"))

    def test_rejects_missing_source(self):
        row = decision_row()
        del row["source"]
        self.assertIn("source missing", self.errs([row]))

    def test_rejects_missing_expect_decision(self):
        self.assertIn("expect.decision", self.errs([decision_row(expect={})]))

    def test_rejects_missing_expect(self):
        row = decision_row()
        del row["expect"]
        self.assertIn("expect missing", self.errs([row]))


if __name__ == "__main__":
    unittest.main()
