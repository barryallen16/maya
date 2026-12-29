#!/usr/bin/env python3
"""Build the §5.1 ScreenSnapshot dict from legacy uiautomator XML or a service dump.

Legacy XML (`build_from_uiautomator`): parses `<node>` elements, `bounds="[x1,y1][x2,y2]"`,
maps `class` suffix EditText/AutoCompleteTextView to `editable`, reads the uiautomator
boolean attributes, synthesises one APPLICATION window, and returns `partial: true` via
`LEGACY_PARTIAL`. It has no actions, IME window or stateDesc, which lint skips for partial
fixtures. `visibleToUser` is inferred from non-empty bounds and `showingHintText` from an
explicit attribute or hint-as-text.

Service dump (`build_from_service`): accepts a JSON object with
`seq, eventSeq, capturedAtMs, windows[], nodes[], fingerprint{}, masked` (all optional except
the data itself). Nodes may be top-level with `parent`/`parentId` references or nested under
a window's `nodes`/`root` with `children`; field names accept both camelCase and Kotlin-style
aliases (`pkg`/`package`, `cls`/`class`/`role`, `desc`/`contentDesc`, `hint`/`hintText`,
`viewId`/`resourceId`, `stateDesc`/`stateDescription`). Flags may be a `flags` object or flat
booleans, and `actions` is a list of §5.1 A11yAction names.

Both paths normalise text/desc/hint/stateDesc with `normalise.normalise`; `rawText` keeps
the original text. When `showingHintText` is true, or an editable field's text equals its
hint, the hint is moved into `hint`, `flags.showingHintText` becomes true, and `text` is
`""`. The snapshot JSON keys are exactly:
`seq, eventSeq, capturedAtMs, windows, nodes, fingerprint, masked`.
"""
import hashlib
import json
import re
import xml.etree.ElementTree as ET

import normalise

FLAGS = (
    "clickable", "longClickable", "editable", "scrollable", "checkable", "checked",
    "enabled", "selected", "focused", "focusable", "password", "visibleToUser",
    "showingHintText",
)  # fmt: skip
_TEXT_CLASSES = ("EditText", "AutoCompleteTextView")
_BOUNDS_XML = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def _bool(value, default=False):
    if value is None:
        return default
    if isinstance(value, bool):
        return value
    if isinstance(value, (int, float)):
        return bool(value)
    text = str(value).strip().lower()
    if text in ("true", "1", "yes"):
        return True
    if text in ("false", "0", "no", ""):
        return False
    return default


def _key(value):
    if value is None:
        return None
    if isinstance(value, int):
        return value
    try:
        return int(str(value))
    except ValueError:
        return str(value)


def _bounds(raw):
    if raw is None:
        return {"l": 0, "t": 0, "r": 0, "b": 0}
    if isinstance(raw, str):
        match = _BOUNDS_XML.search(raw)
        if match:
            l, t, r, b = (int(group) for group in match.groups())
            return {"l": l, "t": t, "r": r, "b": b}
        nums = re.findall(r"-?\d+", raw)
        if len(nums) >= 4:
            l, t, r, b = (int(n) for n in nums[:4])
            return {"l": l, "t": t, "r": r, "b": b}
        return {"l": 0, "t": 0, "r": 0, "b": 0}
    if isinstance(raw, (list, tuple)) and len(raw) >= 4:
        l, t, r, b = (int(raw[i]) for i in range(4))
        return {"l": l, "t": t, "r": r, "b": b}
    if isinstance(raw, dict):
        get = lambda *names: next((raw[n] for n in names if n in raw), 0)  # noqa: E731
        return {
            "l": int(get("l", "left", "x")),
            "t": int(get("t", "top", "y")),
            "r": int(get("r", "right", "x2")),
            "b": int(get("b", "bottom", "y2")),
        }
    return {"l": 0, "t": 0, "r": 0, "b": 0}


def _actions(raw):
    if raw is None:
        return []
    if isinstance(raw, str):
        raw = [raw]
    out = []
    for action in raw:
        name = str(action).strip().upper()
        if name and name not in out:
            out.append(name)
    return out


def _flags(flat, defaults=None):
    defaults = defaults or {}
    out = {}
    for name in FLAGS:
        out[name] = _bool(flat.get(name), defaults.get(name, False))
    return out


def _finish_node(key, parent, depth, window_id, pkg, cls, view_id, text, desc, hint,
                 state_desc, raw_text, bounds, flags, actions, draw_order):
    original_text = str(raw_text) if raw_text is not None else ("" if text is None else str(text))
    text_n = normalise.normalise(text if text is not None else original_text)
    hint_n = normalise.normalise(hint)
    desc_n = normalise.normalise(desc)
    state_n = normalise.normalise(state_desc)
    out_flags = {name: bool(flags.get(name, False)) for name in FLAGS}
    if out_flags["showingHintText"] or (out_flags["editable"] and hint_n and text_n == hint_n):
        if not hint_n:
            hint_n = text_n
        out_flags["showingHintText"] = True
        text_n = ""
    return {
        "key": key,
        "parent": parent,
        "depth": int(depth),
        "windowId": int(window_id),
        "pkg": pkg or "",
        "cls": cls or "",
        "viewId": view_id if view_id not in ("", None) else None,
        "text": text_n,
        "desc": desc_n,
        "hint": hint_n,
        "stateDesc": state_n,
        "rawText": original_text,
        "bounds": bounds,
        "flags": out_flags,
        "actions": list(actions),
        "drawOrder": int(draw_order),
    }


def _make_fingerprint(snapshot):
    windows, nodes = snapshot["windows"], snapshot["nodes"]
    pkg = ""
    if windows and windows[0].get("pkg"):
        pkg = windows[0]["pkg"]
    elif nodes:
        pkg = nodes[0].get("pkg") or ""
    activity = windows[0].get("title") if windows else None
    markers = []
    for node in nodes:
        for value in (node.get("viewId"), node.get("desc")):
            if value and value not in markers:
                markers.append(value)
    structural = {
        "pkg": pkg,
        "windows": [{"id": w["id"], "type": w["type"], "pkg": w["pkg"]} for w in windows],
        "nodes": [
            {
                "key": n["key"], "parent": n["parent"], "windowId": n["windowId"],
                "pkg": n["pkg"], "cls": n["cls"], "viewId": n["viewId"],
                "bounds": n["bounds"], "flags": n["flags"], "actions": n["actions"],
            }
            for n in nodes
        ],
    }
    digest = hashlib.sha256(normalise.canonical(structural).encode("utf-8")).digest()
    return {
        "pkg": pkg,
        "activityHint": activity,
        "markers": markers,
        "hash": int.from_bytes(digest[:8], "big", signed=True),
    }


LEGACY_PARTIAL = True


def build_from_uiautomator(xml_text):
    """Return a §5.1 ScreenSnapshot dict from a legacy uiautomator XML dump."""
    root = ET.fromstring(xml_text)
    first = root if root.tag == "node" else root.find(".//node")
    window_pkg = (first.get("package") or "") if first is not None else ""
    nodes = []
    counter = [1]

    def walk(element, parent_key, depth):
        if element.tag != "node":
            for child in element:
                walk(child, parent_key, depth)
            return
        key = counter[0]
        counter[0] += 1
        attrs = element.attrib
        bounds = _bounds(attrs.get("bounds"))
        cls_name = attrs.get("class") or ""
        short = cls_name.rsplit(".", 1)[-1]
        visible_attr = attrs.get("visible-to-user", attrs.get("visibleToUser"))
        showing_attr = attrs.get("showing-hint-text", attrs.get("showingHintText"))
        flags = {
            "clickable": _bool(attrs.get("clickable")),
            "longClickable": _bool(attrs.get("long-clickable", attrs.get("longClickable"))),
            "editable": short in _TEXT_CLASSES or short.endswith("EditText") or short.endswith("AutoCompleteTextView"),
            "scrollable": _bool(attrs.get("scrollable")),
            "checkable": _bool(attrs.get("checkable")),
            "checked": _bool(attrs.get("checked")),
            "enabled": _bool(attrs.get("enabled"), default=True),
            "selected": _bool(attrs.get("selected")),
            "focused": _bool(attrs.get("focused")),
            "focusable": _bool(attrs.get("focusable")),
            "password": _bool(attrs.get("password")),
            "visibleToUser": _bool(visible_attr, default=bounds["r"] > bounds["l"] and bounds["b"] > bounds["t"]),
            "showingHintText": _bool(showing_attr),
        }
        text = attrs.get("text") or ""
        hint = attrs.get("hint") or attrs.get("hintText") or attrs.get("hint-text") or ""
        state_desc = attrs.get("state-desc") or attrs.get("stateDescription") or ""
        node = _finish_node(
            key=key, parent=parent_key, depth=depth, window_id=0,
            pkg=attrs.get("package") or window_pkg, cls=cls_name,
            view_id=attrs.get("resource-id") or None, text=text,
            desc=attrs.get("content-desc") or "", hint=hint, state_desc=state_desc,
            raw_text=text, bounds=bounds, flags=flags, actions=[],
            draw_order=len(nodes),
        )
        nodes.append(node)
        for child in element:
            walk(child, key, depth + 1)

    walk(root, None, 0)
    windows = [{
        "id": 0, "type": "APPLICATION", "pkg": window_pkg, "title": None,
        "layer": 0, "active": True, "focused": True,
    }]
    snapshot = {
        "seq": 0, "eventSeq": 0, "capturedAtMs": 0, "windows": windows,
        "nodes": nodes, "fingerprint": None, "masked": False,
    }
    snapshot["fingerprint"] = _make_fingerprint(snapshot)
    return snapshot


def _first(raw, *names, default=None):
    for name in names:
        if name in raw and raw[name] is not None:
            return raw[name]
    return default


def _service_window(raw, index, default_active):
    window_id = _key(_first(raw, "id", "windowId", default=index))
    window_type = _first(raw, "type", "windowType", default="APPLICATION") or "APPLICATION"
    pkg = _first(raw, "pkg", "package", "packageName", default="") or ""
    active = _bool(_first(raw, "active"), default=default_active)
    return {
        "id": int(window_id) if isinstance(window_id, int) else index,
        "type": str(window_type),
        "pkg": str(pkg),
        "title": _first(raw, "title"),
        "layer": int(_first(raw, "layer", default=0) or 0),
        "active": active,
        "focused": _bool(_first(raw, "focused"), default=active),
    }


def _service_node(raw, key, parent, depth, window_id, window_pkg, draw_order):
    bounds = _bounds(_first(raw, "bounds"))
    flags_in = raw.get("flags") if isinstance(raw.get("flags"), dict) else {}

    def flag(name, *aliases, default=False):
        if name in flags_in:
            return _bool(flags_in.get(name), default)
        for alias in aliases:
            if alias in raw:
                return _bool(raw.get(alias), default)
        return _bool(raw.get(name), default)

    cls_name = str(_first(raw, "cls", "class", "className", "role", default="") or "")
    short = cls_name.rsplit(".", 1)[-1]
    explicit_editable = "editable" in flags_in or "editable" in raw
    flags = {
        "clickable": flag("clickable"),
        "longClickable": flag("longClickable", "long-clickable", "long_clickable"),
        "editable": flag("editable", default=(short in _TEXT_CLASSES or short.endswith("EditText")
                                            or short.endswith("AutoCompleteTextView"))) if not explicit_editable else flag("editable"),
        "scrollable": flag("scrollable"),
        "checkable": flag("checkable"),
        "checked": flag("checked"),
        "enabled": flag("enabled", default=True),
        "selected": flag("selected"),
        "focused": flag("focused"),
        "focusable": flag("focusable"),
        "password": flag("password"),
        "visibleToUser": flag("visibleToUser", "visible-to-user", "visible_to_user",
                              default=bounds["r"] > bounds["l"] and bounds["b"] > bounds["t"]),
        "showingHintText": flag("showingHintText", "showing-hint-text", "showing_hint_text"),
    }
    text_value = _first(raw, "text", default="")
    raw_text = _first(raw, "rawText", default=text_value)
    node_window = _key(_first(raw, "windowId", "window", default=window_id))
    node_pkg = _first(raw, "pkg", "package", "packageName", default=window_pkg) or ""
    return _finish_node(
        key=key, parent=parent,
        depth=_first(raw, "depth", default=depth),
        window_id=int(node_window) if isinstance(node_window, int) else window_id,
        pkg=str(node_pkg), cls=cls_name,
        view_id=_first(raw, "viewId", "resourceId", "resource-id"),
        text=text_value,
        desc=_first(raw, "desc", "contentDesc", "content-desc", default=""),
        hint=_first(raw, "hint", "hintText", "hint-text", default=""),
        state_desc=_first(raw, "stateDesc", "stateDescription", "state-desc", default=""),
        raw_text=raw_text, bounds=bounds, flags=flags,
        actions=_actions(raw.get("actions")),
        draw_order=_first(raw, "drawOrder", default=draw_order),
    )


def build_from_service(data):
    """Return a §5.1 ScreenSnapshot dict from a service-side JSON dump."""
    if isinstance(data, str):
        data = json.loads(data)
    if isinstance(data, dict) and isinstance(data.get("snapshot"), dict):
        data = data["snapshot"]
    if not isinstance(data, dict):
        raise ValueError("service dump must be a JSON object")

    windows_in = data.get("windows") if isinstance(data.get("windows"), list) else []
    windows = []
    nodes = []
    key_counter = [1]

    def next_key():
        key = key_counter[0]
        key_counter[0] += 1
        return key

    def add_node(raw, window_id, window_pkg, parent_key, depth):
        raw_key = _key(_first(raw, "key", "id"))
        key = raw_key if raw_key is not None else next_key()
        if isinstance(key, int) and key >= key_counter[0]:
            key_counter[0] = key + 1
        parent = parent_key if parent_key is not None else _key(
            _first(raw, "parent", "parentKey", "parentId")
        )
        node = _service_node(raw, key, parent, depth, window_id, window_pkg, len(nodes))
        nodes.append(node)
        children = raw.get("children") or raw.get("nodes") or []
        for child in children:
            add_node(child, window_id, window_pkg, key, depth + 1)

    total = len(windows_in)
    for index, raw in enumerate(windows_in):
        window = _service_window(raw, index, default_active=(total == 1 or index == total - 1))
        windows.append(window)
        children = raw.get("nodes") or ([raw["root"]] if raw.get("root") else [])
        for child in children:
            add_node(child, window["id"], window["pkg"], None, 0)

    top_nodes = data.get("nodes") if isinstance(data.get("nodes"), list) else []
    default_window_id = windows[0]["id"] if windows else 0
    default_pkg = windows[0]["pkg"] if windows else ""
    for raw in top_nodes:
        add_node(raw, default_window_id, default_pkg, None, 0)

    if not windows and nodes:
        windows.append({
            "id": nodes[0]["windowId"], "type": "APPLICATION", "pkg": nodes[0]["pkg"],
            "title": None, "layer": 0, "active": True, "focused": True,
        })

    snapshot = {
        "seq": int(_first(data, "seq", default=0) or 0),
        "eventSeq": int(_first(data, "eventSeq", default=0) or 0),
        "capturedAtMs": int(_first(data, "capturedAtMs", default=0) or 0),
        "windows": windows,
        "nodes": nodes,
        "fingerprint": None,
        "masked": _bool(data.get("masked"), default=False),
    }
    fingerprint = _make_fingerprint(snapshot)
    provided = data.get("fingerprint") if isinstance(data.get("fingerprint"), dict) else {}
    for name in ("pkg", "activityHint", "markers", "hash"):
        if name in provided:
            fingerprint[name] = provided[name]
    snapshot["fingerprint"] = fingerprint
    return snapshot


def build_snapshot(data, source=None):
    """Dispatch to the XML or service builder (`source` may be None, uiautomator, service)."""
    if source == "uiautomator":
        return build_from_uiautomator(data)
    if source == "service":
        return build_from_service(data)
    if isinstance(data, str):
        return build_from_uiautomator(data) if data.lstrip().startswith("<") else build_from_service(data)
    return build_from_service(data)
