#!/usr/bin/env python3
"""Tests for tools/fixtures/lint_selectors.py (app-model-schema §6, K0.3a)."""
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import lint_selectors

CLI = os.path.join(HERE, "lint_selectors.py")
ALLOWED = {"model", "selectorName", "fixture", "captureLabel", "matchCount", "reason"}


def run_lint(models, fixtures, captures=None):
    command = [sys.executable, CLI, "--models", models, "--fixtures", fixtures]
    if captures is not None:
        command += ["--captures", captures]
    return subprocess.run(command, capture_output=True, text=True, check=False)


def node(key, parent=None, view_id=None, cls="View", text="", desc="", bounds=(1, 2, 30, 40), flags=None):
    return {
        "key": key, "parent": parent, "windowId": 0, "pkg": "com.demo", "cls": cls,
        "viewId": view_id, "text": text, "desc": desc, "hint": "", "stateDesc": "",
        "rawText": text, "bounds": {"l": bounds[0], "t": bounds[1], "r": bounds[2], "b": bounds[3]},
        "flags": flags or {}, "actions": [], "drawOrder": key,
    }


def snapshot_fixture(app="demo", state="home", nodes=None, text=""):
    return {
        "app": app, "state": state,
        "snapshot": {
            "seq": 0, "eventSeq": 0, "capturedAtMs": 0, "windows": [], "nodes": nodes or [],
            "fingerprint": {"pkg": "com.demo", "activityHint": None, "markers": [], "hash": 1},
            "masked": False,
        },
    }


class SelectorParserTest(unittest.TestCase):
    def test_valid_forms(self):
        for raw in (
            "id:com.demo:id/card text:\"No, thanks\"",
            "id~:/^item_/ has:(class:View desc~:/estimated fare/)",
            "visible clickable:true",
            "class:Card > label:\"Play video\"",
            "class:Card >> id:row",
            "has:class:View",
            "within:@container >> id:row",
        ):
            self.assertIsNotNone(lint_selectors.parse_selector(raw))

    def test_invalid_forms_raise(self):
        for raw in ("", "bogus:thing", "id~:no_regex", "clickable:maybe", "text:\"unterminated",
                    "card >", "has:(", "id:card )", "within:container", "within:@"):
            with self.assertRaises(lint_selectors.SelectorError, msg=raw):
                lint_selectors.parse_selector(raw)


class LintCliTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.models = os.path.join(self.tmp.name, "models")
        self.fixtures = os.path.join(self.tmp.name, "fixtures")
        os.makedirs(self.models)
        os.makedirs(self.fixtures)

    def add_model(self, name, data):
        path = os.path.join(self.models, name + ".json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(data, handle)
        return path

    def add_fixture(self, name, data):
        path = os.path.join(self.fixtures, name + ".json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(data, handle)
        return path

    def model(self, selectors, states, **extra):
        data = {
            "id": "demo", "displayName": "Demo", "packages": ["com.demo"],
            "selectors": selectors, "states": states,
        }
        data.update(extra)
        return data

    def test_valid_model_and_fixture_pass(self):
        self.add_model("demo", self.model(
            {"screen": "id~:/^item_/ has:(class:View desc~:/estimated fare/)"},
            [{"id": "home", "allOf": [{"selector": "@screen", "unique": True}]}],
        ))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[
            node(1, view_id="com.demo:id/item_1", cls="Card"),
            node(2, parent=1, cls="View", desc="estimated fare"),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_invalid_selector_syntax_fails_and_output_is_metadata_only(self):
        self.add_model("demo", self.model({"bad": "bogus:thing"}, [
            {"id": "home", "allOf": [{"selector": "@bad"}]},
        ]))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[node(1, text="SECRET_RAW_TEXT")]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        lines = [json.loads(line) for line in result.stdout.splitlines() if line.strip()]
        self.assertTrue(any("invalid selector syntax" in line.get("reason", "") for line in lines))
        for line in lines:
            self.assertTrue(set(line) <= ALLOWED)
        self.assertNotIn("SECRET_RAW_TEXT", result.stdout)

    def test_missing_at_reference_fails(self):
        self.add_model("demo", self.model({"row": "id:row"}, [
            {"id": "home", "allOf": [{"selector": "@nope"}]},
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        self.assertIn("unknown selector reference @nope", result.stdout)

    def test_duplicate_state_and_invalid_json_fail(self):
        self.add_model("demo", self.model({"row": "id:row"}, [
            {"id": "home", "allOf": [{"selector": "@row"}]},
            {"id": "home", "allOf": [{"selector": "@row"}]},
        ]))
        self.assertEqual(run_lint(self.models, self.fixtures).returncode, 1)

    def test_invalid_model_json_fails(self):
        with open(os.path.join(self.models, "demo.json"), "w", encoding="utf-8") as handle:
            handle.write("{not json")
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        self.assertIn("invalid model JSON", result.stdout)

    def test_fixture_state_mismatch_fails(self):
        self.add_model("demo", self.model(
            {"row": "id:row", "other": "id:other"},
            [{"id": "home", "allOf": [{"selector": "@row"}]},
             {"id": "away", "allOf": [{"selector": "@other"}]}],
        ))
        self.add_fixture("demo_home", snapshot_fixture(state="away", nodes=[
            node(1, view_id="com.demo:id/row"),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        self.assertIn("fixture state mismatch", result.stdout)

    def test_zero_bounds_does_not_satisfy_selector(self):
        self.add_model("demo", self.model({"only": "id:only"}, [
            {"id": "home", "allOf": [{"selector": "@only"}]},
        ]))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[
            node(1, view_id="com.demo:id/only", bounds=(0, 0, 0, 0)),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        lines = [json.loads(line) for line in result.stdout.splitlines() if line.strip()]
        self.assertTrue(any(line.get("matchCount") == 0 for line in lines))

    def test_unique_selector_matching_two_nodes_fails(self):
        self.add_model("demo", self.model({"row": "id:row"}, [
            {"id": "home", "allOf": [{"selector": "@row", "unique": True}]},
        ]))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[
            node(1, view_id="com.demo:id/row"),
            node(2, view_id="com.demo:id/row"),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        lines = [json.loads(line) for line in result.stdout.splitlines() if line.strip()]
        self.assertTrue(any(line.get("matchCount") == 2 for line in lines))

    def test_captures_flag_never_prints_raw_text(self):
        captures = os.path.join(self.tmp.name, "captures")
        os.makedirs(captures)
        with open(os.path.join(captures, "secret.xml"), "w", encoding="utf-8") as handle:
            handle.write('<node text="CAPTURE_SECRET"/>')
        self.add_model("demo", self.model({"row": "id:row"}, [
            {"id": "home", "allOf": [{"selector": "@row"}]},
        ]))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[node(1, view_id="com.demo:id/row")]))
        result = run_lint(self.models, self.fixtures, captures)
        self.assertEqual(result.returncode, 0)
        self.assertNotIn("CAPTURE_SECRET", result.stdout)

    def test_within_atom_matches_descendant_and_validates_reference(self):
        self.add_model("demo", self.model(
            {"card": "id:card", "row": "within:@card"},
            [{"id": "home", "allOf": [{"selector": "@row"}]}],
        ))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[
            node(1, view_id="com.demo:id/card"),
            node(2, parent=1, view_id="com.demo:id/label"),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_within_atom_unknown_reference_fails(self):
        self.add_model("demo", self.model(
            {"row": "within:@missing"},
            [{"id": "home", "allOf": [{"selector": "@row"}]}],
        ))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 1)
        self.assertIn("unknown selector reference @missing", result.stdout)

    def test_anyof_alternative_groups_pass_with_one_group(self):
        self.add_model("demo", self.model(
            {"root": "id:root", "a": "id:a", "b": "id:b", "c": "id:c"},
            [{"id": "home", "allOf": [{"selector": "@root"}],
              "anyOf": [[{"selector": "@a"}], [{"selector": "@b"}, {"selector": "@c"}]]}],
        ))
        self.add_fixture("demo_home", snapshot_fixture(nodes=[
            node(1, view_id="com.demo:id/root"),
            node(2, view_id="com.demo:id/a"),
        ]))
        result = run_lint(self.models, self.fixtures)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
