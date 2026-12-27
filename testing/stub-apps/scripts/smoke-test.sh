#!/bin/sh
# End-to-end smoke test: Maya sends a WhatsApp message for real (dryrun=false) and the WhatsApp
# stub records it. Safe because com.whatsapp on the emulator is the stub: nothing leaves the device.
#
#   scripts/smoke-test.sh emulator-5554                      Maya as installed
#   scripts/smoke-test.sh emulator-5554 path/to/app-debug.apk   install this Maya build first
#   scripts/smoke-test.sh emulator-5554 --direct              stub only: open the link, tap Send
#
# Maya mode needs Maya's accessibility service enabled and its Sarvam key set (the E2E bootstrap
# does both); without them it falls back to --direct. A contact "Vikram" is added if missing.
# Output: PASS/FAIL, plus records and Maya log lines under reports/smoke-<time>/. Exit 0 on PASS.
set -eu
. "$(dirname "$0")/common.sh"
SERIAL=${1:?usage: smoke-test.sh <serial> [maya.apk|--direct]}
ARG=${2:-}
require_emulator "$SERIAL"
a() { "$ADB" -s "$SERIAL" "$@"; }
sh_() { a shell "$@" | tr -d '\r'; }
# Non-empty Sarvam keys in Maya's prefs, plain or (once the app has read it) encrypted; the key
# itself never leaves the device.
key_count() {
    n=$(sh_ "run-as app.maya.agent grep -c -E 'name=\"sarvam_api_key(_enc)?\">[^<]' shared_prefs/maya_prefs.xml" 2>/dev/null | head -n 1 | tr -dc '0-9')
    echo "${n:-0}"
}

GOAL="Vikram-kku message pannu naan late-aa varen"
EXPECT_TEXT="naan late-aa varen"
CONTACT="Vikram"
SEED_NUMBER="+919000000003"
OUT="$STUB_ROOT/reports/smoke-$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"

# 1. The WhatsApp on the device must be the stub (it serves the records provider).
# (adb shell joins its arguments for the device shell, so values with spaces or '>' are quoted
# twice; adb logcat escapes its own arguments and must not be.)
if ! sh_ content query --uri content://com.whatsapp.stub.events/events --where type=none | grep -q "No result found"; then
    if sh_ pm path com.whatsapp | grep -q package:; then
        echo "FAIL: com.whatsapp is installed but is not the stub; refusing to message through it." >&2
        exit 1
    fi
    sh "$(dirname "$0")/install.sh" "$SERIAL" whatsapp
fi

# 2. The contact Maya resolves, and the number WhatsApp should receive.
number=$(sh_ content query --uri content://com.android.contacts/data/phones --projection display_name:data1 |
    sed -n "s/^Row: [0-9]* display_name=$CONTACT, data1=//p" | head -n 1)
if [ -z "$number" ]; then
    echo "seeding contact $CONTACT $SEED_NUMBER"
    a shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:n: --bind account_name:n:
    raw=$(sh_ content query --uri content://com.android.contacts/raw_contacts --projection _id --sort "'_id DESC'" | sed -n 's/^Row: 0 _id=//p')
    a shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$raw" \
        --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:"$CONTACT"
    a shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$raw" \
        --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$SEED_NUMBER" --bind data2:i:2
    number=$SEED_NUMBER
fi
digits=$(printf '%s' "$number" | tr -cd '0-9')
case "$number" in
    +*) expect_phone=$digits ;;
    *) d=$(printf '%s' "$digits" | sed 's/^0*//'); [ ${#d} -eq 10 ] && expect_phone="91$d" || expect_phone=$d ;;
esac

# 3. Choose the mode.
mode=maya
if [ "$ARG" = "--direct" ]; then
    mode=direct
else
    if [ -n "$ARG" ]; then
        [ -f "$ARG" ] || { echo "no such APK: $ARG" >&2; exit 2; }
        installed=$(sh_ pm path app.maya.agent | sed -n 's/^package://p' | head -n 1)
        same=no
        if [ -n "$installed" ]; then
            remote=$(sh_ sha256sum "$installed" | cut -d' ' -f1)
            local_sum=$(shasum -a 256 "$ARG" 2>/dev/null | cut -d' ' -f1 || sha256sum "$ARG" | cut -d' ' -f1)
            [ "$remote" = "$local_sum" ] && same=yes
        fi
        if [ "$same" = yes ]; then
            echo "Maya: installed APK is identical to $ARG"
        else
            echo "Maya: installing $ARG"
            a install -r -g "$ARG" | tail -n 1
            sleep 5 # let the accessibility service rebind after the update
        fi
    fi
    if ! sh_ settings get secure enabled_accessibility_services | grep -q "app.maya.agent/"; then
        echo "Maya's accessibility service is not enabled; falling back to --direct"
        mode=direct
    elif [ "$(key_count)" -lt 1 ]; then
        echo "Maya has no Sarvam key; falling back to --direct"
        mode=direct
    fi
fi

# 4. Clean start: no records, WhatsApp stub not running, screen on, home screen.
a shell content delete --uri content://com.whatsapp.stub.events/events >/dev/null
a shell am force-stop com.whatsapp
a shell input keyevent KEYCODE_WAKEUP
a shell input keyevent KEYCODE_HOME
since=$(sh_ "date +'%m-%d %H:%M:%S.000'")

# 5. Act.
if [ "$mode" = maya ]; then
    echo "Maya: \"$GOAL\" (confirm yes, dryrun false)"
    a shell am broadcast -a app.maya.agent.DEBUG_RUN -p app.maya.agent \
        --es goal "\"$GOAL\"" --es confirm yes --ez dryrun false >/dev/null
else
    echo "direct: opening the chat link and tapping Send"
    a shell am start -a android.intent.action.VIEW -p com.whatsapp \
        -d "\"https://api.whatsapp.com/send?phone=$expect_phone&text=naan%20late-aa%20varen\"" >/dev/null
    sleep 2
    a shell uiautomator dump /sdcard/stub-smoke.xml >/dev/null 2>&1
    bounds=$(sh_ cat /sdcard/stub-smoke.xml | tr '>' '\n' | grep 'resource-id="com.whatsapp:id/send"' |
        sed -E -n 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' | head -n 1)
    set -- $bounds
    [ $# -eq 4 ] || { echo "FAIL: Send button not on screen" >&2; exit 1; }
    a shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
fi

# 6. Wait for the stub's "sent" record (planner + spoken confirmation take a few seconds).
sent=""
i=0
while [ $i -lt 60 ]; do
    sent=$(sh "$(dirname "$0")/events.sh" "$SERIAL" whatsapp sent | tail -n 1)
    [ -n "$sent" ] && break
    sleep 1
    i=$((i + 1))
done
# Let Maya finish its own check (the entry emptied) and report, before tearing down.
i=0
while [ -n "$sent" ] && [ "$mode" = maya ] && [ $i -lt 20 ]; do
    a logcat -d -t "$since" -s Maya:V 2>/dev/null | grep -q "\[result\] status=" && break
    sleep 1
    i=$((i + 1))
done
sh "$(dirname "$0")/events.sh" "$SERIAL" whatsapp > "$OUT/whatsapp-events.jsonl"
a logcat -d -t "$since" -s Maya:V > "$OUT/maya-log.txt" 2>/dev/null || true
maya_result=$(grep -o "\[result\] status=[a-z_]*" "$OUT/maya-log.txt" | tail -n 1 || true)
maya_send=$(grep -o "whatsapp send tapped sent=[a-z]*" "$OUT/maya-log.txt" | tail -n 1 || true)
a shell input keyevent KEYCODE_HOME
a shell am force-stop com.whatsapp

# 7. Check what the stub received.
phone=$(printf '%s' "$sent" | sed -n 's/.*"phone":"\([0-9]*\)".*/\1/p')
text=$(printf '%s' "$sent" | sed -n 's/.*"text":"\([^"]*\)".*/\1/p')
norm() { printf '%s' "$1" | tr '[:upper:]' '[:lower:]' | tr -s ' ' | sed 's/^ //; s/ $//'; }
{
    echo "mode: $mode"
    echo "expected: phone=$expect_phone text=\"$EXPECT_TEXT\""
    echo "recorded: ${sent:-<no sent record within 60 s>}"
    [ "$mode" = maya ] && echo "maya: ${maya_send:-<no send log>}; ${maya_result:-<no result log>}"
} | tee "$OUT/summary.txt"
if [ -z "$sent" ]; then
    echo "FAIL: no message reached the stub (see $OUT)" | tee -a "$OUT/summary.txt"
    exit 1
fi
if [ "$phone" != "$expect_phone" ]; then
    echo "FAIL: sent to $phone, expected $expect_phone" | tee -a "$OUT/summary.txt"
    exit 1
fi
if [ "$(norm "$text")" != "$(norm "$EXPECT_TEXT")" ]; then
    echo "FAIL: text \"$text\", expected \"$EXPECT_TEXT\"" | tee -a "$OUT/summary.txt"
    exit 1
fi
echo "PASS: $mode send reached the stub with the right recipient and text ($OUT)" | tee -a "$OUT/summary.txt"
