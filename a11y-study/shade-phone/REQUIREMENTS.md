# Notification shade and phone accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Shade package: SystemUI (`notification_panel` window).
Dialer package: `com.android.contacts`, activity `.DialtactsActivityAlias`.
That activity is the default handler for `android.intent.action.DIAL`.
No phone call was placed during the study.
Callers, numbers, and message texts in captures are private and absent from these notes.

## Notification shade, first pull

The shade window id is `notification_panel` with a `qs_frame` inside.
A large clock header shows day and date TextViews and a `lock_icon` "Unlock".
Carrier text shows in `oplus_keyguard_carrier_text`.
Battery percentage shows in `battery_percentage_view`.
A next-alarm chip sits under the clock in screenshots.
Notification rows are `expandableNotificationRow` Frames.
Row parts: `alternate_expand_target` at the left edge, `app_name_text`, a bullet `time_divider`, and a relative `time`.
Body texts use `title` and `big_text` TextViews.
An empty `notification_indication_text` sits above the first row.
Only one notification was present during the study, with no action buttons.

## Quick Settings, expanded

A second pull, or `cmd statusbar expand-settings`, shows the QS card `quick_settings_background`.
Tiles live in `tile_page`, a four-column grid.
Two pages exist, shown by two dots under the grid.
Each tile is a whole-tile Switch with no id.
Inside it, an `icon` ImageView sits over a `label_group` holding `tile_label`.
Some tiles add an `app_label` sub-label, such as the Mobile data state.
Active tiles fill with the accent colour in screenshots.
The Wi-Fi tile label shows the connected network name instead of the word Wi-Fi.
The SIM switch tile icon shows the active data SIM number.
Page one tiles: Wi-Fi, Mobile data, Bluetooth, Flashlight, Auto-rotate, Power saving mode, Aeroplane mode, Eye comfort, Location, Switch data SIM, Do Not Disturb, Work mode.
Page two tiles: Quick Share, Hotspot, Screen recording, Bedtime mode.
Brightness sits under the tiles: `brightness_level` icon, `brightness_slider` described "Display brightness", and SeekBar `slider`.
`brightness_auto_icon` is a CheckBox at the slider right, described by its state.
The footer row has carrier text at the left.
A profile button, an edit pencil, and a settings gear sit at the right.
The edit ImageView is described "Edit order of settings."
Tile edit mode was not opened.
Notifications peek under the QS card in the expanded state.
`cmd statusbar collapse` closes the shade.

## Tile interaction test

The Flashlight tile was tapped on and tapped off again.
Its whole-tile Switch bounds came from the dump.
The on state is captured in a screenshot with the tile accent-filled.
Shortcuts and toggles other than Flashlight were left untouched.

## Dialer screen

The dialer opens on the Calls tab.
The toolbar title is "Calls" with a large `toolbar_title` under it.
`dialer_more_menu` "More options" sits at the toolbar right.
Bottom navigation has two tabs: `menu_dialer` "Calls" and `menu_contacts` "Contacts".
Tab labels use `normalLable` TextViews with zero bounds in dumps.
The selected tab icon carries the selected flag.

## Recents list

Each call row is a `primary_action_view` RelativeLayout inside a `callog_delete` container.
`call_type_icons` describes the call direction, such as "Outgoing calls".
`phone_call_detail` holds the name or number and a `call_time` TextView.
Times show a clock time for today and relative days for older calls.
A small `volte_vowifi_call` icon marks VoLTE or Wi-Fi calls under the number.
The right-edge `secondary_action_icon` is described "Call details of <name>".
Row taps and swipe deletes were not exercised.
Names, numbers, and times from the test device are absent from these notes.

## Dialpad

A dialpad panel covers the bottom half of the Calls screen.
Digit keys are `dialpad_key_num` ImageViews showing the digit glyph.
A `dialpad_key_letter` TextView under each key shows its letters, such as ABC or WXYZ.
Digits have no text label in dumps, only the glyph image.
Deleting uses `dial_del` "Delete" at the bottom right.
Call buttons are per-SIM: `dial_sim2` "Call with SIM2" at the left.
`single_sim1_dial_btn` "Call with SIM1" sits in the centre panel.
No digit was entered and no call was placed.

## Contacts tab

A cloud backup promo banner sits at the top.
Its `recommend_text` promotes the vendor cloud, with `dismiss_text` "Dismiss" and `action_text` "Enable" actions.
Rows for "My profile" and "My groups" follow.
Contacts list alphabetically under letter section headers in `title` TextViews.
Each contact row is a clickable ViewGroup with the name as a TextView.
Contact detail pages were not opened.

## Dialer overflow menu

The Calls overflow menu items, from dumps: Edit, Scan card, Block & filter, Manage contacts, Settings.
Menu titles use `popup_list_window_item_title`.
No item was opened beyond capturing the menu.

## Without opening the app

Shade tiles toggle system state with no app involved.
The tested Flashlight tile is the proof path.
Other tiles follow the same whole-tile Switch pattern.
Notification cards in the shade can be expanded in place with `alternate_expand_target`.
No notification action buttons were present to test.
The dialer itself is reachable by intent, with `android.intent.action.DIAL` opening keypad entry.
That is how this study launched it.
System-wide headless paths for media control, torch, volume, brightness, calling, and SMS are audited in `NO_UI_PATHS.md`.
In-call UI lives in `com.android.incallui` and was not opened, since no call was placed.

## Not captured in this study

In-call screen and call actions.
Dialpad digit entry flow and number formatting.
Call details page from a recents row.
Contact detail page.
Dialer overflow destinations, including dialer Settings.
QS tile edit page and the footer profile and settings buttons.
Lock-screen shade behaviour.
Notification action buttons such as reply or complete.
QS page-dot ids and page swipe behaviour beyond the two captured pages.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-shade: first-pull shade with clock header and one notification row.
02-qs-full and 02-qs-state: expanded QS page one, tile grid, brightness slider, footer.
02b-flashlight-state: Flashlight tile on.
03-qs-page2: QS page two tiles.
04-dialer-main: Calls tab, recents rows, dialpad panel, per-SIM call buttons.
05-contacts: Contacts tab, promo banner, profile and groups rows, alphabetical list.
06-dialer-menu: dialer overflow menu items.
