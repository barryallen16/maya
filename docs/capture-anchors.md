# Capture anchors

This table is derived from the public barryallen16/maya-whatsapp-a11y-captures dataset (https://huggingface.co/datasets/barryallen16/maya-whatsapp-a11y-captures/tree/main): accessibility dumps taken on a OnePlus 7T (Android 12, API 31) across WhatsApp, YouTube, YouTube Music, Google Maps, Rapido, Swiggy, Instagram and system surfaces (Settings, Clock, Tasks, shade, dialer). Raw captures are never committed or fetched by build agents (PRIV-7); only the structural facts below are kept. Names, numbers and message text appear only as `<contact>`, `<number>`, `<msg>` and similar placeholders.

The dumps are single-window uiautomator captures with no IME, actions, `visibleToUser` or `showingHintText`. Every fixture converted from them is `partial` (BASE_DESIGN §5.2, §9.1); these anchors guide model authoring and lint, and service-side recaptures (PR-15) are still required for Tier B coverage. Rules derived from these facts live in BASE_DESIGN §5.1–§5.7; this document does not restate them.

## Selector anchors

Selector syntax follows BASE_DESIGN §5.2. "Anchor strategy" names the markers that identify the screen; "Caveat" names the trap or ambiguity the capture showed.

| App | Screen | Anchor strategy | Caveat |
|---|---|---|---|
| WA | home | `contact_row_container` + `bottom_nav_container` + `toolbar_logo`, no `search_input` | exclude `conversations_archive_header` and the banner; never target `contact_photo` |
| WA | conversation | `conversation_root_layout` + `conversation_contact_name` + `entry` + `send_container` | the tree persists under every overlay; needs a noneOf list |
| WA | compose | empty: `send_container > voice_note_btn`; ready: `send_container > send desc:Send` | never long-press voice_note_btn; `payment_button` blocked |
| WA | bubbles | `id~:^conversation_row_(text\|image\|…)$`; outgoing = `has:id:status`; text `message_text` | needs `last`; tick ∈ {Sent, Delivered, Read, Seen, Played} |
| WA | selection | `action_mode_bar` + `action_mode_close_button` | Reply/Edit/Delete/Forward are id-less, matched by desc |
| WA | popup menus | `menuitem_*` Button rows | all clickable=false; use row ACTION_CLICK or a gesture |
| WA | 1:1 / group call | `id:toolbar >> class:ImageButton desc:"Voice call"`; group = 'Call menu' | refuse group calls; Calls-tab `voice_call` blocked |
| WA | contact info | `contact_details_card`; `action_call`/`action_videocall` | `action_pay` blocked; `contact_subtitle` = <number> |
| WA | alert dialog | `parentPanel` + `buttonPanel`; button1..3 by TEXT only | button1 is often destructive ('Delete for everyone', 'Stop') |
| WA | twin chooser | pkg android, `oplus_resolver_pager`, `resolver_item_name`, `oplus_chooser_action_nearby_tx` | reappears on every relaunch; no `button_always` |
| WA | open_with | pkg android + `button_always` CheckBox | never toggle it; a row tap launches immediately |
| WA | location | rationale `cancel`/`submit`; GPS AlertDialog button1 OK | stop honestly; no Play Services accuracy dialog seen |
| YT | home | `youtube_logo` + `pivot_bar >> desc:Home selected:true`, no `search_query` | rows: desc ends '– play video'; 2 clickable children per row |
| YT | search | `search_edit_text` + `results_recycler_view`; results `search_query` + `results` | never `edit_suggestion`; the selected pivot is unreliable |
| YT | watch | `watch_list` + `watch_player`, no floaty | transport ids only with the overlay; tap `player_overlays` first |
| YT | miniplayer | `floaty_bar_controls_view` desc 'Minimised player' | overlay; covers feed rows |
| YT | shorts | `reel_watch_fragment_root` + `reel_recycler` | 'Clear Screen' has 2 matches (parent desc + child text) |
| YT | action menu | `class:Button has:(id:list_item_text text:"Play next in queue")` | centred dialog; items by text only |
| YT/YTM | shade media | `qs_media_controls` + `app_name`; buttons by desc | action0-2 vs action1-3 differ per app |
| YTM | home | `top_bar_menu_item_image_view` + `avatar_menu_button` + `chip_cloud`, no search/history/player | pivot labels zero-bounds; tap the parent |
| YTM | search/results | `search_edit_text` + `suggestion_list` / `results_list` | result rows unlabeled; chips gesture-only |
| YTM | player | `player_page_draggable_area` + `time_bar` (desc 'X of Y') | library nodes are still in the tree underneath (occluded) |
| YTM | queue / lyrics | `queue_list` + `queue_page_header` / `header_container` desc Lyrics | `player_page` is shared between mini and expanded; tell apart by bounds |
| Maps | explore | `explore_tab_strip_button selected:true`, no `business_place_card` | the omnibox appears on ~9 screens |
| Maps | place card | `business_place_card`; Ask = `clickable:true has:(desc:Ask)` | Share/Call/Save blocked |
| Maps | planner | `header_container` + desc 'Swap start and destination', no mode tabs | Home/Work 'Set location' chips are unset; never tap |
| Maps | routes | `directions_mode_tabs` (selected, desc 'X mode: dur') + `trip_details_summary_header` | km uses NBSP; fuel promo with its own Close inside the header |
| Maps | navigation | `nav_container` + `step_instruction_container` desc 'dist, instr' | 'Close navigation' has no confirm |
| Rapido | home | root desc 'Home Screen' + `pickup_location_text` | address rows also appear here; `bottom_nav_ride` is duplicated |
| Rapido | trip_search | root desc 'Pickup and Drop Screen'; active field from 'PICKUP\|DROP location Select on map' | fields are non-editable Views; value only in desc |
| Rapido | fare_estimate | root desc 'Choose your ride Screen'; `fe_list_item_* > View` desc parser | every control clickable=false; gesture only; `fe_bargain_book_btn` blocked |
| Rapido | gms location | pkg com.google.android.gms, button1 'Turn on' / button2 'No, thanks' | must be evaluated before other_app_takeover |
| Swiggy | home food/IM | `food_search_bar` vs `sticky_search_bar_layout` | no selected tab; `ad_icon` marks sponsored cards |
| Swiggy | search | `et_search_query_v2` (real EditText); results Buttons desc ', Dish' | the empty hint is in a child View desc |
| Swiggy | menu | header desc parser; card `has:(desc:"<dish> Dish") >> add_item_button` | ADD has no label; cards clipped by the cart bar |
| Swiggy | cart | WebView `defaultLynxViewController`, 0 children | vision-only; stop and confirm |
| Swiggy | spotlight | `dialog_container > spotlight_tooltip_view` | tap outside the highlight, else BACK |
| IG | inbox classic | `direct_inbox_action_bar` + `inbox_refreshable_thread_list_recyclerview` | title class varies |
| IG | inbox compose | `direct_inbox_action_bar` + `list_container`, no recycler id | rows id-less; desc on child; avatar → story |
| IG | thread | (`thread_title` \| `header_title`) + `row_thread_composer_container` | two layouts; bubbles id-less; outgoing by bounds |
| IG | composer | typed = `row_thread_composer_send_button_container`, no `row_thread_composer_voice` | the send desc is on a non-clickable child; tap the container |
| IG | new message | `direct_recipient_picker_action_bar` + `search_edit_text` | 'More on Instagram' look-alikes; inline thread keeps title 'New message' |
| IG | switcher | id-less rows desc '<acct>[, …]', active selected=true | exclude THREADS/WHATSAPP rows (WhatsApp row shows <number>) |
| System | permission | `grant_dialog` + `permission_allow_*` / `permission_deny*` | never answer for another app |
| System | keyguard | KeyguardManager API; `lock_icon`/`keyguard_status_view` | the tree also has `notification_panel` |
| Settings | subpage | `id~:toolbar$ >> desc:"Navigate up"`; title = sibling TextView | `toolbar_title` only on the unscrolled home |
| Settings | switch row | `clickable:true has:(id:switch_widget)`; state = checked/text | a row tap toggles; block on dev/a11y pages |
| Settings | app info | `app_name` + `left_button` | `middle_button` (Force stop) and `right_button` (Uninstall) blocked |
| Clock | alarms | `tab_menu_alarm selected:true` + `alarm_recycler_view`; `@alarm_card >> onoff` | duplicate onoff descs; FAB overlaps the last card |
| Clock | timers | `tab_menu_timer selected:true` + `timer_view` | flat siblings; duplicate labels; `delete_button` blocked |
| Clock | timer setup | `timer_setup_digit_*`, `timer_start_button`, display desc | lets timers be set without the IME |
| Tasks | list | `tasks_list` + `tasks_fab`; rows `task_item_layout` | the selected chip has no count; toolbar sits under the status bar when scrolled |
| Shade | QS | `qs_pager` + `tile_page` + `brightness_slider` | tile desc ≠ label; 6 tiles are not Switches |
| Dialer | calls | `toolbar_title text:Calls`; keys `one`…`pound` | `primary_action_view` row tap may place a call: block |

## Errata to the a11y-study requirements

Corrections to `a11y-study/<app>/REQUIREMENTS.md` found in the captures.

- **WhatsApp:**
  - The entry 'Message' is text, not desc; select it with `id:entry class:EditText`.
  - W21 is missing Seen, Played and the empty status.
- **YouTube / YT Music:**
  - Y4 is wrong: the action menu is a centred 9-item dialog with no 'Don't recommend'.
  - M3 is wrong: the seek desc is the full 'X of Y' form.
  - M10 is wrong: the pivot stays visible during search.
- **Maps:**
  - G5: Ask is found by its child desc, not by position.
  - C6: the switch state is in text/checked, not desc.
- **Swiggy:** no tab is ever selected=true.
- **Instagram:**
  - `igds_action_bar_title`'s class varies (TextView on one account, Button on another).
  - The share sheet did dump.
  - The send icon desc is empty.
  - 20-react-bar is the Customize sheet.
  - Several capture-index files do not exist.
- **Dialer:** digits are FrameLayouts with ids `one`…`pound` and descs like 'two A B C'.
