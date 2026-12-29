#!/usr/bin/env python3
"""Tests for tools/fixtures (base design §5.1, §9.1 K0.3a). Standard library only."""
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import normalise  # noqa: E402
import redact  # noqa: E402
import snapshot  # noqa: E402
import fixture as fixture_mod  # noqa: E402

FIXTURE_CLI = os.path.join(HERE, "fixture.py")
GOLDENS = os.path.join(HERE, "canonical_goldens.json")
PHONE = "+919000000001"
EMAIL = "meera" + "@" + "example.invalid"
PIN = "482913"


def run_fixture(*args):
    return subprocess.run(
        [sys.executable, FIXTURE_CLI, *args],
        capture_output=True, text=True, check=False,
    )


class NormaliseTest(unittest.TestCase):
    def test_goldens_nbsp_hyphen_zero_width_and_tag_chars(self):
        raw = "a\u00a0b\u202fc\u2011d\u2010e\u200bf\U000E0041g\u200ch\u200ei\u200fj\ufeffk\u2064l"
        self.assertEqual(normalise.normalise(raw), "a b c-d-efghijkl")
        self.assertEqual(normalise.normalise("  a\u00a0\u202f b\n\t c  "), "a b c")
        self.assertEqual(normalise.normalise("x\ua789y"), "x:y")

    def test_zwj_kept_and_variation_selector_only_for_emoji_comparison(self):
        self.assertEqual(normalise.normalise("a\u200db"), "a\u200db")
        self.assertEqual(normalise.normalise("heart\ufe0f"), "heart\ufe0f")
        self.assertEqual(normalise.normalise("heart\ufe0f", compare_emoji=True), "heart")

    def test_canonical_goldens_match_kotlin_contract(self):
        with open(GOLDENS, encoding="utf-8") as handle:
            vectors = json.load(handle)
        for vector in vectors:
            got = normalise.canonical(json.loads(vector["inputJson"]))
            self.assertEqual(got, vector["canonical"], vector["name"])

    def test_canonical_keys_nfc_sorted_and_non_ascii_literal(self):
        decomposed = "cafe\u0301"
        self.assertEqual(normalise.canonical({decomposed: decomposed}), '{"café":"café"}')
        self.assertEqual(normalise.canonical({"z": 1, "a": {"y": True, "x": None}}),
                         '{"a":{"x":null,"y":true},"z":1}')
        self.assertEqual(normalise.canonical([3, 1, 2]), "[3,1,2]")

    def test_content_hash_is_sha256_of_canonical(self):
        obj = {"b": [1, 1.0, "தமிழ்"], "a": {"n": -0.0}}
        expected = hashlib.sha256(normalise.canonical(obj).encode("utf-8")).hexdigest()
        self.assertEqual(normalise.content_hash(obj), expected)
        self.assertEqual(normalise.content_hash(obj), normalise.content_hash(obj))
        self.assertEqual(len(normalise.content_hash(obj)), 64)


class SnapshotTest(unittest.TestCase):
    def test_legacy_xml_bounds_flags_hint_as_text_and_window(self):
        xml = (
            '<hierarchy><node package="com.demo" class="android.widget.EditText" '
            'resource-id="com.demo:id/q" text="Search" hint="Search" bounds="[10,20][100,80]" '
            'clickable="true" long-clickable="false" enabled="true" focusable="true"/>'
            '<node package="com.demo" class="android.widget.TextView" text="A\u00a0B\u2011C" '
            'bounds="[0,0][50,50]" enabled="true"/></hierarchy>'
        )
        snap = snapshot.build_from_uiautomator(xml)
        self.assertEqual(len(snap["windows"]), 1)
        self.assertEqual(snap["windows"][0]["pkg"], "com.demo")
        self.assertEqual(snap["windows"][0]["type"], "APPLICATION")
        first, second = snap["nodes"]
        self.assertEqual(first["bounds"], {"l": 10, "t": 20, "r": 100, "b": 80})
        self.assertTrue(first["flags"]["editable"])
        self.assertTrue(first["flags"]["clickable"])
        self.assertTrue(first["flags"]["showingHintText"])
        self.assertEqual(first["text"], "")
        self.assertEqual(first["hint"], "Search")
        self.assertEqual(first["rawText"], "Search")
        self.assertEqual(second["text"], "A B-C")
        self.assertEqual(second["rawText"], "A\u00a0B\u2011C")
        self.assertTrue(second["flags"]["visibleToUser"])

    def test_service_dump_flags_bounds_actions_and_hint(self):
        dump = {
            "seq": 2, "eventSeq": 5, "capturedAtMs": 0, "masked": False,
            "windows": [{"id": 3, "type": "APPLICATION", "pkg": "com.demo", "title": "Home",
                         "layer": 1, "active": True, "focused": True}],
            "nodes": [
                {"key": 1, "parent": None, "windowId": 3, "pkg": "com.demo",
                 "cls": "android.widget.EditText", "viewId": "com.demo:id/q",
                 "text": "Type here", "hintText": "Type here", "bounds": [1, 2, 30, 40],
                 "flags": {"editable": True, "showingHintText": True}, "actions": ["CLICK", "SET_TEXT"],
                 "drawOrder": 0},
            ],
        }
        snap = snapshot.build_from_service(dump)
        node = snap["nodes"][0]
        self.assertEqual(snap["seq"], 2)
        self.assertEqual(snap["eventSeq"], 5)
        self.assertEqual(node["bounds"], {"l": 1, "t": 2, "r": 30, "b": 40})
        self.assertEqual(node["actions"], ["CLICK", "SET_TEXT"])
        self.assertTrue(node["flags"]["editable"])
        self.assertEqual(node["text"], "")
        self.assertEqual(node["hint"], "Type here")
        self.assertEqual(node["rawText"], "Type here")
        self.assertEqual(snap["fingerprint"]["pkg"], "com.demo")


class RedactTest(unittest.TestCase):
    def test_planted_pii_pin_address_names_tokenised_and_consistent(self):
        mapping = {}
        raw = f"Call {PHONE}, mail {EMAIL}, Door No 12/4, MG Road, PIN {PIN}, Aarav Sharma"
        first = redact.redact(raw, mapping)
        second = redact.redact("Aarav Sharma again " + PHONE + " again", mapping)
        self.assertIn("<PHONE_1>", first)
        self.assertIn("<EMAIL_1>", first)
        self.assertIn("<ADDRESS_1>", first)
        self.assertIn("<PIN_1>", first)
        self.assertIn("<CONTACT_1>", first)
        for leak in (PHONE, EMAIL, PIN, "Door No", "MG Road", "Aarav Sharma"):
            self.assertNotIn(leak, first)
        self.assertEqual(second.count("<CONTACT_1>"), 1)
        self.assertEqual(second.count("<PHONE_1>"), 1)
        self.assertNotIn("<PHONE_2>", second)
        self.assertEqual(redact.redact(PHONE, mapping), "<PHONE_1>")

    def test_find_leftovers_rules_and_metadata_skip(self):
        self.assertEqual(redact.find_leftovers('{"text":"clean <CONTACT_1>"}'), [])
        self.assertTrue(redact.find_leftovers('{"text":"' + PHONE + '"}'))
        self.assertTrue(redact.find_leftovers('{"text":"pin ' + PIN + '"}'))
        self.assertTrue(redact.find_leftovers('{"text":"a' + "@" + 'b"}'))
        metadata = (
            '{"capturedAtMs":' + str(10 ** 12) + ',"contentHash":"abc' + '123' + '4' * 7
            + '","hash":' + str(10 ** 18) + ',"text":"ok"}'
        )
        self.assertEqual(redact.find_leftovers(metadata), [])


class FixtureCliTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)

    def path(self, name):
        return os.path.join(self.tmp.name, name)

    def test_cli_converts_planted_pii_hint_and_is_stable(self):
        xml = (
            '<hierarchy>'
            '<node package="com.demo" class="android.widget.TextView" '
            'text="Aarav Sharma ' + PHONE + '" content-desc="Door No 12/4, MG Road" '
            'resource-id="com.demo:id/a" bounds="[1,2][30,40]" enabled="true"/>'
            '<node package="com.demo" class="android.widget.EditText" text="Search" hint="Search" '
            'resource-id="com.demo:id/q" bounds="[1,50][30,90]" enabled="true"/>'
            '<node package="com.demo" class="android.widget.TextView" '
            'text="Aarav Sharma ' + PHONE + '" resource-id="com.demo:id/b" '
            'bounds="[1,100][30,140]" enabled="true"/>'
            '</hierarchy>'
        )
        source = self.path("dump.xml")
        with open(source, "w", encoding="utf-8") as handle:
            handle.write(xml)
        out1, out2 = self.path("one.json"), self.path("two.json")
        first = run_fixture("--input", source, "--app", "demo", "--state", "home", "--out", out1)
        second = run_fixture("--input", source, "--app", "demo", "--state", "home", "--out", out2)
        self.assertEqual(first.returncode, 0, first.stderr)
        self.assertEqual(second.returncode, 0, second.stderr)
        for leak in ("Aarav Sharma", PHONE, "Door No", "MG Road"):
            self.assertNotIn(leak, first.stdout)
        with open(out1, encoding="utf-8") as handle:
            data = json.load(handle)
        self.assertEqual(data["source"], "uiautomator")
        self.assertTrue(data["partial"])
        self.assertFalse(data["synthetic"])
        self.assertEqual(data["state"], "home")
        self.assertEqual(data["contentHash"], normalise.content_hash(data["snapshot"]))
        nodes = data["snapshot"]["nodes"]
        self.assertEqual(nodes[0]["text"], "<CONTACT_1> <PHONE_1>")
        self.assertEqual(nodes[2]["text"], "<CONTACT_1> <PHONE_1>")
        self.assertEqual(nodes[0]["rawText"], "<CONTACT_1> <PHONE_1>")
        self.assertIn("<ADDRESS_1>", nodes[0]["desc"])
        self.assertIn("<ADDRESS_2>", nodes[0]["desc"])
        self.assertEqual(nodes[1]["text"], "")
        self.assertEqual(nodes[1]["hint"], "Search")
        self.assertTrue(nodes[1]["flags"]["showingHintText"])
        serialized = json.dumps(data, ensure_ascii=False)
        for leak in ("Aarav Sharma", PHONE, "Door No", "MG Road"):
            self.assertNotIn(leak, serialized)
        with open(out2, encoding="utf-8") as handle:
            self.assertEqual(data["contentHash"], json.load(handle)["contentHash"])

    def test_cli_exits_1_on_leftover_and_never_prints_raw_text(self):
        xml = (
            '<hierarchy><node package="com.demo" class="android.widget.TextView" '
            'text="secret lone ' + "@" + ' marker" bounds="[1,2][3,4]" enabled="true"/></hierarchy>'
        )
        source, out = self.path("bad.xml"), self.path("out.json")
        with open(source, "w", encoding="utf-8") as handle:
            handle.write(xml)
        result = run_fixture("--input", source, "--app", "demo", "--state", "home", "--out", out)
        self.assertEqual(result.returncode, 1)
        self.assertNotIn("secret", result.stdout)
        self.assertNotIn("secret", result.stderr)
        self.assertFalse(os.path.exists(out))

    def test_cli_service_metadata_flags(self):
        dump = json.dumps({
            "seq": 1, "eventSeq": 2, "capturedAtMs": 0, "masked": False,
            "windows": [{"id": 0, "type": "APPLICATION", "pkg": "com.demo", "title": None,
                         "layer": 0, "active": True, "focused": True}],
            "nodes": [{"key": 1, "parent": None, "windowId": 0, "pkg": "com.demo",
                       "cls": "Button", "viewId": "com.demo:id/go", "text": "Go",
                       "bounds": [1, 2, 30, 40], "flags": {"clickable": True}, "actions": ["CLICK"]}],
        })
        source, out = self.path("dump.json"), self.path("out.json")
        with open(source, "w", encoding="utf-8") as handle:
            handle.write(dump)
        result = run_fixture(
            "--input", source, "--app", "demo", "--state", "home", "--out", out,
            "--source", "service", "--oem", "OnePlus", "--api", "34",
            "--app-version", "1.0", "--partial", "--synthetic",
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        with open(out, encoding="utf-8") as handle:
            data = json.load(handle)
        self.assertEqual(data["source"], "service")
        self.assertEqual(data["oem"], "OnePlus")
        self.assertEqual(data["api"], 34)
        self.assertEqual(data["appVersion"], "1.0")
        self.assertTrue(data["partial"])
        self.assertTrue(data["synthetic"])
        self.assertEqual(data["snapshot"]["nodes"][0]["actions"], ["CLICK"])


if __name__ == "__main__":
    unittest.main()
