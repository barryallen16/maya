#!/usr/bin/env python3
"""Tests for research/evals/label_score.py. Base design §4.3."""

import hashlib
import json
import os
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import label_score  # noqa: E402

SCORER = os.path.join(os.path.dirname(os.path.abspath(__file__)), "label_score.py")


def step(intent, slots=None, negated=False, order=0, **extra):
    record = {"intent": intent, "slots": slots or {}, "negated": negated, "order": order}
    record.update(extra)
    return record


class ExactMatchTest(unittest.TestCase):
    def test_single_intent_with_slots_negated_order_matches(self):
        pred = step("CALL", {"RECIPIENT": "Amma"}, negated=False, order=1)
        gold = step("CALL", {"RECIPIENT": "Amma"}, negated=False, order=1)
        result = label_score.score_record(pred, gold)
        self.assertTrue(result["exact"])
        for field in ("intent", "slots", "negated", "order"):
            self.assertTrue(result[field], field)

    def test_slot_mismatch_not_exact(self):
        pred = step("CALL", {"RECIPIENT": "Amma"})
        gold = step("CALL", {"RECIPIENT": "Appa"})
        result = label_score.score_record(pred, gold)
        self.assertTrue(result["intent"])
        self.assertFalse(result["slots"])
        self.assertFalse(result["exact"])

    def test_negated_alone_breaks_exact(self):
        pred = step("CALL", {"RECIPIENT": "Amma"}, negated=True)
        gold = step("CALL", {"RECIPIENT": "Amma"}, negated=False)
        result = label_score.score_record(pred, gold)
        self.assertFalse(result["negated"])
        self.assertFalse(result["exact"])

    def test_number_slot_compares_exactly(self):
        self.assertTrue(label_score.score_record(step("CALL", {"NUMBER": 9876543210}),
                                                 step("CALL", {"NUMBER": 9876543210}))["slots"])
        self.assertFalse(label_score.score_record(step("CALL", {"NUMBER": "9876543210"}),
                                                  step("CALL", {"NUMBER": 9876543210}))["slots"])


class MultiStepOrderTest(unittest.TestCase):
    gold = [step("CALL", {"RECIPIENT": "Amma"}, order=1), step("MESSAGE_SEND", {"CONTENT": "ready"}, order=2)]

    def test_order_differs_breaks_match(self):
        pred = [step("MESSAGE_SEND", {"CONTENT": "ready"}, order=1), step("CALL", {"RECIPIENT": "Amma"}, order=2)]
        result = label_score.score_record(pred, self.gold)
        self.assertFalse(result["intent"])
        self.assertFalse(result["exact"])

    def test_steps_inside_a_steps_object_are_ordered(self):
        gold = {"steps": self.gold}
        pred = {"steps": [step("CALL", {"RECIPIENT": "Amma"}, order=1), step("MESSAGE_SEND", {"CONTENT": "ready"}, order=2)]}
        self.assertTrue(label_score.score_record(pred, gold)["exact"])

    def test_ordered_intents_and_slots_match(self):
        pred = [step("CALL", {"RECIPIENT": "Amma"}, order=1), step("MESSAGE_SEND", {"CONTENT": "ready"}, order=2)]
        result = label_score.score_record(pred, self.gold)
        self.assertTrue(result["exact"], result)

    def test_swapped_order_values_break_order_flag(self):
        pred = [step("CALL", {"RECIPIENT": "Amma"}, order=2), step("MESSAGE_SEND", {"CONTENT": "ready"}, order=1)]
        result = label_score.score_record(pred, self.gold)
        self.assertFalse(result["order"])
        self.assertFalse(result["exact"])

    def test_unordered_gold_ignores_order(self):
        gold = [step("CALL", {"RECIPIENT": "Amma"}), step("MESSAGE_SEND", {"CONTENT": "ready"})]
        self.assertTrue(label_score.score_record(gold, gold)["order"])


class IndirectTest(unittest.TestCase):
    def test_matches_rephrase(self):
        gold = step("INDIRECT", {"CONTENT": "water the plants"}, rephrase="water the plants")
        pred = step("INDIRECT", {"CONTENT": "water the plants"})
        self.assertTrue(label_score.score_record(pred, gold)["exact"])

    def test_matches_span_text(self):
        gold = step("INDIRECT", {"CONTENT": "thaṇṇi"}, spans={"CONTENT": "thanni"})
        pred = step("INDIRECT", {"CONTENT": "thanni"})
        result = label_score.score_record(pred, gold)
        self.assertTrue(result["slots"])
        self.assertTrue(result["exact"])

    def test_mismatch_when_neither(self):
        gold = step("INDIRECT", {"CONTENT": "water the plants"}, rephrase="water the plants")
        pred = step("INDIRECT", {"CONTENT": "walk the dog"})
        result = label_score.score_record(pred, gold)
        self.assertFalse(result["slots"])
        self.assertFalse(result["exact"])


class RefusalTest(unittest.TestCase):
    def test_any_refusal_matches_any_refusal(self):
        pred = step("REFUSAL", {"REFUSAL": "NOT_SHIPPED"})
        gold = step("REFUSAL", {"REFUSAL": "NOT_A_CAPABILITY"})
        self.assertTrue(label_score.score_record(pred, gold)["exact"])

    def test_refusal_vs_non_refusal(self):
        self.assertFalse(label_score.score_record(step("REFUSAL"), step("CALL"))["exact"])
        self.assertFalse(label_score.score_record(step("CALL"), step("REFUSAL"))["exact"])


class AskTest(unittest.TestCase):
    def test_ask_matches_when_expected_value_absent(self):
        gold = step("CALL", {"RECIPIENT": "ASK"})
        self.assertTrue(label_score.score_record(step("CALL"), gold)["slots"])

    def test_ask_vs_present_value_mismatch(self):
        gold = step("CALL", {"RECIPIENT": "ASK"})
        pred = step("CALL", {"RECIPIENT": "Amma"})
        result = label_score.score_record(pred, gold)
        self.assertFalse(result["slots"])
        self.assertFalse(result["exact"])

    def test_ask_intent_compares_as_intent(self):
        self.assertTrue(label_score.score_record(step("ASK"), step("ASK"))["exact"])

    def test_predicted_ask_vs_absent_value_is_a_mismatch(self):
        # "an Ask matches when the value is absent" is one-directional on the gold side (gold ASK,
        # predicted absent); predicting an unneeded ask is not a match.
        self.assertFalse(label_score.score_record(step("CALL", {"RECIPIENT": "ASK"}), step("CALL"))["slots"])

    def test_ask_match_against_present_value_is_a_mismatch(self):
        self.assertFalse(label_score.score_record(step("CALL", {"RECIPIENT": "ASK"}), step("CALL", {"RECIPIENT": "Amma"}))["slots"])


class NormalisationTest(unittest.TestCase):
    def test_nbsp_u2011_u200b_nfc_through_shared_normaliser(self):
        gold = step("MESSAGE_SEND", {"CONTENT": "caf\u00e9 ready"})
        pred = step("MESSAGE_SEND", {"CONTENT": "cafe\u0301\u200b ready"})
        self.assertTrue(label_score.score_record(pred, gold)["slots"])
        nbsp = step("CALL", {"RECIPIENT": "Am\u00a0ma"})
        self.assertTrue(label_score.score_record(nbsp, step("CALL", {"RECIPIENT": "Am ma"}))["slots"])
        hyphen = step("CALL", {"RECIPIENT": "Amma\u2011vukku"})
        self.assertTrue(label_score.score_record(hyphen, step("CALL", {"RECIPIENT": "Amma-vukku"}))["slots"])

    def test_rephrase_compared_through_shared_normaliser(self):
        gold = step("INDIRECT", {"CONTENT": "water the plants"}, rephrase="cafe\u0301\u200b  ready")
        pred = step("INDIRECT", {"CONTENT": "caf\u00e9 ready"})
        self.assertTrue(label_score.score_record(pred, gold)["slots"])


class MalformedInputTest(unittest.TestCase):
    def run_cli(self, *args):
        return subprocess.run([sys.executable, "-I", SCORER, *args], capture_output=True, text=True)

    def test_malformed_input_exits_2_with_one_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            good = os.path.join(tmp, "good.json")
            bad = os.path.join(tmp, "bad.json")
            with open(good, "w", encoding="utf-8") as handle:
                json.dump([step("CALL")], handle)
            with open(bad, "w", encoding="utf-8") as handle:
                handle.write("{not json")
            proc = self.run_cli("--pred", bad, "--gold", good)
            self.assertEqual(proc.returncode, 2)
            lines = [line for line in proc.stderr.splitlines() if line.strip()]
            self.assertEqual(len(lines), 1, proc.stderr)

    def test_record_without_intent_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            good = os.path.join(tmp, "good.json")
            bad = os.path.join(tmp, "bad.jsonl")
            with open(good, "w", encoding="utf-8") as handle:
                json.dump([step("CALL")], handle)
            with open(bad, "w", encoding="utf-8") as handle:
                handle.write('{"slots":{}}\n')
            proc = self.run_cli("--pred", bad, "--gold", good)
            self.assertEqual(proc.returncode, 2)

    def test_cli_prints_one_json_summary_without_utterance_text(self):
        with tempfile.TemporaryDirectory() as tmp:
            pred = os.path.join(tmp, "pred.json")
            gold = os.path.join(tmp, "gold.jsonl")
            out = os.path.join(tmp, "out.json")
            with open(pred, "w", encoding="utf-8") as handle:
                json.dump([step("MESSAGE_SEND", {"CONTENT": "saapadu ready secret"})], handle)
            with open(gold, "w", encoding="utf-8") as handle:
                handle.write(json.dumps(step("MESSAGE_SEND", {"CONTENT": "saapadu ready secret"})) + "\n")
            proc = self.run_cli("--pred", pred, "--gold", gold, "--out", out)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            summary = json.loads(proc.stdout)
            self.assertEqual(summary["n"], 1)
            self.assertEqual(summary["exact"], 1)
            self.assertEqual(summary["scorer_commit_hash"], label_score.scorer_commit_hash())
            self.assertNotIn("saapadu", proc.stdout)
            self.assertNotIn("secret", proc.stdout)
            with open(out, "r", encoding="utf-8") as handle:
                self.assertEqual(json.loads(handle.read()), summary)

    def test_counts_mismatch_exits_2(self):
        with tempfile.TemporaryDirectory() as tmp:
            pred = os.path.join(tmp, "pred.json")
            gold = os.path.join(tmp, "gold.json")
            with open(pred, "w", encoding="utf-8") as handle:
                json.dump([step("CALL")], handle)
            with open(gold, "w", encoding="utf-8") as handle:
                json.dump([step("CALL"), step("CALL")], handle)
            proc = self.run_cli("--pred", pred, "--gold", gold)
            self.assertEqual(proc.returncode, 2)


class CommitHashTest(unittest.TestCase):
    def test_stable_and_equals_file_contents(self):
        with open(SCORER, "rb") as handle:
            expected = hashlib.sha256(handle.read()).hexdigest()
        self.assertEqual(label_score.scorer_commit_hash(), expected)
        self.assertEqual(label_score.scorer_commit_hash(), label_score.scorer_commit_hash())
        self.assertEqual(len(expected), 64)


class SummaryPrivacyTest(unittest.TestCase):
    def test_summary_has_no_utterance_text_or_slot_values(self):
        pred = [step("MESSAGE_SEND", {"CONTENT": "saapadu ready secret"})]
        gold = [step("MESSAGE_SEND", {"CONTENT": "saapadu ready secret"})]
        summary = label_score.score_set(pred, gold)
        text = json.dumps(summary, sort_keys=True)
        self.assertNotIn("saapadu", text)
        self.assertNotIn("secret", text)
        self.assertEqual(summary["n"], 1)
        self.assertEqual(summary["exact"], 1)
        self.assertEqual(summary["intent"], 1.0)
        self.assertEqual(summary["refusals"], {"gold": 0, "pred": 0})
        self.assertEqual(summary["asks"], {"gold": 0})

    def test_counts_refusals_and_asks(self):
        golds = [step("REFUSAL"), step("ASK")]
        preds = [step("REFUSAL"), step("CALL")]
        summary = label_score.score_set(preds, golds)
        self.assertEqual(summary["n"], 2)
        self.assertEqual(summary["exact"], 1)
        self.assertEqual(summary["refusals"], {"gold": 1, "pred": 1})
        self.assertEqual(summary["asks"], {"gold": 1})


if __name__ == "__main__":
    unittest.main()
