import io
import os
import tokenize

from common import REPO, iter_files, read_text

ROOTS = ["app", "core", "platform", "build-logic", "testing", "tools", "research"]
SUFFIXES = (".kt", ".kts", ".java", ".py")


def scan_c_comments(text):
    out = []
    i = 0
    n = len(text)
    line = 1
    while i < n:
        ch = text[i]
        if ch == "\n":
            line += 1
            i += 1
            continue
        if text.startswith('"""', i):
            j = i + 3
            while j < n:
                if text.startswith('"""', j):
                    end = j + 3
                    while end < n and text[end] == '"':
                        end += 1
                    line += text[i:end].count("\n")
                    i = end
                    break
                j += 1
            else:
                i = n
            continue
        if ch == '"':
            i = _skip_quoted(text, i, '"', True)
            continue
        if ch == "'":
            i = _skip_quoted(text, i, "'", False)
            continue
        if ch == "/" and i + 1 < n and text[i + 1] == "/":
            j = text.find("\n", i + 2)
            end = n if j == -1 else j
            out.append((i, end, line, False))
            i = end
            continue
        if ch == "/" and i + 1 < n and text[i + 1] == "*":
            depth = 1
            j = i + 2
            while j < n and depth > 0:
                if text[j] == "/" and j + 1 < n and text[j + 1] == "*":
                    depth += 1
                    j += 2
                elif text[j] == "*" and j + 1 < n and text[j + 1] == "/":
                    depth -= 1
                    j += 2
                else:
                    j += 1
            out.append((i, j, line, True))
            line += text[i:j].count("\n")
            i = j
            continue
        i += 1
    return out


def _skip_quoted(text, start, quote, allow_template):
    n = len(text)
    i = start + 1
    while i < n:
        ch = text[i]
        if ch == "\\":
            i += 2
            continue
        if allow_template and ch == "$" and i + 1 < n and text[i + 1] == "{":
            i = _skip_braces(text, i + 2)
            continue
        if ch == quote:
            return i + 1
        i += 1
    return n


def _skip_braces(text, start):
    n = len(text)
    i = start
    depth = 1
    while i < n and depth > 0:
        ch = text[i]
        if ch == "{":
            depth += 1
            i += 1
        elif ch == "}":
            depth -= 1
            i += 1
        elif text.startswith('"""', i):
            j = text.find('"""', i + 3)
            i = n if j == -1 else j + 3
        elif ch == '"':
            i = _skip_quoted(text, i, '"', True)
        elif ch == "'":
            i = _skip_quoted(text, i, "'", False)
        else:
            i += 1
    return i


def scan_py_comments(text):
    out = []
    line_offsets = [0]
    for idx, ch in enumerate(text):
        if ch == "\n":
            line_offsets.append(idx + 1)
    try:
        for tok in tokenize.generate_tokens(io.StringIO(text).readline):
            if tok.type != tokenize.COMMENT:
                continue
            row, col = tok.start
            if row == 1 and tok.string.startswith("#!"):
                continue
            end_row, end_col = tok.end
            start = line_offsets[row - 1] + col
            end = line_offsets[end_row - 1] + end_col
            out.append((start, end, row, False))
    except tokenize.TokenError:
        pass
    return out


def findings(base=REPO):
    out = []
    for rel in iter_files(base, ROOTS, SUFFIXES):
        text = read_text(base, rel)
        hits = scan_py_comments(text) if rel.endswith(".py") else scan_c_comments(text)
        for _, _, line, _ in hits:
            out.append(f"{rel}:{line}: code comment is banned")
    return out
