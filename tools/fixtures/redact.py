#!/usr/bin/env python3
"""Deterministic PRIV-4 redaction for fixture text fields (base design §8 PRIV-4, §5.2).

`redact(text, mapping)` replaces emails, phone numbers, 10+-digit runs, address tokens
("Door No", street suffixes), 6-digit PINs and synthetic words from `synthetic_words.txt`
with stable `<KIND_N>` tokens. `mapping` maps an original value to its token, so the same
input always gets the same token across nodes, titles and paired fields.

`find_leftovers(serialized_text)` scans a serialized fixture (or plain text) for any
remaining 10+-digit run, 6-digit PIN or `@`. When the input is valid JSON, numeric/hex
metadata keys (`capturedAtMs`, `seq`, `eventSeq`, `hash`, `contentHash`) are skipped so
fixture metadata is not mistaken for PII; all other strings and numbers are scanned.
"""
import json
import os
import re

SYNTHETIC_WORDS_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "synthetic_words.txt")
_TOKEN_KIND = {"name": "CONTACT", "contact": "CONTACT", "title": "TITLE", "query": "QUERY", "place": "PLACE"}
_EMAIL = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
_PHONE = re.compile(r"(?<![0-9A-Za-z])\+?\d(?:[\s().-]*\d){8,}(?![0-9A-Za-z])")
_DIGITS10 = re.compile(r"(?<![0-9A-Za-z])\d{10,}(?![0-9A-Za-z])")
_DOOR = re.compile(r"\bDoor\s+No\.?(?:\s*[:#.-]?\s*[A-Za-z0-9/]+)?", re.IGNORECASE)
_STREET_SUFFIX = (
    r"(?:Road|Rd|Street|St|Lane|Ln|Avenue|Ave|Nagar|Colony|Layout|Cross|Main|Marg|Path|"
    r"Boulevard|Blvd|Drive|Way|Park|Gardens?|Extension|Ext|Block|Sector)"
)
_STREET = re.compile(
    r"\b[A-Za-z0-9]+(?:\s+[A-Za-z0-9]+){0,3}\s+" + _STREET_SUFFIX + r"\b\.?", re.IGNORECASE
)
_PIN = re.compile(r"(?<![0-9A-Za-z])\d{6}(?![0-9A-Za-z])")
_SKIP_LEFTOVER_KEYS = frozenset({"capturedAtMs", "seq", "eventSeq", "hash", "contentHash"})
_LEFTOVER_10 = re.compile(r"(?<![0-9A-Za-z])\d{10,}(?![0-9A-Za-z])")
_LEFTOVER_PIN = re.compile(r"(?<![0-9A-Za-z])\d{6}(?![0-9A-Za-z])")


def load_words(path=SYNTHETIC_WORDS_PATH):
    """Return {category: [value, ...]} from synthetic_words.txt; comments are ignored."""
    words = {}
    if not os.path.isfile(path):
        return words
    with open(path, encoding="utf-8") as handle:
        for raw in handle:
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            category, value = (line.split(":", 1) + [""])[:2] if ":" in line else ("", line)
            category = category.strip().lower()
            value = value.strip()
            if value and category in _TOKEN_KIND:
                words.setdefault(category, []).append(value)
    return words


def _token(mapping, kind, raw):
    if raw in mapping:
        return mapping[raw]
    prefix = "<" + kind + "_"
    used = set()
    for token in mapping.values():
        if token.startswith(prefix) and token.endswith(">"):
            tail = token[len(prefix):-1]
            if tail.isdigit():
                used.add(int(tail))
    index = 1
    while index in used:
        index += 1
    token = f"<{kind}_{index}>"
    mapping[raw] = token
    return token


def _word_lookup():
    lookup = {}
    for category, values in load_words().items():
        for value in values:
            lookup.setdefault(value.lower(), _TOKEN_KIND[category])
    return lookup


_WORD_LOOKUP = _word_lookup()
_WORD_PATTERN = (
    re.compile(
        r"(?<!\w)(?:" + "|".join(re.escape(w) for w in sorted(_WORD_LOOKUP, key=len, reverse=True)) + r")(?!\w)",
        re.IGNORECASE,
    )
    if _WORD_LOOKUP
    else None
)


def redact(text, mapping):
    """Return `text` with PII/address/synthetic-word tokens substituted consistently."""
    if not isinstance(text, str) or not text:
        return text
    value = _EMAIL.sub(lambda m: _token(mapping, "EMAIL", m.group(0)), text)
    value = _PHONE.sub(lambda m: _token(mapping, "PHONE", m.group(0)), value)
    value = _DOOR.sub(lambda m: _token(mapping, "ADDRESS", m.group(0)), value)
    value = _STREET.sub(lambda m: _token(mapping, "ADDRESS", m.group(0)), value)
    value = _DIGITS10.sub(lambda m: _token(mapping, "DIGITS", m.group(0)), value)
    value = _PIN.sub(lambda m: _token(mapping, "PIN", m.group(0)), value)
    if _WORD_PATTERN is not None:
        value = _WORD_PATTERN.sub(
            lambda m: _token(mapping, _WORD_LOOKUP[m.group(0).lower()], m.group(0).lower()),
            value,
        )
    return value


def _iter_scannable(value, skip_keys):
    if isinstance(value, dict):
        for key, item in value.items():
            if key in skip_keys:
                continue
            if isinstance(key, str):
                yield key
            yield from _iter_scannable(item, skip_keys)
    elif isinstance(value, (list, tuple)):
        for item in value:
            yield from _iter_scannable(item, skip_keys)
    elif isinstance(value, bool):
        return
    elif isinstance(value, (str, int, float)):
        yield str(value)


def find_leftovers(serialized_text):
    """Return remaining 10+-digit runs, 6-digit PINs and `@` found in serialized text."""
    if not isinstance(serialized_text, str):
        return []
    try:
        parsed = json.loads(serialized_text)
    except (ValueError, TypeError):
        chunks = [serialized_text]
    else:
        chunks = list(_iter_scannable(parsed, _SKIP_LEFTOVER_KEYS))
    found = []
    for chunk in chunks:
        found.extend(m.group(0) for m in _LEFTOVER_10.finditer(chunk))
        found.extend(m.group(0) for m in _LEFTOVER_PIN.finditer(chunk))
        if "@" in chunk:
            found.append("@")
    return found
