#!/usr/bin/env python3
"""Schema validation for Maya policy and release capability data (base design §11.1 K0.6)."""
import json
import os
import re
import sys

REPO = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
RISKS = {"NONE", "CONFIRM_EACH", "REFUSE"}
TIERS = {"A", "B", "C"}
GRANTS = {
    "RECORD_AUDIO", "READ_CONTACTS", "READ_PHONE_STATE", "CALL_PHONE", "ANSWER_PHONE_CALLS",
    "SEND_SMS", "POST_NOTIFICATIONS", "NOTIFICATION_LISTENER", "ACCESSIBILITY",
    "RESTRICTED_SETTINGS_ALLOWED", "BATTERY_EXEMPT", "OEM_AUTOSTART", "EXACT_ALARM", "LOCATION",
    "LOCATION_BACKGROUND", "WRITE_SETTINGS", "DND_ACCESS", "MAYA_IME",
}
EXECUTORS = {
    "noui.call", "noui.callcontrol", "noui.sms", "noui.whatsapp_text", "noui.notifications",
    "noui.clock", "noui.media", "noui.apps", "noui.settings", "noui.sos",
    "flow.incall.speaker", "flow.ytmusic.play", "flow.youtube.play", "flow.maps.route",
    "flow.whatsapp.call", "flow.tasks.check", "flow.tasks.read", "flow.rapido.fares",
    "flow.rapido.book", "flow.swiggy.cart", "flow.maps.navigation", "flow.connectivity.toggle",
    "flow.instagram.dm", "flow.metro.ticket", "flow.whatsapp.media_send",
    "local.info", "local.memory", "local.screenhelp",
}
SETTINGS_PAGES = [
    "BATTERY_SAVER", "LOCATION", "APPS", "WIFI", "BLUETOOTH", "DISPLAY",
    "LANGUAGE", "SECURITY", "HOTSPOT", "SOUND", "DATE", "ACCESSIBILITY",
]
SENSITIVE_KINDS = {"banking", "upi", "password_manager"}
PACKAGE_RE = re.compile(r"^[a-z][a-z0-9_]*(\.[a-z0-9_]+)+$")
ACTION_PREFIXES = ("android.settings.", "Settings.Panel.")
ROW_KEYS = (
    "intent", "riskRule", "tier", "shipped", "requiredSlots", "optionalSlots",
    "policyDefaults", "grants", "gpsGrants", "needsNetwork", "needsUnlock", "executors",
)


def value_error(value):
    if not isinstance(value, dict) or len(value) != 1:
        return "value must be a single-key object"
    key, inner = next(iter(value.items()))
    if key == "text" and isinstance(inner, str):
        return None
    if key == "channel" and inner in {"WHATSAPP", "SMS"}:
        return None
    if key == "app":
        if isinstance(inner, dict) and isinstance(inner.get("modelId"), str) and set(inner) <= {"pkg", "label", "modelId"}:
            return None
        return "app value must carry string modelId"
    if key == "page" and inner in SETTINGS_PAGES:
        return None
    if key == "level" and isinstance(inner, int) and not isinstance(inner, bool) and 0 <= inner <= 100:
        return None
    if key == "choice" and isinstance(inner, int) and not isinstance(inner, bool) and inner >= 0:
        return None
    if key == "flag" and isinstance(inner, bool):
        return None
    if key == "query" and isinstance(inner, str):
        return None
    return f"invalid value encoding {value!r}"


def risk_rule_error(rule):
    if not isinstance(rule, dict) or len(rule) != 1:
        return "riskRule must have exactly one variant"
    if "always" in rule:
        return None if rule["always"] in RISKS else f"unknown risk {rule['always']!r}"
    if "whenSpeakerOn" in rule:
        inner = rule["whenSpeakerOn"]
        if not isinstance(inner, dict) or set(inner) != {"base", "onSpeaker"}:
            return "whenSpeakerOn needs base and onSpeaker"
        if inner["base"] not in RISKS or inner["onSpeaker"] not in RISKS:
            return "whenSpeakerOn carries unknown risk"
        return None
    return f"unknown riskRule variant {sorted(rule)!r}"


def validate_row(row, source, slots, out):
    location = f"{source}: {row.get('intent')!r}"
    missing = [key for key in ROW_KEYS if key not in row]
    if missing:
        out.append(f"{location}: missing fields {missing}")
        return
    if not isinstance(row["intent"], str) or not row["intent"]:
        out.append(f"{location}: intent must be a string")
    error = risk_rule_error(row["riskRule"])
    if error:
        out.append(f"{location}: {error}")
    tier = row["tier"]
    always_refuse = isinstance(row["riskRule"], dict) and row["riskRule"].get("always") == "REFUSE"
    if tier not in TIERS and not (tier is None and always_refuse):
        out.append(f"{location}: invalid tier {tier!r}")
    if not isinstance(row["shipped"], bool):
        out.append(f"{location}: shipped must be boolean")
    if not isinstance(row["requiredSlots"], list) or any(
        not isinstance(group, list) or not group for group in row["requiredSlots"]
    ):
        out.append(f"{location}: requiredSlots must be a list of non-empty groups")
    else:
        for group in row["requiredSlots"]:
            for slot in group:
                if slot not in slots:
                    out.append(f"{location}: unknown required slot {slot!r}")
    if not isinstance(row["optionalSlots"], list):
        out.append(f"{location}: optionalSlots must be a list")
    else:
        for slot in row["optionalSlots"]:
            if slot not in slots:
                out.append(f"{location}: unknown optional slot {slot!r}")
    defaults = row["policyDefaults"]
    if not isinstance(defaults, dict):
        out.append(f"{location}: policyDefaults must be an object")
    else:
        for slot, value in defaults.items():
            if slot not in slots:
                out.append(f"{location}: unknown default slot {slot!r}")
            error = value_error(value)
            if error:
                out.append(f"{location}: policyDefaults[{slot}]: {error}")
    for field in ("grants", "gpsGrants"):
        values = row[field]
        if not isinstance(values, list):
            out.append(f"{location}: {field} must be a list")
            continue
        for grant in values:
            if grant not in GRANTS:
                out.append(f"{location}: unknown {field} entry {grant!r}")
    for field in ("needsNetwork", "needsUnlock"):
        if not isinstance(row[field], bool):
            out.append(f"{location}: {field} must be boolean")
    executors = row["executors"]
    if not isinstance(executors, list):
        out.append(f"{location}: executors must be a list")
    else:
        for rule in executors:
            if not isinstance(rule, dict) or set(rule) != {"whenSlot", "equals", "id"}:
                out.append(f"{location}: executor rule must carry whenSlot, equals, id")
                continue
            if rule["id"] not in EXECUTORS:
                out.append(f"{location}: unknown executor id {rule['id']!r}")
            if rule["whenSlot"] is not None and rule["whenSlot"] not in slots:
                out.append(f"{location}: executor whenSlot {rule['whenSlot']!r} is unknown")
            if (rule["whenSlot"] is None) != (rule["equals"] is None):
                out.append(f"{location}: executor whenSlot and equals must both be set or null")
            if rule["equals"] is not None:
                error = value_error(rule["equals"])
                if error:
                    out.append(f"{location}: executor equals: {error}")


def validate_capability_registry(data, source, intent_ids, slots, out):
    if not isinstance(data, dict) or not isinstance(data.get("capabilities"), list):
        out.append(f"{source}: expected object with capabilities array")
        return
    seen = set()
    for row in data["capabilities"]:
        if not isinstance(row, dict):
            out.append(f"{source}: capability row must be an object")
            continue
        intent = row.get("intent")
        if intent not in intent_ids:
            out.append(f"{source}: unknown intent id {intent!r}")
        elif intent in seen:
            out.append(f"{source}: duplicate intent id {intent!r}")
        else:
            seen.add(intent)
        validate_row(row, source, slots, out)
    missing = sorted(intent_ids - seen)
    if missing:
        out.append(f"{source}: missing intents {missing}")


def validate_settings_pages(data, out):
    source = "policy/settings_pages.json"
    if not isinstance(data, dict) or not isinstance(data.get("pages"), list):
        out.append(f"{source}: expected object with pages array")
        return
    seen = []
    for row in data["pages"]:
        if not isinstance(row, dict):
            out.append(f"{source}: page row must be an object")
            continue
        page = row.get("id")
        if page not in SETTINGS_PAGES:
            out.append(f"{source}: unknown settings page id {page!r}")
        elif page in seen:
            out.append(f"{source}: duplicate settings page id {page!r}")
        else:
            seen.append(page)
        action = row.get("action")
        if not isinstance(action, str) or not action.startswith(ACTION_PREFIXES):
            out.append(f"{source}: page {page!r} needs an android.settings.* or Settings.Panel.* action")
        if "extras" in row and not isinstance(row["extras"], dict):
            out.append(f"{source}: page {page!r} extras must be an object")
    if seen != SETTINGS_PAGES:
        out.append(f"{source}: page ids must be exactly the seeded closed list, got {seen}")


def validate_sensitive_packages(data, out):
    source = "policy/sensitive_packages.json"
    if not isinstance(data, dict):
        out.append(f"{source}: expected object")
        return
    if not isinstance(data.get("comment"), str) or not data["comment"].strip():
        out.append(f"{source}: missing comment")
    packages = data.get("packages")
    if not isinstance(packages, list) or not packages:
        out.append(f"{source}: packages must be a non-empty array")
        return
    seen = set()
    for row in packages:
        if not isinstance(row, dict):
            out.append(f"{source}: package row must be an object")
            continue
        name = row.get("package")
        if not isinstance(name, str) or not PACKAGE_RE.match(name):
            out.append(f"{source}: invalid package id {name!r}")
        elif name in seen:
            out.append(f"{source}: duplicate package id {name!r}")
        else:
            seen.add(name)
        if row.get("kind") not in SENSITIVE_KINDS:
            out.append(f"{source}: package {name!r} has unknown kind {row.get('kind')!r}")
        if not isinstance(row.get("reason"), str) or not row["reason"].strip():
            out.append(f"{source}: package {name!r} missing reason")


def _load(base, rel, out):
    path = os.path.join(base, rel)
    try:
        with open(path, encoding="utf-8") as handle:
            return json.load(handle)
    except (OSError, json.JSONDecodeError) as error:
        out.append(f"{rel}: cannot read JSON ({error})")
        return None


def validate_repo(base=REPO):
    out = []
    intents = _load(base, "policy/intents.json", out)
    slot_list = intents.get("slots") if isinstance(intents, dict) else None
    intent_rows = intents.get("intents") if isinstance(intents, dict) else None
    if not isinstance(slot_list, list) or not isinstance(intent_rows, list):
        out.append("policy/intents.json: expected slots and intents arrays")
        return out
    intent_ids = {
        row["id"] for row in intent_rows if isinstance(row, dict) and isinstance(row.get("id"), str)
    }
    for rel in ("policy/capabilities.json", "release/capabilities.json"):
        data = _load(base, rel, out)
        if data is not None:
            validate_capability_registry(data, rel, intent_ids, set(slot_list), out)
    pages = _load(base, "policy/settings_pages.json", out)
    if pages is not None:
        validate_settings_pages(pages, out)
    sensitive = _load(base, "policy/sensitive_packages.json", out)
    if sensitive is not None:
        validate_sensitive_packages(sensitive, out)
    return out


def main():
    errors = validate_repo()
    for error in errors:
        print(error)
    print(f"{'FAIL' if errors else 'PASS'} capability data ({len(errors)} findings)")
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
