# WhatsApp accessibility study

Device: OnePlus 7T (HD1901), Android 12 (API 31), screen 1080x2400.
Package: `com.whatsapp`.
Method: `uiautomator dump` over ADB, captured with `a11y-study/tools/a11y.py`.
Date: 2026-12-28.

Important method caveat.
`uiautomator dump` returns the active window hierarchy.
Maya's AccessibilityService sees all windows separately, including dialogs, popups, and the keyboard.
Bounds in the captures are from this device at this resolution only.
Node IDs and text stayed stable within the session.

Privacy rule for this folder.
Raw captures contain real contact names, phone numbers, and message previews.
Captures are stored under `whatsapp/captures/` and are gitignored.
Nothing from the captures has been committed.
This file describes structure and patterns only.
No real names or message text are quoted here.

What was deliberately not done in this study.
No call was placed.
No payment flow was entered past its entry button.
No setting was changed.
No status was posted.
Interactive testing in two owner-approved chats was added later on 2026-12-28.
See the interactive testing additions section near the end of this file.
Screenshots were saved locally for selected screens only.

## Launch and the app chooser

Launching `com.whatsapp` from ADB first opened the OnePlus system chooser.
The chooser offered two entries: "WhatsApp" and "WhatsApp (Clone)".
Only one WhatsApp package is installed (`com.whatsapp`).
The second entry comes from OnePlus app twinning.
Chooser rows use `resolver_item_name` and icon `resolver_item_icon` inside `resolver_item_layout`.
The chooser also offered "Share via Nearby Share" above the app rows.
Tapping the first entry opened the real WhatsApp.

This reproduces the dual-WhatsApp failure recorded in ISSUES.md section 13.
Any intent-based launch of WhatsApp on this phone can land on the chooser instead of the app.
A screen agent sent to WhatsApp can therefore start on the chooser window with no WhatsApp nodes at all.
The chooser is an Android system window, package `android`, class `ChooserActivity`.

## Home screen, chat list

The home screen is `HomeActivity`, a `ViewPager` with tab pages.
The visible page at launch was the chat list.

Toolbar ids.
The toolbar sits at the top inside `header` and `toolbar_container`.
`toolbar_logo` shows the word WhatsApp as an image, with no text label.
`menuitem_payment_rupee_icon` is a "Payments on WhatsApp" button.
`menuitem_camera` opens the camera.
`menuitem_overflow` is a clickable image described as "More options".

Meta AI search bar.
Below the toolbar is a search bar, `search_bar_inner_layout`, with text "Ask Meta AI or Search".
Its text view is `search_text`.
Tapping it opens the search screen described below.

Filter chips.
A horizontally arranged chip row sits above the chat rows.
Chips are radio buttons: All, Unread, Favourites, Groups, plus an add-list button.
Selected state is exposed in the content description of the chip.
Selecting a chip changes which chats are listed.
A screen agent counting rows must know which chip is selected.

Archived row.
The first row-like element in the list is the Archived header.
It is a full-width button, `conversations_archive_header`, with `archived_row` text and a count in `archive_row_counter`.
It looks like a chat row but is not a chat.

Chat rows.
Each chat row is a clickable `LinearLayout` with id `contact_row_container`.
The avatar area, `contact_selector`, is separately clickable and holds `contact_photo`.
The header line holds `conversations_row_contact_name` and `conversations_row_date`.
The bottom line may hold several parts depending on the last message.
`status_indicator` shows tick state for outgoing messages.
`message_type_indicator` shows a type icon.
`single_msg_tv` holds the preview text.
Outgoing previews can be prefixed by a `msg_from_tv` text such as "You: ".
Voice messages preview as text like "Voice message (0:03)".
File messages preview as the file name.
Reaction events preview as text describing the reaction.
`pin_indicator` appears on pinned chats, described as "Pinned chat".
Pinned chats appear at the top of the list regardless of their time.

Floating buttons.
`extended_mini_fab` is an "Ask Meta AI" extended button.
`fab` is the "New chat" button.

Bottom navigation.
`bottom_nav_container` holds four tabs: Chats, Updates, Communities, Calls.
The selected tab exposes `selected=true` states on its frame, icon container, and label.
Tabs are plain frames with text labels, not resource IDs.
Chat list badge counts can appear on the Chats tab.

## Chat list overflow menu

The overflow menu is its own popup window.
Items, in order, with resource IDs:
New group (`menuitem_new_group`), New community (`menuitem_new_communities`), Broadcast lists (`menuitem_new_broadcast`), Linked devices (`menuitem_scan_qr`), Starred (`menuitem_starred`), Payments (`menuitem_payments`), Read all (`menuitem_conversations_mark_all_as_read`), Events (`menuitem_events`), Settings (`menuitem_settings`).

## Settings screen

Opening Settings from the overflow menu first showed a bottom sheet promo.
The sheet id is `settings_pin_to_password_upgrade_bottom_sheet` inside `design_bottom_sheet`.
It.headline reads "Protect your account with a password".
Its primary button is `primary_button`, labelled "Create password".
Its close button is `wds_bottom_sheet_close_button`, described as "Close".
The sheet covers the settings route until dismissed.

After dismissing the sheet, the settings list appears.
The toolbar has a back button (`wds_toolbar_nav_button`), Search (`menuitem_search`), QR code (`menuitem_qr_code`), and Edit profile (`menuitem_edit_profile`).
The profile header is `me_tab_profile_picture_container` with photo `me_tab_profile_info_photo` and name area `me_tab_profile_info_name_area`.
The username is a button, `me_tab_username`.
A dismissible banner, `wdsbanner`, can sit under the profile.
Each settings row is a full-width button.
Rows seen, top to bottom: Payments (`setting_payments`), Subscriptions (`subscriptions_row_item`), Linked devices (`settings_linked_devices_row`), Account (`settings_account_info`), Privacy (`privacy_preference`), Lists (`settings_lists_inflated`), Chats (`settings_chat`), Appearance (`settings_appearance`), Broadcasts (`settings_broadcasts`), Events (`settings_events`), Notifications (`settings_notifications`), Storage and data (`settings_data_usage`), Parental controls (`settings_sponsor_controls`), Accessibility (`settings_accessibility`).
The list scrolls.
Row subtitles describe contents, for example Privacy shows blocked accounts and disappearing messages.

## Search screen

Tapping the home search bar opens a search screen.
The field is `search_input`, with hint "Ask Meta AI or Search".
Before typing, filter buttons show Unread, Photos, Videos, and Links.
Recent chats appear as chips, container id `recent_container`.
After typing one character, the filter row changed to include Documents, and the send area became an "Ask" button (`search_meta_ai_input_send_button`, button id `send`).
Typing in this field therefore addresses Meta AI, not only chat search.
Results below use the same `contact_row_container` rows as the chat list.

## New chat / contact picker

The New chat floating button opens a contact picker screen.
Toolbar items are Back, Search (`menuitem_search`), and overflow (`menuitem_overflow`).
Top rows are New group (`menuitem_new_group_row`), New contact (`menuitem_new_contact_row`) with a QR button `contactpicker_button_two` described as "Add new contact via QR code", New community (`menuitem_new_communities_row`), and New event (`menuitem_new_event_row`).
Contact rows follow, with `contact_selector` frames and `contactpicker_row_photo` images.
The full list scrolls.

## Conversation screen

Opening a chat row opens the `Conversation` activity.

Toolbar.
Back button id is `whatsapp_toolbar_home`.
The profile photo button is `contact_photo_view`.
The contact area is `conversation_contact`, clickable, holding `conversation_contact_name`.
That text view is the header name Maya's recipient checks already rely on.
Video call and Voice call are icon-only `ImageButton` nodes with no resource ID.
They are identifiable only by their content descriptions, "Video call" and "Voice call".
`menuitem_overflow` is the in-chat More options button.

Message rows.
Date dividers are `conversation_row_date_divider` texts such as "Saturday" or "Today".
Text messages hold `message_text` and a time in `date`.
Outgoing tick state is an `ImageView` with id `status`, described as "Read" in the capture.
Voice notes use `conversation_row_voice_note`.
A voice note line includes a play button `control_btn` described as "Play voice message" and a `description` text holding the duration.
Link previews use `link_preview_frame`, with `title`, `snippet`, and clickable `url_layout` holding `url`.
One captured link preview was a sponsored message placed inside the conversation by WhatsApp.
Its snippet was advertising text and its URL pointed to the advertiser.
A sponsored message is visually inside the chat flow and is not a message from the contact.
In two later dumps an `action_button` described as "Forward to…" appeared at the top of the conversation.
That is a selection-mode action bar.
How selection mode was entered during the study is unclear, possibly a stray long press.
Selection mode changes the toolbar and must be recognised as a distinct screen state.

Compose bar, empty state.
The bar sits at the bottom with ids `emoji_popup_anchor`, `text_entry_layout`, and `input_layout`.
Left to right: `emoji_picker_btn` ("Emoji, GIFs and stickers"), `entry` (an EditText described as "Message"), `input_attach_button` ("Attach"), and `camera_btn` ("Camera").
On the right, `conversation_entry_action_button` holds `send_container` with `voice_note_btn`.
The voice note button's content description is a long instruction beginning "Voice message, Button. Double tap and hold to record".
With the compose box empty, the right button records a voice note instead of sending text.
The send state with text entered was deliberately not captured, because capturing it requires typing in a real chat.

Compose bar, attach sheet open.
Opening Attach raised the compose bar and revealed a `payment_button` between Attach and Camera.
The attachment sheet is a grid of buttons, four per row, two rows visible.
Items and ids: Gallery (`pickfiletype_gallery_holder`), Camera (`pickfiletype_camera_holder`), Location (`pickfiletype_location_holder`), Contact (`pickfiletype_contact_holder`), Document (`pickfiletype_document_holder`), Poll (`pickfiletype_poll_holder`), Payment (`pickfiletype_payment_holder`), Event (`pickfiletype_event_holder`).

Compose bar, emoji panel open.
Tapping `emoji_picker_btn` opens an expressions panel above the compose bar.
The button description changes to "Keyboard".
The panel has a handle `expressions_sheet_handle`, tabs `emojis` and `gifs`, a `search_button`, and a "Manage" button (`contextual_text_button`).
Sticker packs appear as `stickerContainer` frames with pack names.
A "Create sticker" button is included.

In-chat overflow menu.
Items captured by title: View contact, Search, Media, links and docs, Mute notifications, Disappearing messages, Chat theme, More.
One dump also showed a first title "New group" above View contact.
That first title did not match the expected in-chat menu and is recorded here as an unverified anomaly.

Contact info screen.
Tapping the conversation header opens contact info.
Action buttons are Voice (`action_call`), Video (`action_videocall`), Pay (`action_pay`), and Search (`action_search_chat`).
Media is summarised by `media_card_title` ("Media, links and docs") and `media_card_info` count, with photo thumbnails described as "Photo".
Rows below include `notifications_and_sounds_layout`, `media_visibility_layout`, `encryption_info`, and `ephemeral_msg_view` for disappearing messages.
A `chat_lock_view` switch appeared in the hierarchy with zero bounds, so its position could not be determined from the dump.
The toolbar has Back and overflow, and the profile picture id is `wds_profile_picture`.

## Updates tab

The Updates tab shows status and channels.
Status tiles are `status_tile_layout` frames.
Descriptions follow patterns like "My status, tap to add new status" and a name plus unread count.
Small buttons with id `addon_button` appear for Status privacy, Explore, and Hide channel recommendations.
Channel rows reuse `contact_row_container`.
Floating buttons are `fab` ("New status") and an extended button for a text status.
The toolbar keeps Search and overflow.

## Communities tab

The Communities tab lists communities.
Rows include a "New community" entry and community announcements.
Announcement groups use `community_announcement_group_photo` next to `contact_photo`.
Some rows show a disappearing-messages note in the photo description.

## Calls tab

The Calls tab opens on the call log.
Shortcut chips at the top are `click_area` containers: Call, Schedule, Keypad, Favourites.
Each log row is `call_row_container`, clickable.
The lead image is `contact_photo`, described as "View NAME profile".
A trailing icon button shows the last call type: `voice_call` described as "Start audio call with NAME", or `video_call` described as "Start video call with NAME".
Tapping the trailing icon starts a call to that person.
The floating button is `fab` ("New call").

## Ads, promos, and distractions catalog

A sponsored link message can appear inside a conversation.
It renders as a link preview with advertiser title, snippet, and URL.
Channel recommendations appear in the Updates tab with a Hide button.
A password upgrade bottom sheet can block the Settings route.
A dismissible banner can appear on the Settings profile header.
Meta AI entry points appear in the home search bar, an "Ask Meta AI" floating button, and the search screen's Ask button.
Payments entry points appear in the home toolbar, the overflow menu, Settings, contact info, and the attach sheet.

## Requirements distilled from this study

W1. WhatsApp launches from another app can land on the OnePlus app chooser with "WhatsApp" and "WhatsApp (Clone)" entries.
W2. The chooser must be handled before any WhatsApp node logic, because it contains no WhatsApp nodes.
W3. The chat list's first tappable row-like element is Archived, not a chat.
W4. Chat rows are `contact_row_container` and the display name is `conversations_row_contact_name`.
W5. The avatar selector inside a row is separately clickable and must not be mistaken for opening the chat.
W6. Pinned chats sit at the top of the list, so list position does not prove recency.
W7. Filter chips change the visible chat set, so row targeting depends on the selected chip.
W8. Row previews can be voice notes, file names, or reaction descriptions, and then-text rows carry a "You:" prefix node.
W9. The conversation header name is `conversation_contact_name` and is the reliable recipient check.
W10. Video and voice call buttons in the conversation toolbar have no resource IDs and are found by description only.
W11. An empty compose box shows a voice note button where a send button is expected.
W11a. With text entered, the voice note button is replaced by a Send button, id `send`, described "Send", inside the same `send_container` at the same position.
W11b. With text entered, the camera button disappears and the attach button shifts right to fill its place.
W11c. Typing with the stock keyboard auto-capitalised the first letter of test sentences ("group a11y test 1" was sent as "Group a11y test 1").
W12. The Attach sheet includes a Payment item, and a payment button can appear in the compose bar when the sheet is open.
W13. Sponsored messages render inside the conversation as link previews and are not from the contact.
W14. A bottom sheet promo can cover the Settings route and must be dismissed before settings rows exist.
W15. Typing in WhatsApp search addresses Meta AI as well as filtering chats.
W16. Outgoing tick state is exposed as an image described "Read" in the capture.
W17. Selection mode replaces the conversation toolbar with action buttons such as Forward.
W18. Contact info exposes separate Voice, Video, Pay, and Search actions by ID.
W19. Call log rows expose trailing call buttons by description, and tapping them calls that person.
W20. Status tiles, channel rows, and community rows reuse row containers with different inner IDs per tab.
W21. Tick state is an `ImageView` with id `status`. Its content description reads "Sent", "Delivered", or "Read".
W22. A message sent to the other number flipped from Sent to Delivered within seconds while that account was reachable.
W23. A group message stayed "Sent" while the group had only the sender as a member, even after 13 seconds.
W24. After a second member was added and opened the group from the clone account, the tick description became "Read".
W25. Messages sent before a member was added kept their old "Sent" state after the member joined.
W26. Long-pressing a message enters selection mode. Rows gain a `conversation_row_selection` wrapper and the selected row has `selected=true`.
W27. Selection mode replaces the toolbar with a close button (`action_mode_close_button`), a selected count, and icon-only buttons for Reply, Edit, Delete, and Forward with no resource IDs.
W28. Selection overflow differs by chat type. One-to-one shows Verify security code, Star, Info, Copy, Pin. Group shows Star, Info, Copy, Pin.
W29. Replying shows a quoted preview above the compose box (`quoted_message_preview_container`) with `quoted_title`, `quoted_text`, and a `quoted_preview_cancel` close button.
W30. A sent reply renders the quote inside the bubble in `quoted_message_holder` with `bubble_quoted_message_frame`.
W31. Deleting a message asks through a standard alert dialog. Button 1 is "Delete for everyone", button 2 is "Delete for me", button 3 is "Cancel".
W32. After delete-for-everyone, the sender side shows a "You deleted this message" placeholder with id `message_text`.
W33. The reaction bar is a floating pill above the selected message with seven quick reactions and a plus button. It was visible in screenshots but absent from `uiautomator dump` output in two attempts, so it likely lives in a popup window that dumps miss. Maya's accessibility service may still see it as a separate window.
W34. An applied reaction renders as a badge button at the bubble corner, id `reactions_bubble_layout`, described as the emoji plus "reaction on previous message, view reactions". The emoji text id is `reaction_bubble_emoji_text`.
W35. The group conversation toolbar has one "Call menu" button for voice and video calls, unlike one-to-one chats which have separate Voice call and Video call buttons.
W36. The group header subtitle is `conversation_contact_status` and lists participants, for example just "You" for a solo group.
W37. Group info has a `participants_card` titled with the member count, `group_title` for editing the name, and participant rows with `name` text views.
W38. Adding a member goes through a multi-select contact picker. Tapping a contact toggles a check mark and adds a chip to `selected_items`. A group history toggle (`group_history_add_members_toggle_switch`) controls sharing recent messages, confirmed by a dialog reading "You are sending message history to the selected member" with Cancel and Continue buttons.
W39. Message info for a group message shows the bubble, then a "Read by" section (`section_header`, `section_title`) with one row per reader holding `primary_name` and `date_time_read` such as "1 minute ago".
W40. Message info for a solo group contains only the bubble. The list below the bubble is empty because there are no other members.
W41. A mute dialog exists with radio options 8 hours, 1 week, Always. Its buttons are reversed versus the delete dialog: button 1 is OK and button 2 is Cancel. This dialog was captured once after a mistapped long-press on the chat list.
W42. Opening the entry field shrinks the conversation window in dumps to the area above the keyboard. The keyboard window itself does not appear in `uiautomator dump` output.
W43. The OnePlus twin account runs as user 999 in the same WhatsApp package. Launching WhatsApp from the shell sometimes brings the existing main task forward and sometimes shows the chooser, so launch behaviour is not deterministic from ADB.

## Interactive testing additions, 2026-12-28

The owner gave permission to test in two chats: a one-to-one chat with their second number, and a group containing only themselves.
All test messages sent during this round were deleted for everyone afterwards.
Sender-side "You deleted this message" placeholders remain in both chats.
They cannot be removed.
The second number was added to the group during this round, with the owner's instruction, making the group a two-member group.
Message history sharing was left enabled, so the second account received the group history.

Sending.
With text in the box, the right-hand button id changes from `voice_note_btn` to `send`.
The camera button disappears and Attach shifts right.
After sending, the bubble holds `message_text`, then a `date_wrapper` with `date` and the `status` tick image.
The keyboard auto-capitalises the first letter of typed sentences.

Ticks.
One-to-one: Sent became Delivered within seconds.
Group with one member: stayed Sent after 13 seconds.
Group after adding the second member: a new message showed Delivered within 2 seconds.
After the second account opened the group in the clone app, the status became Read.
Messages sent before the member was added kept Sent.

Long-press and selection mode.
Rows are wrapped in `conversation_row_selection`, selected row `selected=true`.
The action toolbar has close (`action_mode_close_button`), Reply, Edit, Delete, Forward, and overflow, all icon-only except close.
Selection overflow for one-to-one: Verify security code, Star, Info, Copy, Pin.
Selection overflow for group: Star, Info, Copy, Pin.
The compose bar gains a `payment_button` while selection mode is active.

Reply.
Reply shows `quoted_message_preview_container` above the entry field, with `quoted_color`, `quoted_title`, `quoted_text`, and `quoted_preview_cancel`.
A sent reply renders `quoted_message_holder` and `bubble_quoted_message_frame` inside the bubble above the reply text.

Delete.
The dialog reads "Delete message?" with button1 "Delete for everyone", button2 "Delete for me", button3 "Cancel".
After delete-for-everyone the sender sees a `message_text` placeholder, "You deleted this message".

Reactions.
Long-press shows a floating reaction pill above the selected message with seven quick emoji reactions and a plus button.
The pill was confirmed by screenshot twice.
It did not appear in `uiautomator dump` output in either attempt.
A dump taken while the pill filled the screen still returned only the conversation window.
This looks like a popup window that `uiautomator dump` does not include.
Whether Maya's accessibility service sees those nodes is unverified and matters for any reaction feature.
Tapping the heart reaction added a badge at the bubble corner.
Badge ids are `reactions_bubble_layout` and `reaction_bubble_emoji_text`.
The badge description reads, for a heart, "❤️ reaction on previous message, view reactions".
Removing a reaction by tapping it again was not tested, because the test message was deleted instead.
The plus button in the reaction pill was not opened.

Message info.
Reached by long-press, overflow, Info.
The screen title is "Message info" and the body is a `list`.
The first row repeats the bubble with its tick state.
Group, two members, message read: a "Read by" section header (`section_header`, `section_title`, `section_icon`) followed by one row per reader.
Each reader row holds `contact_photo`, a `timestamps` block with `primary_name` and `date_time_read_group` holding `date_time_read` values like "1 minute ago", and a trailing `status` icon.
Group, one member: the list contains only the bubble, with no sections.
A delivered-but-unread info screen was not captured, because the message moved to Read before a dump was taken in that state.

Group differences from one-to-one.
The toolbar has a single "Call menu" button instead of separate voice and video buttons.
The header subtitle `conversation_contact_status` lists participants.
Photo button description becomes "Group icon".
Group info has `group_title`, `group_details_card_description`, action buttons Status (`action_add_group_status`), Share (`action_add_person`), and Search (`action_search_chat`).
A participants card shows the member count in `participants_title` and a `participants_search` icon.
Participant rows hold `wdsProfilePicture` and `name`.
The toolbar gains an Invite button.

Adding a member.
Group info row `add_participant_layout`, button `add_participant_button`, text "Add members".
The picker has a search field `search_src_text`, rows `header_footer_row` for new contact and invite via link, and contact rows `row_container` with `chat_able_contacts_row_name` and `selection_check`.
Selecting adds the contact to `selected_items` and shows a check mark.
A history toggle `group_history_add_members_toggle_switch` with label "recent messages" sits above the confirm button `group_history_add_members_button`.
Confirming asks through a dialog, "You are sending message history to the selected member", Cancel and Continue.
After Continue, the group has the new member and the new account sees the history.

Clone account access.
The OnePlus twin runs as user 999 in the same package.
Shell launches behaved inconsistently: sometimes the chooser, sometimes the existing main task.
Explicit `--user 999` starts still landed on the chooser.
Tapping the Clone entry in the chooser reliably opened the twin account.

Mute dialog, captured incidentally.
A long-press on a chat list row opened a mute dialog titled "Mute message notifications".
Options are radio buttons 8 hours, 1 week, Always, in `single_selection_options_radio_group`.
Buttons are reversed versus the delete dialog: button1 OK, button2 Cancel.
The dialog was cancelled without muting.

## Not captured

Removing a reaction by tapping it again.
The plus button full emoji picker from the reaction pill.
A delivered-but-unread Message Info screen with a Delivered section.
Sending or playing any media beyond reading one existing voice note row.
Sending a voice note.
Payments flows beyond their entry buttons.
QR code scanning.
In-app camera capture.
Placing or receiving a call.
Group creation and group info screens.
Status viewing and posting screens.
Meta AI chat screens.
Business account screens.
Edit profile and username screens.
Deep screens under Settings rows such as Privacy and Chats settings.
Scroll behaviour beyond one swipe in long lists.
Notification shade behaviour, which belongs to the system UI study rather than this app study.

## Capture index

All captures are local files under `whatsapp/captures/` on the study machine.
They are gitignored and are not part of the repo.

01-launch: system app chooser.
01-home: chat list, home screen.
02-overflow: chat list overflow menu.
03-settings: password promo bottom sheet over Settings.
03-settings-list: Settings profile header and first rows.
03-settings-lower: Settings rows after scrolling.
04-chat: conversation screen, compose bar empty.
05-contact-info: contact info screen.
06-attach: attachment sheet open.
06-attach-lower: attachment sheet after swipe, same items.
07-chat-short: chat list after leaving the conversation.
08-updates: Updates tab.
09-communities: Communities tab.
10-calls: Calls tab and call log.
11-search: search screen, empty.
11-search-typed: search screen after typing, Meta AI Ask state.
12-new-chat: new chat contact picker.
13-chat-overflow: in-conversation overflow menu.
14-emoji-panel: emoji and sticker panel open.
15-keyboard-open: conversation with keyboard open, window shrunk.
15-chat-text-entered: compose with text, Send button state.
15-after-send-1 and 15-after-send-2: own message ticks at 1 and 5 seconds.
16-longpress: selection mode on a message.
16-selection-overflow: selection mode overflow menu, one-to-one.
17-reply-compose: quoted reply preview above compose.
17-reply-typed and 17-reply-sent: reply text entered, reply bubble sent.
18-delete-dialog and 18-after-delete: delete confirmation and placeholder.
18-mute-dialog: mute notifications dialog, captured incidentally, cancelled.
18-cleaned2: self chat after deleting both test messages.
19-group-chat: group conversation header and subtitle.
19-group-info: group info screen, one member.
19-group-sent1, 19-group-sent2, 19-group-sent3: solo group ticks over time.
20-react-bar: selection mode in group, reaction pill not in dump.
20-reacted: heart reaction badge ids after reacting.
21-message-info: solo group message info, empty list.
22-info-typed: self chat compose with test text.
23-add-picker and 23-add-search: add member picker and search result.
23-add-confirm: multi-select state with history toggle.
23-added: group info with 2 members after adding.
23-group2-sent: new group message Delivered at 2 seconds.
24-clone-home and 24-clone-group: twin account home and group opened there.
24-main-group-read: tick flipped to Read in main account.
24-message-info-group: group message info with Read by section.
25-group-clean: group after deleting test messages.
26-cleaned: self chat after deleting its test message.
Screenshots: 01-home.png, 04-chat.png, 20-react-bar.png, 20-reacted.png, 21-message-info.png, local only.
