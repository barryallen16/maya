# Namma Yatri accessibility study requirements

Study date: 2026-12-29.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump`, `dumpsys package`, and `dumpsys shortcut`.

Package studied: `in.juspay.nammayatri`.
Version: `3.3.32` (`versionCode=687`, `minSdk=24`, `targetSdk=36`), installed from Play Store (`com.android.vending`).
Launch activity alias: `com.mobility.movingtech.AppIconAlias_default`.
Other aliases present: `AppIconAlias_ny_xyne` and `AppIconAlias_ny_prod_logo`.
Main activity: `com.mobility.movingtech.MainActivity`.
No ride was booked and no payment was initiated.
Saved place names, addresses, and personal names from captures are omitted from this file.

## Live probe booleans

- `NY_INPUT_IS_EDITABLE = true` (real `EditText` with `clickable=true`, `focusable=true` on Login, Ride search, and Metro destination picker).
- `NY_DROP_HAS_ACTION_SET_TEXT = true` (standard Android `EditText`, focused automatically on the search screen; verify `ACTION_SET_TEXT` directly in Maya service test).
- `NY_FARE_ROW_IS_CLICKABLE = true` (all observed `choose_ride_card_*` buttons report `clickable=true`, `focusable=true`, and `selected=true/false`).
- `NY_FARE_ROW_HAS_VIEW_ID = true` (stable IDs: `choose_ride_card_auto`, `choose_ride_card_singapengal_auto`, `choose_ride_card_ac_cab`, `choose_ride_card_book_any`).
- `NY_PAYMENT_SHEET_IS_READABLE = true` (Metro checkout opens a readable Juspay HyperSDK `scn_paymentpagescreen` overlay inside `in.juspay.nammayatri`; no separate pre-booking payment selector appeared on `Choose a ride`).

## Comparison with Rapido

Unlike Rapido's `o0.c0`/`o0.k0` design-system bug, Namma Yatri `3.3.32` uses real clickable, focusable `Button`, `Switch`, `CheckBox`, and `EditText` widgets across every mapped screen.
Two selector traps exist: random UUID `resource-id` values on Search back/source/suggestion buttons and Metro passenger `-`/`+` buttons, plus offscreen carousel cards reporting `[0,0][0,0]` bounds.

## Launch WebView and Login screen

Launching logged out opened an in-app WebView shell with clickable `Button` nodes `webview_close` and `webview_refresh`.
Closing the shell showed the login screen with `"What's your mobile number?"`, a real `EditText`, `Button` `"Passkey"`, `Button` `"Continue"`, and `Button` `"Sign in with Face ID/fingerprint"`.
Legal links are `Terms & Conditions` and `Privacy Policy`.

## Bottom navigation (all main tabs)

Five tabs use a UUID prefix with stable suffixes, all `View` nodes with `clickable=true`, `focusable=true`, and proper `selected=true/false`:
- `id~:/-HomeTab$/`
- `id~:/-ServicesTab$/`
- `id~:/-LiveTab$/` (`desc="ongoing ride"`)
- `id~:/-TicketsTab$/`
- `id~:/-ProfileTab$/`

## Home screen (logged in)

Observed controls:
- `Button` `home_where_are_you_going` (`clickable=true`, `focusable=true`).
- `Button` `home_recent_trip_item_0` (clickable recent trip card).
- `Button` `home_favourite_item` (repeated ID for each saved favourite and the Add Favourite slot).
- `Button` `service_option_RENTAL`, `service_option_INTERCITY`, `service_option_METRO_V2`.
- `Button` `ViewAllServices`.
- `Button` `ny_user_recenter_btn` (`desc="Recenter to current location"`).
- `Button` `referral_got_referral_code`.

## Pickup and drop search screen

- Real `EditText` (`clickable=true`, `focusable=true`, `focused=true`).
- Back button, source button (`desc` starts with `"Currently selected source is "`), and autocomplete suggestion rows are clickable `Button` nodes with **random UUID resource IDs**.
- Selectors on this screen must match by widget role and description prefix instead of resource ID.
- Suggestion rows show name, address, and distance (e.g., `"3.5 km"`).
- Tip card `search-maps-link-tip` reads `"Have a Google Maps link? Paste it in the search field."`
- Map picker button: `Button` `search_floating_map` (`clickable=true`, `focusable=true`).

## Choose a ride (estimates) screen

- Header back: `ImageButton` `home_navigation_7_back` (`clickable=true`).
- Header route pill: `ViewGroup` `ride_header_pill` containing clickable `Button` `ride_header_places` (`desc="Pickup <source>, drop <dest>"`).
- Heading text: `"Choose a ride"`.
- Distance/time summary: `ViewGroup` described `"Travel Distance <x> km and Travel Time duration <y> mins"`.
- Preferences button: `Button` `choose_ride_filter_button` (`desc="Set ride Preferences"`).
- Vehicle cards (all `Button`, `clickable=true`, `focusable=true`, `selected` flag tracks active choice):
  - `choose_ride_card_auto`
  - `choose_ride_card_singapengal_auto`
  - `choose_ride_card_ac_cab`
  - `choose_ride_card_book_any` (reported `[0,0][0,0]` while off-screen)
- Primary booking CTA: `Button` `review_journey_button_cta` (`desc="Book Ride @ ₹<amount>"`, `clickable=true`).
- No separate pre-booking payment method button appears on this screen.

## Ride preferences modal

Opened by `choose_ride_filter_button`:
- Backdrop dismiss: `Button` `animated_modal_backdrop_clicked`.
- Learn more: `Button` `trip_type_selector_modal_learn_more_button`.
- Pet ride toggle: `Switch` `trip_type_selector_modal_pet_ride_switch`.
- Remember checkbox: `CheckBox` `trip_type_selector_modal_remember_prefs_checkbox`.
- Submit: `Button` `trip_type_selector_modal_update_button`.

## Metro screens (`service_option_METRO_V2`)

### Metro station selection

- Back: `Button` `metro-subway-go-back`.
- Source station: `Button` `source-card` (`desc="Selected Source Station <name>, double tap to change the source station"`).
- Swap stations: `Button` `swap-stations-button`.
- Destination station: `Button` `destination-card` (`Enter Destination Station`, or `"Selected Destination Station <name>, double tap to change the destination station"` once set).
- Proceed button once both stations are selected: `Button` `book-ticket-button` (`clickable=true`).
- Repeat booking cards are clickable `Button` nodes with UUID IDs.

### Metro destination picker

- Real `EditText` (`clickable=true`, `focusable=true`, `desc="Enter destination station name"`, `text="Search or Enter Destination Stop"`).
- Station rows: `Button` `destination-station-item-other-0` through `destination-station-item-other-7` (all `clickable=true`, `focusable=true`).

### Metro fare and passenger screen

- Back: `Button` `single-mode-flow-back-button`.
- Edit line: `Button` `metro-line-edit-options`.
- Timetable: `Button` `track-source-timetable-button-metro`.
- Notes info: `Button` `ticket-notes-info-button`.
- Passenger `-` and `+` buttons are clickable `Button` nodes with random UUID IDs (minus has `enabled=false` at 1 ticket), flanking text `"<n> tickets selected for passenger"`.
- Pay button: `Button` `journey-info-pay-button` (`desc="Double tap to book for fare <n> rupees"`, `clickable=true`).
- Skip-payment button: `Button` `skip_and_start_journey` (`desc="Skip payment and start journey "`).
- Skip info button: `Button` `skip_and_start_info` (`desc="Show journey information "`).

### Metro timetable bottom sheet (`track-source-timetable-button-metro`)

- Heading: `View` `desc="Timetable"`, `text="Timetable"`.
- Close button: `Button` `close-button` (`desc="Close timetable view "`, trailing space).
- Refresh button: `Button` `refresh-button` (`desc="Refresh timetable "`, trailing space).
- At `13:51` the sheet showed `"Out of service hours"`, `"Metro services are closed, next Metro available from 00:00"`, and `"No time table available"`.

### Metro payment checkout (`journey-info-pay-button`)

- Tapping `journey-info-pay-button` opens a Juspay HyperSDK overlay (`LinearLayout` `desc="active_screen"` -> `desc="scn_paymentpagescreen"`) inside `in.juspay.nammayatri`, unlike Rapido's blind 1-node Payments sheet.
- All nodes inside the overlay have empty `resource-id` values and store internal tag names in `content-desc`, so TalkBack reads raw tokens instead of friendly labels.
- The underlying Ticket Confirmation tree remains in the accessibility dump behind `scn_paymentpagescreen`, so automation must check for `scn_paymentpagescreen` before querying `journey-info-pay-button`.
- Back button: clickable `LinearLayout` `desc="tlb_backpress"` (not a `Button`, no human label).
- Header container `desc="msg_multi_line"` holds `TextView` `"Payment Methods"` and `"To Pay: ₹<n>"`.
- UPI section `desc="con_upiapps"` -> `desc="con_scroll_view"` lists container rows:
  - `pi_upi_pay_by_any_upi_app` (`"Pay by Any UPI app"`, `"Use any UPI app on your phone to pay"`).
  - `pi_upi_phonepe` (`"PhonePe"`).
  - `pi_upi_paytm` (`"Paytm"`).
  - `pi_upi_idbi_bank` (`"IDBI Bank"`).
- Each row puts `desc="clk_select"` on both the row container and the trailing chevron (`img_right`), so selectors must scope inside `pi_upi_<app>` instead of matching `clk_select` globally.
- Tapping a UPI row expands a clickable `RelativeLayout` `desc="btn_pay"` containing `TextView` `desc="msg_text"` (`"Pay ₹<n>"`).
- Tapping `btn_pay` hands off outside `in.juspay.nammayatri` to the external UPI app (PhonePe `Navigator_NonTransparentCheckoutActivity` in this capture).
- The handoff capture file was deleted without inspection, and passive capture stopped immediately on package exit.

## Services, Tickets, Live, and Profile tabs

- **Services tab:** `service_tab_service_METRO_V2` (`desc="Metro button"`, `"Station <d> km away"`), `service_tab_service_RENTAL`, `service_tab_service_INTERCITY`, `service_tab_service_INTERCITY_BUS`.
- **Tickets tab:** empty state button `ticket-placeholder-button` (`desc="Book a ticket now button"`).
- **Live tab:** empty state button `journey-placeholder-button` (`desc="Plan journey now button"`).
- **Profile tab:** `mock-journey-profile-name` plus menu buttons `profile-favourites-menu-item`, `profile-preferences-menu-item`, `profile-payment-management-menu-item`, `profile-my-rides-menu-item`, `profile-help-support-menu-item`, `profile-safety-menu-item`, `profile-my-rewards-menu-item`, `profile-offers-earnings-menu-item`, `profile-refer-invite-menu-item`, `profile-about-menu-item`, `profile-language-menu-item`, and `profile-logout-menu-item`.
- `profile-tab-back-button` appears only on some entries into Profile, shifting every menu row down by 141px, so callers should look up menu items by `resource-id` instead of fixed coordinates.
- `ViewAllServices` on Home opens the Services tab (`service_tab_service_METRO_V2`, `RENTAL`, `INTERCITY`, `INTERCITY_BUS`).

## Preferences screen (`profile-preferences-menu-item`)

- Back button: clickable `Button` with a random UUID `resource-id` and `desc="Go Back "` (trailing space).
- Heading: `View` `"Preferences"`.
- Five card and switch pairs, each with a clickable `Button` card and a clickable `Switch` (`enabled=true`, `checked=true/false`, `desc="Enabled"` or `"Disabled"`):
  - `preferences-business-switch-card` (`desc="BusinessRidesTitle"`) and `preferences-business-switch`.
  - `preferences-pet-switch-card` (`desc="PetFriendlyRidesTitle"`) and `preferences-pet-switch`.
  - `preferences-specialAssistance-switch-card` (`desc="SpecialAssistance"`) and `preferences-specialAssistance-switch`.
  - `preferences-shareNumber-switch-card` (`desc="ShareNumberWithDriverTitle"`) and `preferences-shareNumber-switch`.
  - `preferences-notification-preferences-switch-card` (`desc="NotificationPreferences"`) and `preferences-notification-preferences-switch`.

## Payment Management error state (`profile-payment-management-menu-item`)

- Opening `profile-payment-management-menu-item` rendered an error state even after one retry: `"Something went wrong"` and `"Unable to load payment management. Please check your connection and try again."`
- Retry button: `Button` `retry-button` (`clickable=true`, `focusable=true`, empty `desc`, child `TextView` `"Try Again"`).
- No on-screen back button is present in this error state (system back returns to Profile).
- The loaded Payment Management UI remains uncaptured.

## Minor accessibility copy bugs observed

- Double unit on ride estimates: `"5.8 km km"`.
- Hardcoded zero fare on Metro repeat-booking cards (`"at fare 0 rupees button"`) and ticket count `-`/`+` buttons (`"decrement/increment ticket count for passenger for a fare of 0 rupees"`).
- Blank line name on Metro fare card: `"Currently selected Metro line is "`.
- Missing singular grammar on Metro ticket counter: `"1 tickets selected for passenger"`.
- Trailing spaces on `"Skip payment and start journey "`, `"Show journey information "`, `"Close timetable view "`, `"Refresh timetable "`, and `"Go Back "`.
- Raw Juspay tag tokens in `content-desc` across the Metro payment overlay (`tlb_backpress`, `clk_select`, `img_left`, `img_right`, `msg_first_line_one`, `msg_second_line`, `btn_pay`, `msg_text`), with empty `resource-id` values and duplicate `clk_select` labels per row.
- Empty `content-desc` on `retry-button` in the Payment Management error screen.
- Zero bounds `[0,0][0,0]` on offscreen carousel ride cards and pre-login hidden nodes.
- Missing space in `"RideFare ₹<n>"` `content-desc` on the searching screen.
- Unlabeled close button (random UUID `resource-id`, empty `content-desc`) on the `"Trip Details"` bottom sheet.
- Empty `content-desc` on repeated `slider_clicked` and `slider_label_clicked` buttons on the Boost Search tip slider.
- Tip controls on the Boost Search sheet repeat `slider_below_area_clicked` across all 4 values (differentiated only by `content-desc`).
- `Add tip of ₹0 rupees` vs `+₹10` / `+₹20` / `+₹30` mixes sign conventions, and `looking_for_rides_vehicle_variant_*` toggles are clickable `View` nodes (state exposed via `selected=true/false`).
- Home screen seasonal falling-snowflakes animation prevents `uiautomator dump` from reaching idle state (`ERROR: could not get idle state.`); Maya's `rootInActiveWindow` bypasses `waitForIdle()`.
- Favourites screen (`profile-favourites-menu-item`) also failed `uiautomator dump` twice with `ERROR: could not get idle state.` (animated `"Swipe left on a card for actions"` hint at the bottom).
- Misleading screen announcement on driver assignment: `AccessibilityInfoModule` fires `"Ride Started Screen"` right before `"Driver assigned for you"`.
- Continuous `TYPE_WINDOW_CONTENT_CHANGED` spam during driver search (bursts from `ViewGroup` `desc="Tip slider, current value: ₹0"` plus ~100ms sheet/radar updates) stalls `uiautomator dump` for ~9.5s on `waitForIdle()`.
- Raw translation keys exposed as `content-desc` on all five Preferences cards: `BusinessRidesTitle`, `PetFriendlyRidesTitle`, `SpecialAssistance`, `ShareNumberWithDriverTitle`, and `NotificationPreferences`.
- Random UUID `resource-id` values on Search back/source/suggestions, Preferences back button, and Metro `-`/`+`/repeat cards.
- Dev artifact ID `mock-journey-profile-name` on Profile tab.
- Bottom nav tabs carry trailing spaces in `content-desc` (`"Home "`, `"Services "`, `"Tickets "`, `"Profile "`), and `"Ticket"` text differs from `"Tickets "` desc.
- Help and Support heading reads `desc="All Topics"` while visible text is `"Report an Issue"`.
- Safety carousel buttons expose literal `"undefined"` (`"Slide 1 of 4 - undefined"` through `"Slide 4 of 4 - undefined"`), repeat `safety-stage-item` across 3 rows, add a leading space on `" More safety measures"`, and expose `"›"` as focusable text.
- Refer and Invite `referral_show_qr` button exposes the wrong app name (`desc="Scan QR to download Anna"`), and `referral_share_code` has an empty `content-desc`.
- About screen links have malformed punctuation (`"Corporate site: . https://nammayatri.in/"`, `"Registered site : .https://nammayatri.in/"`), trailing space on `"Privacy Policy "`, and empty `desc` on `app-logo-pressable`.
- All five App Language buttons (`app_language_select_item_*`) and `my_rides_booking_card` / `delete-account` buttons have empty `content-desc` values.

## Profile sub-screens (captured live)

- **Favourites (`profile-favourites-menu-item`):** failed `uiautomator dump --compressed` twice (`ERROR: could not get idle state.`); visual frame shows back button, `"Favourites"` heading, `"Location"` and `"Drivers"` tabs, `"Add Work"` / `"Enter Work Location"` button, saved `"Home"` card, and `"Swipe left on a card for actions"` bottom hint (gesture-only cue).
- **My Rides (`profile-my-rides-menu-item`):** UUID back button (`desc="Go Back "`), `"My Rides"` heading, `Button` `filter-button` (`desc="Filter rides"`), `Button` `export-invoice-button` (`desc="Export Invoice"`), and repeated `Button` `my_rides_booking_card` (empty `desc`) holding status text (`"Cancelled"`) and `ViewGroup` summary (`"Your ride on <date> at <time> with <vehicle> cost <n> ₹."`).
- **Help and Support (`profile-help-support-menu-item`):** UUID back button, `"Report an Issue"` (`desc="All Topics"`), five `Button` nodes with server UUID suffixes (`issue-category-<uuid>` for Fare and Payment, Find a Lost Item, Vehicle / AC Issues, Report a Safety Issue, and App Related), and `Button` `delete-account`.
- **Safety (`profile-safety-menu-item`):** UUID back button, `"Emergency Actions"` carousel (`__CAROUSEL_ITEM_1__`, 4 `"Slide <n> of 4 - undefined"` buttons), `"Safety setup"` (`"0/3 Complete"`), three repeated `Button` `safety-stage-item` rows (`"Setup Trusted Contacts"`, `"Setup Safety Check ins"`, `"Setup Emergency Actions"`), and `Button` `more-safety-measure-safetyTips` (`desc="check How can trusted contacts help?"`).
- **My Rewards (`profile-my-rewards-menu-item`):** UUID back button, empty state text (`"You have no rewards yet"`), and `Button` `my_rewards_empty_state_book_ride_button` (`desc="Book a Ride Now"`).
- **Offers and Earnings (`profile-offers-earnings-menu-item`):** UUID back button, `View` `offers-tab-offers` and `View` `offers-tab-earnings` (`selected=true/false`), and `"No offers available right now"`.
- **Refer and Invite (`profile-refer-invite-menu-item`):** UUID back button, `Button` `referral-enter-code-button` (`desc="Enter a Code"`), referral code `TextView` (redacted), `Button` `referral_share_code` (empty `desc`), and `Button` `referral_show_qr` (`desc="Scan QR to download Anna"`).
- **About (`profile-about-menu-item`):** UUID back button, `ViewGroup` `app-logo-pressable`, `Button` `about_terms_conditions`, `Button` `about_privacy_policy`, `ViewGroup` `corporate_address_heading`, `View` `corporate_website_link`, `View` `registered_website_link`, and `ViewGroup` `about_version_toggle` (`desc="Version 3.3.32"`).
- **App Language (`profile-language-menu-item`):** UUID back button, five `Button` rows (`app_language_select_item_TAMIL`, `app_language_select_item_ENGLISH`, `app_language_select_item_KANNADA`, `app_language_select_item_TELUGU`, `app_language_select_item_HINDI`, all empty `desc`), and `Button` `app_language_confirm` (`desc="Confirm App Language"`).
- **Payment Management retry (`profile-payment-management-menu-item`):** still rendered the exact same `"Something went wrong"` / `retry-button` error state on a second attempt (`06_profile_pay_mgmt_retry.xml`).
- **Logout (`profile-logout-menu-item`):** intentionally skipped to preserve the signed-in session.

## Without opening the app

Post-login `dumpsys shortcut in.juspay.nammayatri` returned two dynamic shortcuts: `reportBugs` (`"Report Bugs"` / `"Get help and support"`, launches `MainActivity` with `shortcut_type=reportBugs`) and `giveUsAnotherTry` (`"Give us another tryy!!!"`, plain `MAIN` launch to `MainActivity`).
Neither shortcut jumps directly into booking or saved places.
`adb shell cmd package query-activities -a android.intent.action.VIEW -d "geo:13.0827,80.2707"` confirmed `in.juspay.nammayatri` resolves `geo:` intents.
Firing `adb shell am start -a android.intent.action.VIEW -d "geo:13.0827,80.2707" -p in.juspay.nammayatri` landed on `Confirm pick up location` (`confirm_footer_src`) with the previous pickup address instead of applying the passed coordinates.
Cold launching with device location disabled (`location_mode=0`, `is-location-enabled=false`) also opened `Confirm pick up location` with no `LocationSettingsCheckerActivity` dialog; location was restored to `location_mode=3` right after.
No Quick Settings tile service and no home-screen widget provider exist in `in.juspay.nammayatri`.
Other manifest schemes: `http`, `https`, `com.mobility.movingtech`, `juspay`, `genericidp`, `recaptcha`, `fbconnect`, and `fb923945098916169`.
NFC activity declared: `in.juspay.hypernfc.NfcActivity`.

## Open-source backend and flow reference (`nammayatri/nammayatri`)

The official monorepo documents the 8-phase rider booking lifecycle (`docs/backend/03-rider-app.md`, `docs/backend/06-ride-flow.md`):
1. Search (`Search.hs`, `SearchRequest` status `ACTIVE`).
2. Estimates / driver offers (`Estimate.hs`, auto-assign or manual selection).
3. Select and quote (`Select.hs`, `Quote.hs`).
4. Init (`Confirm.hs` calls Beckn `init`, `BookingStatus` `NEW`).
5. Confirm and driver assignment (`Confirm.hs`, `CONFIRMED` -> `TRIP_ASSIGNED`).
6. Ride in progress (`Ride.hs`).
7. Cancel (`Cancel.hs`).
8. Feedback / rating (`Feedback.hs`, `Rating.hs`).
FRFS public transport integrations in `ExternalBPP/` include `CMRL`, `CRIS`, and `EBIX`.
`nammayatri/nammayatri-react-native` holds the driver app (`src/ui-driver`), not the `3.3.32` rider app UI.

## Confirm pick up location screen (captured live)

- Heading: `TextView` `"Confirm pick up location"`.
- Back: `ImageButton` `home_navigation_4_back` (`desc="Go back"`, `clickable=true`).
- Recenter: `Button` `ny_user_recenter_btn` (`clickable=true`).
- Selected address card: clickable `Button` with a random UUID `resource-id` holding the full address in `content-desc`.
- Edit button: `Button` with dynamic ID prefix `confirm_pickup_location_edit_<address_slug>` (`desc="Edit"`, `clickable=true`); match with `id~:/^confirm_pickup_location_edit_/`.
- Confirm CTA: `Button` `confirm_footer_src` (`desc=" confirm pickup location"`, `clickable=true`).

## Searching for driver and Boost Search screen (captured live)

Standalone `uiautomator dump --compressed` (without `uiautomator events` running alongside) returned in 2.6s to 5.4s per dump, capturing 12 searching states before stalling with `ERROR: could not get idle state.` on transition.
- Announcements: `"Boost search opened"`, `"Searching for Driver Screen"`, then `TYPE_VIEW_SELECTED` for the vehicle category.
- Top bar: `ImageButton` `home_navigation_6_back` (`desc="Cancel search"`, `clickable=true`) and `ViewGroup` `ride_header_pill` containing `TextView` `ride_header_places_label`.
- Floating trip details button: `Button` `home_looking_for_rides_overlay` (`desc="Trip Details"`, `clickable=true`).
- Searching status headings: `"Finding nearby drivers"` followed by `"Request sent to drivers"`.
- Fare summary: `TextView` `desc="Ride fare"` / `text="Ride Fare"` and `TextView` `desc="RideFare ₹<n>"`.
- Boost Search / tip controls (appear once expanded):
  - Heading `"Offer Additional Fare"`.
  - Slider: `ViewGroup` `desc="Tip slider, current value: ₹<n>"` (emits rapid `TYPE_WINDOW_CONTENT_CHANGED` bursts on open and accept).
  - Tip buttons (repeated IDs, 4x each): `Button` `slider_below_area_clicked` (`desc="Add tip of ₹0 rupees"`, `"+₹10"`, `"+₹20"`, `"+₹30"`), `Button` `slider_clicked` (empty `desc`), and `Button` `slider_label_clicked` (empty `desc`, child `TextView` `"₹<n>"`).
  - Heading `"Add vehicles to Boost search"`.
  - Vehicle variant toggles (`View`, `clickable=true`, `focusable=true`, `selected=true/false`): `looking_for_rides_vehicle_variant_auto`, `looking_for_rides_vehicle_variant_singapengal_auto`, `looking_for_rides_vehicle_variant_ac_cab`, `looking_for_rides_vehicle_variant_sedan`, `looking_for_rides_vehicle_variant_suv`, `looking_for_rides_vehicle_variant_suv_plus`.
  - Boost CTA: `Button` `looking_for_rides_boost_click` (`desc="Boost Search @ ₹<n>"`, widening to `"Boost Search @ ₹<n>-₹<m>"` when extra vehicle variants are selected).

### Trip Details modal (`home_looking_for_rides_overlay`)

- Rendered inside `SeekBar` `desc="Bottom Sheet"` above the searching tree (which remains in the dump underneath).
- Heading: `TextView` `"Trip Details"`.
- Close button: clickable `Button` with a random UUID `resource-id` and empty `content-desc`.
- Fare summary: `TextView` `desc="Fare estimate"`, `TextView` `"Pay via cash or UPI"`, and clickable `ViewGroup` with a random UUID `resource-id` (`desc="Fare estimate ₹<n>"`).
- Pickup and drop rows: plain `TextView` address lines.

## Driver chat (partial, events only)

- Opening driver chat during an assigned ride emitted:
  - `ViewGroup` `desc="Dismiss menu"` (prior menu close).
  - `EditText` `text="Chat with driver..."`, `desc="Type your message"` inside `ViewGroup` `desc="Chat Input Section"`.
  - `ViewGroup` `desc="Send Message"`.
- Exact XML `resource-id` attributes for driver chat were not dumped to avoid storing driver PII.

## Active assigned ride screen (captured live)

- Status: `TextView` (`desc="Driver is on the way!"`, `text="Driver arriving in <n> min"`).
- OTP node: `ViewGroup` described `"OTP: <d> <d> <d> <d>"` with space-separated digits (match with whitespace stripped or `(\d\s*){4}`, not `\d{4}` alone).
- Driver card: clickable `Button` with a random UUID `resource-id` (`desc="driver name <name>, driver rating <r>, ..."`).
- Vehicle type and info: `TextView` (vehicle category) plus `ViewGroup` (variant/seat count).
- Vehicle plate: `ViewGroup` described `"vehicle number: <PLATE>"`.
- Phone sharing notice: `Button` `share_number_notice_manage` (`clickable=true`).
- Fare and payment summary: `ViewGroup` `"Fare estimate, Pay via cash or UPI"` plus `ViewGroup` (UUID ID) `"Fare estimate ₹<amount>"`.
- Trip details: `Button` `ride_confirmed_trip_details` (`desc="see trip details"`, `clickable=true`).
- Cancel CTA: `Button` `cancel-trip-button-main` (`desc="Cancel Trip"`, `clickable=true`).
- Exit and safety: `Button` `exit-button` and `Button` `ride_confirmed_safety` (both `clickable=true`).

## Cancellation reason modal (captured live)

- Every control is a clickable, focusable `Button` with a stable semantic ID (contrast with Rapido's empty blind cancel sheet):
  - Backdrop dismiss: `animated_modal_backdrop_clicked` (`desc="Close modal"`).
  - Close button: `close_modal_button` (`desc="Close modal"`).
  - Heading: `"Let us know the reason for cancellation"`.
  - Reason buttons: `cancellation_reason_WAIT_TIME_TOO_LONG`, `cancellation_reason_GOT_ANOTHER_RIDE`, `cancellation_reason_WRONG_PICKUP_LOCATION`, `cancellation_reason_DRIVER_NOT_MOVING`, `cancellation_reason_OTHER`.
  - Submit cancellation: `cancellation_reason_submit` (`clickable=true`).
  - Keep ride / go back: `cancellation_reason_go_back` (`desc="Go Back button"`, `clickable=true`).

## Not captured in this study

Exact XML `resource-id` values for Favourites (`could not get idle state.`) and driver chat (skipped to avoid storing driver PII).
Direct `ACTION_SET_TEXT` verification inside Maya's `AccessibilityService` (verify during `NY-3`).
Post-ride payment screen (Metro checkout via `journey-info-pay-button` is captured above; external UPI app and PIN screens are intentionally out of scope).
Loaded `profile-payment-management-menu-item` screen (only the `"Something went wrong"` / `retry-button` error state rendered on both attempts).
`profile-logout-menu-item` (intentionally skipped to preserve the signed-in session).

## Capture index

Raw captures are local only and gitignored under `a11y-study/nammayatri/captures/`:
- `01-home.xml`: Choose a ride (estimates) screen.
- `02-prefs.xml`: Ride preferences modal.
- `03-search.xml`: Pickup/drop search screen.
- `04-main-home.xml`: Logged-in Home screen with bottom nav.
- `05-metro.xml`: Metro station selection.
- `06-metro-picker.xml`: Metro destination picker.
- `07-metro-fare.xml`: Metro fare and passenger screen.
- `08-services.xml`: Services tab.
- `09-tickets.xml`: Tickets tab.
- `10-live.xml`: Live tab.
- `11-profile.xml`: Profile tab.
- `12-all-services.xml`: Services tab opened via `ViewAllServices`.
- `13-preferences.xml`: Preferences screen (`profile-preferences-menu-item`).
- `14-pay-mgmt.xml`: Payment Management error state (`retry-button`).
- `live/cap_4_133600.xml` and `live/cap_6_133611.xml`: Confirm pick up location screen.
- `live2/cap_1_133842.xml`: Metro station selection with `book-ticket-button` enabled.
- `live2/cap_6_133923.xml`: Active assigned ride screen (ETA, OTP, driver, plate, cancel).
- `live2/cap_7_133934.xml`: Cancellation reason modal.
- `metro_checkout/cap_8_135124.xml` and `metro_checkout/cap_9_135134.xml`: Metro timetable bottom sheet.
- `metro_checkout/cap_11_135152.xml`: Juspay HyperSDK Metro `Payment Methods` overlay (collapsed).
- `metro_checkout/cap_12_135156.xml`: Juspay HyperSDK Metro `Payment Methods` overlay with `pi_upi_phonepe` expanded (`btn_pay`).
- `searching/events.txt` and `searching/shot_084`..`shot_100`: `Searching for Driver Screen` events and frames plus chat/cancel events (118 non-searching frames deleted).
- `searching_xml/dump_02_140155_070.xml`: Searching screen (`"Finding nearby drivers"`).
- `searching_xml/dump_03_140202_284.xml`: `"Request sent to drivers"` with `"Trip Details"` modal open.
- `searching_xml/dump_05_140210_514.xml`..`dump_13_140256_135.xml`: Boost Search sheet (`slider_*`, `looking_for_rides_vehicle_variant_*`, `looking_for_rides_boost_click`).
- `gaps/01_geo_launch.xml`: `geo:13.0827,80.2707` launch landing (`Confirm pick up location`).
- `gaps/02_gps_off_dialog.xml`: cold launch with device location disabled (`Confirm pick up location`).
- `gaps/05_profile_my_rides.xml`: My Rides screen.
- `gaps/06_profile_pay_mgmt_retry.xml`: Payment Management retry (same error state).
- `gaps/07_profile_help_support.xml`: Help and Support screen.
- `gaps/08_profile_safety.xml`: Safety screen.
- `gaps/09_profile_my_rewards.xml`: My Rewards empty state.
- `gaps/10_profile_offers_earnings.xml`: Offers and Earnings screen.
- `gaps/11_profile_refer_invite.xml`: Refer and Invite screen.
- `gaps/12_profile_about.xml`: About screen.
- `gaps/13_profile_language.xml`: App Language picker.
