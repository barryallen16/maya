# Google Maps accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.google.android.apps.maps`, the official build (activity `com.google.android.maps.MapsActivity`).
An ungoogled fork is also installed on this device but was not studied.
Device Location was off for most of the study, matching the state left by the WhatsApp study, and was turned on only for the route and navigation section.
Location was turned back off at the end.
With Location off, the map opens at the last known area and the my-location button explains itself (see below).

## Explore home

The map surface is one full-screen clickable View with no id.
Place labels drawn on the map are not accessibility nodes, so places are reachable only through search or pins from results.
The top search pill holds `search_omnibox_text_box` "Search here", a "Voice search" mic button, `Open Ask Maps` button labelled "Ask", and `selected_account_disc` avatar described "Account and settings.".
The avatar description expands to "Signed in as NAME EMAIL Account and settings." variants depending on state.
Under the pill, category chips are desc-only Buttons, observed: Restaurants, Hotels, Shopping, Hospitals & clinics.
Right side buttons, top to bottom: Layers (inner View described "Layers"), my-location, and a teal Directions button (inner View described "Directions").
The my-location button description changes with state.
With Location services disabled it reads "Location services disabled. Enable location services to re-centre map to your location."
With a fix it reads "Enter compass mode".
A `compass_container` appears across the top when the map is rotated.
A bottom sheet peeks at the bottom with at least a "Local vibe" heading and a weather and air quality chip.
Bottom tabs are FrameLayouts: `explore_tab_strip_button` "Explore" (selected), `saved_tab_strip_button` "You", `contribute_tab_strip_button` "Contribute".
The sheet, tabs, and search pill overlay the map and take touches first.

## Layers sheet

The Layers button opens a bottom sheet.
A "Close menu" FrameLayout X sits at the sheet top right.
Map type choices are CheckBoxes described "Default", "Satellite", "Terrain".
Overlay choices are CheckBoxes: Public transport, Traffic, Bicycling, Raised buildings, Street View, Wildfires, Air Quality.
CheckBoxes carry only descriptions, no text nodes, so state must be read from checked state, not labels.

## Search

Tapping the omnibox enters search mode.
The toolbar becomes `search_omnibox_menu_button` "Navigate up", `search_omnibox_edit_text`, "Voice search", and "Open Ask Maps" (the avatar is replaced by Ask in search mode).
History suggestions are full-width rows.
Each history row has a trailing "Delete from history" FrameLayout X.
An info button describes the suggestion source: "Suggestions are based on your search history on this device. For improved suggestions, turn on personalised recommendations. Learn more".
While typing, prediction rows keep the same shape.
Each prediction row's trailing button is described "Activate to enter suggestion NAME into search bar", which fills the box without submitting.
Tapping the row itself submits that suggestion.
One row goes narrower and lacks the activate button, apparently a direct result row.

## Single-result place card

When one result dominates, search opens the place card directly.
The selected pin on the map is a FrameLayout described "View selected place.".
A "See similar places" chip button floats under the search pill.
The search box shows the full address as its text, with `search_omnibox_text_clear` (empty description) to clear.
The bottom sheet is `business_place_card`.
Header buttons: "Save" CompoundButton (bookmark), `card_stack_header_share_button` "Share", `terra_navigation_header_close_button` "Close".
Title block: place name TextView, local-language name when present, rating text like "4.2 stars (107,205)", category text, and attribute icons.
Action row: Button "Directions to NAME, ROAD", one unlabeled CompoundButton (the Ask button, icon only in dumps, labelled "Ask" visually), CompoundButton "Call NAME, ROAD", CompoundButton "Directory".
Below sits an AI summary card starting "Know before you go:" with a "+2" expand control.
A Photo and Video media strip follows.
Closing the card returns to the plain Explore home with the search box reset to "Search here".

## Multi-result and disambiguation

Queries with several candidates open a "Choose destination" sheet over pins on the map.
Rows are name-only LinearLayouts with a trailing Directions icon button described "Directions to NAME".
The first row renders grey while the rest render teal in screenshots.
Tapping a row's Directions button goes straight to routes for that candidate.
The results list from a text search uses the same rows with address lines.

## Directions planner

The teal Directions button or a place card Directions button opens the planner.
Fields: a start LinearLayout and a destination LinearLayout, each with a placeholder or value text.
With Location off, start shows "Choose start location".
With Location on, start auto-fills "Your location".
A "Swap start and destination" FrameLayout sits at the right of the fields.
Mode tabs under the fields carry icon and label pairs: Drive, Two-wheeler, Public transport, Walk.
Tapping the start field opens the start picker.
Its omnibox hint is "Choose start location".
The first suggestion row is "Your location".
Mode quick chips under the tabs are Home and Work, each showing "Set location" until set, plus a "More" chip.
Recent places form a "Recent" section with name, address, and hours lines like "Open · Closes 23:00".
Tapping the destination field opens its picker with a "Choose on map" first row for dropping a pin.
Spoken field values are plain texts, so a planner agent must read both field texts to know the current pair.

## Routes screen

Choosing a start and destination computes routes and shows the planner fields at the top with an "Overflow menu" ImageButton and the swap button.
Mode remains a tab row, now under the route sheet header.
Each mode tab shows its best duration as text, for example Drive "34 min" selected, Two-wheeler "30 min", Public transport "49 min", Walk "2 hr 53".
Alternative routes draw on the map with duration bubbles.
The sheet header row for the selected mode is a LinearLayout described with the mode name.
Header buttons: `directions_header_preference_action_button` "Options", `directions_header_share_action_button` "Share", and Close.
The selected route summary (`trip_details_summary_header`) shows duration and distance like "34 min (13 km)", a reason line like "Fastest route now due to traffic conditions", and badges like "Saves petrol" (`precedence_aware_notice_list_item_text`).
Bottom actions: "Start" (begins navigation), "Ask Maps", "Add stops", and "Share" partially offscreen.
A fuel promo card ("Save fuel with route suggestions based on your car's engine type") carries "Choose engine type" and "Learn more" buttons and its own Close.

## Route options

Options opens a settings-like list with a Close nav button.
Toggle rows describe label and state together: "Avoid tolls, OFF", "Avoid highways, OFF", "Avoid ferries, OFF".
"Prefer fuel-efficient routes, Maps will suggest fuel-efficient routes by default when arrival times are similar, ON" carries its explanation inside the description.
"See toll pass prices, Estimates based on standard local pass for each toll road, when available, ON" does the same.
Plain rows: "Your vehicles" and "Driving avatar. Default".
No toggle was flipped during the study.

## Turn-by-turn navigation

Tapping Start begins guidance immediately, with no confirm step.
The instruction banner is `step_instruction_container` described like "30 meters, Turn right onto 2nd Main Road".
A "Then" chip previews the following maneuver visually.
The compass button is `base_compass_button` described "Map bearing 0 degrees."
Right side buttons: `nav_search_fab_button` "Search along route", a View described "Audio level selector: muted", and `nav_overview_fab` "Route preview".
A "Report" pill (`Add a report`) sits above the bottom bar for traffic reports.
Alternative-route bubbles appear on the map, for example "6 min slower, More traffic".
A speedometer circle at the bottom left shows "-- km/h" while stationary.
The bottom bar is a RelativeLayout described "Activate to open step list", with "Close navigation" X at its left.
The bar centre shows remaining time, distance, and ETA like "33 min, 13 km • 14:31", with a fuel leaf icon when the route is fuel-efficient.
Closing navigation exits straight back to the previous sheet with no confirmation dialog.
The step list itself was not opened.

## Voice search

The mic button opens a full-screen voice search.
The prompt text reads "Say where you want to go".
Example chips sit at the bottom: Restaurants, Hotels, Shopping.
The whole bottom strip is a "Voice search" FrameLayout (the mic area).
No permission prompt appeared because Maps already holds the microphone permission on this device.
Back exits the listening screen.

## Ask Maps

"Open Ask Maps" opens a chat page inside Maps.
Header: title "Ask Maps", "History" clock button, "Clear" button (new chat icon), and Close X.
The greeting shows the signed-in first name and "How can I help you?".
Suggestion prompt cards sit in a horizontal row, for example "What can Ask Maps help me with today?" and "How's the traffic on my commute?".
The input is an unnamed EditText with hint "Ask a question", a plus button at the left, and a mic button at the right.
The keyboard opens automatically because the input takes focus.
No question was submitted during the study.

## You tab

The You tab replaces the map sheet with saved content.
A "Notifications" bell button sits at the top right of the omnibox row.
Cards for Home ("Set home") and Work ("Set work") sit side by side.
A "Your recent places" section carries the subtitle "From your Maps history and saves".
Filter controls under it: "Search by name or note" button, Spinners "Saved", "Area", "Category", and a "Maps history" button.
A "New list" button starts a list.
"Your saves" lists appear as rows with an "Edit list" button at the left and an "Options for NAME" ImageButton at the right.
Built-in lists observed: Favourites, Want to go, Starred places, each with a "Private · N places" subtitle.
A labelled-places row has a "Settings for labelled places" button.
"See more for Your Lists" expands the section.

## Contribute tab

The Contribute tab is a full sheet over the map.
The profile card shows avatar, name, "Local Guide Level 1", a chevron, a level ProgressBar, and a "N points away from Level 2" line.
Quick actions are four icon circles with labels beneath: Add place, Update place, Add review, Add photo.
In dumps these are unnamed Views, so labels come from screenshots.
A badge quest card lists tasks with progress like "Add 2 photos 0/2", "Add 2 reviews 1/2", "Answer 2 questions 0/2", each row tappable.
Below sits a Timeline promo ("Get better suggestions" based on places visited with Timeline on).
None of the contribute actions were exercised.

## Account sheet and Settings

The avatar (`selected_account_disc`) opens a full-screen account panel.
Its close button is `og_bento_toolbar_close_button` "Close".
The header shows the avatar button `og_compact_header_avatar` "Edit my info", the account name and email, and a switch-account chevron.
A "Manage your Google Account" button follows.
Cards are Buttons with `og_bento_card_title` titles: Recommended actions, Turn on Incognito mode, Your profile, Your Timeline, Location sharing, Offline maps, Add your business, Your data in Maps, Personalisation, Settings, Help and feedback.
Settings opens as its own page with a Close X (`terra_navigation_header_close_button`) instead of a back arrow.
Rows are title plus subtitle pairs: App & display ("Theme, map controls, accessibility"), Navigation ("Driving, walking, public transport"), Your vehicles ("Engine type, connected vehicles"), Location & privacy ("Timeline, Maps history, profile"), Offline maps ("Download options, updates"), Notifications ("Reminders, recommendations"), About & terms.
No settings sub-screen was opened.

## Notifications panel

The You tab bell opens a notifications panel titled "Notifications".
With nothing pending it shows the empty state "You're all caught up" and "No notifications at this time".
Two small icon buttons sit at the panel header right, unnamed in dumps.

## Requirements distilled

G1. The map surface itself exposes almost nothing. All interaction flows through search, sheets, and buttons.
G2. Side buttons (Layers, my-location, Directions) are unnamed containers with described inner views. Identify them by the inner description.
G3. The my-location button description encodes location state. Disabled services and compass mode read completely differently.
G4. Search predictions split into submit-on-row-tap and activate-to-fill trailing buttons. Both patterns must be handled.
G5. Place card actions are CompoundButtons. The Ask button has no description in dumps and needs its position between Directions and Call.
G6. Directions planner fields are plain LinearLayouts. Current start and destination must be read from their texts.
G7. With Location off, start stays a placeholder. Route planning needs the picker, and my-location stays disabled.
G8. Route mode tabs show predicted durations per mode before any selection. The selected mode announces in the sheet header.
G9. Route option toggles carry state and explanation inside one description. No separate state node exists.
G10. Navigation instructions pack distance and maneuver into one container description. The bottom bar opens the step list.
G11. Exiting navigation has no confirmation step.
G12. Voice search prompt asks where you want to go, and example chips double as voice commands.
G13. Ask Maps is a separate chat surface inside Maps with its own history and clear actions.
G14. You and Contribute tabs reuse the omnibox. Tab identity comes from the selected tab strip button.
G15. Contribute quick actions are unnamed in dumps. Their labels exist only as visible text under icons.
G16. The account panel is a bento card list. Settings inside it uses a Close X page, not a back arrow.

## Not captured

Place card scrolled sections: reviews list, photos viewer, opening hours detail, attributes.
Save button flow and list picker.
Call and Directory actions (not tapped, they leave the app).
Share sheet from the place card and from routes.
Start navigation alternatives: Add stops editing, route Options toggles flipping, engine type chooser.
Step list contents from the navigation bottom bar.
Search along route and Report flows from navigation.
Ask Maps conversations beyond the entry screen.
Voice search by actually speaking.
Incognito mode, Timeline, and Location sharing pages.
Offline maps download flow.
Any Settings sub-screen.
Compass mode behaviour after tapping my-location with a fix.

## Capture index

All captures are local files under `maps/captures/`.
They are gitignored and are not part of the repo.

01-map: Explore home, search pill, chips, side buttons, Local vibe peek.
02-layers: layers sheet with map types and overlays.
03-search: search mode with history rows and info button.
03-search-typed: predictions with enter-suggestion buttons.
04-place: place card with Save, Share, Close, Directions, Ask, Call, Directory.
05-directions: planner with placeholder start, mode tabs, Home and Work chips.
06-gps-page and 06-gps-on: turning device Location on in Settings.
06-back-maps and 06-start-pick: planner retained, start picker with Your location row.
06-routes and 06-results: choose destination disambiguation over pins.
07-routes: computed routes, mode durations, fuel promo, Start actions.
08-route-options: route options toggles and vehicle rows.
08-after-routes and 09-explore: back at place card, then closed to Explore home.
10-you: You tab cards, filters, saved lists.
11-contribute: Local Guide profile, quick actions, badge quests.
12-account and 12-account2: account bento panel, scrolled to Settings.
13-settings and 13-settings2: Settings rows with subtitles.
14-voice: voice search listening screen.
15-ask: Ask Maps entry with greeting, suggestion cards, input.
16-notifications: notifications panel empty state.
17-planner, 17-dest-pick, 17-routes2, 17-routes3: second route build with GPS on, disambiguation, Start button.
18-nav: turn-by-turn navigation UI.
18-nav-exit: back at choose destination after closing navigation.
19-gps-off: Location turned back off, switch verified Off.
