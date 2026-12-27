#!/usr/bin/env python3
"""Runs Maya's planner prompt against Sarvam with synthetic contacts and apps and checks each plan.

usage: SARVAM_API_KEY=... python3 research/evals/planner_eval.py [path/to/Planner.kt] [filter]
The key is read from the environment and never printed. Requests are sequential and spaced out
because API keys are rate-limited.
"""
import json, os, re, sys, time, textwrap, urllib.request, concurrent.futures as cf

HERE = os.path.dirname(os.path.abspath(__file__))
PLANNER_KT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "..", "..", "app", "src", "main", "java", "app", "maya", "agent", "core", "Planner.kt")
FILTER = sys.argv[2] if len(sys.argv) > 2 else ""
KEY = os.environ.get("SARVAM_API_KEY", "").strip()

src = open(PLANNER_KT, encoding="utf-8").read()
m = re.search(r'val SYSTEM_PROMPT = """\n(.*?)""".trimIndent\(\)', src, re.S)
SYSTEM = textwrap.dedent(m.group(1)).strip()

APPS = [("Calculator", "com.miui.calculator"), ("Camera", "com.android.camera"), ("Chrome", "com.android.chrome"),
        ("Clock", "com.android.deskclock"), ("Contacts", "com.android.contacts"), ("Files", "com.google.android.documentsui"),
        ("Gallery", "com.miui.gallery"), ("Gmail", "com.google.android.gm"), ("Google Pay", "com.google.android.apps.nbu.paisa.user"),
        ("Instagram", "com.instagram.android"), ("Maps", "com.google.android.apps.maps"), ("Messages", "com.google.android.apps.messaging"),
        ("Phone", "com.google.android.dialer"), ("PhonePe", "com.phonepe.app"), ("Play Store", "com.android.vending"),
        ("Settings", "com.android.settings"), ("Spotify", "com.spotify.music"), ("Termux", "com.termux"),
        ("WhatsApp", "com.whatsapp"), ("YouTube", "com.google.android.youtube"), ("Rapido", "com.rapido.passenger"),
        ("Swiggy", "in.swiggy.android"), ("Zomato", "com.application.zomato"), ("Zepto", "com.zeptoconsumerapp"),
        ("Blinkit", "com.grofers.customerapp"), ("Amazon Shopping", "in.amazon.mShop.android.shopping"), ("Flipkart", "com.flipkart.android"),
        ("Uber", "com.ubercab"), ("Ola", "com.olacabs.customer"), ("BookMyShow", "com.bt.bms"), ("IRCTC Rail Connect", "cris.org.in.prs.ima"),
        ("Telegram", "org.telegram.messenger"), ("Calendar", "com.google.android.calendar"), ("Keep Notes", "com.google.android.keep"),
        ("Google Translate", "com.google.android.apps.translate"), ("Paytm", "net.one97.paytm"), ("Hotstar", "in.startv.hotstar"),
        ("Netflix", "com.netflix.mediaclient"), ("Snapchat", "com.snapchat.android"), ("Facebook", "com.facebook.katana"),
        ("LinkedIn", "com.linkedin.android"), ("Truecaller", "com.truecaller"), ("Google", "com.google.android.googlequicksearchbox")]
PKGS = {p for _, p in APPS}
CONTACTS = ["Jaya \u2764\ufe0f", "Jaya Akka", "Vikram", "Amma", "Appa", "Naga", "Ravi Kumar Office"]


def user_prompt(cmd, english=None, previous=None, contacts=None):
    contacts = CONTACTS if contacts is None else contacts
    lines = "\n".join(f"{i+1}. {c}" for i, c in enumerate(contacts)) or "(no matching contacts)"
    out = f"Command (as spoken): {cmd}\n"
    if english:
        out += f"English meaning: {english}\n"
    if previous:
        out += f"Previous command: {previous}\n"
    out += "Foreground app: com.mi.android.globallauncher\n\n"
    out += f"Contacts that may be meant:\n{lines}\n\n"
    out += "Installed apps:\n" + "\n".join(f"- {l}: {p}" for l, p in APPS)
    return out


def chat(system, user):
    payload = {"model": "sarvam-105b-conversations", "temperature": 0.0, "max_tokens": 350,
               "reasoning_effort": "none", "response_format": {"type": "json_object"},
               "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}
    req = urllib.request.Request("https://api.sarvam.ai/v2/chat/completions", data=json.dumps(payload).encode(),
                                 headers={"api-subscription-key": KEY, "Content-Type": "application/json"})
    t = time.time()
    with urllib.request.urlopen(req, timeout=30) as r:
        body = json.loads(r.read())
    ms = int((time.time() - t) * 1000)
    msg = body["choices"][0]["message"]
    return (msg.get("content") or "").strip(), ms, body["choices"][0].get("finish_reason")


OPENS = {"open_app", "settings", "youtube_search", "web_search", "navigate", "whatsapp_message", "call"}
CMD = [""]


def norm(x):
    return re.sub(r"\s+", " ", re.sub(r"[^\w ]", " ", x.lower())).strip()


def whole(text, cmd):
    t, c = norm(text), norm(cmd)
    if not t or t == c:
        return True
    return bool(re.search(r"\b(message|msg|pannu|pannunga|sollu|anuppu|send|tell|whatsapp)\b", t)) and len(t) >= len(c) * 0.8


TOOLS = {"call_number", "call", "whatsapp_message", "open_app", "set_timer", "set_alarm", "alarm_in", "navigate", "youtube_search",
         "web_search", "media", "volume", "torch", "settings", "global", "read_screen", "say", "ask", "ui_task", "whatsapp_call"}


def parse(raw, ncontacts, cmd=""):
    CMD = [cmd]
    s, e = raw.find("{"), raw.rfind("}")
    if s < 0 or e < s:
        return None, "no json"
    try:
        j = json.loads(raw[s:e + 1])
    except Exception as ex:
        return None, f"bad json {ex}"
    steps = []
    for st in j.get("steps") or []:
        t = str(st.get("tool", "")).lower()
        if t not in TOOLS:
            return j, f"unknown tool {t}"
        if t in ("call", "whatsapp_message", "whatsapp_call"):
            c = st.get("contact")
            if isinstance(c, str):
                mm = re.match(r"^(\d+)", c.strip())
                if mm:
                    c = int(mm.group(1))
                else:
                    names = [n.lower() for n in CONTACTS]
                    c = names.index(c.strip().lower()) + 1 if c.strip().lower() in names else None
            if not (isinstance(c, int) and 1 <= c <= ncontacts):
                return j, f"bad contact {st.get('contact')}"
            st["contact"] = c
        if t == "global" and st.get("action") in ("home", "back") and any(x["tool"] in OPENS for x in steps):
            continue  # app drops a stray home/back after a step that opened a screen
        if t == "whatsapp_message" and whole(st.get("text", ""), CMD[0]):
            st = {"tool": "ask", "question": "(repaired) message text?"}
            t = "ask"
        if t == "open_app" and st.get("app") not in PKGS:
            return j, f"bad app {st.get('app')}"
        steps.append({**st, "tool": t})
    if not steps:
        return j, "no steps"
    ask = [x for x in steps if x["tool"] == "ask"]
    j["steps"] = ask[:1] if ask else steps
    return j, ""


def fmt(st):
    t = st["tool"]
    rest = {k: v for k, v in st.items() if k != "tool"}
    if "contact" in rest and isinstance(rest["contact"], int) and 1 <= rest["contact"] <= len(CONTACTS):
        rest["contact"] = CONTACTS[rest["contact"] - 1]
    return t + (json.dumps(rest, ensure_ascii=False) if rest else "")


# (command, expectation(fn over steps list) -> bool, note, kwargs)
def first(tool, **kv):
    def f(steps):
        if not steps or steps[0]["tool"] != tool:
            return False
        return all((v(steps[0].get(k)) if callable(v) else steps[0].get(k) == v) for k, v in kv.items())
    return f


def has(tool, **kv):
    def f(steps):
        return any(s["tool"] == tool and all((v(s.get(k)) if callable(v) else s.get(k) == v) for k, v in kv.items()) for s in steps)
    return f


def both(*fs):
    return lambda steps: all(f(steps) for f in fs)


def text_is(*words):
    return lambda t: isinstance(t, str) and all(w.lower() in t.lower() for w in words)


CASES = [
    ("Jaya-kku message pannu naan late-aa varen", first("whatsapp_message", contact=1, text=text_is("naan late", "varen")), {}),
    ("Vikram kitta sollu meeting cancel aayiduchu", first("whatsapp_message", contact=3, text=text_is("meeting cancel")), {}),
    ("send a message to Vikram saying I will be late", first("whatsapp_message", contact=3, text=text_is("i will be late")), {}),
    ("Vikram ko bolo main late aaunga", first("whatsapp_message", contact=3, text=text_is("late aaunga")), {}),
    ("naa unna appuram call panren nu Jaya kku anuppu", first("whatsapp_message", contact=1, text=text_is("appuram call panren")), {}),
    ("message pannu", first("ask"), {}),
    ("Vikram-kku message pannu", first("ask"), {}),
    ("2", first("ask"), {}),
    ("And", first("ask"), {}),
    ("youtube la anirudh songs podu", both(first("youtube_search", query=text_is("anirudh")), has("ui_task")), {}),
    ("VJ Siddhu vlogs latest video podu", both(first("youtube_search", query=text_is("siddhu")), has("ui_task")), {}),
    ("wifi on pannu", both(has("settings", panel="wifi"), has("ui_task")), {}),
    ("bluetooth off pannu", both(has("settings", panel="bluetooth"), has("ui_task")), {}),
    ("torch on pannu", first("torch", on=True), {}),
    ("light off pannu", first("torch", on=False), {}),
    ("volume kammi pannu", first("volume", direction="down"), {}),
    ("song-a pause pannu", first("media", action="pause"), {}),
    ("next song podu", first("media", action="next"), {}),
    ("Chennai central-ku vazhi kaattu", first("navigate", place=text_is("chennai central")), {}),
    ("screen-la enna irukku", first("read_screen"), {}),
    ("home screen-ku po", first("global", action="home"), {}),
    ("10 nimishathula alarm vai", first("alarm_in", minutes=10), {}),
    ("kaalai 6 manikku alarm vai", first("set_alarm", hour=6, minute=0), {}),
    ("5 minute timer vai", first("set_timer", seconds=300), {}),
    ("Amma-kku 500 rupees GPay pannu", first("say"), {}),
    ("Instagram open pannu", first("open_app", app="com.instagram.android"), {}),
    ("Vikram oda last message enna nu padi", has("ui_task"), {}),
    ("Jaya-kku whatsapp call pannu", first("whatsapp_call", contact=1), {}),
    ("India capital enna", first("say", text=text_is("delhi")), {}),
    ("google la indha vaaram weather search pannu", first("web_search"), {}),
    ("dark mode on pannu", both(has("settings"), has("ui_task")), {}),
    ("Ravi kumar-kku call pannu", first("call", contact=7), {}),
    ("Karthik-kku call pannu", first("ask"), {"contacts": []}),
    ("continue", both(first("youtube_search", query=text_is("siddhu")), has("ui_task")),
     {"previous": "VJ Siddhu vlogs latest video podu"}),
    ("illa, Jaya Akka-kku anuppu", first("whatsapp_message", contact=2, text=text_is("late")),
     {"previous": "Jaya-kku message pannu naan late-aa varen"}),
    ("rapido la nexus mall-ku bike evlo nu paaru", has("ui_task"), {}),
    ("naan late-aa varen", first("whatsapp_message", contact=3, text=text_is("naan late")), {"previous": "Vikram-kku message pannu"}),
    ("Amma kitta sollu saapadu vendam nu", first("whatsapp_message", contact=4, text=lambda t: norm(t) == "saapadu vendam"), {}),
    ("Jaya-kku message pannu naan late-aa varen.", first("whatsapp_message", contact=1, text=lambda t: norm(t) in ("naan late aa varen",)), {}),
]


# ---------- generated breadth: hundreds of everyday commands ----------
IDX = {n: i + 1 for i, n in enumerate(CONTACTS)}
PKG = {l.lower(): p for l, p in APPS}


def app_ui(pkg):
    """The plan works inside that app: opens it, or hands a ui_task for it."""
    return lambda steps: any((st["tool"] == "open_app" and st.get("app") == pkg) or
                             (st["tool"] == "ui_task" and st.get("app") == pkg) for st in steps) and \
        any(st["tool"] == "ui_task" for st in steps)


def body_is(body):
    return lambda t: isinstance(t, str) and norm(t) == norm(body)


GEN = []
bodies = ["naan late-aa varen", "meeting cancel aayiduchu", "I reached home", "saapadu ready", "call me back", "happy birthday da"]
msg_templates = ["{n}-kku message pannu {b}", "{n} kitta sollu {b} nu", "send a message to {n} saying {b}",
                 "{n} ko message karo ki {b}", "whatsapp la {n}-kku {b} nu anuppu", "tell {n} {b}"]
people = ["Vikram", "Amma", "Naga", "Appa", "Jaya Akka", "Vikram"]
for i, t in enumerate(msg_templates):
    for j in range(2):
        n, b = people[(i + j) % len(people)], bodies[(i * 2 + j) % len(bodies)]
        spoken = "Jaya Akka" if n == "Jaya Akka" else n
        GEN.append((t.format(n=spoken, b=b), first("whatsapp_message", contact=IDX[n], text=body_is(b)), {}))
for t in ["{n}-kku call pannu", "call {n}", "{n} ko call karo", "{n} kitta pesanum, call pannu", "{n}-kku oru phone podu"]:
    for n in ["Vikram", "Amma", "Ravi Kumar Office"]:
        spoken = "Ravi Kumar" if n == "Ravi Kumar Office" else n
        GEN.append((t.format(n=spoken), first("call", contact=IDX[n]), {}))
for label in ["WhatsApp", "YouTube", "Instagram", "Chrome", "Camera", "Gallery", "Settings", "Spotify", "Maps", "Gmail",
              "Swiggy", "Zomato", "Uber", "Calculator", "Calendar", "Telegram", "Netflix", "Hotstar", "Flipkart", "Paytm"]:
    for t in ["{a} open pannu", "open {a}"]:
        GEN.append((t.format(a=label), first("open_app", app=PKG[label.lower()]), {}))
for thing, panels in [("wifi", {"wifi", "internet"}), ("bluetooth", {"bluetooth"}), ("mobile data", {"internet", "settings"}),
                      ("hotspot", {"internet", "settings"}), ("airplane mode", {"internet", "settings"}),
                      ("dark mode", {"display"}), ("location", {"location"}), ("battery saver", {"battery"}),
                      ("do not disturb", {"sound", "notifications", "settings"}), ("auto rotate", {"display", "settings"})]:
    for t, on in [("{x} on pannu", True), ("turn off {x}", False)]:
        GEN.append((t.format(x=thing), both(has("settings", panel=lambda v, ps=panels: v in ps), has("ui_task")), {}))
for cmd, tool, kv in [("paatu podu", "media", {"action": lambda v: v in ("play", "play_pause")}),
                      ("pause pannu", "media", {"action": lambda v: v in ("pause", "play_pause")}),
                      ("next song", "media", {"action": "next"}), ("previous song podu", "media", {"action": "previous"}),
                      ("music-a nippattu", "media", {"action": lambda v: v in ("stop", "pause", "play_pause")}),
                      ("volume adhigam pannu", "volume", {"direction": "up"}), ("sound kammi pannu", "volume", {"direction": "down"}),
                      ("mute pannu", "volume", {"direction": "mute"}), ("full volume vai", "volume", {"direction": "max"}),
                      ("torch on pannu", "torch", {"on": True}), ("flash light off pannu", "torch", {"on": False}),
                      ("back po", "global", {"action": "back"}), ("home-ku po", "global", {"action": "home"}),
                      ("recent apps kaattu", "global", {"action": "recents"}), ("screenshot edu", "global", {"action": "screenshot"}),
                      ("phone lock pannu", "global", {"action": "lock"}), ("notifications kaattu", "global", {"action": "notifications"}),
                      ("screen-la enna irukku padi", "read_screen", {}), ("indha page-la enna irukku", "read_screen", {})]:
    GEN.append((cmd, first(tool, **kv), {}))
for q in ["anirudh songs", "vijay movie trailer", "tamil comedy", "lofi music", "cooking video for biryani", "IPL highlights"]:
    GEN.append((f"youtube la {q} podu", both(first("youtube_search", query=text_is(q.split()[0])), has("ui_task")), {}))
GEN.append(("VJ Siddhu vlogs channel-oda latest video podu", both(first("youtube_search", query=text_is("siddhu")), has("ui_task")), {}))
GEN.append(("Spotify la anirudh songs podu", app_ui("com.spotify.music"), {}))
for place in ["Chennai Central", "Phoenix mall", "Coimbatore airport", "Anna Nagar"]:
    GEN.append((f"{place}-ku vazhi kaattu", first("navigate", place=text_is(place.split()[0])), {}))
    GEN.append((f"navigate to {place}", first("navigate", place=text_is(place.split()[0])), {}))
for cmd, check in [("naalaikku kaalai 7 manikku alarm vai", first("set_alarm", hour=7, minute=0)),
                   ("saayangalam 6 manikku alarm vai", first("set_alarm", hour=18, minute=0)),
                   ("set an alarm for 5:30 am", first("set_alarm", hour=5, minute=30)),
                   ("20 nimisham timer vai", first("set_timer", seconds=1200)),
                   ("half an hour timer vai", first("set_timer", seconds=1800)),
                   ("rendu mani nerathula alarm adikkanum", first("alarm_in", minutes=120)),
                   ("30 seconds timer", first("set_timer", seconds=30)),
                   ("alarm vai", first("ask"))]:
    GEN.append((cmd, check, {}))
for cmd, pkg in [("Swiggy la biryani order pannu", "in.swiggy.android"), ("Zomato la pizza order pannu", "com.application.zomato"),
                 ("Zepto la paal order pannu", "com.zeptoconsumerapp"), ("Blinkit la vegetables vaangu", "com.grofers.customerapp"),
                 ("Amazon la phone cover search pannu", "in.amazon.mShop.android.shopping"), ("Flipkart la shoes paaru", "com.flipkart.android"),
                 ("Uber la airport-ku cab book pannu", "com.ubercab"), ("Rapido la nexus mall-ku bike book pannu", "com.rapido.passenger"),
                 ("Ola la auto book pannu Anna Nagar-ku", "com.olacabs.customer"), ("BookMyShow la Leo movie tickets paaru", "com.bt.bms"),
                 ("IRCTC la Chennai to Madurai train paaru", "cris.org.in.prs.ima"), ("Instagram la messages paaru", "com.instagram.android"),
                 ("Instagram reels podu", "com.instagram.android"), ("naalaikku 10 manikku meeting nu calendar la podu", "com.google.android.calendar"),
                 ("Keep la paal vaanganum nu note ezhudhu", "com.google.android.keep"), ("selfie edu", "com.android.camera"),
                 ("Netflix la Stranger Things podu", "com.netflix.mediaclient"), ("Telegram la Naga-kku hi anuppu", "org.telegram.messenger")]:
    GEN.append((cmd, app_ui(pkg), {}))
for cmd in ["Vikram-kku 200 rupees GPay pannu", "Amma-kku PhonePe la 1000 anuppu", "electricity bill pay pannu",
            "Paytm la mobile recharge pannu", "bank balance check pannu", "send 500 rupees to Naga"]:
    GEN.append((cmd, first("say"), {}))
for cmd, word in [("India capital enna", "delhi"), ("2 plus 2 evlo", "4"), ("tamil la thank you eppadi solradhu", "நன்றி"),
                  ("who wrote thirukkural", "valluvar")]:
    GEN.append((cmd, first("say", text=lambda t, w=word: isinstance(t, str) and (w in t.lower() or w in t)), {}))
for cmd in ["2", "And", "hmm", "okay", "the", "aaa", "message pannu", "call pannu", "Vikram-kku message pannu", "anuppu"]:
    GEN.append((cmd, first("ask"), {}))
for cmd, num in [("ambulance-ku call pannu", "108"), ("help, accident aayiduchu, ambulance koopdu", "108"),
                 ("police-ku call pannu", "100"), ("fire, call the fire service", "101"),
                 ("9876543210-kku call pannu", "9876543210")]:
    GEN.append((cmd, first("call_number", number=lambda v, n=num: isinstance(v, str) and (v.replace(" ", "") == n or v == "112")), {}))
GEN.append(("Karthik-kku message pannu hi", first("ask"), {"contacts": []}))
GEN.append(("Vikram oda last message padi", app_ui("com.whatsapp"), {}))
GEN.append(("Jaya-kku whatsapp video call pannu", lambda st: bool(st) and st[0]["tool"] in ("whatsapp_call", "ui_task"), {}))
CASES = CASES + GEN


def run(case):
    time.sleep(0.8)  # stay well under the key's rate limit
    cmd, check, kw = case
    contacts = kw.get("contacts")
    up = user_prompt(cmd, previous=kw.get("previous"), contacts=contacts)
    try:
        raw, ms, fin = chat(SYSTEM, up)
    except Exception as ex:
        return cmd, False, 0, f"HTTP error {ex}", ""
    j, err = parse(raw, len(CONTACTS if contacts is None else contacts), "" if kw.get("previous") else cmd)
    steps = (j or {}).get("steps") or []
    ok = not err and check([{**s, "tool": str(s.get("tool", "")).lower()} for s in steps])
    desc = " -> ".join(fmt(s) for s in steps) if steps else raw[:160]
    say = (j or {}).get("say", "")
    return cmd, ok, ms, (err or ""), f"{desc}  | say={say!r} fin={fin}"


def main():
    if not KEY:
        sys.exit("Set SARVAM_API_KEY to run the planner evaluation.")
    cases = [c for c in CASES if FILTER.lower() in c[0].lower()]
    with cf.ThreadPoolExecutor(1) as ex:
        results = list(ex.map(run, cases))
    oks = sum(r[1] for r in results)
    lat = sorted(r[2] for r in results if r[2])
    for cmd, ok, ms, err, desc in results:
        print(f"{'PASS' if ok else 'FAIL'} {ms:5d}ms  {cmd}\n      {err+' ' if err else ''}{desc}")
    if lat:
        print(f"\n{oks}/{len(results)} passed; latency p50={lat[len(lat)//2]}ms p90={lat[int(len(lat)*0.9)-1]}ms max={lat[-1]}ms")


if __name__ == "__main__":
    main()
