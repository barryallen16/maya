#!/bin/sh
# Prints a stub's records as JSON lines, oldest first, or clears them.
#   scripts/events.sh emulator-5554 whatsapp              all records
#   scripts/events.sh emulator-5554 whatsapp sent         only type "sent"
#   scripts/events.sh emulator-5554 whatsapp --clear      delete all records
# Same data without this script:
#   adb shell content query --uri content://com.whatsapp.stub.events/events [--where "type=sent"]
#   adb shell run-as com.whatsapp cat files/stub-events.jsonl
set -eu
. "$(dirname "$0")/common.sh"
SERIAL=${1:?usage: events.sh <serial> <stub> [type|--clear]}
pkg=$(stub_package "${2:?usage: events.sh <serial> <stub> [type|--clear]}") || { echo "unknown stub: $2" >&2; exit 2; }
uri="content://$pkg.stub.events/events"
case "${3:-}" in
    --clear) "$ADB" -s "$SERIAL" shell content delete --uri "$uri" ;;
    "") "$ADB" -s "$SERIAL" shell content query --uri "$uri" | tr -d '\r' | sed -n 's/^Row: [0-9]* seq=[0-9]*, type=[^,]*, json=//p' ;;
    *) "$ADB" -s "$SERIAL" shell content query --uri "$uri" --where "type=$3" | tr -d '\r' | sed -n 's/^Row: [0-9]* seq=[0-9]*, type=[^,]*, json=//p' ;;
esac
