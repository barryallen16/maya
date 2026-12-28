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
[ $# -gt 0 ] || set -- whatsapp youtube swiggy spotify maps instagram rapido chennaione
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
# cfg <extras...>: sets test switches through the stub's DUMP-protected config receiver.
cfg() { sh_ am broadcast -a "$PKG.stub.CONFIG" -p "$PKG" --include-stopped-packages "$@" | grep -q 'result=1' || bad "config $*"; }
type_text() { a shell input text "$1"; sleep 1.5; }
launch() { a shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 2; }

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
        rapido)
            cfg --ez reset true
            launch
            expect login_shown '"type":"login_shown"' "login wall is on by default"
            a shell am force-stop "$PKG"
            cfg --es login_wall off --es promo on
            launch
            expect open '"promo":"on"' "home opens with the switches in the record"
            tap_node 'content-desc="Close"' && expect popup_dismissed '"source":"close"' "promo Close (#dismissButton)"
            tap_node 'resource-id="[^"]*:id/where_to"'
            type_text koya
            expect search '"query":"koya"' "typing in drop_text searches"
            tap_node 'text="Koyambedu CMBT Metro"' && expect drop_selected '"name":"Koyambedu CMBT Metro"' "choosing a suggestion"
            sleep 1
            expect options_shown '"Bike":44' "fares appear after the loading state"
            tap_node 'text="Auto"' && expect vehicle_selected '"vehicle":"Auto","fare":82' "selecting Auto"
            tap_node 'resource-id="[^"]*:id/payment_method"' && expect payment_opened '"current":"UPI"' "payment sheet opens"
            tap_node 'text="Cash"' && expect payment_selected '"method":"Cash"' "choosing Cash"
            tap_node 'content-desc="Double tap to book"' && expect book '"vehicle":"Auto","fare":82' "book records the ride"
            expect captain_assigned '"name":"Murugan S"' "a captain is assigned"
            tap_node 'text="Cancel Ride"' && tap_node 'resource-id="[^"]*:id/confirm_cancel"' && expect cancel '"stage":"assigned"' "cancel after a reason"
            cfg --ez reset true
            ;;
        chennaione)
            cfg --ez reset true --es login_wall off
            launch
            expect open '"type":"open"' "home opens"
            tap_node 'text="Metro"' && expect tile '"name":"Metro"' "Metro tile"
            tap_node 'resource-id="[^"]*:id/from_station"'
            type_text koyambedu
            tap_node 'text="Koyambedu"' && expect from_selected '"name":"Koyambedu"' "From station"
            tap_node 'resource-id="[^"]*:id/to_station"'
            type_text central
            tap_node 'text="Puratchi Thalaivar Dr. M.G. Ramachandran Central"' && expect to_selected '"short":"Chennai Central"' "To station"
            tap_node 'text="Return Journey"' && expect ticket_type '"ticket_type":"Return Journey"' "Return Journey"
            tap_node 'content-desc="Add passenger"' && expect passengers '"count":2' "two passengers"
            expect fare_shown '"amount":120' "fare ₹30 x 2 (return) x 2"
            tap_node 'text="Proceed to Pay"' && expect payment_sheet_shown '"amount":120' "Pay ₹120 sheet"
            tap_node 'text="CUMTA UPI"' && expect upi_app_selected '"app":"CUMTA UPI"' "UPI app chosen, payment pending"
            cfg --ez mark_paid true
            expect ticket_issued '"amount":120' "mark_paid issues the ticket"
            expect ticket_shown '"amount":120' "QR ticket shown"
            a shell am force-stop "$PKG"
            launch
            tap_node 'resource-id="[^"]*:id/plan_journey"'
            type_text koyambedu
            tap_node 'text="Koyambedu CMBT Metro"' && expect place_selected '"name":"Koyambedu CMBT Metro"' "journey planner place"
            sleep 1
            expect journey_search '"routes":["' "Route Options after the loading state"
            tap_node 'text="EARLIEST"' && expect route_selected '"tag":"EARLIEST"' "choosing a route"
            tap_node 'text="Proceed to Pay"' && expect proceed_to_pay '"ticket_type":"Journey"' "journey Proceed to Pay"
            cfg --ez reset true
            ;;
    esac
    a shell am force-stop "$PKG"
done
a shell input keyevent KEYCODE_HOME
echo "passed $pass, failed $fail"
[ "$fail" -eq 0 ]
