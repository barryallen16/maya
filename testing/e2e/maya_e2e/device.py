"""adb wrapper plus read-only probes of emulator state.

Every probe returns plain data (str, int, dict) so checks stay simple and easy to test. Probes
read system state only (dumpsys, settings, the emulator console); none of them read Maya's logs.
"""
import json
import os
import re
import shutil
import subprocess
import time

PKG = "app.maya.agent"
SERVICE = PKG + "/.service.MayaService"
SERVICE_FULL = PKG + "/app.maya.agent.service.MayaService"
LISTENER = PKG + "/app.maya.agent.service.MessageListener"
RAW_LOG = "files/maya_raw.log"
RAW_LOG_PREV = "files/maya_raw.prev.log"
# A serial the harness must never touch (a physical phone that belongs to someone else).
DENY_SERIALS = {s for s in os.environ.get("MAYA_E2E_DENY_SERIALS", "d49a4890").split(",") if s}


def sdk_root():
    for key in ("ANDROID_SDK_ROOT", "ANDROID_HOME"):
        if os.environ.get(key):
            return os.environ[key]
    return os.path.expanduser("~/Library/Android/sdk")


def tool(name):
    sub = {"adb": "platform-tools", "emulator": "emulator"}[name]
    path = os.path.join(sdk_root(), sub, name)
    return path if os.path.exists(path) else (shutil.which(name) or name)


class DeviceError(RuntimeError):
    pass


class Device:
    def __init__(self, serial, adb=None):
        if serial in DENY_SERIALS:
            raise DeviceError(f"refusing to use {serial}: it is on the deny list")
        self.serial = serial
        self.adb_path = adb or tool("adb")

    # ---- transport -------------------------------------------------------------------------
    def adb(self, *args, timeout=60, input_bytes=None, check=False):
        cmd = [self.adb_path, "-s", self.serial, *args]
        try:
            out = subprocess.run(cmd, input=input_bytes, capture_output=True, timeout=timeout)
        except subprocess.TimeoutExpired:
            raise DeviceError(f"adb timed out after {timeout}s: {' '.join(args)[:120]}")
        if check and out.returncode != 0:
            raise DeviceError(f"adb {' '.join(args)[:120]} failed: {out.stderr.decode(errors='replace')[:300]}")
        return out

    def sh(self, command, timeout=60, input_bytes=None):
        """Runs a device shell command and returns stdout as text (stderr folded in on failure)."""
        out = self.adb("shell", command, timeout=timeout, input_bytes=input_bytes)
        text = out.stdout.decode("utf-8", errors="replace")
        if out.returncode != 0 and not text:
            text = out.stderr.decode("utf-8", errors="replace")
        return text.replace("\r\n", "\n")

    def emu(self, command, timeout=20):
        """Emulator console command (adb reads ~/.emulator_console_auth_token itself)."""
        out = self.adb("emu", *command.split(), timeout=timeout)
        return out.stdout.decode("utf-8", errors="replace").replace("\r\n", "\n")

    # ---- identity and safety ---------------------------------------------------------------
    def is_emulator(self):
        if self.serial.startswith("emulator-"):
            return True
        return self.sh("getprop ro.kernel.qemu").strip() == "1" or self.sh("getprop ro.boot.qemu").strip() == "1"

    def require_emulator(self):
        if not self.is_emulator():
            raise DeviceError(f"{self.serial} is not an emulator; the E2E loop only runs on emulators")

    def state(self):
        return self.adb("get-state", timeout=10).stdout.decode().strip()

    def boot_completed(self):
        return self.sh("getprop sys.boot_completed", timeout=10).strip() == "1"

    def wait_for_boot(self, timeout=300):
        deadline = time.time() + timeout
        self.adb("wait-for-device", timeout=timeout)
        while time.time() < deadline:
            try:
                if self.boot_completed() and "package:" in self.sh("pm path android", timeout=10):
                    return True
            except DeviceError:
                pass
            time.sleep(2)
        return False

    def epoch(self):
        """Device clock as float seconds (used to slice logcat per scenario)."""
        raw = self.sh("date +%s.%N", timeout=10).strip()
        try:
            return float(raw)
        except ValueError:
            return float(raw.split(".")[0] or 0)

    # ---- apps and processes ----------------------------------------------------------------
    def installed(self, pkg):
        return f"package:{pkg}" in self.sh(f"pm list packages {pkg}").split()

    def pid(self, pkg=PKG):
        return self.sh(f"pidof {pkg}").strip()

    def resolve(self, action, data=None, pkg=None):
        cmd = f"cmd package resolve-activity --brief -a {action}"
        if data:
            cmd += f" -d '{data}'"
        if pkg:
            cmd += f" {pkg}"
        lines = [l.strip() for l in self.sh(cmd).splitlines() if "/" in l and "=" not in l]
        return lines[-1] if lines else ""

    def foreground(self):
        """(package, activity) of the top resumed activity."""
        out = self.sh("dumpsys activity activities")
        m = re.search(r"topResumedActivity=ActivityRecord\{\S+ \S+ ([^/\s]+)/(\S+)", out) or \
            re.search(r"ResumedActivity: ActivityRecord\{\S+ \S+ ([^/\s]+)/(\S+)", out)
        if not m:
            return "", ""
        pkg, act = m.group(1), m.group(2).rstrip("}")
        if act.startswith("."):
            act = pkg + act
        return pkg, act

    def task_packages(self):
        """Packages that own an activity in any task (recents included)."""
        out = self.sh("dumpsys activity activities")
        return sorted(set(re.findall(r"ActivityRecord\{\S+ \S+ ([^/\s]+)/", out)))

    def focused_window(self):
        m = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([^}\s]+)\}", self.sh("dumpsys window windows"))
        return m.group(1) if m else ""

    def a11y_enabled(self):
        enabled = self.sh("settings get secure enabled_accessibility_services").strip()
        return SERVICE in enabled or SERVICE_FULL in enabled

    def a11y_bound(self):
        out = self.sh("dumpsys accessibility")
        bound = re.search(r"Bound services:\{(.*)", out)
        enabled = re.search(r"Enabled services:\{(.*)", out)
        return bool(bound and "label=Maya," in bound.group(1) and enabled and PKG + "/" in enabled.group(1))

    def keyguard_showing(self):
        return bool(re.search(r"(isKeyguardShowing|mShowingLockscreen|showing)=true", self.sh("dumpsys window policy") or ""))

    # ---- telephony (emulator modem) --------------------------------------------------------
    def gsm_calls(self):
        """Calls known to the emulator modem: [{'dir': 'outbound'|'inbound', 'number': ..., 'state': ...}]."""
        calls = []
        for line in self.emu("gsm list").splitlines():
            m = re.match(r"\s*(outbound|inbound)\s+(?:to|from)\s+(\S+)\s*:\s*(\w+)", line)
            if m:
                calls.append({"dir": m.group(1), "number": m.group(2), "state": m.group(3)})
        return calls

    def call_state(self):
        """TelephonyRegistry call state of the first phone: 0 idle, 1 ringing, 2 off hook."""
        m = re.search(r"mCallState=(\d)", self.sh("dumpsys telephony.registry"))
        return int(m.group(1)) if m else -1

    def hang_up_all(self):
        for call in self.gsm_calls():
            self.emu(f"gsm cancel {call['number']}")
        # ENDCALL ends a live call; with no call it would put the screen to sleep, so check first.
        for _ in range(3):
            if self.call_state() in (0, -1):
                break
            self.sh("input keyevent KEYCODE_ENDCALL")
            time.sleep(1.0)
        self.wake()

    def call_log(self, since_ms=0):
        """Call log rows newer than since_ms: [{'number', 'type', 'date', 'duration'}].
        type: 1 incoming, 2 outgoing, 3 missed, 5 rejected (CallLog.Calls)."""
        out = self.sh("content query --uri content://call_log/calls --projection number:type:date:duration --sort 'date DESC'")
        rows = []
        for line in out.splitlines():
            m = re.search(r"number=([^,]*), type=(\d+), date=(\d+), duration=(\d+)", line)
            if m and int(m.group(3)) >= since_ms:
                rows.append({"number": m.group(1), "type": int(m.group(2)), "date": int(m.group(3)), "duration": int(m.group(4))})
        return rows

    def radio_in_service(self):
        reg = re.search(r"mVoiceRegState=(\d+)", self.sh("dumpsys telephony.registry"))
        return self.sh("getprop gsm.sim.state").strip().split(",")[0] in ("LOADED", "READY") and bool(reg and reg.group(1) == "0")

    def repair_radio(self, timeout=40):
        """The emulator sometimes boots with 'SIM absent' (RIL came up before the modem);
        restarting the guest RIL daemon (root) brings the SIM and voice service back."""
        if self.radio_in_service():
            return True
        self.adb("root", timeout=30)
        time.sleep(2)
        self.sh("setprop ctl.restart vendor.ril-daemon")
        deadline = time.time() + timeout
        while time.time() < deadline:
            time.sleep(2)
            if self.radio_in_service():
                return True
        return False

    # ---- audio, torch, media ---------------------------------------------------------------
    def stream_volume(self, stream="STREAM_MUSIC"):
        out = self.sh("dumpsys audio")
        block = re.search(r"- " + stream + r":(.*?)(?:\n- STREAM_|\Z)", out, re.S)
        if not block:
            return None
        m = re.search(r"streamVolume:(\d+)", block.group(1))
        muted = re.search(r"Muted: (true|false)", block.group(1))
        mx = re.search(r"Max: (\d+)", block.group(1))
        return {"index": int(m.group(1)) if m else None, "muted": bool(muted and muted.group(1) == "true"),
                "max": int(mx.group(1)) if mx else None}

    def set_music_volume(self, index):
        self.sh(f"cmd media_session volume --stream 3 --set {int(index)}")

    def torch_on(self):
        """Flashlight state from the camera service event log (newest first): the last torch
        on/off wins, and a camera CONNECT after it means the torch was turned off by the open."""
        out = self.sh("dumpsys media.camera", timeout=30)
        log = out.split("Camera service events log", 1)[-1]
        for line in log.splitlines():
            m = re.search(r"Torch for camera id \S+ turned (on|off)", line)
            if m:
                return m.group(1) == "on"
            if re.search(r": CONNECT device \S+ client", line):
                return False
        out = self.sh("dumpsys activity service com.android.systemui/.SystemUIService", timeout=40)
        m = re.search(r"mFlashlightEnabled=(true|false)", out)
        return (m.group(1) == "true") if m else None

    def media_sessions(self):
        """[{'pkg', 'state': 'playing'|'paused'|'stopped'|'none'|..., 'active'}] from media_session."""
        out = self.sh("dumpsys media_session")
        names = {0: "none", 1: "stopped", 2: "paused", 3: "playing", 6: "buffering", 7: "error", 8: "connecting"}
        sessions, seen = [], set()
        for block in re.split(r"\n(?=\s+\S[^\n]* \S+/\S+/\d+ \(userId=\d+\)\n)", out):
            head = re.match(r"\s+\S[^\n]* (\S+/\S+/\d+) \(userId=\d+\)", block)
            pm = re.search(r"\n\s+package=(\S+)", block)
            if not head or not pm or head.group(1) in seen:
                continue
            seen.add(head.group(1))
            st = re.search(r"state=PlaybackState \{state=(?:\w+\()?(\d+)", block)
            active = re.search(r"\n\s+active=(true|false)", block)
            sessions.append({"pkg": pm.group(1), "state": names.get(int(st.group(1)), st.group(1)) if st else "none",
                             "active": bool(active and active.group(1) == "true")})
        return sessions

    def app_update_time(self, pkg=PKG):
        m = re.search(r"lastUpdateTime=(.+)", self.sh(f"dumpsys package {pkg}"))
        return m.group(1).strip() if m else ""

    def stub_events(self, pkg, after_seq=0):
        """Records from a stub app's event provider (see the stub-apps track): [{'seq', 'type', ...}]."""
        out = self.sh(f"content query --uri content://{pkg}.stub.events/events --where 'seq>{int(after_seq)}'")
        events = []
        for line in out.splitlines():
            m = re.match(r"Row: \d+ seq=(\d+), type=([^,]*), json=(.*)$", line.strip())
            if not m:
                continue
            try:
                rec = json.loads(m.group(3))
            except ValueError:
                rec = {"raw": m.group(3)}
            rec.setdefault("seq", int(m.group(1)))
            rec.setdefault("type", m.group(2))
            events.append(rec)
        return events

    def stub_available(self, pkg):
        if not self.installed(pkg):
            return False
        out = self.adb("shell", f"content query --uri content://{pkg}.stub.events/events --where 'seq>999999999'", timeout=30)
        text = (out.stdout + out.stderr).decode("utf-8", errors="replace")
        return out.returncode == 0 and "No result found" in text and "Error" not in text

    def stub_clear(self, pkg):
        self.sh(f"content delete --uri content://{pkg}.stub.events/events")

    # ---- clock -----------------------------------------------------------------------------
    def next_alarm_clock(self):
        """Next AlarmClockInfo (what the status bar shows): {'epoch_ms', 'local'} or None."""
        out = self.sh("dumpsys alarm")
        m = re.search(r"Next alarm clock information:\s*\n\s*user:\d+ pendingSend:\S+ time:(\d+) = (\d{4}-\d\d-\d\d \d\d:\d\d:\d\d)", out)
        return {"epoch_ms": int(m.group(1)), "local": m.group(2)} if m else None

    def clock_alarms(self, pkg="com.google.android.deskclock"):
        """Pending AlarmManager alarms owned by the clock app, plus the elapsed clock they use."""
        out = self.sh("dumpsys alarm")
        now = re.search(r"nowELAPSED=(\d+)", out)
        alarms = []
        for m in re.finditer(r"(RTC_WAKEUP|RTC|ELAPSED_WAKEUP|ELAPSED) #\d+: Alarm\{\S+ type \d+ origWhen (-?\d+) whenElapsed (-?\d+) (\S+)\}\s*\n\s*tag=(\S+)", out):
            if m.group(4) == pkg:
                alarms.append({"type": m.group(1), "when": int(m.group(2)), "when_elapsed": int(m.group(3)), "tag": m.group(5)})
        return {"now_elapsed": int(now.group(1)) if now else None, "alarms": alarms}

    def timer_remaining_s(self, pkg="com.google.android.deskclock"):
        """Seconds until each pending clock-app timer fires (TIMER_EXPIRED alarms)."""
        data = self.clock_alarms(pkg)
        if data["now_elapsed"] is None:
            return []
        return sorted(round((a["when_elapsed"] - data["now_elapsed"]) / 1000.0, 1)
                      for a in data["alarms"] if "TIMER_EXPIRED" in a["tag"])

    def notifications(self, pkg=None):
        """Posted notifications: [{'pkg':..., 'channel':..., 'title':..., 'ongoing': bool}]."""
        out = self.sh("dumpsys notification --noredact", timeout=40)
        found = []
        for m in re.finditer(r"NotificationRecord\(0x[0-9a-f]+: pkg=(\S+) user=\S+ id=(-?\d+) tag=(\S+) importance=\d+ key=(\S+)(.*?)(?=\n\s+NotificationRecord\(|\Z)", out, re.S):
            if pkg and m.group(1) != pkg:
                continue
            body = m.group(5)
            title = re.search(r"android\.title=String \((.*?)\)", body)
            chan = re.search(r"mChannelId=(\S+)|channel=(\S+)", body)
            flags = re.search(r"flags=(0x[0-9a-f]+)", body)
            found.append({"pkg": m.group(1), "id": m.group(2), "title": title.group(1) if title else "",
                          "channel": (chan.group(1) or chan.group(2)) if chan else "",
                          "ongoing": bool(flags and int(flags.group(1), 16) & 0x2)})
        return found

    # ---- artifacts -------------------------------------------------------------------------
    def screenshot(self, path):
        out = self.adb("exec-out", "screencap", "-p", timeout=30)
        if out.returncode == 0 and out.stdout.startswith(b"\x89PNG"):
            with open(path, "wb") as f:
                f.write(out.stdout)
            return True
        return False

    def logcat_since(self, since_epoch, extra=()):
        out = self.adb("logcat", "-d", "-v", "threadtime", "-T", f"{since_epoch:.3f}", *extra, timeout=60)
        return out.stdout.decode("utf-8", errors="replace")

    # ---- Maya's raw log (files/maya_raw.log, debug builds through run-as) --------------------
    def raw_log_size(self):
        out = self.sh(f"run-as {PKG} stat -c %s {RAW_LOG} 2>/dev/null").strip()
        return int(out) if out.isdigit() else 0

    def _raw_tail(self, path, offset):
        out = self.adb("shell", f"run-as {PKG} tail -c +{int(offset) + 1} {path} 2>/dev/null", timeout=30)
        return out.stdout.decode("utf-8", errors="replace").replace("\r\n", "\n")

    def raw_log_since(self, offset):
        """What Maya appended to its raw log after `offset` bytes. When the log rotated in between
        (RawLog keeps one previous file), the rest of the previous file comes first."""
        if self.raw_log_size() >= offset:
            return self._raw_tail(RAW_LOG, offset)
        return self._raw_tail(RAW_LOG_PREV, offset) + self._raw_tail(RAW_LOG, 0)

    def ui_dump(self):
        """UI hierarchy via uiautomator, for diagnostics only. UiAutomation connects with flags 0,
        which unbinds every accessibility service for about a second: Maya logs `[stop] requested`
        and then `[service] connected` again. Never call it while a scenario is running."""
        self.sh("uiautomator dump /data/local/tmp/e2e_ui.xml >/dev/null 2>&1", timeout=40)
        return self.sh("cat /data/local/tmp/e2e_ui.xml", timeout=20)

    # ---- input -----------------------------------------------------------------------------
    def key(self, code):
        self.sh(f"input keyevent {code}")

    def home(self):
        self.key("KEYCODE_HOME")

    def wake(self):
        self.key("KEYCODE_WAKEUP")
        self.sh("wm dismiss-keyguard")
