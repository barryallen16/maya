# Rapido accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.rapido.passenger`, launched by package name.
Its host activity is `.NewYearAlias` for home, search, and fare screens.
No ride was booked.
The study stopped on the fare screen before the book button.
Device location stayed off for the whole study.
Saved place names and addresses in captures are private and absent from these notes.

## Launch and location dialog

First launch with device location off raises a Play services location prompt.
The activity is `LocationSettingsCheckerActivity`.
Its message text starts "To continue, your device will need to use Location Accuracy".
Buttons are `button2` "No, thanks" and `button1` "Turn on".
The study tapped "No, thanks".
The app then continues with manual location entry instead of device location.

## Home screen

The pickup bar is `pickup_location_text`, a clickable View across the top.
With location off it reads "Trying to find where you are...".
A segmented top nav switches between Ride and the dynamic Metro entry (`top_nav_dynamic`).
Saved place rows sit under the nav, each a clickable View with a name line and an address line.
A discovery section titled "Rides you may like" follows.
Its cards are `discovery_widget_bike` "Bike", `discovery_widget_affordable_rides` "Affordable Rides", and `discovery_widget_more` "More".
Bottom navigation has four tabs: Ride, Parcel, Travel, and Profile.
Tab ids are `bottom_nav_ride`, `bottom_nav_parcel`, `bottom_nav_travel`, and `bottom_nav_profile`.
Only the Ride tab was opened.

## Pickup and drop screen

Tapping the pickup bar opens the trip screen, rooted in a View described "Pickup and Drop Screen".
With location off, a banner reads "Uh oh, we can't find you! Enter your pickup location for a smooth ride."
`pickup_text` is described "Enter Pickup location Input Field. Enter at least 4 characters to start searching."
`drop_text` carries the same wording for the drop field.
`multistop_add_btn` "Add stops" sits at the right of the pickup row.
A "Select on map" option sits under the fields for the pickup point.
`address_list` is the scrollable results and saved places list.
Items are `address_list_item0`, `address_list_item1`, and so on.
Each item carries an "Item N of 10" description.
A star View at each row right is described "Add to Favourite Location Button, double tap to add as favourite location".

## Autocomplete behaviour

Typing at least four characters replaces the list with matching suggestions.
Each suggestion row shows a distance text at the left, such as a kilometre value.
Place name and address lines sit beside it.
Tapping a suggestion fills that field.
The drop field description then reads "Drop Location is <place>. Double tap to change".
The pickup field description gains a sentence saying the Fare Estimate screen opens automatically after pickup entry.

## Fare estimate screen

Picking a pickup suggestion navigates straight to fare estimates.
The top half is a map with the route line drawn.
Pickup and drop label chips with edit pencils sit over the map.
A target button recentres the map at the right edge.
`fe_multistop_ingress` "Add stop" sits over the map bottom right.
A back arrow sits at the map bottom left.
Fare rows form a bottom sheet list.
Each row id follows `fe_list_item_<Category>`.
Row descriptions read "<Category> ride. Estimated fare <amount>Selected." or "...Not selected."
Categories observed: Bike Rated by Women, Scooty, Auto Lite, Auto, Cab Economy.
Auto Lite was preselected in the test.
Auto Lite carried the subtitle "Affordable Auto rides" and a passenger count in a screenshot.
The Auto row has an expand chevron for variants.
Fare amounts are dynamic estimates and are not recorded in these notes.

## Payment and booking actions

`fe_payment_method_btn` reads "Payment mode selected as Cash. Double tap to change."
Cash was already selected, so nothing was tapped there.
`fe_bargain_book_btn` reads "Bargain and Book" and carries a Promos badge in screenshots.
`fe_book_now_btn` is described "Double tap to book <selected category>".
It renders as a yellow "Book Now" button.
Neither booking button was tapped.
Back twice left the fare screen with no booking made.

## Without opening the app

Dynamic launcher shortcuts exist per saved destination.
Shortcut ids seen in system dumps include a Home shortcut and a saved-place shortcut.
Their intents are VIEW intents on `rapido://home_bike_taxi/...` deep links.
Long-pressing the app icon can therefore jump straight into a saved-destination booking flow.
Saved destination labels are private and are not recorded here.
Schemes in the package include `rapido`, `geo`, http, https, juspay, juspayexternalapp, amzn, and genericidp.
The juspay schemes belong to payment flows.
No Quick Settings tile service exists in the package.
No home-screen widget provider was found in `dumpsys appwidget`.
No public server API was checked in this study.

## Not captured in this study

Booking confirmation and ride tracking screens.
Bargain and Book flow and the Promos sheet.
Payment method change sheet.
Multistop trip editing.
Map pin selection for pickup.
Parcel, Travel, and Profile tabs.
Favourite location toggling.
Ride rating and cancellation flows.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-home: location accuracy dialog on first launch.
01b-after-location: home screen with location off, saved places, discovery cards, bottom nav.
02-trip-search: pickup and drop screen, saved places list.
03-drop-results: drop autocomplete suggestions with distances.
04-after-drop and 05-pickup-results: drop set, pickup autocomplete.
06-fares: fare estimate list, payment row, book buttons, with screenshot.
