"""Emulator bring-up and app provisioning for the E2E loop (all steps idempotent)."""
import hashlib
import json
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET

from .device import LISTENER, PKG, SERVICE, Device, DeviceError, tool

PERMISSIONS = [
    "android.permission.RECORD_AUDIO",
    "android.permission.READ_CONTACTS",
    "android.permission.CALL_PHONE",
    "android.permission.ANSWER_PHONE_CALLS",
    "android.permission.POST_NOTIFICATIONS",
]
PREFS = "shared_prefs/maya_prefs.xml"
# The app moves a plain key into the Android Keystore on its first read (SecretStore) and keeps
# only the encrypted copy, so a key is present when either entry is.
KEY_NAME = "sarvam_api_key"
KEY_ENC_NAME = "sarvam_api_key_enc"


def log(msg):
    print(f"[bootstrap] {msg}", flush=True)


def start_emulator(serial, avd, log_path, extra_args=(), wipe=False):
    """Starts a headless emulator on the port encoded in the serial, unless it is already up."""
    port = serial.split("-")[-1]
    args = [tool("emulator"), "-avd", avd, "-port", port, "-no-window", "-no-audio", "-no-boot-anim",
            "-gpu", "swiftshader_indirect", "-no-snapshot-save", *extra_args]
    if wipe:
        args.append("-wipe-data")
    os.makedirs(os.path.dirname(log_path), exist_ok=True)
    out = open(log_path, "ab")
    subprocess.Popen(args, stdout=out, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL, start_new_session=True)
    log(f"started emulator {avd} on port {port} (log: {log_path})")


def ensure_running(dev, avd, log_dir, boot_timeout=420, wipe=False):
    try:
        state = dev.state()
    except DeviceError:
        state = ""
    if state != "device":
        if not avd:
            raise DeviceError(f"{dev.serial} is not running and no --avd was given")
        start_emulator(dev.serial, avd, os.path.join(log_dir, f"emulator-{avd}.log"), wipe=wipe)
    t0 = time.time()
    if not dev.wait_for_boot(boot_timeout):
        raise DeviceError(f"{dev.serial} did not finish booting in {boot_timeout}s")
    dev.require_emulator()
    log(f"{dev.serial} booted ({time.time() - t0:.0f}s wait), Android {dev.sh('getprop ro.build.version.release').strip()}, "
        f"abi {dev.sh('getprop ro.product.cpu.abi').strip()}")


def radio(dev):
    if dev.repair_radio():
        log("radio in service (emulator SIM loaded)")
    else:
        log("radio still out of service: call scenarios will be skipped")


def device_settings(dev):
    for name in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
        dev.sh(f"settings put global {name} 0")
    dev.sh("settings put system screen_off_timeout 2147483647")
    dev.sh("settings put global stay_on_while_plugged_in 7")
    dev.sh("svc power stayon true")
    dev.sh("settings put secure show_ime_with_hard_keyboard 0")
    dev.wake()
    log("animations off, screen stays on, keyguard dismissed")


def install(dev, apk):
    if not os.path.exists(apk):
        raise DeviceError(f"APK not found: {apk} (build with ./gradlew :app:assembleDebug)")
    out = dev.adb("install", "-r", "-g", "-t", apk, timeout=240)
    text = (out.stdout + out.stderr).decode(errors="replace")
    if "Success" not in text:
        raise DeviceError("install failed: " + text.strip()[-300:])
    log(f"installed {os.path.basename(apk)} ({os.path.getsize(apk) // 1024} KB)")


def grant(dev):
    for perm in PERMISSIONS:
        dev.sh(f"pm grant {PKG} {perm}")
    dev.sh(f"cmd notification allow_listener {LISTENER}")
    dev.sh(f"cmd deviceidle whitelist +{PKG}")
    dev.sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow")
    # Apps the scenarios open: pre-answer their first-run notification prompt so the foreground
    # check sees the app, not the permission controller.
    for pkg in ("com.google.android.youtube", "com.android.chrome", "com.google.android.calendar",
                "com.google.android.apps.maps", "com.whatsapp", "com.google.android.deskclock"):
        dev.sh(f"pm grant {pkg} android.permission.POST_NOTIFICATIONS")
    granted = dev.sh(f"dumpsys package {PKG}")
    missing = [p for p in PERMISSIONS[:4] if f"{p}: granted=true" not in granted]
    log("permissions granted" + (f" (missing: {', '.join(missing)})" if missing else ""))
    return not missing


def _read_prefs(dev):
    out = dev.adb("shell", f"run-as {PKG} cat {PREFS}", timeout=20)
    raw = out.stdout
    if out.returncode != 0 or not raw.strip().startswith(b"<?xml"):
        return ET.Element("map")
    try:
        return ET.fromstring(raw)
    except ET.ParseError:
        return ET.Element("map")


def write_prefs(dev, strings=None, booleans=None):
    """Merges values into maya_prefs.xml through run-as and stdin, so secrets never touch argv,
    /data/local/tmp or the console. The app is stopped first so it cannot overwrite the file."""
    dev.sh(f"am force-stop {PKG}")
    root = _read_prefs(dev)
    for kind, values in (("string", strings or {}), ("boolean", booleans or {})):
        for name, value in values.items():
            for node in [n for n in root if n.get("name") == name]:
                root.remove(node)
            if value is None:
                continue
            node = ET.SubElement(root, kind, {"name": name})
            if kind == "string":
                node.text = value
            else:
                node.set("value", "true" if value else "false")
    body = b"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n" + ET.tostring(root, encoding="utf-8")
    out = dev.adb("shell", f"run-as {PKG} sh -c 'mkdir -p shared_prefs && cat > {PREFS} && chmod 660 {PREFS}'",
                  input_bytes=body, timeout=30)
    if out.returncode != 0:
        raise DeviceError("could not write maya_prefs.xml via run-as (is this a debug build?)")
    remote = dev.sh(f"run-as {PKG} sha256sum {PREFS}").split()
    if not remote or remote[0] != hashlib.sha256(body).hexdigest():
        raise DeviceError("maya_prefs.xml did not round-trip")


def read_key(path=None):
    """Sarvam key from SARVAM_API_KEY, or from a file (--key-file or $SARVAM_API_KEY_FILE). Never printed."""
    if os.environ.get("SARVAM_API_KEY"):
        return os.environ["SARVAM_API_KEY"].strip()
    path = path or os.environ.get("SARVAM_API_KEY_FILE", "")
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            return f.read().strip()
    return ""


def provision_key(dev, key):
    # Both entries are replaced: an encrypted key left by an earlier live run must not survive
    # into a keyless run, where it would still reach the real API.
    if key:
        write_prefs(dev, strings={KEY_NAME: key, KEY_ENC_NAME: None})
        log("Sarvam key written to maya_prefs (value not shown)")
    else:
        write_prefs(dev, strings={KEY_NAME: None, KEY_ENC_NAME: None})
        log("no Sarvam key: only scenarios with model_calls=0 can run")


def key_present(dev):
    out = dev.sh(f"run-as {PKG} grep -c -E 'name=\"({KEY_NAME}|{KEY_ENC_NAME})\"' {PREFS}").strip()
    return out.isdigit() and int(out) >= 1


def reset_learning(dev):
    """Forgets learned plans and recent people so runs start from the same state."""
    dev.sh(f"am force-stop {PKG}")
    dev.sh(f"run-as {PKG} rm -f files/plan_cache.json files/maya_raw.log files/maya_raw.prev.log")
    write_prefs(dev, strings={"recent_people": None})


def enable_service(dev, timeout=40):
    """Enables Maya's accessibility service and waits for the system to bind it."""
    current = dev.sh("settings get secure enabled_accessibility_services").strip()
    others = [s for s in current.split(":") if s and s != "null" and not s.startswith(PKG + "/")]
    if dev.a11y_enabled() and dev.a11y_bound() and dev.pid():
        return True
    # Toggle off then on: after a force-stop the setting may still list Maya while it is unbound.
    dev.sh("settings put secure enabled_accessibility_services " + (":".join(others) if others else "null"))
    time.sleep(1.0)
    dev.sh("settings put secure enabled_accessibility_services " + ":".join(others + [SERVICE]))
    dev.sh("settings put secure accessibility_enabled 1")
    deadline = time.time() + timeout
    while time.time() < deadline:
        if dev.a11y_bound() and dev.pid():
            log("accessibility service bound")
            return True
        time.sleep(1.0)
    return False


def _parse_phone_rows(out):
    """Maps (display_name, data1) -> raw_contact_id from a `data/phones` content query."""
    rows = {}
    for line in out.splitlines():
        if "display_name=" not in line or "data1=" not in line:
            continue
        name = line.split("display_name=", 1)[1].split(", data1=")[0].strip()
        tail = line.split(", data1=", 1)[1].strip()
        number = tail.split(",", 1)[0].strip()
        m = re.search(r"raw_contact_id=(\d+)", tail)
        rows[(name, number)] = int(m.group(1)) if m else None
    return rows


def _data_rows_for(dev, rid):
    """Returns (account_type, nickname set, relation set) already present on raw_contact [rid]."""
    out = dev.sh(f"content query --uri content://com.android.contacts/data --projection mimetype:data1 "
                 f"--where \"raw_contact_id={rid}\"")
    account = dev.sh(f"content query --uri content://com.android.contacts/raw_contacts "
                     f"--projection account_type --where \"_id={rid}\"")
    nicks, rels = set(), set()
    for line in out.splitlines():
        if "mimetype=" not in line or "data1=" not in line:
            continue
        mime = line.split("mimetype=", 1)[1].split(", data1=")[0].strip()
        value = line.split("data1=", 1)[1].strip()
        if "nickname" in mime:
            nicks.add(value)
        elif "relation" in mime:
            rels.add(value)
    atype = None
    for line in account.splitlines():
        if "account_type=" in line:
            atype = line.split("account_type=", 1)[1].split(",")[0].strip()
    return atype, nicks, rels


def _insert_raw_contact(dev, name, number, has_whatsapp):
    esc = name.replace("'", "'\\''")
    num_q = number.replace("'", "''")
    # Remove only the (name, number) twin: a name-only delete wipes same-name contacts (e.g. two
    # "Synthetic Twin" rows), while this subquery hits just the raw_contact owning that phone row.
    name_q = name.replace("'", "''")
    where = (f"_id IN (SELECT raw_contact_id FROM data WHERE display_name='{name_q}' AND "
             f"mimetype='vnd.android.cursor.item/phone_v2' AND data1='{num_q}')")
    dev.sh("content delete --uri 'content://com.android.contacts/raw_contacts?caller_is_syncadapter=true' "
           f"--where \"{where}\"")
    account_type = "com.whatsapp" if has_whatsapp else ""
    account_name = "WhatsApp" if has_whatsapp else ""
    dev.sh("content insert --uri content://com.android.contacts/raw_contacts "
           f"--bind account_type:n:{account_type} --bind account_name:n:{account_name}")
    ids = [int(x) for x in re.findall(r"_id=(\d+)", dev.sh(
        "content query --uri content://com.android.contacts/raw_contacts --projection _id"))]
    rid = max(ids) if ids else -1
    if rid < 0:
        raise DeviceError("contact insert did not yield a raw_contact _id")
    dev.sh("content insert --uri content://com.android.contacts/data "
           f"--bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/name "
           f"--bind data1:s:'{esc}'")
    dev.sh("content insert --uri content://com.android.contacts/data "
           f"--bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/phone_v2 "
           f"--bind data1:s:'{number}' --bind data2:i:2")
    return rid


def _add_missing_rows(dev, rid, contact, account_type, nicks, rels):
    """Adds the nickname/relation rows (and WhatsApp account) the existing contact lacks."""
    aliases = contact.get("aliases", [])
    relation = contact.get("relation")
    if bool(contact.get("hasWhatsApp", False)) and account_type != "com.whatsapp":
        dev.sh(f"content update --uri content://com.android.contacts/raw_contacts --where \"_id={rid}\" "
               f"--bind account_type:n:com.whatsapp --bind account_name:n:WhatsApp")
    for alias in aliases:
        if alias in nicks:
            continue
        alias_esc = alias.replace("'", "'\\''")
        dev.sh("content insert --uri content://com.android.contacts/data "
               f"--bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/nickname "
               f"--bind data2:i:1 --bind data1:s:'{alias_esc}'")
    if relation and relation not in rels:
        rel_esc = relation.replace("'", "'\\''")
        dev.sh("content insert --uri content://com.android.contacts/data "
               f"--bind raw_contact_id:i:{rid} --bind mimetype:s:vnd.android.cursor.item/relation "
               f"--bind data2:i:1 --bind data1:s:'{rel_esc}'")


def seed_contacts(dev, fixture_path):
    with open(fixture_path, encoding="utf-8") as f:
        wanted = json.load(f)["contacts"]
    present = dev.sh("content query --uri content://com.android.contacts/data/phones "
                     "--projection display_name:data1:raw_contact_id:_id")
    have = _parse_phone_rows(present)
    seeded = 0
    for c in wanted:
        key = (c["name"], c["number"])
        rid = have.get(key)
        if rid is None:
            seeded += 1
            rid = _insert_raw_contact(dev, c["name"], c["number"], bool(c.get("hasWhatsApp", False)))
            # Fresh insert: all aliases/relations still need adding; account set by the insert itself.
            _add_missing_rows(dev, rid, c, "com.whatsapp" if c.get("hasWhatsApp") else "", set(), set())
            continue
        account_type, nicks, rels = _data_rows_for(dev, rid)
        _add_missing_rows(dev, rid, c, account_type, nicks, rels)
    log(f"seeded {seeded} new contact(s), converged {len(wanted) - seeded}; {len(wanted)} in fixture")


def capabilities(dev):
    """What this device can verify; scenarios list what they need in `requires`."""
    caps = {}
    alarm = dev.resolve("android.intent.action.SET_ALARM")
    timer = dev.resolve("android.intent.action.SET_TIMER")
    caps["clock"] = bool(alarm) and not alarm.startswith("android/")
    caps["timer"] = bool(timer) and not timer.startswith("android/")
    caps["modem"] = dev.is_emulator() and dev.radio_in_service()
    caps["dialer"] = bool(dev.resolve("android.intent.action.CALL", "tel:123"))
    for name, pkg in (("youtube", "com.google.android.youtube"), ("maps", "com.google.android.apps.maps"),
                      ("chrome", "com.android.chrome"), ("whatsapp", "com.whatsapp"),
                      ("calendar", "com.google.android.calendar"), ("settings", "com.android.settings")):
        caps[name] = dev.installed(pkg)
    caps["torch"] = "Has a flash unit: true" in dev.sh("dumpsys media.camera")
    caps["service"] = dev.a11y_bound() and bool(dev.pid())
    caps["key"] = key_present(dev)
    return caps


def probe_capabilities(dev, attempts=3, pause=3.0, log=print):
    """capabilities(), probed again when the probe itself failed. The Settings app ships on every
    image, so a result without it means the device shell stopped answering partway through; the
    scenarios would all be skipped on that basis, so wait for the device and probe again."""
    for attempt in range(1, attempts + 1):
        caps = capabilities(dev)
        if caps.get("settings"):
            return caps
        if attempt < attempts:
            log(f"[e2e] device probe came back incomplete (attempt {attempt}/{attempts}); waiting for the device")
            dev.adb("wait-for-device", timeout=60)
            time.sleep(pause)
    raise DeviceError(f"the device shell stopped answering during the capability probe ({attempts} attempts)")


def point_sarvam(dev, url):
    """Routes Maya's Sarvam traffic to the mock (testing/sarvam-mock) through its DUMP-protected
    debug broadcast; only http(s)://10.0.2.2:<port> is accepted by the app. 'public' resets."""
    extra = "--ez reset true" if url == "public" else f"--es base_url {url}"
    out = dev.sh(f"am broadcast -a app.maya.agent.DEBUG_SARVAM -p {PKG} {extra}")
    if "Broadcast completed" not in out:
        raise DeviceError("DEBUG_SARVAM broadcast failed (is the mock seam in this build?)")
    log(f"Sarvam endpoint: {url} ({out.strip().splitlines()[-1][:80]})")
