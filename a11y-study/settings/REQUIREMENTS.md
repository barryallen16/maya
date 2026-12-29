# Android Settings accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.android.settings`, the OnePlus (OxygenOS) build.
Sub-pages run in `com.oplus.settings.OplusSubSettings`.
This is a read-only study.
No setting was changed during the study.
The one switch tap that opened a confirmation dialog was cancelled at once and verified unchanged.

## Dump notes for this app

The home search hint animates, so the screen rarely reports idle.
Text-based tapping by the helper tool often returned NOT FOUND on the home list even though the row was visible in dumps.
Coordinates taken from a dump worked when nothing scrolled in between.
Scrolling collapses the top app bar, which shifts every row up.
Coordinates from an expanded-header dump are therefore wrong after any scroll.
Off-screen rows still appear in dumps with zero bounds.

## Home list

The large toolbar title is `toolbar_title` "Settings".
Below it sits the search bar `app_bar_layout` spanning the width.
Inside it, `animated_hint_layout` holds `animated_search_icon` and `animated_hint` with text "Search".
A promo card sits under the search bar with `tv_title` and `tv_content` texts.
The test device promo advertised OnePlus customer service.
Category rows are full-width clickable LinearLayouts.
Each row has an `icon` ImageView with no description and a `title` TextView.
Home rows carry no summary subtitles in dumps.
A `coui_category_top_divider` separates row groups in the list.
Row order on the test device: Customer Service card, Wi-Fi, Mobile network, Bluetooth, Connection & sharing, Personalisations, Home screen & Lock screen, Display & brightness, Sound & vibration, Notification & status bar, Password & security, Privacy, Safety & emergency, Battery, Apps, Location, Special features, Digital Wellbeing & parental controls, System settings, About device, Users & accounts, Google, Tips & Support.

## Sub-page patterns

Sub-pages use a RecyclerView list under a toolbar.
The toolbar has a "Navigate up" ImageButton at the top left and a plain TextView title.
Section headers are TextViews with `title` or `tv_title` ids and capitalised text.
Rows pair a `title` with a `summary` TextView under it.
Some rows use an `assignment` TextView for a short state word instead of a summary.
Switch rows put a `switch_widget` Switch at the right edge inside `widget_frame`.
Switch descriptions carry their state, reading "On" or "Off".
Some pages end with a suggestion card starting with `txt_content` "You might be looking for:" followed by tappable suggestion rows.
This card was seen on the Apps page and the Display page.

## Battery page

A tappable card `power_consumption_issue` shows a count of recommended optimisations in `power_issue_text`.
The Power saving mode row shows an estimated remaining time in `summary`.
Its `assignment` text reads "Off" in the test state.
An Advanced settings row sits below it.
A section headed "Battery usage (last 24 hours)" follows.
The usage list header `tv_title` reads "BATTERY USAGE".
A `popup_tap` dropdown at its right switches the usage window.
Per-app usage rows use `layout_power_sipper_pref` containers.
Each such row shows the app name as `title` and a percentage in `summary`.

## Location page

The Location page hierarchy contains a single preference row.
The row title is "Location".
Its `switch_widget` read "Off" during the study.
No app permission rows appeared in the hierarchy on this build.

## Apps page

Top rows: App management, Default apps, Disabled apps.
A later group holds Special app access, Auto launch, and Display over other apps.
App cloner carries a long `summary` explaining that cloned apps appear on the Home screen and can run at the same time as the original.
A Split screen row follows.
The page ends with the suggestion card pattern described above.

## App management list

App management opens the full alphabetical app list directly.
The search bar at the top uses `animated_hint` reading "Search N items", where N is the count of listed apps.
The test device showed 151 items.
Rows show the app name as `title` with a leading app icon.
Tapping the search bar opens search mode.
Search mode has `search_src_text` as an AutoCompleteTextView.
A `search_close_btn` "Clear query" sits inside the field at its right.
An `animated_cancel_button` "Cancel" sits at the toolbar right in search mode.
Typing filters the list live to matching apps.
Tapping Cancel leaves search mode and restores the full list.

## App info page

The header shows the app icon, `app_name`, and a version line in `app_size`.
A button row sits under the header.
Its buttons are `left_button` "Open", `middle_button` "Force stop", and `right_button` "Uninstall".
None of the three was tapped in this study.
Rows below: Manage notifications with `summary` state, Permissions, Battery usage, Data usage with a size `summary`, Storage usage with a size `summary`, and Open by default with a `summary` such as "No defaults set".
A section header "UNUSED APPS" precedes a "Remove permissions and free up space" row.

## App permissions page

The header shows `entity_header_title` with the app name.
Permission groups appear under section titles in `title` TextViews: Allowed, Not allowed, and Unused apps.
Each permission row shows the permission name as `title`.
Allowed rows carry a last-accessed note in `summary`, such as a past-24-hours access note or a clock time.
When nothing is denied, the Not allowed section shows a single "No permissions denied" row.
The Unused apps section holds the same "Remove permissions and free up space" row as App info.

## System settings page

Rows in order: System navigation, Language, Keyboard & input method, Date & time, Accessibility, Gestures & motions, One-handed mode, Power Button, Screenshot, Screen recording, Schedule power on/off, Power menu, OTG connection, Developer options, RAM Boost, Back up and reset.
System navigation carried the summary "Gestures".
One-handed mode carried the summary "Off".
Power menu carried the summary "Hold for Assistant".
OTG connection carried a summary about automatically turning off after ten minutes of non-use.

## Accessibility page

Four tabs sit at the top: General, Vision, Hearing, Interaction.
The active tab TextView carries the selected flag.
The General tab was selected during the study.
A "CONVENIENCE" section holds Press Power button to end calls, Accessibility menu, Accessibility button, and Shortcut from Lock screen rows.
Accessibility menu and Shortcut from Lock screen carry explanatory summaries.
A "MORE" section holds Guided vision, then the installed accessibility services.
Each service row shows the service name as `title` and its state as `summary`, reading "On" or "Off".
Vision, Hearing, and Interaction tab contents were not captured.

## Accessibility service detail page

Opening a service row shows its detail page.
The first row repeats the service name as `title` with a `switch_widget` Switch at the right.
A Shortcut row follows, with a summary naming the shortcut type, such as "Accessibility button".
Its switch uses id `switch_layout` instead of `switch_widget`.
Both switches read "On" for the test service.
A section headed "About this function" shows a `summary` description of what the service does.
Tapping the main service switch does not toggle it directly.
It opens a confirmation dialog first.
The dialog headline asks to turn the service off, with a body line, a Cancel button, and a Stop button.
The test tap was cancelled and both switches were verified still On.

## Developer options page

The master Developer options row has a `switch_widget` that read "On".
Top rows include Apps from unverified developers, Memory, Bluetooth audio, and Desktop backup password.
Switch rows seen near the top: Do not use Lock screen Off, Keep screen on while charging Off, OEM unlocking Off, Automatic system updates Off.
A "DEBUGGING" section header uses a `title` TextView.
Its rows: Allow screen overlays on settings Off, USB debugging On, Revoke USB debugging authorisations, Wireless debugging Off with summary "Debug mode when Wi-Fi is connected", Disable adb authorisation timeout Off, and Bug report shortcut Off.
Below debugging sit Select mock location app, Select debug app, Wait for debugger Off, Verify apps over USB On, and Verify bytecode of debuggable apps On.
No switch on this page was changed in the study.

## Display & brightness page

Light mode and Dark mode tiles sit at the top, labelled by `tv_light_text` and `tv_dark_text`.
An Auto-switch row carries `assignment` state "Off".
A Dark mode settings row follows.
The "BRIGHTNESS" section holds Auto brightness, Screen colour mode, and Eye comfort with summary "Off".
The "VIDEO ENHANCEMENT ENGINE" section holds Video colour enhancer with summary "On".
Lower rows: Auto-rotate, Auto screen off with summary "5 minutes", Screen refresh rate with summary "Standard", and Screen display.
The page ends with the suggestion card pattern, suggesting Font & display size and Wallpapers on the test device.

## Wi-Fi page

The master Wi-Fi row title carries a `switch_widget` that read "On".
A Wi-Fi Assistant row sits under it.
The connected network row shows the network name as `title` and "Connected" in `assignment`.
Sections "SAVED NETWORKS" and "AVAILABLE NETWORKS" follow as `title` section headers.
Network rows show the network name and, on some rows, a `tv_frequency` label such as a band indicator.
The toolbar has a `scan_entry` "Scan" button at the top right.
Network names from the test device are intentionally absent from these notes.

## Notification & status bar page

A section header reads "BY LOCATION".
Two hint tiles sit under it, `lock_screen_hint_text` "Lock screen" and `banner_hint_text` "Banner".
The Badges row carries `assignment` state "Do not show".
Rows for Status bar, Manage conversations, and More settings follow.
An "APP NOTIFICATIONS" section uses `tv_title`.
Its right side has a `popup_tap` dropdown showing "RECENT" in the test state.
Per-app rows show the app name as `title` and a relative last-notification time in `summary`.

## Not captured in this study

Global Settings search results page.
Sound & vibration page.
Mobile network, Bluetooth, and Connection & sharing pages.
Personalisations and Home screen & Lock screen pages.
Password & security, Privacy, and Safety & emergency pages.
Special features and Digital Wellbeing pages.
About device page.
Users & accounts and Google pages.
Vision, Hearing, and Interaction accessibility tabs.
Any switch or toggle change behaviour, since the study changed nothing.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-settings-home to 01c-settings-scroll2: home list, expanded header and two scroll positions.
02-battery and 02b-battery-scroll: Battery page and usage list.
03-location: Location page.
04-apps to 04f-maya-permissions: Apps page, app list, search, App info, and permissions for the test app.
05-home-check3 and 06-system-settings to 06b-system-scroll: home list again, System settings rows.
07-accessibility to 07f-maya-a11y-after-cancel: Accessibility tabs, services list, service detail, turn-off dialog, cancelled state.
08-developer-options to 08c-dev-usb: Developer options, debugging section.
10-wifi-state to 11-wifi: Display page reached by a shifted tap, then the Wi-Fi page.
12-home-mid and 12-notifications: home list mid-scroll, Notification & status bar page.
