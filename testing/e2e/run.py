#!/usr/bin/env python3
"""Maya E2E loop: sends every scenario through the debug hook and judges emulator state.

  python3 testing/e2e/run.py                       # all scenarios
  python3 testing/e2e/run.py --only instant        # ids or categories containing the text
  python3 testing/e2e/run.py --offline             # only scenarios that need no Sarvam request
  python3 testing/e2e/run.py --list

Every scenario also gets the log-check pass (maya_e2e/logcheck.py): the privacy rules over the
logcat lines from Maya's process and its maya_raw.log delta (a hard failure, never retried), and
the log invariants. Writes artifacts/<run-id>/{summary.json, junit.xml, report.md, <scenario>/...}
and exits 1 when any scenario fails or errors (2 when the device is not usable), so CI can gate on it.
"""
import argparse
import tempfile
import datetime as dt
import fcntl
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from maya_e2e import report, setup  # noqa: E402
from maya_e2e import runner as R  # noqa: E402
from maya_e2e.device import PKG, Device, DeviceError  # noqa: E402


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", "emulator-5554"))
    ap.add_argument("--scenarios", nargs="*", default=[os.path.join(HERE, "scenarios")])
    ap.add_argument("--only", default="", help="comma-separated substrings of ids or categories")
    ap.add_argument("--skip", default="", help="comma-separated substrings of ids to leave out")
    ap.add_argument("--offline", action="store_true", help="skip scenarios that make Sarvam requests")
    ap.add_argument("--budget", type=int, default=int(os.environ["MAYA_E2E_BUDGET"]) if os.environ.get("MAYA_E2E_BUDGET") else None,
                    help="max Sarvam requests recorded in the ledger before model scenarios are skipped")
    ap.add_argument("--ledger", default=os.environ.get("MAYA_E2E_LEDGER", ""), help="request ledger shared across runs")
    ap.add_argument("--mock", action="store_true", help="Maya talks to the Sarvam mock: no budget, no ledger")
    ap.add_argument("--retries", type=int, default=1, help="re-run failed or errored scenarios this many times")
    ap.add_argument("--repeat", type=int, default=1, help="run the whole selection N times (flakiness)")
    ap.add_argument("--pace", type=float, default=2.0, help="seconds between scenarios that call Sarvam")
    ap.add_argument("--out", default=os.environ.get("MAYA_E2E_OUT", os.path.join(HERE, "artifacts")))
    ap.add_argument("--list", action="store_true")
    args = ap.parse_args()

    scenarios = R.load_scenarios(args.scenarios)
    only = [o for o in args.only.lower().split(",") if o]
    skip = [o for o in args.skip.lower().split(",") if o]
    matched = [s for s in scenarios
               if (not only or any(o in (s["id"] + " " + s["category"]).lower() for o in only))
               and not any(k in s["id"].lower() for k in skip)]
    picked = [s for s in matched if not (args.offline and s["model_calls"] > 0)]
    if args.list:
        for s in picked:
            print(f"{s['id']:<40} {s['category']:<10} calls={s['model_calls']} {s['say']}")
        print(f"{len(picked)} scenario(s)")
        return 0
    if only and not picked:
        need = f"; {len(matched)} matched but all need Sarvam (use --sarvam replay, record or live)" if matched else ""
        print(f"[e2e] nothing ran: no scenario to run for --only {args.only}{need}", file=sys.stderr)
        return 1

    try:
        dev = Device(args.serial)
        dev.require_emulator()
        if not dev.installed(PKG):
            raise DeviceError("Maya is not installed; run bootstrap.py first")
    except DeviceError as e:
        print(f"[e2e] not running: {e}", file=sys.stderr)
        return 2

    lock = open(os.path.join(tempfile.gettempdir(), f"maya-e2e-{args.serial}.lock"), "w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        print("[e2e] another E2E run holds this emulator", file=sys.stderr)
        return 2

    try:
        caps = setup.probe_capabilities(dev, log=lambda m: print(m, flush=True))
    except DeviceError as e:
        print(f"[e2e] not running: {e}", file=sys.stderr)
        return 2
    run_id = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    out_dir = os.path.join(args.out, run_id)
    os.makedirs(out_dir, exist_ok=True)
    caps["whatsapp_stub"] = dev.stub_available("com.whatsapp")
    caps["youtube_stub"] = dev.stub_available("com.google.android.youtube")
    # The real Google apps that ship in Google APIs images (stand-ins cannot replace them there).
    caps["youtube_real"] = bool(caps.get("youtube")) and not caps["youtube_stub"]
    caps["maps_real"] = bool(caps.get("maps")) and not dev.stub_available("com.google.android.apps.maps")
    # The YouTube bundled in Google APIs images forces an update and cannot play; a Play Store
    # image with a test account can. Opt in explicitly on such an image.
    caps["youtube_playable"] = caps["youtube_real"] and os.environ.get("MAYA_E2E_YOUTUBE_PLAYABLE") == "1"
    ledger = R.Ledger("" if args.mock else (args.ledger or os.path.join(args.out, "sarvam-ledger.json")),
                      None if args.mock else args.budget)
    apk_sha = dev.sh(f"sha256sum $(pm path {PKG} | sed s/package://)").split()[0] if dev.installed(PKG) else ""
    meta = {"run_id": run_id, "serial": args.serial, "apk_sha256": apk_sha, "capabilities": caps,
            "device": f"Android {dev.sh('getprop ro.build.version.release').strip()} {dev.sh('getprop ro.product.model').strip()}",
            "started": int(time.time()), "selection": len(picked)}
    print(f"[e2e] run {run_id}: {len(picked)} scenario(s) on {args.serial}; capabilities: "
          + ", ".join(k for k, v in caps.items() if v), flush=True)
    with open(os.path.join(HERE, "fixtures", "contacts.json"), encoding="utf-8") as f:
        names = [c["name"] for c in json.load(f)["contacts"]]
    run = R.Runner(dev, out_dir, caps, ledger, redact=[setup.read_key()], pace=args.pace,
                   log=lambda m: print(m, flush=True), names=names)

    results = []
    for rep in range(args.repeat):
        for sc in picked:
            res = run.run(sc)
            tries = 1
            while res["verdict"] in ("fail", "error") and not res.get("hard_fail") and tries <= args.retries:
                tries += 1
                print(f"  retry {sc['id']} ({res['verdict']}: {'; '.join(res['reasons'])[:120]})", flush=True)
                first = res
                res = run.run(sc, attempt=tries)
                if res["verdict"] == "pass":
                    res["flaky_pass"] = True
                    res["first_attempt"] = {"verdict": first["verdict"], "reasons": first["reasons"]}
            if args.repeat > 1:
                res["repeat"] = rep + 1
            results.append(res)
            print(f"{res['verdict'].upper():<5} {res.get('seconds', 0):>5}s  {sc['id']:<38} "
                  + ("" if res["verdict"] == "pass" else "  <- " + "; ".join(res["reasons"])[:200]), flush=True)

    meta["finished"] = int(time.time())
    summary = report.write_all(out_dir, results, meta)
    latest = os.path.join(args.out, "latest")
    if os.path.islink(latest) or not os.path.exists(latest):
        if os.path.islink(latest):
            os.unlink(latest)
        os.symlink(run_id, latest)
    print(f"\n[e2e] {summary['pass']} passed, {summary['fail']} failed, {summary['error']} errors, "
          f"{summary['skip']} skipped; {summary['requests']} Sarvam requests (ledger {ledger.data['total']}). "
          f"Report: {os.path.join(out_dir, 'report.md')}")
    code = exit_code(summary, len(picked))
    if code and not (summary["fail"] or summary["error"]):
        print("[e2e] nothing ran: every selected scenario was skipped (reasons above)", flush=True)
    return code


def exit_code(summary, selected):
    """1 when a scenario failed or errored, and also when scenarios were selected but every one
    was skipped: a run that checked nothing is not a pass."""
    if summary["fail"] or summary["error"]:
        return 1
    ran = summary["pass"] + summary["fail"] + summary["error"]
    return 1 if selected and not ran else 0


if __name__ == "__main__":
    sys.exit(main())
