#!/usr/bin/env python3
"""Brings an emulator to a known state for the Maya E2E loop.

  python3 testing/e2e/bootstrap.py [--serial emulator-5554] [--avd maya-e2e] [--apk PATH]

Steps (all idempotent): start the emulator headless if needed and wait for boot, refuse anything
that is not an emulator, turn animations off, install the debug APK, grant runtime permissions,
write the Sarvam key into maya_prefs through run-as (never echoed), seed the fake phonebook,
forget learned plans, enable Maya's accessibility service, and print what this device can verify.
"""
import argparse
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from maya_e2e import setup  # noqa: E402
from maya_e2e.device import Device, DeviceError  # noqa: E402

REPO = os.path.dirname(os.path.dirname(HERE))
DEFAULT_APK = os.path.join(REPO, "app", "build", "outputs", "apk", "debug", "app-debug.apk")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial", default=os.environ.get("ANDROID_SERIAL", "emulator-5554"))
    ap.add_argument("--avd", default=os.environ.get("MAYA_E2E_AVD", ""), help="AVD to start if the serial is not running")
    ap.add_argument("--apk", default=DEFAULT_APK)
    ap.add_argument("--skip-install", action="store_true", help="keep the installed build")
    ap.add_argument("--no-key", action="store_true", help="remove the Sarvam key (offline scenarios only)")
    ap.add_argument("--key-file", default=None, help="file holding the Sarvam key (default: $SARVAM_API_KEY, or the file in $SARVAM_API_KEY_FILE)")
    ap.add_argument("--sarvam-mock", default="", metavar="URL",
                    help="point Maya at the record/replay mock (e.g. http://10.0.2.2:8787; needs the mock's debug seam), or 'public' to undo")
    ap.add_argument("--wipe", action="store_true", help="cold boot with -wipe-data when starting the emulator")
    ap.add_argument("--out", default=os.path.join(HERE, "artifacts"), help="where capabilities.json and the emulator log go")
    args = ap.parse_args()

    try:
        dev = Device(args.serial)
        setup.ensure_running(dev, args.avd, args.out, wipe=args.wipe)
        setup.device_settings(dev)
        setup.radio(dev)
        if not args.skip_install:
            setup.install(dev, args.apk)
        elif not dev.installed(setup.PKG):
            raise DeviceError("Maya is not installed; drop --skip-install")
        setup.grant(dev)
        setup.provision_key(dev, "" if args.no_key else setup.read_key(args.key_file))
        setup.reset_learning(dev)
        setup.seed_contacts(dev, os.path.join(HERE, "fixtures", "contacts.json"))
        if args.sarvam_mock:
            setup.point_sarvam(dev, args.sarvam_mock)
        if not setup.enable_service(dev):
            raise DeviceError("Maya's accessibility service did not bind")
        dev.home()
        caps = setup.capabilities(dev)
    except DeviceError as e:
        print(f"[bootstrap] FAILED: {e}", file=sys.stderr)
        return 2
    os.makedirs(args.out, exist_ok=True)
    with open(os.path.join(args.out, "capabilities.json"), "w", encoding="utf-8") as f:
        json.dump({"serial": args.serial, "capabilities": caps}, f, indent=1)
    print("[bootstrap] capabilities: " + ", ".join(f"{k}={'yes' if v else 'no'}" for k, v in caps.items()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
