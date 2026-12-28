# Shared helpers for the stub scripts. Source it; do not run it.

STUB_ROOT=$(cd "$(dirname "$0")/.." && pwd)

# Module name -> package of the real app it stands in for.
STUBS="whatsapp:com.whatsapp youtube:com.google.android.youtube swiggy:in.swiggy.android spotify:com.spotify.music maps:com.google.android.apps.maps instagram:com.instagram.android rapido:com.rapido.passenger chennaione:in.mobility.cumta"

if [ -z "${ADB:-}" ]; then
    if command -v adb >/dev/null 2>&1; then ADB=adb
    elif [ -x "${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb" ]; then ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
    else echo "adb not found; set ADB or ANDROID_HOME" >&2; exit 2
    fi
fi

# stub_package <module-or-package>: prints the package for a module name; packages pass through.
stub_package() {
    for pair in $STUBS; do
        if [ "${pair%%:*}" = "$1" ] || [ "${pair#*:}" = "$1" ]; then echo "${pair#*:}"; return 0; fi
    done
    return 1
}

# require_emulator <serial>: the stubs impersonate real apps, so they never go on a real phone.
require_emulator() {
    qemu=$("$ADB" -s "$1" shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')
    boot=$("$ADB" -s "$1" shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r')
    if [ "$qemu" != "1" ] && [ "$boot" != "1" ]; then
        echo "refusing: $1 is not an emulator (stub apps impersonate WhatsApp and others)" >&2
        exit 3
    fi
}
