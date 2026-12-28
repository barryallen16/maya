# Stub apps for Maya's end-to-end tests

Test doubles for the apps Maya drives. Each one has the real app's package name, launcher and
the intent filters Maya uses, and a minimal UI with the view ids and labels Maya reads. Each one
records every intent and user action, so a test can check what Maya did without a real account
and without messaging anyone. Install them on emulators only.

| Module | Package | Handles | Records (besides `intent`) |
|---|---|---|---|
| `whatsapp` | `com.whatsapp` | `https://api.whatsapp.com/send?phone=&text=`, `https://wa.me/<phone>?text=`, `whatsapp://send` | `chat_opened`, `sent`, `call`, `call_ended`, `contact_info`, `chat_picker`, `invalid_link`, `open_chat` |
| `youtube` | `com.google.android.youtube` | `ACTION_SEARCH` + `query`, `youtube.com/results?search_query=`, `/@handle`, `/watch?v=`, `youtu.be`, `vnd.youtube:` | `results`, `search`, `play`, `playback`, `pause`, `resume`, `channel`, `subscribe` |
| `swiggy` | `in.swiggy.android` | `https://www.swiggy.com/search?query=`, `swiggy://` | `search`, `open_restaurant`, `add_to_cart`, `view_cart`, `place_order` |
| `spotify` | `com.spotify.music` | `https://open.spotify.com/search/<q>`, other `open.spotify.com` pages, `spotify:` | `search`, `play`, `playback`, `pause`, `resume` |
| `maps` | `com.google.android.apps.maps` | `google.navigation:q=`, `geo:`, `maps.google.com`, `google.com/maps` | `navigate`, `search`, `place_selected` |
| `instagram` | `com.instagram.android` | launcher, `instagram.com/<handle>/`, `instagram://user` | `open`, `profile`, `follow` |
| `rapido` | `com.rapido.passenger` | launcher (Maya opens it by package) | `open`, `search`, `drop_selected`, `pickup_selected`, `options_shown`, `vehicle_selected`, `payment_opened`, `payment_selected`, `offer_applied`, `book`, `captain_assigned`, `no_captains`, `cancel`; see [Rapido and Chennai One](#rapido-and-chennai-one) |
| `chennaione` | `in.mobility.cumta` | launcher | `open`, `tile`, `from_selected`, `to_selected`, `ticket_type`, `passengers`, `fare_shown`, `journey_search`, `route_selected`, `proceed_to_pay`, `payment_sheet_shown`, `upi_app_selected`, `ticket_issued`; see below |

`core` holds the shared code: the event log and its content provider, the link parsers, the
deterministic fake catalogs, UI helpers and a media playback service.

## Build and install

```
scripts/build.sh                          # offline, JDK 17; unit tests, then build/apks/<module>.apk
scripts/install.sh emulator-5554          # every stub (adb install -r -g -t); emulators only
scripts/install.sh emulator-5554 whatsapp spotify
```

`install.sh` refuses non-emulators and skips a package that is a system app on the image
(YouTube and Maps on Google APIs images); see Limits.

`scripts/selftest.sh emulator-5554 [stub…]` checks installed stubs without Maya. It sends each
one the intent Maya sends, taps where Maya's agent would, and checks the records and, for the
players, the media session state. To check a stub built with `-PstubIdSuffix=.check`, run
`SUFFIX=.check scripts/selftest.sh emulator-5554 youtube`.

## Reading the records

Every record is one JSON object: `seq`, `time` (epoch ms), `iso` (UTC), `pkg`, `type`, then the
fields of that type. An `intent` record has `activity`, `delivery` (`create` or `new_intent`),
`action`, `data`, `mime`, `categories`, `extras`, `flags` and `referrer` (for example
`android-app://app.maya.agent`).

```
adb shell content query  --uri content://com.whatsapp.stub.events/events
adb shell content query  --uri content://com.whatsapp.stub.events/events --where type=sent
adb shell content query  --uri content://com.whatsapp.stub.events/events --where "'seq>3'"
adb shell content delete --uri content://com.whatsapp.stub.events/events     # clear
adb shell run-as com.whatsapp cat files/stub-events.jsonl                    # same data, raw
scripts/events.sh emulator-5554 whatsapp [type|--clear]                      # JSON lines only
```

Each row has `seq`, `type` and `json` (the whole record). The authority is
`<package>.stub.events` for every stub. The provider requires `android.permission.DUMP`, which
only the shell and the system hold, so other apps cannot read or clear the records.
`content insert --uri ... --bind type:s:marker --bind note:s:scenario-3` adds a marker record.

Between scenarios, clear the records and `adb shell am force-stop <package>`.

## Rapido and Chennai One

These two stand in for apps Maya books with, so they copy the real apps' wording, order and
accessibility structure as far as public material shows it (Play Store and App Store listings,
help pages, news walkthroughs). Rows are clickable containers whose texts are separate child
TextViews, not one merged label; some icon buttons have no label; long lists are virtualised and
report themselves as RecyclerView, so lower rows exist only after a scroll; ride options and routes
show a loading state first. Payment never completes from the UI.

**Rapido.** Login wall (on by default) → home (pickup row, "Where are you going?", recents, Explore
tiles, FREERIDE banner) → search (`#pickup_text`, `#drop_text`, suggestions from three characters)
→ ride options (Bike, Bike Lite, Auto, Cab Economy, Cab Premium; "2 min away • Drop 6:27 pm"; Bike
shows a struck-through fare; "Cash ›" and "Offers ›"; `#fe_book_now_btn` described "Double tap to
book", text "Book Bike" or "Book Cab") → "Looking for captains…" → captain, PIN, "Cancel Ride" with a
reason. Fares, drop times and the PIN are fixed for a given pickup and drop (drop times count from a
fixed 6:15 pm), so Maya's prompts repeat exactly and recorded cassettes replay.

**Chennai One.** Login wall (on by default) → home ("Plan your journey / Where are you going?",
Favorites, Bus / Train / Metro / Auto/Cab, ₹1 offer, Home · Services · Live · Tickets · Profile).
Metro: From and To from the 41 CMRL stations (Blue and Green Line), Single or Return Journey, 1 to 6
passengers, CMRL slab fares (₹10 to ₹50) → "Proceed to Pay". Journey planner: places → Route Options
("4.6km Trip", EARLIEST / AFFORDABLE / HYBRID, "Starting in 5 mins", leg chips) → "Proceed to Pay".
Both open "Pay ₹N" with CUMTA UPI, Google Pay, PhonePe, Paytm and Other UPI apps. Bus, Train and
Auto/Cab say booking is not available.

**Switches.** A test sets them with the app's config receiver, which requires DUMP (shell only) and
acts only on an emulator. They persist across `am force-stop` until `--reset`. The reply is
`result=1` with the switches that differ from defaults, or `result=2` with the reason.

```
scripts/config.sh emulator-5554 rapido --reset login_wall=off promo=on surge=on
scripts/config.sh emulator-5554 chennaione --reset login_wall=off
scripts/config.sh emulator-5554 chennaione mark_paid        # the pending "Pay ₹N" becomes a QR ticket
adb shell am broadcast -a com.rapido.passenger.stub.CONFIG -p com.rapido.passenger --include-stopped-packages --es promo on
```

| Stub | Switch | Values (default first) | Effect |
|---|---|---|---|
| both | `login_wall` | `on`, `off` | mobile number and OTP screens; the OTP is always rejected |
| rapido | `promo`, `promo_delay` | `off`, `on`, `sticky`; ms (0) | FREERIDE popup with Close (`#dismissButton`); `sticky` ignores accessibility clicks on Close |
| rapido | `location_dialog`, `rating` | `off`, `on` | "Location Accuracy" with "Turn on"; last ride's rating sheet with "Skip" |
| rapido | `surge`, `no_captains`, `no_cab_cash` | `off`, `on` | fares ×1.5 and a banner; "No captains available"; no Cash for Cab rows |
| rapido | `pickup_unknown` | `off`, `on` | pickup stays "Fetching location…" until set |
| rapido | `similar_places` | `off`, `on` | look-alike places listed first ("Koyambedu Market" before "Koyambedu CMBT Metro") |
| rapido | `autocomplete_delay`, `loading_ms` | ms (0); ms (1200) | slow suggestions; fares loading time |
| rapido | `entry`, `payment`, `confirm_pickup` | `default`, `alt`; `upi`, `cash`, `wallet`; `off`, `on` | "Where do you want to go?"; starting payment; a "Confirm pickup" step |
| chennaione | `loading_ms`, `location_prompt` | ms (1000); `off`, `on` | route search loading time; real location permission prompt (`pm revoke` it first) |

Records carry what the agent chose: `book` has `vehicle`, `fare`, `strike_fare`, `payment`,
`pickup`, `drop`, `coupon`, `eta`, `surge`; `options_shown` has `options` and `fares` (match
`fares.Auto`); `proceed_to_pay` has `amount`, `from`, `to`, `ticket_type`, `passengers`. Login records keep
only the last two digits of a number. Each config broadcast is recorded as `config`.

## Smoke test

```
scripts/smoke-test.sh emulator-5554 [path/to/maya/app-debug.apk]   # Maya sends for real
scripts/smoke-test.sh emulator-5554 --direct                       # stub only
```

The test sends Maya the command "Vikram-kku message pannu naan late-aa varen" with confirm=yes and
dryrun=false, then checks that the WhatsApp stub recorded `sent` with Vikram's number and the
text. Maya needs its accessibility service and Sarvam key (the E2E bootstrap sets both), and the
run makes a few real Sarvam requests. Without them the test falls back to `--direct`.

## Adding a stub

1. Copy `instagram/` (the smallest), and set `namespace` and `applicationId` to the real
   package. The namespace must match so that view ids read `<package>:id/<name>`.
2. Add `include(":<module>")` to `settings.gradle.kts`, the module to `MODULES` in
   `scripts/build.sh` and `STUBS` in `scripts/common.sh`, and to the default lists in
   `scripts/install.sh` and `scripts/selftest.sh`.
3. In the manifest, declare a `MAIN`/`LAUNCHER` entry; Maya's `<queries>` only sees packages
   that have one. Then add the intent filters Maya sends. Use an `activity-alias` to reuse the
   real app's component name.
4. Extend `StubActivity`, which records every intent. Call `record(type, ...)` for actions.
   Put the ids Maya reads in `res/values/ids.xml`, and give icon buttons a content description
   and no text.
5. Put link parsing and fake content in `core` (`Links.kt`, `Catalog.kt`) with unit tests.

## Limits

- **Signatures.** The stubs are signed with the debug key, so a real app with the same package
  must be absent. Uninstall it, or for system apps use an image without Google apps (the
  `default` system image) or remove them once from a `-writable-system` AVD. On the current
  Google APIs AVDs, YouTube and Maps are system apps, so their stubs cannot be installed there.
  `-PstubIdSuffix=.check` builds them under another package for UI checks only.
- **Fidelity.** The view ids and labels Maya depends on match the real apps: WhatsApp `entry`,
  `send` (shown only while there is text), `conversation_contact*`, "Voice call"; YouTube
  `search_query`, `linearLayout`/`text` and the result descriptions; Rapido `drop_text`,
  `pickup_text`, `dismissButton`, `fe_book_now_btn` and "Double tap to book". Layout, styling, other
  ids, dialogs and network states are simplified. Content is generated from the query, so the same
  query always gives the same results. Rapido's Location Accuracy dialog belongs to Google Play
  services on a phone; the stub shows it in its own window, so its package is the stub's.
- Playback is silence from a real `MediaSession` and `AudioTrack`. It never requests audio
  focus.
- Records contain the test texts in plain form; they stay on the emulator.
