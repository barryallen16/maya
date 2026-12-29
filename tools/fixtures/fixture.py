#!/usr/bin/env python3
"""Convert a capture dump into a normalised, PII-redacted Maya fixture (base design §9.1).

CLI:
  python3 tools/fixtures/fixture.py --input <xml|json> --app <id> --state <name>
      --out <json> [--source uiautomator|service] [--oem <oem>] [--api <n>]
      [--app-version <v>] [--partial] [--synthetic]

Writes `{"snapshot": ScreenSnapshot, "app", "state", "source", "oem", "api",
"appVersion", "partial", "synthetic", "contentHash"}`. `contentHash` is the SHA-256 hex
digest of `normalise.canonical(redacted_snapshot)`. Legacy uiautomator inputs are always
`partial: true`. Never prints raw dump text to stdout; exits 1 when `redact.find_leftovers`
finds any remaining 10+-digit run, 6-digit PIN or `@`.
"""
import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import normalise  # noqa: E402
import redact  # noqa: E402
import snapshot as snapshot_mod  # noqa: E402


def redact_snapshot(snap, mapping=None):
    """Redact text/desc/hint/stateDesc/rawText/viewId/titles/markers in place; return snap."""
    if mapping is None:
        mapping = {}
    for window in snap.get("windows", []):
        if isinstance(window.get("title"), str):
            window["title"] = redact.redact(window["title"], mapping)
    for node in snap.get("nodes", []):
        for field in ("text", "desc", "hint", "stateDesc", "rawText", "viewId"):
            if isinstance(node.get(field), str):
                node[field] = redact.redact(node[field], mapping)
    fingerprint = snap.get("fingerprint")
    if isinstance(fingerprint, dict):
        if isinstance(fingerprint.get("activityHint"), str):
            fingerprint["activityHint"] = redact.redact(fingerprint["activityHint"], mapping)
        if isinstance(fingerprint.get("markers"), list):
            fingerprint["markers"] = [
                redact.redact(marker, mapping) if isinstance(marker, str) else marker
                for marker in fingerprint["markers"]
            ]
    return snap


def build_fixture(content, app, state, source=None, oem=None, api=None,
                  app_version=None, partial=False, synthetic=False):
    """Return the fixture dict for raw dump text or a parsed service dump."""
    if source is None:
        source = "uiautomator" if isinstance(content, str) and content.lstrip().startswith("<") else "service"
    snap = snapshot_mod.build_snapshot(content, source=source)
    redact_snapshot(snap, {})
    return {
        "snapshot": snap,
        "app": app,
        "state": state,
        "source": source,
        "oem": oem,
        "api": api,
        "appVersion": app_version,
        "partial": bool(partial or source == "uiautomator"),
        "synthetic": bool(synthetic),
        "contentHash": normalise.content_hash(snap),
    }


def _parser():
    parser = argparse.ArgumentParser(description="Convert a screen dump to a redacted fixture.")
    parser.add_argument("--input", required=True)
    parser.add_argument("--app", required=True)
    parser.add_argument("--state", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--source", choices=("uiautomator", "service"), default=None)
    parser.add_argument("--oem", default=None)
    parser.add_argument("--api", type=int, default=None)
    parser.add_argument("--app-version", dest="app_version", default=None)
    parser.add_argument("--partial", action="store_true")
    parser.add_argument("--synthetic", action="store_true")
    return parser


def main(argv=None):
    args = _parser().parse_args(argv)
    try:
        with open(args.input, encoding="utf-8") as handle:
            content = handle.read()
    except OSError as error:
        print(f"cannot read input: {error.strerror}", file=sys.stderr)
        return 1
    try:
        fixture = build_fixture(
            content, args.app, args.state, source=args.source, oem=args.oem,
            api=args.api, app_version=args.app_version, partial=args.partial,
            synthetic=args.synthetic,
        )
    except (ValueError, TypeError) as error:
        print(f"conversion failed: {error}", file=sys.stderr)
        return 1
    serialized = normalise.canonical(fixture)
    leftovers = redact.find_leftovers(serialized)
    if leftovers:
        kinds = sorted({item if item == "@" else ("pin" if len(item) == 6 else "number") for item in leftovers})
        print(f"leftover PII detected ({len(leftovers)} matches: {', '.join(kinds)})", file=sys.stderr)
        return 1
    out_dir = os.path.dirname(os.path.abspath(args.out))
    os.makedirs(out_dir, exist_ok=True)
    with open(args.out, "w", encoding="utf-8") as handle:
        handle.write(serialized + "\n")
    print(f"wrote {args.out} contentHash={fixture['contentHash']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
