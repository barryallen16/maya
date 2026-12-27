"""Log-check pass: privacy rules and log-based invariants shared by every on-device runner.

Maya's logs (logcat tag `Maya` and `files/maya_raw.log`) carry metadata only: timings, sizes,
status codes, action verbs, package names, and hashes in the `[verify]` records. The rules below
name the fields that would carry user content (transcripts, prompts, screen text, contacts) and the
request/response dumps that only temporary local builds may write. A match is a hard failure.

Findings never quote the offending text; they name the rule, the source and the line number, so
reports and CI summaries stay metadata-only. The raw evidence stays in the run's local artifacts.

Used by testing/e2e (every scenario), testing/voice (every scenario) and testing/ui (the run's
privacy audit and its realtime abort rules).
"""
import re

FORBIDDEN_LOG_PATTERNS = [
    ("transcript_field", re.compile(r'\btranscript="')),
    ("prompt_field", re.compile(r"\bprompt=")),
    ("raw_field", re.compile(r'\braw="')),
    ("spoken_field", re.compile(r'\bspoken="')),
    ("text_field", re.compile(r'\btext="')),
    ("saved_contacts_field", re.compile(r"\bsavedContacts=")),
    ("label_field", re.compile(r'\blabel="')),
    ("contact_field", re.compile(r'\bcontact="')),
    ("view_id_field", re.compile(r"\bviewId=")),
    ("planner_req_tag", re.compile(r"\[planner_req\]")),
    ("planner_res_tag", re.compile(r"\[planner_res\]")),
    ("confirm_translate_tag", re.compile(r"\[confirm_translate\]")),
]

# Abort rules for live runs: the UI suite stops Maya as soon as one matches. The e2e and voice
# runners apply the same rules as invariants (see LOG_INVARIANTS).
ABORT_RULES = (
    ("self_app_action", r"\[execute\] action=(?:Tap|LongPress|Type|Point)\b[^\n]*pkg=app\.maya\.agent\b"),
)
SELF_ACTION = re.compile(ABORT_RULES[0][1])
NON_EDITABLE_TYPE = re.compile(r"\[execute\] action=Type\b[^\n]*edit=false")
PREOPEN = re.compile(r"\[preopen\]")

# Log stages that mean a model request went out. Any one of them on an instant path is a
# regression (the e2e ledger keeps its own, non-overlapping list for counting credits).
MODEL_REQUEST_MARKERS = [
    re.compile(r"\[llm_req\]"),
    re.compile(r"\[plan_req\]"),
    re.compile(r"\[tts_req\] .*cacheHit=false"),
    re.compile(r"\[translate\] (?:ok|error)"),
    re.compile(r"\[prism\] (?:ms=|error)"),
    re.compile(r"\[stt\] (?:ok|error)"),
]

MIN_SECRET_CHARS = 12  # shorter commands ("volume up") are common words, not evidence of a leak
MIN_NAME_CHARS = 3


THREADTIME = re.compile(r"^\S+\s+\S+\s+(\d+)\s+\d+\s+\w\s+(.*?)\s*: ")


def process_lines(logcat_text, pids, tag="Maya"):
    """Lines of a `logcat -v threadtime` dump that Maya wrote: its tag, or any tag from its process."""
    out = []
    for line in (logcat_text or "").splitlines():
        m = THREADTIME.match(line)
        if m and (m.group(1) in pids or m.group(2) == tag):
            out.append(line)
    return out


def _lines(text):
    return (text or "").replace("\r\n", "\n").split("\n")


def privacy_findings(sources, secrets=(), names=()):
    """Scans each source ({label: text}) for the forbidden fields, for any of `secrets` (texts the
    user said or typed, matched case-insensitively) and for `names` (contact names, whole words).
    Returns [{"rule", "source", "line"}]; the matched text itself is never included."""
    secrets = [s.strip().lower() for s in secrets if s and len(s.strip()) >= MIN_SECRET_CHARS]
    name_res = [(n, re.compile(r"(?<![\w])" + re.escape(n.strip()) + r"(?![\w])", re.IGNORECASE))
                for n in names if n and len(n.strip()) >= MIN_NAME_CHARS]
    found = []
    for source, text in sources.items():
        for no, line in enumerate(_lines(text), start=1):
            if not line:
                continue
            for rule, pattern in FORBIDDEN_LOG_PATTERNS:
                if pattern.search(line):
                    found.append({"rule": rule, "source": source, "line": no})
            low = line.lower()
            for i, secret in enumerate(secrets, start=1):
                if secret in low:
                    found.append({"rule": f"command_text_{i}", "source": source, "line": no})
            for i, (_, name_re) in enumerate(name_res, start=1):
                if name_re.search(line):
                    found.append({"rule": f"contact_name_{i}", "source": source, "line": no})
    return found


def summarize(findings, limit=4):
    """One metadata-only sentence for a report: rule@source:line, ..."""
    shown = ", ".join(f"{f['rule']}@{f['source']}:{f['line']}" for f in findings[:limit])
    more = f" and {len(findings) - limit} more" if len(findings) > limit else ""
    return f"{len(findings)} privacy finding(s): {shown}{more}"


def _count(patterns, lines):
    return sum(1 for line in lines if any(p.search(line) for p in patterns))


def _no_self_action(lines):
    n = _count([SELF_ACTION], lines)
    return n == 0, ("Maya never acted on its own UI" if n == 0 else f"Maya acted on its own UI {n} time(s) (self_app_action)")


def _no_model_request(lines):
    n = _count(MODEL_REQUEST_MARKERS, lines)
    return n == 0, ("no model request (instant path)" if n == 0 else f"{n} model request line(s) on a path that needs none")


def _no_type_into_non_editable(lines):
    n = _count([NON_EDITABLE_TYPE], lines)
    return n == 0, ("no typing into non-editable nodes" if n == 0 else f"typed into a non-editable node {n} time(s)")


def _no_app_preopened(lines):
    n = _count([PREOPEN], lines)
    return n == 0, ("no app pre-opened" if n == 0 else f"an app was pre-opened {n} time(s) where none may open")


# name -> (applies(scenario), evaluate(maya_lines) -> (ok, detail)). A scenario can opt out of one
# by listing it in "skip_log_invariants".
LOG_INVARIANTS = {
    "no_self_action": (lambda sc: True, _no_self_action),
    "no_model_request": (lambda sc: sc.get("model_calls", 0) == 0, _no_model_request),
    "no_type_into_non_editable": (lambda sc: sc.get("category") == "message", _no_type_into_non_editable),
    "no_app_preopened": (lambda sc: any(c.get("check") == "no_app_opened" for c in sc.get("expect", [])),
                         _no_app_preopened),
}


def invariant_outcomes(scenario, maya_lines):
    """Log-based invariants for one scenario, in the e2e runner's outcome format."""
    skip = set(scenario.get("skip_log_invariants", []))
    out = []
    for name, (applies, evaluate) in LOG_INVARIANTS.items():
        if name in skip or not applies(scenario):
            continue
        ok, detail = evaluate(maya_lines)
        out.append({"check": name, "ok": ok, "detail": detail, "invariant": True, "judge": "log"})
    return out
