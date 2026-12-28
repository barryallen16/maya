#!/bin/sh
# Installs stub APKs on one emulator, granting runtime permissions (-g) so WhatsApp can show
# contact names.
#   scripts/install.sh emulator-5554                 every stub
#   scripts/install.sh emulator-5554 whatsapp maps   some stubs
# The real app must be absent: a stub has the same package but a different signature. Apps
# preinstalled on Google APIs images (YouTube, Maps) cannot be replaced without changing the image.
set -eu
. "$(dirname "$0")/common.sh"
SERIAL=${1:?usage: install.sh <serial> [stub ...]}
shift
require_emulator "$SERIAL"
[ $# -gt 0 ] || set -- whatsapp youtube swiggy spotify maps instagram rapido chennaione
status=0
for m in "$@"; do
    pkg=$(stub_package "$m") || { echo "unknown stub: $m" >&2; status=1; continue; }
    apk="$STUB_ROOT/build/apks/$m.apk"
    [ -f "$apk" ] || apk="$STUB_ROOT/$m/build/outputs/apk/debug/$m-debug.apk"
    [ -f "$apk" ] || { echo "$m: no APK, run scripts/build.sh first" >&2; status=1; continue; }
    path=$("$ADB" -s "$SERIAL" shell pm path "$pkg" 2>/dev/null | tr -d '\r' | head -n 1)
    case "$path" in
        package:/system/*|package:/product/*|package:/system_ext/*|package:/vendor/*)
            echo "$m: SKIPPED, $pkg is a system app on this image (${path#package:})." >&2
            echo "    Use an image without Google apps, or remove it once from a -writable-system AVD." >&2
            status=1; continue ;;
    esac
    out=$("$ADB" -s "$SERIAL" install -r -g -t "$apk" 2>&1 | tr -d '\r' | tail -n 1)
    case "$out" in
        Success) echo "$m: installed as $pkg" ;;
        *UPDATE_INCOMPATIBLE*|*SIGNATURES*)
            echo "$m: FAILED, the real $pkg is installed; remove it first: $ADB -s $SERIAL uninstall $pkg" >&2; status=1 ;;
        *) echo "$m: FAILED: $out" >&2; status=1 ;;
    esac
done
exit $status
