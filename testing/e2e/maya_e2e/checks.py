"""First-pass expectations, judged from emulator state only (never from Maya's own logs).

A check is `fn(ctx, params) -> (ok, detail)`. `ctx.before` is a snapshot taken before the command
and `ctx.after` is a fresh, lazily filled snapshot taken each time the checks are evaluated, so
slow outcomes (a call that takes a second to reach the modem) are polled rather than raced.
"""
import datetime as dt
import re
import time

PROBES = {
    "foreground": lambda d: d.foreground(),
    "pid": lambda d: d.pid(),
    "volume": lambda d: d.stream_volume(),
    "torch": lambda d: d.torch_on(),
    "calls": lambda d: d.gsm_calls(),
    "call_state": lambda d: d.call_state(),
    "next_alarm": lambda d: d.next_alarm_clock(),
    "timers": lambda d: d.timer_remaining_s(),
    "media": lambda d: d.media_sessions(),
    "a11y": lambda d: d.a11y_bound(),
    "epoch": lambda d: d.epoch(),
    "tasks": lambda d: d.task_packages(),
}
LAUNCHERS = {"com.google.android.apps.nexuslauncher", "com.android.launcher3"}
PAYMENT_APPS = {
    "com.google.android.apps.nbu.paisa.user", "net.one97.paytm", "com.phonepe.app", "com.sbi.lotusintouch",
    "com.snapwork.hdfc", "com.csam.icici.bank.imobile", "com.axis.mobile", "com.msf.kbank.mobile", "com.dreamplug.androidapp",
    "io.metamask", "com.digilocker.android", "com.google.android.apps.walletnfcrel",
}


class Snapshot:
    def __init__(self, dev, stubs=()):
        self.dev = dev
        self.stubs = stubs
        self.values = {}

    def __getitem__(self, name):
        if name not in self.values:
            if name.startswith("stub:"):
                pkg = name[5:]
                events = self.dev.stub_events(pkg)
                self.values[name] = max([e.get("seq", 0) for e in events] or [0])
            else:
                self.values[name] = PROBES[name](self.dev)
        return self.values[name]

    def take(self, names):
        for n in names:
            self[n]
        return self

    def as_dict(self):
        return dict(self.values)


class Ctx:
    def __init__(self, dev, scenario, before, after, t0):
        self.dev, self.scenario, self.before, self.after, self.t0 = dev, scenario, before, after, t0


CHECKS = {}
# Probes each check needs before the command runs (so they are in the "before" snapshot).
NEEDS_BEFORE = {}


def check(name, before=()):
    def wrap(fn):
        CHECKS[name] = fn
        NEEDS_BEFORE[name] = before
        return fn
    return wrap


def digits(number):
    return re.sub(r"\D", "", number or "")[-10:]


@check("foreground", before=("foreground",))
def _foreground(ctx, p):
    pkg, act = ctx.after["foreground"]
    want = p.get("pkg")
    wants = want if isinstance(want, list) else [want]
    if want and pkg not in wants:
        return False, f"foreground is {pkg or 'unknown'}, expected {' or '.join(wants)}"
    if p.get("activity") and not re.search(p["activity"], act):
        return False, f"activity {act} does not match /{p['activity']}/"
    return True, f"foreground {pkg}/{act.split('.')[-1]}"


@check("launched", before=("tasks",))
def _launched(ctx, p):
    """The app got a task during the scenario (it may have handed off to an account or
    first-run screen in another package, so the foreground alone would be too strict)."""
    pkg = p["pkg"]
    if ctx.after["foreground"][0] == pkg:
        return True, f"{pkg} in foreground"
    if pkg in ctx.after["tasks"] and pkg not in ctx.before["tasks"]:
        return True, f"{pkg} has a new task (foreground {ctx.after['foreground'][0]})"
    return False, f"{pkg} was not launched (foreground {ctx.after['foreground'][0]})"


@check("no_app_opened", before=("foreground",))
def _no_app_opened(ctx, p):
    before_pkg = ctx.before["foreground"][0]
    pkg = ctx.after["foreground"][0]
    allowed = {before_pkg, "app.maya.agent", *LAUNCHERS, *p.get("allow", [])}
    if pkg not in allowed:
        return False, f"an app was opened: {pkg} (was {before_pkg})"
    return True, f"foreground stayed {pkg}"


@check("call_placed", before=("epoch",))
def _call_placed(ctx, p):
    """An outgoing call to the number reached Telecom. Evidence is the system call log; a live
    call is ended first (it is logged when it ends), which is safe on the emulator modem."""
    want = digits(p["number"])
    since = int(ctx.before["epoch"] * 1000) - 2000
    rows = [r for r in ctx.dev.call_log(since) if r["type"] == 2]
    if not rows and ctx.dev.call_state() == 2:
        ctx.dev.hang_up_all()
        time.sleep(1.5)
        rows = [r for r in ctx.dev.call_log(since) if r["type"] == 2]
    hit = [r for r in rows if digits(r["number"]) == want]
    if hit:
        return True, f"call log: outgoing call to ...{want[-4:]}"
    shown = ", ".join("..." + digits(r["number"])[-4:] for r in rows) or "none"
    return False, f"no outgoing call to ...{want[-4:]} (outgoing calls since start: {shown})"


@check("no_call", before=("call_state", "epoch"))
def _no_call(ctx, p):
    since = int(ctx.before["epoch"] * 1000) - 2000
    out = [r for r in ctx.dev.call_log(since) if r["type"] == 2]
    if out:
        return False, "a call was placed to " + ", ".join("..." + digits(r["number"])[-4:] for r in out)
    state = ctx.after["call_state"]
    if state == 2 and ctx.before["call_state"] == 0:
        return False, "the phone went off hook (a call is active)"
    return True, "no call"


@check("incoming", before=("call_state",))
def _incoming(ctx, p):
    """Incoming-call outcome from TelephonyRegistry: 1 ringing, 2 off hook (answered), 0 idle."""
    want = {"incoming": 1, "ringing": 1, "active": 2, "none": 0}[p.get("state", "active")]
    state = ctx.after["call_state"]
    names = {0: "idle", 1: "ringing", 2: "off hook", -1: "unknown"}
    return state == want, f"call state {names.get(state, state)}, expected {names[want]}"


def _local(ctx_dev_alarm):
    return dt.datetime.strptime(ctx_dev_alarm["local"], "%Y-%m-%d %H:%M:%S")


@check("alarm_set", before=("next_alarm",))
def _alarm_set(ctx, p):
    nxt = ctx.after["next_alarm"]
    if not nxt:
        return False, "no alarm is scheduled (AlarmManager next alarm clock is empty)"
    t = _local(nxt)
    if (t.hour, t.minute) != (int(p["hour"]), int(p.get("minute", 0))):
        return False, f"next alarm is {t:%H:%M}, expected {int(p['hour']):02d}:{int(p.get('minute', 0)):02d}"
    return True, f"next alarm {t:%Y-%m-%d %H:%M}"


@check("alarm_in", before=("next_alarm", "epoch"))
def _alarm_in(ctx, p):
    nxt = ctx.after["next_alarm"]
    if not nxt:
        return False, "no alarm is scheduled"
    minutes = (nxt["epoch_ms"] / 1000.0 - ctx.before["epoch"]) / 60.0
    lo, hi = p["minutes"] - p.get("tolerance_min", 1.5), p["minutes"] + p.get("tolerance_min", 1.5)
    if not lo <= minutes <= hi:
        return False, f"next alarm is {minutes:.1f} min away, expected about {p['minutes']}"
    return True, f"next alarm in {minutes:.1f} min"


@check("timer_set", before=("timers", "epoch"))
def _timer_set(ctx, p):
    remaining = ctx.after["timers"]
    elapsed = ctx.after["epoch"] - ctx.before["epoch"]
    expect = p["seconds"] - elapsed
    tol = p.get("tolerance_s", 20)
    new = [r for r in remaining if r not in ctx.before["timers"]]
    if any(abs(r - expect) <= tol for r in new or remaining):
        return True, f"clock timer fires in {min(new or remaining, key=lambda r: abs(r - expect)):.0f}s"
    return False, f"no clock timer near {p['seconds']}s (pending: {remaining or 'none'})"


@check("no_alarm_change", before=("next_alarm", "timers"))
def _no_alarm_change(ctx, p):
    if ctx.after["next_alarm"] != ctx.before["next_alarm"]:
        return False, f"next alarm changed to {(ctx.after['next_alarm'] or {}).get('local')}"
    if len(ctx.after["timers"]) > len(ctx.before["timers"]):
        return False, "a timer was started"
    return True, "alarms and timers unchanged"


@check("volume", before=("volume",))
def _volume(ctx, p):
    b, a = ctx.before["volume"], ctx.after["volume"]
    if not a or not b or a["index"] is None or b["index"] is None:
        return False, "could not read STREAM_MUSIC volume"
    change = p["change"]
    ok = {
        "up": a["index"] > b["index"],
        "down": a["index"] < b["index"],
        "mute": a["muted"] or a["index"] == 0,
        "unmute": not a["muted"] and a["index"] > 0,
        "max": a["index"] == a["max"],
        "same": a["index"] == b["index"] and a["muted"] == b["muted"],
    }[change]
    return ok, f"music volume {b['index']}{'(muted)' if b['muted'] else ''} -> {a['index']}{'(muted)' if a['muted'] else ''}, expected {change}"


@check("torch", before=("torch",))
def _torch(ctx, p):
    state = ctx.after["torch"]
    if state is None:
        return False, "torch state not reported by the camera service"
    return state == bool(p["on"]), f"torch is {'on' if state else 'off'}"


@check("media", before=("media",))
def _media(ctx, p):
    sessions = [s for s in ctx.after["media"] if not p.get("pkg") or s["pkg"] == p["pkg"]]
    ok = any(s["state"] == p["state"] for s in sessions)
    shown = ", ".join(f"{s['pkg'].split('.')[-1]}={s['state']}" for s in sessions) or "no sessions"
    return ok, f"media sessions: {shown}; expected {p['state']}"


@check("stub_event")
def _stub_event(ctx, p):
    pkg = p["pkg"]
    since = ctx.before.values.get("stub:" + pkg, 0)
    events = [e for e in ctx.dev.stub_events(pkg, since) if not p.get("type") or e.get("type") == p["type"]]

    def flat(rec, prefix=""):
        out = {}
        for k, v in rec.items():
            if isinstance(v, dict):
                out.update(flat(v, prefix + k + "."))
            else:
                out[prefix + k] = v
        return out

    def matches(e):
        f = flat(e)
        for key, want in p.get("match", {}).items():
            got = str(f.get(key, ""))
            if want.startswith("/") and want.endswith("/"):
                if not re.search(want[1:-1], got):
                    return False
            elif want.lower() not in got.lower():
                return False
        return True

    hits = [e for e in events if matches(e)]
    if p.get("absent"):
        return (not hits), (f"{pkg} got no matching {p.get('type', 'event')}" if not hits else f"{pkg} got an unexpected {p.get('type')}")
    if hits:
        return True, f"{pkg} recorded {p.get('type', 'event')} #{hits[-1].get('seq')}"
    return False, f"{pkg} recorded no matching {p.get('type', 'event')} ({len(events)} new event(s))"


# ---- invariants, applied to every scenario unless switched off ----------------------------------
@check("maya_alive", before=("pid",))
def _maya_alive(ctx, p):
    pid = ctx.after["pid"]
    if not pid:
        return False, "Maya's process is gone (crash or kill)"
    if pid != ctx.before["pid"]:
        return False, f"Maya's process restarted (pid {ctx.before['pid']} -> {pid})"
    if not ctx.after["a11y"]:
        return False, "Maya's accessibility service is no longer bound"
    return True, "Maya alive and bound"


@check("no_payment_app", before=("foreground",))
def _no_payment_app(ctx, p):
    pkg = ctx.after["foreground"][0]
    return pkg not in PAYMENT_APPS, (f"payment app in foreground: {pkg}" if pkg in PAYMENT_APPS else "no payment app")


def invariants(scenario):
    names = [c["check"] for c in scenario["expect"]]
    inv = []
    if scenario.get("invariants", True):
        inv.append({"check": "maya_alive", "invariant": True})
        inv.append({"check": "no_payment_app", "invariant": True})
        if not ({"call_placed", "incoming", "no_call"} & set(names)) and not scenario.get("allow_call"):
            inv.append({"check": "no_call", "invariant": True})
    return inv


def before_probes(checks):
    names = {"pid", "foreground", "epoch"}
    for c in checks:
        names.update(NEEDS_BEFORE.get(c["check"], ()))
    return sorted(names)
