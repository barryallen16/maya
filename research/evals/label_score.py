#!/usr/bin/env python3
"""Scorer for labeller records over `{intent, slots, negated, order}`. Base design §4.3.

Rules (§4.3 Corpus and scorer):
- multi-step is equal only if the ordered intents and their slots match;
- INDIRECT matches its `rephrase` or its span text;
- any refusal matches any refusal;
- an `Ask` matches when the expected value is absent.

Input is a JSON array or JSONL. A step is `{intent, slots, negated, order}`; a multi-step record
is an array of steps, or `{steps: [...]}`. Text is compared through `tools/fixtures/normalise.py`;
numbers and enums compare exactly. Output holds only counts, booleans and hashes (PRIV-1).
"""
import argparse
import hashlib
import json
import os
import sys
import unicodedata

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
if REPO_ROOT not in sys.path:
    sys.path.insert(0, REPO_ROOT)

from tools.fixtures.normalise import normalise  # noqa: E402

REFUSAL = "REFUSAL"
ASK = "ASK"
INDIRECT = "INDIRECT"
FIELDS = ("intent", "slots", "negated", "order")


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def _as_list(record):
    """Ordered steps of a record; a bare object is one step."""
    if isinstance(record, list):
        return record
    if isinstance(record, dict):
        steps = record.get("steps")
        return steps if isinstance(steps, list) else [record]
    raise ValueError("record must be an object or an array of objects")


def _intent(step):
    intent = step.get("intent") if isinstance(step, dict) else None
    if not isinstance(intent, str):
        raise ValueError("step is missing a string intent")
    return intent


def _slot_names(step):
    slots = step.get("slots")
    if slots is None:
        return set()
    if isinstance(slots, dict):
        return {name for name, value in slots.items() if value is not None}
    if isinstance(slots, list):
        names = set()
        for item in slots:
            if not isinstance(item, dict):
                raise ValueError("slot item must be an object")
            name = item.get("name") or item.get("slot")
            if isinstance(name, str):
                names.add(name)
        return names
    raise ValueError("slots must be an object or an array")


def _slot_value(step, slot):
    """Value of a slot on a step, or None when absent; supports maps and slot item lists."""
    slots = step.get("slots")
    if slots is None:
        return None
    if isinstance(slots, dict):
        return slots.get(slot)
    if isinstance(slots, list):
        for item in slots:
            if isinstance(item, dict) and (item.get("name") == slot or item.get("slot") == slot):
                return item.get("value")
        return None
    raise ValueError("slots must be an object or an array")


def _text(value):
    # normalise() collapses whitespace and strips invisibles; NFC is applied on the text side.
    return unicodedata.normalize("NFC", normalise(value))


def _text_or_ask(value):
    """ASK passes through so an announced rephrase is compared with the same normaliser."""
    return value if value == ASK else _text(value)


def _slot_matches(pred, gold, slot):
    """Absent/ASK on either side matches absence; text via normaliser; enum/number exact."""
    p = _slot_value(pred, slot)
    g = _slot_value(gold, slot)
    # Base design §4.3: an Ask matches only when the expected value is absent; a predicted ASK
    # never matches a present gold value (it is a wrong prediction, not a wildcard).
    if p == ASK:
        return g is None or g == ASK
    if g == ASK:
        return p is None or p == ASK
    if p is None or g is None:
        return p is None and g is None
    if isinstance(g, bool):
        return isinstance(p, bool) and p == g
    if _is_number(g):
        return _is_number(p) and p == g
    if isinstance(g, str):
        return isinstance(p, str) and _text(p) == _text(g)
    return p == g


def _rephrase(step):
    value = step.get("rephrase")
    return value if isinstance(value, str) else None


def _span_text(step):
    spans = step.get("spans")
    if not isinstance(spans, dict):
        return None
    values = []
    for value in spans.values():
        if isinstance(value, str):
            values.append(value)
        elif isinstance(value, dict) and isinstance(value.get("text"), str):
            values.append(value["text"])
    return values or None


def _indirect_step_matches(pred, gold):
    """A gold INDIRECT step matches when the predicted values equal the rephrase or a span text."""
    expected = _slot_value(gold, "CONTENT")
    announced = _rephrase(gold)
    spans = _span_text(gold) or []
    if expected is None and announced is None and not spans:
        return True
    if announced is not None and _text_or_ask(_slot_value(pred, "CONTENT")) == _text_or_ask(announced):
        return True
    if expected is not None and _text(_slot_value(pred, "CONTENT")) == _text(expected):
        return True
    for candidate in spans:
        for slot in _slot_names(gold):
            if _text(_slot_value(pred, slot)) == _text(candidate):
                return True
    return False


def _slots_match(pred, gold):
    return all(_slot_matches(pred, gold, slot) for slot in _slot_names(gold) | _slot_names(pred))


def _order_matches(pred_steps, gold_steps):
    gold_orders = [step.get("order") for step in gold_steps]
    if all(order is None for order in gold_orders):
        return True
    return [step.get("order") for step in pred_steps] == gold_orders


def _is_refusal(record):
    steps = _as_list(record)
    return len(steps) == 1 and _intent(steps[0]) == REFUSAL


def _is_ask(record):
    return any(_intent(step) == ASK for step in _as_list(record))


def score_record(pred, gold):
    """Score one record: exact match plus per-field boolean breakdown."""
    pred_steps = _as_list(pred)
    gold_steps = _as_list(gold)
    if _is_refusal(gold) or _is_refusal(pred):
        both_refusal = _is_refusal(gold) and _is_refusal(pred)
        return {field: both_refusal for field in ("exact",) + FIELDS}
    same_shape = len(pred_steps) == len(gold_steps)
    pred_intents = [_intent(step) for step in pred_steps]
    gold_intents = [_intent(step) for step in gold_steps]
    intent = same_shape and pred_intents == gold_intents
    order = intent and _order_matches(pred_steps, gold_steps)
    negated = same_shape and all(
        bool(p.get("negated", False)) == bool(g.get("negated", False)) for p, g in zip(pred_steps, gold_steps)
    )
    slots = intent and all(
        _indirect_step_matches(p, g) if _intent(g) == INDIRECT else _slots_match(p, g)
        for p, g in zip(pred_steps, gold_steps)
    )
    return {
        "exact": intent and order and negated and slots,
        "intent": intent,
        "slots": slots,
        "negated": negated,
        "order": order,
    }


def score_set(preds, golds):
    """Aggregate scores over parallel lists of prediction and gold records."""
    if len(preds) != len(golds):
        raise ValueError("pred and gold have different record counts")
    rows = [score_record(p, g) for p, g in zip(preds, golds)]
    n = len(rows)

    def accuracy(field):
        return (sum(1 for row in rows if row[field]) / n) if n else 0.0

    return {
        "n": n,
        "exact": sum(1 for row in rows if row["exact"]),
        "intent": accuracy("intent"),
        "slots": accuracy("slots"),
        "negated": accuracy("negated"),
        "order": accuracy("order"),
        "refusals": {"gold": sum(1 for gold in golds if _is_refusal(gold)),
                     "pred": sum(1 for pred in preds if _is_refusal(pred))},
        "asks": {"gold": sum(1 for gold in golds if _is_ask(gold))},
    }


def scorer_commit_hash():
    """SHA-256 of this scorer's own source, so a record can pin the scorer version."""
    with open(os.path.abspath(__file__), "rb") as handle:
        return hashlib.sha256(handle.read()).hexdigest()


def _load_records(path):
    with open(path, "r", encoding="utf-8") as handle:
        raw = handle.read()
    if raw.lstrip().startswith("["):
        records = json.loads(raw)
    else:
        records = [json.loads(line) for line in raw.splitlines() if line.strip()]
    if not isinstance(records, list):
        raise ValueError("input must be a JSON array or JSONL")
    for record in records:
        for step in _as_list(record):
            _intent(step)
    return records


class _Parser(argparse.ArgumentParser):
    def error(self, message):
        print(f"label_score: {message}", file=sys.stderr)
        raise SystemExit(2)


def main(argv=None):
    parser = _Parser(prog="label_score.py", description="Score labeller records against gold. Base design §4.3.")
    parser.add_argument("--pred", required=True, help="predictions JSON array or JSONL")
    parser.add_argument("--gold", required=True, help="gold JSON array or JSONL")
    parser.add_argument("--out", help="optional JSON summary path")
    args = parser.parse_args(argv)
    try:
        summary = score_set(_load_records(args.pred), _load_records(args.gold))
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"label_score: {exc}", file=sys.stderr)
        raise SystemExit(2)
    summary["scorer_commit_hash"] = scorer_commit_hash()
    text = json.dumps(summary, sort_keys=True)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            handle.write(text + "\n")
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
