"""Shared helpers for the tools/lint guards. Standard library only."""
import os

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SKIP_DIRS = {"build", "generated", ".gradle", ".kotlin", ".git", "__pycache__"}


def iter_files(base, roots, suffixes=None):
    """Repo-relative paths under each root, skipping build and generated directories."""
    for root in roots:
        top = os.path.join(base, root)
        if os.path.isfile(top):
            rel = os.path.relpath(top, base)
            if suffixes is None or rel.endswith(tuple(suffixes)):
                yield rel
            continue
        if not os.path.isdir(top):
            continue
        for dirpath, dirnames, filenames in os.walk(top):
            dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
            for name in sorted(filenames):
                if suffixes and not name.endswith(tuple(suffixes)):
                    continue
                yield os.path.relpath(os.path.join(dirpath, name), base)


def read_text(base, rel):
    with open(os.path.join(base, rel), encoding="utf-8", errors="replace") as f:
        return f.read()


def line_findings(path, pattern, text, message):
    """path:line: message for every regex match in text."""
    out = []
    for lineno, line in enumerate(text.splitlines(), start=1):
        if pattern.search(line):
            out.append(f"{path}:{lineno}: {message}")
    return out
