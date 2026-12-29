#!/usr/bin/env python3
r"""Text normalisation and canonical JSON for tools/fixtures (base design §5.1, §3.2).

`normalise(text)` maps NBSP and U+202F to space, U+2010/U+2011 to "-", U+A789 to ":",
strips U+200B, U+200C, U+200E, U+200F, U+FEFF, U+2064 and U+E0000..U+E007F, trims and
collapses whitespace. U+200D (ZWJ) is kept: it is meaningful in emoji sequences and Indic
text. U+FE0F is stripped only when `compare_emoji=True` (the "when comparing emoji" rule in
§5.1), so display text keeps its variation selector.

`canonical(obj)` mirrors `JsonValue.canonical()` in
`core/contracts/src/main/kotlin/app/maya/contracts/Json.kt`:
- object keys are NFC-normalised and sorted by code point;
- every string value is NFC-normalised;
- no whitespace (`separators=(",", ":")`);
- non-ASCII characters are emitted literally;
- escapes are only `\"`, `\\`, `\b`, `\f`, `\n`, `\r`, `\t`, and other controls < 0x20 as
  lowercase `\u00xx`; `/` is not escaped;
- integers are exact signed decimal (Python int);
- floats are finite shortest round-trip values: `-0.0` and `0.0` -> `0`, plain decimal for
  values in `[1e-6, 1e21)`, scientific `d[.ddd]e±n` outside, integral floats without `.0`
  (for example `1.0 -> 1`, `123.4500 -> 123.45`, `1e-6 -> 0.000001`, `1e-7 -> 1e-7`,
  `1e20 -> 1 followed by 20 zeros`, `1e21 -> 1e+21`);
- booleans and null are `true`, `false`, `null`; array order is preserved; non-finite floats
  and non-string object keys raise `ValueError` / `TypeError`.
"""
import hashlib
import math
import re
import unicodedata

_MAP = str.maketrans({
    "\u00a0": " ",
    "\u202f": " ",
    "\u2010": "-",
    "\u2011": "-",
    "\ua789": ":",
})  # fmt: skip
_STRIP = frozenset(
    ["\u200b", "\u200c", "\u200e", "\u200f", "\ufeff", "\u2064"]
    + [chr(cp) for cp in range(0xE0000, 0xE0080)]
)
_WS = re.compile(r"\s+")


def normalise(text, compare_emoji=False):
    """Return §5.1-normalised text; strip U+FE0F only when comparing emoji."""
    if text is None:
        return ""
    out = str(text).translate(_MAP)
    strip = _STRIP | ({"\ufe0f"} if compare_emoji else set())
    out = "".join(ch for ch in out if ch not in strip)
    return _WS.sub(" ", out).strip()


def _format_float(value):
    if not math.isfinite(value):
        raise ValueError(f"JSON cannot represent {value!r}")
    if value == 0.0:
        return "0"
    negative = value < 0.0
    raw = repr(abs(value))
    if "e" in raw or "E" in raw:
        mantissa, exp_text = re.split("[eE]", raw)
        exp10 = int(exp_text)
    else:
        mantissa, exp10 = raw, 0
    if "." in mantissa:
        whole, frac = mantissa.split(".", 1)
        digits = whole + frac
        point = len(whole) + exp10
    else:
        digits = mantissa
        point = len(mantissa) + exp10
    leading = len(digits) - len(digits.lstrip("0"))
    digits = digits.lstrip("0") or "0"
    point -= leading
    digits = digits.rstrip("0") or "0"
    count = len(digits)
    if count <= point <= 21:
        body = digits + "0" * (point - count)
    elif 1 <= point <= 21:
        body = digits[:point] + "." + digits[point:]
    elif -5 <= point <= 0:
        body = "0." + "0" * (-point) + digits
    else:
        mantissa_out = digits if count == 1 else digits[0] + "." + digits[1:]
        exponent = point - 1
        body = mantissa_out + "e" + ("+" if exponent >= 0 else "") + str(exponent)
    return "-" + body if negative else body


def _quote(raw):
    normalized = unicodedata.normalize("NFC", raw)
    out = ['"']
    for ch in normalized:
        if ch == '"':
            out.append('\\"')
        elif ch == "\\":
            out.append("\\\\")
        elif ch == "\b":
            out.append("\\b")
        elif ch == "\f":
            out.append("\\f")
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif ch == "\t":
            out.append("\\t")
        elif ord(ch) < 0x20:
            out.append("\\u" + format(ord(ch), "04x"))
        else:
            out.append(ch)
    out.append('"')
    return "".join(out)


def _write(value):
    if value is None:
        return "null"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, int):
        return str(value)
    if isinstance(value, float):
        return _format_float(value)
    if isinstance(value, str):
        return _quote(value)
    if isinstance(value, (list, tuple)):
        return "[" + ",".join(_write(item) for item in value) + "]"
    if isinstance(value, dict):
        pairs = []
        for key, item in value.items():
            if not isinstance(key, str):
                raise TypeError(f"JSON object key must be a string, got {type(key).__name__}")
            pairs.append((unicodedata.normalize("NFC", key), item))
        pairs.sort(key=lambda pair: pair[0])
        for (a, _), (b, _) in zip(pairs, pairs[1:]):
            if a == b:
                raise ValueError(f"duplicate JSON key after NFC normalisation: {a!r}")
        return "{" + ",".join(_quote(k) + ":" + _write(v) for k, v in pairs) + "}"
    raise TypeError(f"unsupported JSON value type: {type(value).__name__}")


def canonical(obj):
    """Canonical JSON text for a Python JSON value (see module docstring)."""
    return _write(obj)


def content_hash(obj):
    """SHA-256 hex digest of canonical(obj), UTF-8 encoded."""
    return hashlib.sha256(canonical(obj).encode("utf-8")).hexdigest()
