#!/bin/sh
# On-device self-test of installed stubs, without Maya: fires the intent Maya sends to each one,
# taps where Maya's agent would, and checks the records (and media state for players).
#   scripts/selftest.sh emulator-5554                       every installed stub
#   scripts/selftest.sh emulator-5554 spotify maps          some stubs
#   SUFFIX=.check scripts/selftest.sh emulator-5554 youtube   a -PstubIdSuffix=.check build
set -eu
. "$(dirname "$0")/common.sh"
SERIAL=${1:?usage: selftest.sh <serial> [stub ...]}
shift
require_emulator "$SERIAL"
[ $# -gt 0 ] || set -- whatsapp youtube swiggy spotify maps instagram
SUFFIX=${SUFFIX:-}
a() { "$ADB" -s "$SERIAL" "$@"; }
sh_() { a shell "$@" | tr -d '\r'; }
pass=0
fail=0
ok() { echo "  ok   $1"; pass=$((pass + 1)); }
bad() { echo "  FAIL $1"; fail=$((fail + 1)); }

records() { sh_ content query --uri "content://$PKG.stub.events/events" --where "type=$1" | sed -n 's/^Row: [0-9]* seq=[0-9]*, type=[^,]*, json=//p'; }
expect() { # expect <type> <substring> <label>
    i=0
    while [ $i -lt 10 ]; do
        records "$1" | grep -qF -- "$2" && { ok "$3"; return 0; }
        sleep 0.5
        i=$((i + 1))
    done
    bad "$3 (no $1 record containing $2)"
}
view() { a shell am start -W -a android.intent.action.VIEW -p "$PKG" -d "\"$1\"" >/dev/null; sleep 1.5; }
# tap_node <attribute regex>: taps the first node whose attributes match, as uiautomator sees it.
tap_node() {
    a shell uiautomator dump /sdcard/stub-selftest.xml >/dev/null 2>&1
    b=$(sh_ cat /sdcard/stub-selftest.xml | tr '>' '\n' | grep -E "$1" | head -n 1 |
        sed -E -n 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p')
    [ -n "$b" ] || { bad "no node matching $1"; return 1; }
    set -- $b
    a shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
    sleep 1.5
}
playing() { sh_ dumpsys media_session | grep -A 12 "package=$PKG" | grep -qE "state=PlaybackState \{state=(PLAYING\()?3\b"; }

for m in "$@"; do
    base=$(stub_package "$m") || { echo "unknown stub: $m" >&2; continue; }
    PKG="$base$SUFFIX"
    if ! sh_ content query --uri "content://$PKG.stub.events/events" --where type=none | grep -q "No result found"; then
        echo "$m: not installed as a stub ($PKG), skipped"
        continue
    fi
    echo "$m ($PKG)"
    a shell am force-stop "$PKG"
    a shell content delete --uri "content://$PKG.stub.events/events" >/dev/null
    case "$m" in
        whatsapp)
            view "https://api.whatsapp.com/send?phone=919000000003&text=selftest%20hello"
            expect chat_opened '"prefilled":"selftest hello"' "chat link pre-fills the entry"
            tap_node 'resource-id="[^"]*:id/send"' && expect sent '"text":"selftest hello"' "Send records sent and the text"
            tap_node 'content-desc="Voice call"' && expect call '"kind":"voice"' "Voice call records call"
            ;;
        youtube)
            a shell am start -W -a android.intent.action.SEARCH -p "$PKG" --es query "\"ilaiyaraaja songs\"" >/dev/null; sleep 1.5
            expect results '"query":"ilaiyaraaja songs"' "ACTION_SEARCH shows results"
            tap_node 'content-desc="Ilaiyaraaja Songs - Official Video - 4 minutes, 2 seconds - Go to channel' &&
                expect play '"title":"Ilaiyaraaja Songs - Official Video"' "tapping a result records play"
            sleep 1; if playing; then ok "media session PLAYING"; else bad "media session not PLAYING"; fi
            a shell input keyevent KEYCODE_MEDIA_PAUSE
            expect playback '"state":"paused","source":"media_button"' "media key pauses"
            view "https://www.youtube.com/results?search_query=lofi%20beats"
            expect results '"query":"lofi beats"' "results link"
            ;;
        spotify)
            view "https://open.spotify.com/search/anirudh%20hits"
            expect search '"query":"anirudh hits"' "search link"
            tap_node 'text="Anirudh Hits"' && expect play '"title":"Anirudh Hits"' "tapping a track records play"
            sleep 1; if playing; then ok "media session PLAYING"; else bad "media session not PLAYING"; fi
            a shell input keyevent KEYCODE_MEDIA_PAUSE
            expect playback '"state":"paused","source":"media_button"' "media key pauses"
            ;;
        swiggy)
            view "https://www.swiggy.com/search?query=chicken%20biryani"
            expect search '"query":"chicken biryani"' "search link"
            tap_node 'content-desc="Chicken Biryani Point, ' && expect open_restaurant '"name":"Chicken Biryani Point"' "tapping a restaurant"
            ;;
        maps)
            view "google.navigation:q=Chennai%20Central"
            expect navigate '"destination":"Chennai Central"' "google.navigation starts navigation"
            view "geo:0,0?q=petrol%20bunk"
            expect search '"query":"petrol bunk"' "geo search"
            ;;
        instagram)
            a shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 1.5
            expect intent '"action":"android.intent.action.MAIN"' "launcher open is recorded"
            view "https://www.instagram.com/nasa/"
            expect profile '"handle":"nasa"' "profile link"
            ;;
    esac
    a shell am force-stop "$PKG"
done
a shell input keyevent KEYCODE_HOME
echo "passed $pass, failed $fail"
[ "$fail" -eq 0 ]
