#!/usr/bin/env python3
"""Selector lint for Maya app models and redacted fixtures (app-model-schema §6).

CLI:
  python3 tools/fixtures/lint_selectors.py --models <dir> --fixtures <dir> [--captures <dir>]

Minimal model JSON input: an object with `id` (snake_case, matching `<id>.json`) and
non-empty `packages`; `selectors`, `states`, `traps`, `noUiHandlers`, `flows`, `safety` are
validated when present (missing sections default to empty). `schemaVersion`, if present, must
be 1 (accepted for compatibility with the schema document; base design later removed it).
States use `allOf`/`anyOf`/`noneOf` predicate objects `{selector, minCount, maxCount, unique}`;
selector strings may be raw grammar or `@name` references.

Checks: model JSON/loader rules, selector grammar (§2), all `@name` references exist, and for
each fixture matching a model: the fixture state must match the model's first matching state,
and each positive state selector (allOf/anyOf) must match at least one node with non-zero
bounds (exactly one when `unique` or `maxCount == 1`); `noneOf` selectors must match zero.
Output is metadata-only JSON lines with `model`, `selectorName`, `fixture`/`captureLabel`,
`matchCount` and `reason`; raw capture text is never printed. Exit 0 with zero errors, else 1.
"""
import argparse
import json
import os
import re
import sys

_BOOL_KEYS = (
    "clickable", "editable", "scrollable", "checkable", "checked", "enabled", "selected",
    "focused",
)
_VALUE_KEYS = ("id", "id~", "text", "text~", "desc", "desc~", "label", "label~", "class")
_OP_KEYS = frozenset(_VALUE_KEYS) | frozenset(_BOOL_KEYS) | {"visible", "last", "has", "within"}
_STEP_OPS = frozenset({
    "open_app", "open_link", "tap", "type", "scroll", "back", "wait_state", "assert_state",
    "read_text", "read_rows", "ask_user", "confirm", "delegate_no_ui", "stop",
    "pick_row", "scroll_until", "settle", "enter_digits", "escape", "verify", "launch_link",
})
_HANDLER_KINDS = frozenset({"api", "intent", "deep_link", "notification_action", "qs_tile"})
_ALLOWED_OUTPUT = frozenset({"model", "selectorName", "fixture", "captureLabel", "matchCount", "reason"})


class SelectorError(ValueError):
    """Invalid selector syntax or unsupported atom."""


def _regex_can_start(text, index):
    previous = index - 1
    while previous >= 0 and text[previous].isspace():
        previous -= 1
    return previous < 0 or text[previous] in ":("


def _skip_quoted(text, index):
    index += 1
    while index < len(text):
        if text[index] == "\\":
            index += 2
            continue
        if text[index] == '"':
            return index + 1
        index += 1
    raise SelectorError("unterminated quoted value")


def _skip_regex(text, index):
    index += 1
    while index < len(text):
        if text[index] == "\\":
            index += 2
            continue
        if text[index] == "/":
            return index + 1
        index += 1
    raise SelectorError("unterminated regex")


def _skip_parens(text, index):
    depth = 0
    while index < len(text):
        char = text[index]
        if char == '"':
            index = _skip_quoted(text, index)
            continue
        if char == "/" and _regex_can_start(text, index):
            index = _skip_regex(text, index)
            continue
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return index + 1
        index += 1
    raise SelectorError("unterminated has:(...) expression")


def _split_top_level(text):
    parts, ops = [], []
    start, index, depth = 0, 0, 0
    while index < len(text):
        char = text[index]
        if char == '"':
            index = _skip_quoted(text, index)
            continue
        if char == "/" and _regex_can_start(text, index):
            index = _skip_regex(text, index)
            continue
        if char == "(":
            depth += 1
            index += 1
            continue
        if char == ")":
            depth -= 1
            if depth < 0:
                raise SelectorError("unbalanced ')'")
            index += 1
            continue
        if char == ">" and depth == 0:
            operator = ">>" if text.startswith(">>", index) else ">"
            parts.append(text[start:index])
            ops.append(operator)
            index += len(operator)
            start = index
            continue
        index += 1
    if depth != 0:
        raise SelectorError("unbalanced '('")
    parts.append(text[start:])
    return parts, ops


def _unescape(raw):
    out, index = [], 0
    while index < len(raw):
        char = raw[index]
        if char == "\\":
            if index + 1 >= len(raw) or raw[index + 1] not in ('"', "\\"):
                raise SelectorError("unsupported escape in quoted value")
            out.append(raw[index + 1])
            index += 2
        else:
            out.append(char)
            index += 1
    return "".join(out)


def _read_value(text, start, key):
    if start >= len(text):
        raise SelectorError(f"missing value for {key}")
    char = text[start]
    if char == '"':
        end = _skip_quoted(text, start)
        return _unescape(text[start + 1:end - 1]), False, end
    if char == "/":
        end = _skip_regex(text, start)
        return text[start + 1:end - 1], True, end
    end = start
    while end < len(text) and not text[end].isspace():
        end += 1
    value = text[start:end]
    if not value:
        raise SelectorError(f"missing value for {key}")
    return value, False, end


def _read_atom(text, index):
    while index < len(text) and text[index].isspace():
        index += 1
    if index >= len(text):
        raise SelectorError("empty selector expression")
    start = index
    while index < len(text) and not text[index].isspace() and text[index] != ":":
        index += 1
    key = text[start:index]
    if index >= len(text) or text[index] != ":":
        if key == "visible":
            return ("atom", "visible", None, None), index
        if key == "last":
            return ("atom", "last", None, None), index
        raise SelectorError(f"unknown selector atom: {key}")
    if key not in _OP_KEYS:
        raise SelectorError(f"unknown selector atom: {key}")
    value_start = index + 1
    if key == "has":
        if value_start < len(text) and text[value_start] == "(":
            end = _skip_parens(text, value_start)
            inner = parse_selector(text[value_start + 1:end - 1])
            return ("has", inner), end
        inner_atom, end = _read_atom(text, value_start)
        return ("has", inner_atom), end
    if key == "within":
        if value_start >= len(text) or text[value_start] != "@":
            raise SelectorError("within: expects @selector")
        name_start = value_start + 1
        end = name_start
        while end < len(text) and (text[end].isalnum() or text[end] in "_-."):
            end += 1
        name = text[name_start:end]
        if not name:
            raise SelectorError("within: expects @selector")
        return ("within", name), end
    value, is_regex, end = _read_value(text, value_start, key)
    if end < len(text) and not text[end].isspace():
        raise SelectorError(f"unexpected trailing text after {key} value")
    if key in _BOOL_KEYS:
        if is_regex or value not in ("true", "false"):
            raise SelectorError(f"{key} expects true or false")
        return ("atom", key, value == "true", None), end
    if key in _VALUE_KEYS:
        if not value:
            raise SelectorError(f"empty value for {key}")
        if key == "id~" and not is_regex:
            raise SelectorError("id~ requires /regex/")
        if key == "class" and is_regex:
            raise SelectorError("class does not accept a regex")
        compiled = None
        if is_regex:
            try:
                compiled = re.compile(value, re.IGNORECASE)
            except re.error as error:
                raise SelectorError(f"invalid regex: {error.msg}") from error
        return ("atom", key, value, compiled), end
    raise SelectorError(f"unknown selector atom: {key}")


def _parse_segment(segment):
    atoms, index = [], 0
    while index < len(segment):
        while index < len(segment) and segment[index].isspace():
            index += 1
        if index >= len(segment):
            break
        atom, index = _read_atom(segment, index)
        atoms.append(atom)
    if not atoms:
        raise SelectorError("empty selector expression")
    return atoms[0] if len(atoms) == 1 else ("and", atoms)


def parse_selector(raw):
    """Parse a §2 selector string into an AST; raises SelectorError on invalid syntax."""
    if not isinstance(raw, str):
        raise SelectorError("selector must be a string")
    text = raw.strip()
    if not text:
        raise SelectorError("empty selector")
    parts, operators = _split_top_level(text)
    segments = []
    for part in parts:
        stripped = part.strip()
        if not stripped:
            raise SelectorError("empty side of combinator")
        segments.append(_parse_segment(stripped))
    ast = segments[0]
    for operator, right in zip(operators, segments[1:]):
        ast = ("op", operator, ast, right)
    return ast


def _flag(node, name):
    flags = node.get("flags") if isinstance(node.get("flags"), dict) else {}
    if name in flags:
        return bool(flags[name])
    return bool(node.get(name, False))


def _view_bounds(node):
    raw = node.get("bounds")
    if isinstance(raw, dict):
        return (
            int(raw.get("l", raw.get("left", 0))), int(raw.get("t", raw.get("top", 0))),
            int(raw.get("r", raw.get("right", 0))), int(raw.get("b", raw.get("bottom", 0))),
        )
    if isinstance(raw, (list, tuple)) and len(raw) >= 4:
        return tuple(int(raw[i]) for i in range(4))
    if isinstance(raw, str):
        numbers = re.findall(r"-?\d+", raw)
        if len(numbers) >= 4:
            return tuple(int(n) for n in numbers[:4])
    return (0, 0, 0, 0)


def _node_view(node):
    flags = node.get("flags") if isinstance(node.get("flags"), dict) else {}
    view_id = node.get("viewId", node.get("resourceId"))
    text = str(node.get("text", "") or "")
    desc = str(node.get("desc", node.get("contentDesc", "")) or "")
    hint = str(node.get("hint", "") or "")
    label = node.get("label")
    if not isinstance(label, str) or not label:
        label = text if text.strip() else desc if desc.strip() else hint
    return {
        "key": node.get("key", node.get("id")),
        "parent": node.get("parent", node.get("parentId")),
        "viewId": view_id,
        "cls": str(node.get("cls", node.get("role", node.get("class", ""))) or ""),
        "text": text,
        "desc": desc,
        "label": label,
        "bounds": _view_bounds(node),
        "raw": node,
    }


def _is_descendant(candidate, ancestor_key, context):
    seen, current, hops = set(), candidate, 0
    while hops < 64:
        parent_key = current["parent"]
        if parent_key is None or parent_key in seen:
            return False
        if parent_key == ancestor_key:
            return True
        seen.add(parent_key)
        current = context["by_key"].get(parent_key)
        if current is None:
            return False
        hops += 1
    return False


def _contains_bounds(inner, outer):
    il, it, ir, ib = inner
    ol, ot, or_, ob = outer
    return ir > il and ib > it and or_ > ol and ob > ot and il >= ol and it >= ot and ir <= or_ and ib <= ob


def _within_refs(ast):
    kind = ast[0]
    if kind == "within":
        yield ast[1]
    elif kind == "has":
        yield from _within_refs(ast[1])
    elif kind == "and":
        for child in ast[1]:
            yield from _within_refs(child)
    elif kind == "op":
        yield from _within_refs(ast[2])
        yield from _within_refs(ast[3])


def _matches(ast, node, context):
    kind = ast[0]
    if kind == "and":
        return all(_matches(atom, node, context) for atom in ast[1])
    if kind == "has":
        return any(_is_descendant(other, node["key"], context) and _matches(ast[1], other, context)
                   for other in context["nodes"])
    if kind == "within":
        name = ast[1]
        active = context.setdefault("active_refs", set())
        target_ast = context.get("compiled", {}).get(name)
        if target_ast is None or name in active:
            return False
        active.add(name)
        try:
            return any(
                other["key"] != node["key"]
                and _matches(target_ast, other, context)
                and (_is_descendant(node, other["key"], context)
                     or _contains_bounds(node["bounds"], other["bounds"]))
                for other in context["nodes"]
            )
        finally:
            active.discard(name)
    if kind == "op":
        operator, left, right = ast[1], ast[2], ast[3]
        if not _matches(right, node, context):
            return False
        if operator == ">":
            parent = context["by_key"].get(node["parent"])
            return parent is not None and _matches(left, parent, context)
        seen, current, hops = set(), node, 0
        while hops < 64:
            parent_key = current["parent"]
            if parent_key is None or parent_key in seen:
                return False
            seen.add(parent_key)
            parent = context["by_key"].get(parent_key)
            if parent is None:
                return False
            if _matches(left, parent, context):
                return True
            current, hops = parent, hops + 1
        return False
    _, key, value, compiled = ast
    if key == "last":
        return True
    if key == "visible":
        left, top, right, bottom = node["bounds"]
        return right > left and bottom > top
    if key in _BOOL_KEYS:
        return _flag(node["raw"], key) == value
    if key == "class":
        return node["cls"].lower() == value.lower()
    if key in ("id", "id~"):
        view = node["viewId"]
        if not isinstance(view, str):
            return False
        short = view.split(":id/", 1)[-1] if ":id/" in view else view
        if key == "id":
            return view == value if ":id/" in value else short == value
        return bool(compiled.search(short))
    field = key.rstrip("~")
    target = node[field]
    if compiled is not None:
        return bool(compiled.search(target)) if key.endswith("~") else bool(compiled.fullmatch(target))
    if key.endswith("~"):
        return value.lower() in target.lower()
    return target.lower() == value.lower()


def find_matches(ast, raw_nodes, require_visible=False, compiled=None):
    """Return node views matching `ast` in node order; optionally require non-zero bounds."""
    nodes = [_node_view(node) for node in raw_nodes]
    context = {
        "nodes": nodes,
        "by_key": {n["key"]: n for n in nodes if n["key"] is not None},
        "compiled": compiled or {},
    }
    out = []
    for node in nodes:
        left, top, right, bottom = node["bounds"]
        if require_visible and not (right > left and bottom > top):
            continue
        if _matches(ast, node, context):
            out.append(node)
    return out


def _emit(errors, **fields):
    entry = {key: value for key, value in fields.items() if key in _ALLOWED_OUTPUT and value is not None}
    errors.append(entry)


def _resolve(raw, compiled, errors, model_id, selector_name=None):
    if not isinstance(raw, str) or not raw.strip():
        _emit(errors, model=model_id, selectorName=selector_name, reason="selector must be a non-empty string")
        return None
    if raw.startswith("@"):
        name = raw[1:]
        if name not in compiled:
            _emit(errors, model=model_id, selectorName=selector_name or raw,
                  reason=f"unknown selector reference @{name}")
            return None
        return compiled[name]
    try:
        return parse_selector(raw)
    except SelectorError as error:
        _emit(errors, model=model_id, selectorName=selector_name or raw,
              reason=f"invalid selector syntax: {error}")
        return None


def _predicate(pred, compiled, errors, model_id, selector_name=None):
    if not isinstance(pred, dict):
        _emit(errors, model=model_id, selectorName=selector_name, reason="predicate must be an object")
        return None
    raw = pred.get("selector")
    ast = _resolve(raw, compiled, errors, model_id, selector_name=selector_name or raw)
    if ast is None:
        return None
    min_count = pred.get("minCount", 1)
    max_count = pred.get("maxCount")
    if not isinstance(min_count, int) or min_count < 0:
        _emit(errors, model=model_id, selectorName=raw, reason="minCount must be a non-negative integer")
        min_count = 1
    if max_count is not None and (not isinstance(max_count, int) or max_count < 0):
        _emit(errors, model=model_id, selectorName=raw, reason="maxCount must be a non-negative integer or null")
        max_count = None
    unique = bool(pred.get("unique")) or max_count == 1
    return {
        "raw": raw, "ast": ast, "minCount": min_count, "maxCount": max_count,
        "unique": unique, "visible": bool(pred.get("visible", False)),
    }


def validate_model(path, errors):
    """Load and validate one model JSON; return model info dict or None on fatal errors."""
    stem = os.path.splitext(os.path.basename(path))[0]
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError) as error:
        _emit(errors, model=stem, reason=f"invalid model JSON: {error}")
        return None
    if not isinstance(data, dict):
        _emit(errors, model=stem, reason="model JSON must be an object")
        return None
    model_id = data.get("id")
    if not isinstance(model_id, str) or not re.fullmatch(r"[a-z0-9_]+", model_id):
        _emit(errors, model=stem, reason="id must be snake_case [a-z0-9_]+")
        model_id = model_id if isinstance(model_id, str) and model_id else stem
    elif model_id != stem:
        _emit(errors, model=model_id, reason=f"id does not match file name {stem}.json")
    packages = data.get("packages")
    if not isinstance(packages, list) or not packages or not all(isinstance(p, str) and p for p in packages):
        _emit(errors, model=model_id, reason="packages must be a non-empty list of package names")
        packages = []
    if "schemaVersion" in data and data.get("schemaVersion") != 1:
        _emit(errors, model=model_id, reason="schemaVersion must be 1")

    compiled = {}
    raw_selectors = data.get("selectors", {})
    if not isinstance(raw_selectors, dict):
        _emit(errors, model=model_id, reason="selectors must be an object")
        raw_selectors = {}
    for name, raw in raw_selectors.items():
        if not isinstance(raw, str):
            _emit(errors, model=model_id, selectorName=name, reason="selector value must be a string")
            continue
        try:
            compiled[name] = parse_selector(raw)
        except SelectorError as error:
            _emit(errors, model=model_id, selectorName=name, reason=f"invalid selector syntax: {error}")
    for name, ast in compiled.items():
        for ref in _within_refs(ast):
            if ref not in compiled:
                _emit(errors, model=model_id, selectorName=name,
                      reason=f"unknown selector reference @{ref}")

    states_info, state_order, state_ids = {}, [], set()
    raw_states = data.get("states", [])
    if not isinstance(raw_states, list):
        _emit(errors, model=model_id, reason="states must be a list")
        raw_states = []
    for state in raw_states:
        if not isinstance(state, dict):
            _emit(errors, model=model_id, reason="state must be an object")
            continue
        state_id = state.get("id")
        if not isinstance(state_id, str) or not state_id:
            _emit(errors, model=model_id, reason="state id must be a non-empty string")
            continue
        if state_id in state_ids:
            _emit(errors, model=model_id, reason=f"duplicate state id {state_id}")
            continue
        state_ids.add(state_id)
        state_order.append(state_id)
        info = {}
        for field in ("allOf", "anyOf", "noneOf"):
            raw_preds = state.get(field, [])
            if not isinstance(raw_preds, list):
                _emit(errors, model=model_id, reason=f"{state_id}.{field} must be a list")
                raw_preds = []
            if field == "anyOf":
                groups = []
                for j, item in enumerate(raw_preds):
                    if not isinstance(item, list):
                        _emit(errors, model=model_id, selectorName=f"{state_id}.anyOf[{j}]",
                              reason="anyOf entry must be an array of predicates")
                        continue
                    if not item:
                        _emit(errors, model=model_id, selectorName=f"{state_id}.anyOf[{j}]",
                              reason="anyOf alternative set must be non-empty")
                        continue
                    group = [
                        p for p in (_predicate(p_item, compiled, errors, model_id,
                                               selector_name=f"{state_id}.anyOf[{j}]")
                                    for p_item in item) if p is not None
                    ]
                    if group:
                        groups.append(group)
                info[field] = groups
            else:
                info[field] = [
                    p for p in (_predicate(item, compiled, errors, model_id, selector_name=f"{state_id}.{field}")
                                for item in raw_preds) if p is not None
                ]
        if not state.get("allOf") and not state.get("anyOf"):
            _emit(errors, model=model_id, reason=f"state {state_id} needs a non-empty allOf or anyOf")
        states_info[state_id] = info

    trap_ids = set()
    raw_traps = data.get("traps", [])
    if not isinstance(raw_traps, list):
        _emit(errors, model=model_id, reason="traps must be a list")
        raw_traps = []
    for trap in raw_traps:
        if not isinstance(trap, dict):
            _emit(errors, model=model_id, reason="trap must be an object")
            continue
        trap_id = trap.get("id")
        if not isinstance(trap_id, str) or not trap_id:
            _emit(errors, model=model_id, reason="trap id must be a non-empty string")
        elif trap_id in trap_ids:
            _emit(errors, model=model_id, reason=f"duplicate trap id {trap_id}")
        else:
            trap_ids.add(trap_id)
        _predicate(trap.get("match"), compiled, errors, model_id, selector_name=f"{trap_id}.match")
        action = trap.get("action")
        if action not in ("tap", "back"):
            _emit(errors, model=model_id, selectorName=str(trap_id), reason="trap action must be tap or back")
        if action == "tap":
            _resolve(trap.get("target"), compiled, errors, model_id, selector_name=f"{trap_id}.target")
        elif trap.get("target") is not None:
            _resolve(trap.get("target"), compiled, errors, model_id, selector_name=f"{trap_id}.target")
        when_state = trap.get("whenState")
        if when_state is not None and when_state not in state_ids:
            _emit(errors, model=model_id, reason=f"trap {trap_id} references unknown state {when_state}")
        forbid = trap.get("forbidWhen")
        if isinstance(forbid, str) and forbid.startswith("@"):
            _resolve(forbid, compiled, errors, model_id, selector_name=f"{trap_id}.forbidWhen")
        elif forbid is not None and forbid not in state_ids:
            _emit(errors, model=model_id, reason=f"trap {trap_id} references unknown state {forbid}")

    handler_ids = set()
    raw_handlers = data.get("noUiHandlers", [])
    if not isinstance(raw_handlers, list):
        _emit(errors, model=model_id, reason="noUiHandlers must be a list")
        raw_handlers = []
    for handler in raw_handlers:
        if not isinstance(handler, dict):
            _emit(errors, model=model_id, reason="noUiHandler must be an object")
            continue
        handler_id = handler.get("id")
        if not isinstance(handler_id, str) or not handler_id:
            _emit(errors, model=model_id, reason="noUiHandler id must be a non-empty string")
        elif handler_id in handler_ids:
            _emit(errors, model=model_id, reason=f"duplicate noUiHandler id {handler_id}")
        else:
            handler_ids.add(handler_id)
        if handler.get("kind") not in _HANDLER_KINDS:
            _emit(errors, model=model_id, reason=f"handler {handler_id} has invalid kind")
        verify = handler.get("verify")
        if isinstance(verify, str) and verify not in ("activity_foreground", "none") and verify not in state_ids:
            _emit(errors, model=model_id, reason=f"handler {handler_id} has unknown verify state {verify}")

    flow_ids, all_step_ids = set(), set()
    raw_flows = data.get("flows", [])
    if not isinstance(raw_flows, list):
        _emit(errors, model=model_id, reason="flows must be a list")
        raw_flows = []
    for flow in raw_flows:
        if not isinstance(flow, dict):
            _emit(errors, model=model_id, reason="flow must be an object")
            continue
        flow_id = flow.get("id")
        if not isinstance(flow_id, str) or not flow_id:
            _emit(errors, model=model_id, reason="flow id must be a non-empty string")
        elif flow_id in flow_ids:
            _emit(errors, model=model_id, reason=f"duplicate flow id {flow_id}")
        else:
            flow_ids.add(flow_id)
        for entry in flow.get("entryStates", []) or []:
            if entry not in state_ids:
                _emit(errors, model=model_id, reason=f"flow {flow_id} references unknown entry state {entry}")
        success = flow.get("successState")
        if success is not None and success not in state_ids:
            _emit(errors, model=model_id, reason=f"flow {flow_id} references unknown success state {success}")
        for pred in flow.get("successAllOf", []) or []:
            _predicate(pred, compiled, errors, model_id, selector_name=f"{flow_id}.successAllOf")
        max_failures = flow.get("maxStepFailures", 2)
        if not isinstance(max_failures, int) or max_failures < 1:
            _emit(errors, model=model_id, reason=f"flow {flow_id} maxStepFailures must be >= 1")
        raw_steps = flow.get("steps", [])
        if not isinstance(raw_steps, list):
            _emit(errors, model=model_id, reason=f"flow {flow_id} steps must be a list")
            raw_steps = []
        step_ids = set()
        for step in raw_steps:
            if not isinstance(step, dict):
                _emit(errors, model=model_id, reason=f"flow {flow_id} step must be an object")
                continue
            step_id = step.get("id")
            if not isinstance(step_id, str) or not step_id:
                _emit(errors, model=model_id, reason=f"flow {flow_id} step id must be a non-empty string")
            elif step_id in step_ids:
                _emit(errors, model=model_id, reason=f"duplicate step id {step_id} in flow {flow_id}")
            else:
                step_ids.add(step_id)
                all_step_ids.add(step_id)
            if step.get("op") not in _STEP_OPS:
                _emit(errors, model=model_id, selector_name=str(step_id),
                      reason=f"step op {step.get('op')!r} is not allowed")
            if step.get("target") is not None:
                _resolve(step.get("target"), compiled, errors, model_id, selector_name=f"{flow_id}.{step_id}.target")
            for ref_field in ("preState", "expectState", "skipIfState"):
                ref = step.get(ref_field)
                if ref is not None and ref not in state_ids:
                    _emit(errors, model=model_id, reason=f"step {step_id} references unknown state {ref}")
            timeout = step.get("timeoutMs", 5000)
            if not isinstance(timeout, int) or not (300 <= timeout <= 15000):
                _emit(errors, model=model_id, reason=f"step {step_id} timeoutMs must be in 300..15000")

    if "safety" in data:
        safety = data.get("safety")
        if not isinstance(safety, dict):
            _emit(errors, model=model_id, reason="safety must be an object")
        else:
            for field in ("confirmBeforeSelectors", "blockedSelectors"):
                if field in safety:
                    values = safety.get(field)
                    if not isinstance(values, list):
                        _emit(errors, model=model_id, reason=f"safety.{field} must be a list")
                    else:
                        for item in values:
                            _resolve(item, compiled, errors, model_id, selector_name=f"safety.{field}")
            steps = safety.get("irreversibleSteps", [])
            if not isinstance(steps, list):
                _emit(errors, model=model_id, reason="safety.irreversibleSteps must be a list")

    return {
        "id": model_id, "packages": packages, "compiled": compiled,
        "states": states_info, "stateOrder": state_order,
    }


def _fixture_nodes(data):
    snapshot = data.get("snapshot") if isinstance(data.get("snapshot"), dict) else data
    nodes = snapshot.get("nodes") if isinstance(snapshot.get("nodes"), list) else []
    return nodes


def _fixture_pkg(data):
    snapshot = data.get("snapshot") if isinstance(data.get("snapshot"), dict) else data
    fingerprint = snapshot.get("fingerprint")
    if isinstance(fingerprint, dict) and fingerprint.get("pkg"):
        return fingerprint["pkg"]
    return data.get("packageName")


def _predicate_count(pred, nodes, require_visible, compiled=None):
    matches = find_matches(pred["ast"], nodes, require_visible=require_visible, compiled=compiled)
    return len(matches)


def _state_matches(info, nodes, compiled=None):
    def ok(count, pred):
        min_count = pred.get("minCount", 1)
        max_count = pred.get("maxCount")
        return count >= min_count and (max_count is None or count <= max_count)

    all_of = info.get("allOf", [])
    if all_of and not all(ok(_predicate_count(pred, nodes, pred.get("visible", False), compiled), pred) for pred in all_of):
        return False
    any_of = info.get("anyOf", [])
    if any_of and not any(
        all(ok(_predicate_count(pred, nodes, pred.get("visible", False), compiled), pred) for pred in group)
        for group in any_of
    ):
        return False
    none_of = info.get("noneOf", [])
    if any(_predicate_count(pred, nodes, pred.get("visible", False), compiled) for pred in none_of):
        return False
    return True


def lint_fixtures(model, fixtures, errors):
    compiled = model.get("compiled")
    for label, data in fixtures:
        app = data.get("app")
        if app != model["id"] and _fixture_pkg(data) not in model["packages"]:
            continue
        state = data.get("state", data.get("screen"))
        if not isinstance(state, str) or state not in model["states"]:
            _emit(errors, model=model["id"], fixture=label, reason=f"unknown fixture state {state!r}")
            continue
        nodes = _fixture_nodes(data)
        actual = next(
            (sid for sid in model["stateOrder"] if _state_matches(model["states"][sid], nodes, compiled)),
            None,
        )
        if actual != state:
            _emit(errors, model=model["id"], fixture=label,
                  reason=f"fixture state mismatch: labelled {state}, matched {actual}")
            continue
        info = model["states"][state]

        def check_positive(pred):
            selector_name = pred["raw"]
            count = _predicate_count(pred, nodes, True, compiled)
            if pred["unique"]:
                if count != 1:
                    _emit(errors, model=model["id"], fixture=label, selectorName=selector_name,
                          matchCount=count, reason="unique selector must match exactly one visible node")
            elif count < max(1, pred.get("minCount", 1)):
                _emit(errors, model=model["id"], fixture=label, selectorName=selector_name,
                      matchCount=count, reason="selector matched no visible node")
            elif pred.get("maxCount") is not None and count > pred["maxCount"]:
                _emit(errors, model=model["id"], fixture=label, selectorName=selector_name,
                      matchCount=count, reason="selector matched more nodes than maxCount")

        for pred in info.get("allOf", []):
            check_positive(pred)
        any_of = info.get("anyOf", [])
        if any_of:
            matched_groups = [
                group for group in any_of
                if all(
                    _predicate_count(p, nodes, True, compiled) >= max(1, p.get("minCount", 1))
                    and (p.get("maxCount") is None or _predicate_count(p, nodes, True, compiled) <= p["maxCount"])
                    and (not p["unique"] or _predicate_count(p, nodes, True, compiled) == 1)
                    for p in group
                )
            ]
            if not matched_groups:
                for pred in any_of[0]:
                    check_positive(pred)
        for pred in info.get("noneOf", []):
            count = _predicate_count(pred, nodes, True, compiled)
            if count > 0:
                _emit(errors, model=model["id"], fixture=label, selectorName=pred["raw"],
                      matchCount=count, reason="noneOf selector matched a visible node")


def load_fixtures(directory):
    fixtures = []
    for dirpath, dirnames, filenames in os.walk(directory):
        dirnames.sort()
        for filename in sorted(filenames):
            if not filename.endswith(".json"):
                continue
            full = os.path.join(dirpath, filename)
            label = os.path.relpath(full, directory)
            try:
                with open(full, encoding="utf-8") as handle:
                    data = json.load(handle)
            except (OSError, ValueError) as error:
                fixtures.append((label, {"__error__": f"invalid fixture JSON: {error}"}))
                continue
            if isinstance(data, dict):
                fixtures.append((label, data))
    return fixtures


def main(argv=None):
    parser = argparse.ArgumentParser(description="Lint Maya app model selectors against fixtures.")
    parser.add_argument("--models", required=True)
    parser.add_argument("--fixtures", required=True)
    parser.add_argument("--captures", default=None)
    args = parser.parse_args(argv)
    errors = []
    if not os.path.isdir(args.models):
        _emit(errors, model=os.path.basename(args.models), reason="models directory not found")
        models = []
    else:
        models = []
        for dirpath, dirnames, filenames in os.walk(args.models):
            dirnames.sort()
            for filename in sorted(filenames):
                if filename.endswith(".json"):
                    info = validate_model(os.path.join(dirpath, filename), errors)
                    if info is not None:
                        models.append(info)
    if not os.path.isdir(args.fixtures):
        _emit(errors, model="fixtures", reason="fixtures directory not found")
        fixtures = []
    else:
        fixtures = load_fixtures(args.fixtures)
    invalid = [(label, data["__error__"]) for label, data in fixtures if "__error__" in data]
    valid = [(label, data) for label, data in fixtures if "__error__" not in data]
    for label, reason in invalid:
        _emit(errors, fixture=label, reason=reason)
    for model in models:
        lint_fixtures(model, valid, errors)
    for entry in errors:
        print(json.dumps(entry, ensure_ascii=False, sort_keys=True))
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
