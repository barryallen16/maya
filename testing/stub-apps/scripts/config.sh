#!/bin/sh
# Sets the test switches of a stub that has them (rapido, chennaione), or runs a test-only action.
#   scripts/config.sh emulator-5554 rapido promo=on surge=on        set switches, others unchanged
#   scripts/config.sh emulator-5554 rapido --reset login_wall=off   defaults first, then these
#   scripts/config.sh emulator-5554 chennaione mark_paid            complete the pending payment
#   scripts/config.sh emulator-5554 rapido                          print the switches that differ from defaults
# Prints the reply (result=1 and the non-default switches as JSON, or result=2 and the reason) and
# exits non-zero unless the stub applied it. Same as:
#   adb shell am broadcast -a <pkg>.stub.CONFIG -p <pkg> --include-stopped-packages --es promo on
set -eu
. "$(dirname "$0")/common.sh"
SERIAL=${1:?usage: config.sh <serial> <stub> [--reset] [switch=value ...] [action ...]}
pkg=$(stub_package "${2:?usage: config.sh <serial> <stub> [--reset] [switch=value ...] [action ...]}") || { echo "unknown stub: $2" >&2; exit 2; }
shift 2
require_emulator "$SERIAL"
pkg="$pkg${SUFFIX:-}"
args=""
for kv in "$@"; do
    case "$kv" in
        --reset) args="$args --ez reset true" ;;
        *=*) args="$args --es ${kv%%=*} ${kv#*=}" ;;
        *) args="$args --ez $kv true" ;;
    esac
done
# shellcheck disable=SC2086
out=$("$ADB" -s "$SERIAL" shell am broadcast -a "$pkg.stub.CONFIG" -p "$pkg" --include-stopped-packages $args | tr -d '\r')
reply=$(printf '%s\n' "$out" | sed -n 's/^Broadcast completed: //p')
echo "${reply:-no reply: is $pkg installed as a stub?}"
case "$reply" in result=1*) exit 0 ;; *) exit 1 ;; esac
