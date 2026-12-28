# Swiggy accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `in.swiggy.android`, official build.
Home runs in `.HomeIcon`.
Search and restaurant pages run in `.compose.screen.host.ComposeHostActivity`.
The cart runs in `.foodcart.ViewCartLynxActivity`, a WebView page.
No order was placed.
One test item was added to a cart and removed again.
A pre-existing cart from another restaurant was left untouched.
Saved addresses in captures are private and absent from these notes.
Restaurant names, areas, ratings, and prices are absent from these notes beyond generic patterns.

## Launch and location sheet

Launch opens a bottom sheet over the home screen when location permission is off.
The sheet header reads "Location Permission is Off".
Its description says granting permission ensures accurate address and hassle-free delivery.
`turn_on_view` "GRANT" would request the location permission.
The study did not tap it.
`select_location` titles the saved addresses section "Select Delivery Address".
`view_all_textview` "VIEW ALL" sits at its right.
Saved address rows pair an `address_annotation_textview` label with an `address_description_textview` address.
An "Enter Location Manually" row sits at the sheet bottom.
Tapping a saved address dismisses the sheet and selects it.
The study selected the saved Home address this way.

## Home screen

The header shows a delivery estimate chip and the selected address summary.
Its description reads "Selected address is <time>, To <label>: <address>, delivery in <time>".
Service tabs under the header switch Food, Instamart, Dineout, and Scenes.
Instamart was the active service at launch.
The search bar is `search_bar` inside `sticky_search_bar_layout`.
Its hint layout `search_query_hint_layout` carries rotating example terms.
Promo tiles use `sgImageItemRoot` Frames in a grid.
Category chips are CardViews in a horizontal row.
Product rows below the fold use `open_item_v4` groups.

## Food home

Switching to Food keeps the same host activity.
The search bar becomes `food_search_bar` with a rotating hint term.
Filter chips row includes states such as TOP RATED, selected during the study.
Restaurant cards use `favourite_ryl_root_layout`.
Card descriptions read "<name>, serving <cuisines>, ...".
Inside a card, `overline` and `title` show the offer line.
`list_item_fav_image` is the favourite heart tap target.
`heading`, `subtext1` rating, `subtext2` delivery time, and `description` cuisines fill the text side.

## Search page

Tapping the search bar opens a Compose-hosted search page.
`et_search_query_v2` is the query EditText.
A voice search Button is described "Search restaurant, items and more using voice".
A "Go back" Button sits at the top left.
Suggestion chips sit under the field before typing.
After typing, `et_search_query_v2` shows the query and a "Clear search text box" Button appears.
Results are full-width Buttons.
Dish results are described "<dish name>, Dish".
Restaurant results pack name, rating count, delivery time, and area into one description.
Tapping a restaurant result fills the query with its name and shows a results list.
That list header reads "Restaurants matching your search".
A "Dishes filter, not selected" tab and a "VEG" filter View sit over the results.
Result cards repeat the home card pattern.

## Restaurant page

The restaurant header card shows the name, a rating pill with ratings count, and delivery time with area.
Offer lines rotate in the card footer.
A free-delivery strip sits under the card.
`Search for dishes` has its own search field with voice input.
Filter chips include EatRight, Ratings 4.0+, and Bestseller, plus a veg toggle.
Menu sections start with a collapsible header described "Recommended category has 20 items" in the test.
Item cards are two-column `image_card` groups.
Each card shows a veg or non-veg mark, badges, a rating chip, the dish name, and a price.
Unadded items show an `add_item_button` pill labelled ADD.
A floating `menu_ctegory_fab_item` "ITEMS" button jumps around the menu.
One-time spotlight tooltips can overlay the page on first visits.
They dim the screen and point at highlighted controls.
Tapping the dimmed area dismisses them.

## Adding an item and the cart bar

Tapping ADD adds one unit of the item.
No customization sheet appeared for the tested item.
The ADD pill is replaced by a quantity stepper with minus, count, and plus.
A green cart bar appears at the bottom.
`menu_multi_cart_layout` holds `cart_fab` with the item count, cart total, and a Checkout action.
`view_all_carts` "View all carts (N)" appears under it when more than one cart exists.
An applied-offer line can sit over the cart bar.
The study added exactly one unit of one item.

## Cart page

The cart opens in a WebView activity, so dumps expose only the WebView node.
Layout details below come from screenshots.
The header has a back arrow, the selected address with a dropdown, and a menu button.
With multiple carts, selector pills appear at the top.
The selected cart pill carries a check and shows count and total.
Other cart pills show their restaurant, count, and total, unselected.
A multi-cart hint line encourages ordering all carts at once.
The restaurant section lists each item with its veg mark, name, quantity stepper, and amount.
Under the item: an Add Items button, a Cooking requests button, and a Cutlery checkbox.
Cooking requests expands a text field with a restaurant disclaimer under it.
An upsell row titled "COMPLETE YOUR MEAL" offers add-on items with plus buttons.
A payment row expands the payment choice, starting as Pay on Delivery (Cash/UPI).
The green pay button shows the cart total.
It was not tapped.
The study decremented its test item to zero from the restaurant page stepper.
The item left the cart, the cart bar disappeared, and the other cart stayed untouched.

## Without opening the app

Dynamic launcher shortcuts exist for Transactions, Send Money, Search, Instamart, and Help.
Their labels are generic feature names.
Schemes include `swiggy`, `swiggydiners`, `swiggygeneric`, `swiggyirctc`, http, https, juspay, juspayexternalapp, amzn, and moengage.
Deep links open matching destinations inside the app.
A nav tile widget provider (`SwiggyNavTileWidget`) exists in the package.
No Quick Settings tile service exists.
Checkout cannot be completed headlessly from these paths.
Any agent flow must stop at the cart and confirm before ordering, per the playbook.

## Not captured in this study

Customization sheet for items with required choices.
Quantity increase beyond one in the cart.
Cooking request submission.
Payment method change and QR payment screens.
Order placement and tracking.
Instamart product pages and its cart.
Dineout and Scenes services.
Address creation and the manual location entry flow.
Voice search behaviour.
Account and profile sections.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-home to 01c-after-address: launch location sheet, saved addresses, home after selection.
01d-home-instamart: Instamart home, search bar, promo grid, category chips.
02-food-home: Food service home, filter chips, restaurant cards.
03-search-open and 03b-search-results: search page, query, dish and restaurant suggestions.
04-restaurant: search results page with restaurant card.
05-restaurant-page to 05b-restaurant-items: restaurant header, menu categories, ADD buttons, ITEMS button.
06-after-add and 06b-after-add: spotlight tooltip, multi-cart bar.
07-cart to 07h-item-removed: cart page, cooking requests expansion, item removed from restaurant stepper.
