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

## Media, notifications, and switching additions, 2026-12-28

Second interactive round, done with the owner's permission in the same two chats.
During this round the second number was added to the group.
Sending tests were done from both accounts.
Receiving tests were done on the main account.

State at the moment the phone disconnected from ADB, read this first when resuming.
Live location sharing from the clone account is probably still running, with an 8 hour duration.
Stop it from the clone chat bubble before anything else. The sender bubble has a "Stop sharing" button.
Device Location was turned on in Android Settings for these tests and is probably still on.
Turn it back off when location tests are finished.
A locked voice recording may have been in progress in the clone chat when the phone disconnected.
Its outcome is unknown.
Test media sent from the clone to the main account still needs its receiving study and cleanup in the main account.

Poll create screen.
Title is "Create poll".
Question field id is `poll_question_input`.
Option fields share id `poll_option_input`.
A third empty option field appears after two options are filled.
The multiple answers switch row is `single_option_control_switch` with switch `row_addon_end_switch_button`, labelled "Allow multiple answers".
The send button is `poll_create_button`.
Its position moves with keyboard state, at the bottom right with the keyboard closed and mid-screen with the keyboard open.

Poll bubble.
Row id is `conversation_row_text_poll`.
The layout description reads like "Your poll, QUESTION. Select one or more. No votes. TIME".
Parts are `poll_name`, `poll_type_label` with `poll_type_text`, and `poll_options`.
Each option is a clickable checkbox row `poll_option_main_layout` described as "NAME, 0 votes".
Inside are `poll_option_vote_checkbox`, `poll_option_name`, a `poll_vote_ratio` bar, and `poll_option_vote_count`.
After voting, the count becomes "1 vote" and a voter avatar `poll_option_vote_second_profile_image_view` appears.
A `view_details` button labelled "View votes" opens poll details.
Poll details title is "Poll details".
Each option shows `poll_results_option` and `poll_results_vote_count_text`.
Each voter shows `poll_results_primary_name` and `poll_results_timestamp` such as "Just now".
The chat list preview for a voted own poll reads "Voted: QUESTION".

Poll selection actions differ.
Long-pressing a poll shows only Reply and Delete in the action bar.
There is no Edit and no Forward for polls in the capture.
The Delete button bounds were the fourth slot anyway, so old coordinates hit empty space once and opened poll info instead.

Notifications on the device.
`dumpsys notification --noredact` shows each WhatsApp message notification with MessagingStyle extras holding sender and text.
Twin account notifications also appear in the main user's shade.
The twin rows are labelled "WhatsApp (Clone)" in the shade.
Group notifications summarise several messages with per-message sender bundles.

Notification shade rows.
The shade is the SystemUI window, root `notification_panel`, scroller `notification_stack_scroller`.
A message notification row shows `app_name_text` for the sending app label.
Message lines use `message_text` and `message_name`.
Actions are buttons sharing id `action0`, told apart only by text: Reply, Mark as read, Mute.
A `smart_reply_container` with `smart_reply_view` sits above the actions.

Reply from the shade.
Tapping Reply replaces the actions with an inline field.
The field id is `remote_input_text`.
The send button id is `remote_input_send`.
Replying this way delivered the message and cleared the notification.
No app opening was needed.

Recents screen.
Opened with keyevent 187.
The overview package is the launcher.
The panel id is `overview_panel`, described "No recent tasks" even with tasks present.
Each card is a clickable frame with a header `oplus_task_header`.
Card titles are `oplus_task_header_title_view`, for example "WhatsApp" and "WhatsApp (Clone)".
Each icon can carry a twin badge.
Swipe a card horizontally to centre an adjacent card, then tap the card centre to switch.
A "More" button `oplus_task_header_menu_button` sits on each card header. Its menu was not captured.
A dock row `dockview_panel` shows pinned apps including both WhatsApp entries.
The bottom panel `clear_all_panel` holds `btn_clear` labelled "Close all" and a memory summary `tv_memory_info`.
Close all was deliberately not tapped in this round because a chat backup was running.
Shell launches of WhatsApp behaved inconsistently, sometimes the chooser and sometimes the existing task.
Recents switching was reliable once the target card was centred.

Gallery attach flow.
Attach opens the same two-row sheet in both accounts.
Gallery opens an in-app grid.
Folder selection is a spinner, `gallery_spinner`, labelled "Select folder".
Quality is `hd_control_btn`, described "HD media upload quality, currently Standard".
Items are `media_item_view` images described with type, duration for videos, and date.
Tapping an item selects it in place and shows a bottom tray.
The tray holds `gallery_selected_media` with a thumbnail described "Edit", a caption field `caption`, a view once toggle, and `send_media_btn` described "Send 1 media" with `send_media_counter`.
Tapping the thumbnail opens the editor.
Editor tools are icon-only with descriptions: back "Cancel", download "Save to gallery", HD quality, crop `crop`, sticker `shape_tool_button_container`, text `text`, pen `pen`.
A swipe promo button `filter_swipe_button` reads "Edit with AI".
The editor bottom row shows recipients and a send button with id `send`.

Photo bubbles.
Outgoing: `conversation_row_image`, an `action_button` described "Forward image", `media_container` holding `image` described "Enlarge photo", then `caption`.
Incoming: `media_container` holds `image` described "Photo 117 kB" including the file size.
A "1 unread message" divider can appear above unread incoming messages when a chat is opened.

Media viewer.
Tapping a photo opens `MediaViewActivity`.
Toolbar buttons are description-only: Save, Forward, Status, and overflow, plus back.
The bottom reply bar is `quick_reactions_reply_container` holding `quick_reaction_emoji_1`, `quick_reaction_emoji_2`, and `quick_reaction_add_button` described "Reaction".
Unlike the conversation reaction pill, these nodes appear in dumps with real IDs.
Viewer overflow items: Edit, Share, Star, Show in chat, Create sticker, Ask Meta AI, Delete, Report, More.
The Save button was not tapped, to avoid duplicating a personal photo into the gallery.

Document attach flow.
Attach plus Document opens a WhatsApp picker activity, `DocumentPickerActivity`.
Rows are Browse other docs (`browseOtherDocs`), a gallery row (`document_picker_gallery_row`), a scanner row (`document_scanner_view_row`), and an audio row (`audio_browser_row`).
Browse other docs opens the system picker, package `com.google.android.documentsui`.
The system picker opens on Recent files with filter chips Images, Audio, Videos, Documents.
Its roots drawer lists Recent, Images, Videos, Audio, Documents, Download, device storage, and Drive accounts.
The drawer was visible in a screenshot but missing from the dump taken at the same moment.
Downloads search returned an error state, "Can't load content at the moment", with an hourglass illustration.
Picking a file in Recent returns to a WhatsApp preview activity.
The preview holds a caption field `caption`, a recipients row, and send button id `send`.
One tap on the WhatsApp gallery row unexpectedly opened a Messages app conversation.
The cause was not determined. Nothing was typed or sent there.
It is recorded here because a stray tap in this picker can leave WhatsApp entirely.

Document bubbles.
Outgoing row id is `conversation_row_document`.
Parts are `document_frame`, `document_info_container`, `file_size`, `bullet_file_size`, and `file_type`.
The test document was a JPEG image sent as a document, so the type read "JPG" and the size matched the photo sent earlier.

Location permission chain.
Attach plus Location first showed a WhatsApp rationale activity.
Buttons are `cancel` "Not now" and `submit` "Continue".
Continue opened the system permission dialog.
The dialog offers Precise and Approximate radio choices.
Its buttons are "While using the app", "Only this time", and "Don't allow".
After granting, a dialog warned "GPS is disabled" and asked "Show location settings?" with a single OK button.
OK opened Android Settings Location page, activity `LocationSettingsActivity`.
The master row is clickable with a `switch_widget` switch.
Turning it on reveals more rows, including Wi-Fi and Bluetooth scanning.
Back returned to the WhatsApp picker with a working fix.

Location picker.
Activity is `LocationPicker2`.
The map view is described "Google Map" and place labels are clickable views named by place.
Map controls are `full_screen` "Hide places list" and `my_location` "Move to your location".
The bottom sheet holds `live_location_btn` "Share live location" and `request_live_location_btn` "Request location".
Below them is `places_list` with a "Nearby places" header.
The first row is `send_current_location_btn`, text "Send your current location" with accuracy text such as "Accurate to 15 meters".
Place rows hold `location_icon`, `location_name`, and a full `location_description` address.

Current location bubble.
Row id is `conversation_row_location`.
Inside are `map_frame`, a clickable `thumb_button` described "Location", `location_bubble_frame`, and `map_holder` with an embedded Google Map and a "Location marker" view.

Live location flow.
Choosing Share live location first shows an explainer dialog titled through `header_logo`.
It has a "Learn more" link, Cancel, and Continue.
Continue shows a sheet on the map with a duration radio group.
Options are `duration_15_min`, `duration_60_min`, and `duration_480_min`.
The default selection observed was 8 hours, confirmed by the sent bubble label.
A comment field `comment` with hint "Add comment" and a send button id `send` sits under the durations.
The sender bubble shows `live_location_info_holder`, `live_location_label` such as "Live for 8 hours", and an empty `live_location_caption` when no comment was added.
The sender bubble also carries a `stop_share_btn` text button labelled "Stop sharing".

Contact attach flow.
The picker title is "Contacts to send".
Rows are full-width layouts described "Send contact: NAME".
The toolbar has Search.
Selecting a row marks it and shows a "1 selected" header and a selected tray.
The Next button id is `next_btn`.
Next opens a "Send contact" confirmation with one row per contact and a send button `send_btn`.

Contact bubbles.
Row id is `conversation_row_contact` with the contact name in its description.
Parts are an `action_button` described "Forward contact" and a clickable `contact_card`.
The card holds `picture`, `vcard_text` with the name, and a bottom strip `msg_contact_btn` labelled "Message".

Voice notes, recording.
A single tap on the mic does nothing visible.
Hold and release sends the note.
Slide up while holding is meant to lock recording, per the button description.
A background hold started through ADB produced a 39 second note even though a dump taken during it showed the normal compose bar.
That timing anomaly is unresolved.
The locked recording screen was captured by screenshot only, because dumps taken during a hold failed or showed the idle compose bar.
Screenshot contents, locked recording: elapsed timer, waveform, trash cancel button at bottom left, a Pause button, a green send arrow at bottom right, and a view-once toggle showing "1" at the top right of the recording bar.
Node IDs for the recording screen are unverified.

Voice note bubbles and playback.
Outgoing bubble parts are an avatar frame with `picture` and `mic_overlay`, a player view, `control_btn`, `audio_seekbar`, `audio_visualizer`, and a `description` holding duration like "0:01".
The seek bar description reads "Voice message, 0 seconds elapsed".
The tick state sits in `date_wrapper` beside the time.
Tapping play on a 1 second note finished before a playing-state dump could be taken.
Pause description and any speed toggle remain unverified.
Playback from the chat list side was not attempted.

View once.
Toggling view once the first time opens a bottom sheet explainer.
Title id is `vo_sp_title`, "View once messages give you more privacy".
Bullets state that the media disappears after it is opened, and that the recipient cannot share, forward, copy, save, or screenshot.
Buttons are `vo_sp_bottom_sheet_ok_button` "OK" and a Learn more button.
After OK, the gallery toggle description becomes "Turn off view once".
The toggle also exists in the media editor top row.
A sent view-once photo bubble is a small row, `view_once_media_container_small`, clickable.
Inside are `view_once_download_small`, `view_once_control_icon`, and `view_once_media_type_small` reading "Photo" plus an invisible character.
Opening a received view-once item was not yet studied.
The locked recording screen shows a view-once toggle for voice notes, but sending one with the toggle on was not completed.

W44. Poll creation fields are `poll_question_input` and repeated `poll_option_input` fields, with one new empty field appearing after filled options.
W45. The poll send button moves with keyboard state, so coordinates from one keyboard state fail in the other.
W46. Poll bubbles expose vote counts in descriptions and a View votes details screen with voter names and timestamps.
W47. Poll selection actions are Reply and Delete only.
W48. Message notifications carry MessagingStyle sender and text extras readable in `dumpsys notification --noredact`.
W49. Twin account notifications appear in the main shade under the clone app label.
W50. Notification actions Reply, Mark as read, and Mute share one resource ID and differ only by text.
W51. Inline shade reply uses `remote_input_text` and `remote_input_send` and clears the notification on send.
W52. Recents cards are centred one at a time. Adjacent cards peek from the edges and a horizontal swipe centres them.
W53. Recents has a Close all button with memory text. It was not tapped while a backup ran.
W54. Gallery selection happens in a bottom tray with caption, view once toggle, counter, and send button. The editor is a second screen behind the tray thumbnail.
W55. The media viewer has Save, Forward, and Status desc-only buttons, plus working quick reaction nodes with IDs.
W56. Viewer overflow includes Edit, Share, Star, Show in chat, Create sticker, Ask Meta AI, Delete, and Report.
W57. Document attach starts in a WhatsApp picker with Browse, gallery, scanner, and audio rows, then the system DocumentsUI Recent list.
W58. DocumentsUI Downloads search can fail with a load error state.
W59. Document preview has caption and recipients before send, like photo preview.
W60. Document bubbles show size and type, for example "117 kB" and "JPG".
W61. Location sending needs a chain: WhatsApp rationale, system permission, then possibly the GPS disabled dialog into Android Settings.
W62. The location picker map labels are clickable place views, and the bottom sheet holds live, request live, current location, and nearby places.
W63. Live location durations are 15 minutes, 1 hour, and 8 hours, with 8 hours observed as the default.
W64. The sender's live bubble contains a Stop sharing button.
W65. Contact sending is pick, Next, confirm, send, with ids `next_btn` and `send_btn`.
W66. Contact bubbles have a Forward contact quick button and a Message strip that opens a chat with that contact.
W67. Holding the mic and releasing sends a voice note. A tap alone does nothing.
W68. Voice note playback controls are `control_btn`, `audio_seekbar`, and `audio_visualizer`.
W69. The first view-once toggle shows an explainer bottom sheet that must be dismissed with OK.
W70. Sent view-once photo bubbles are small rows with a control icon and a type label.

## Wake, sleep, unlock, receiving, and cleanup additions, 2026-12-28 later round

Third interactive round on the same device.
The phone had disconnected from ADB at the end of the previous round and was reconnected.
Cleanup from the previous round was finished first, then the receiving study ran.
All test items were deleted again at the end of this round.
Details below are grouped by topic.

Wake and lock screen.
With the device asleep, dumpsys power reports wakefulness Asleep and the launcher is the resumed activity behind the lock.
Keyevent 224 (WAKEUP) wakes the device onto the SystemUI lock screen.
The lock screen is package `com.android.systemui`.
Notification rows on it are `expandableNotificationRow` frames.
WhatsApp grouped lines inside show `message_text` previews such as a sent voice message with its duration.
The unlock affordance is `lock_icon` with description "Unlock".
This device has no credential set.
Lock settings report credential type None for the main user, so unlock is swipe only.
Swiping up from the bottom did not dismiss this lock screen in two attempts.
The `wm dismiss-keyguard` command also had no visible effect.
Keyevent 82 (MENU) unlocked the device and landed on the launcher.
After that unlock, a sleep and wake cycle (keyevent 26 then 224) returned straight to the launcher with no keyguard shown.
The screen_off_timeout setting value is 300000, which is 5 minutes.
A device with a PIN or pattern was not available for study, so credential unlock behaviour is unverified.

Stopping live location and turning GPS off.
The sender live bubble "Stop sharing" button opens a confirmation dialog.
The dialog text is "Stop sharing live location with NAME?" with Cancel as `button2` and Stop as `button1`.
After stopping, the label in `live_location_label` becomes "Live location ended" on the sender side too.
Device Location was turned back off on the Android Settings Location page by tapping the `switch_widget` switch from On to Off.
The live sharing had been started in the previous round with the 8 hour duration.

In-app camera.
Attach plus Camera asks for the system camera permission the first time.
The permission dialog buttons are "While using the app", "Only this time", and "Don't allow".
The camera activity is `com.whatsapp/.camera.ui.CameraActivity`.
Its controls are `close_camera_btn` "Close", `gallery_btn` "Gallery", `switch_camera_btn` "Switch to front camera", and `flash_btn` described "Flash off".
The shutter `shutter` description reads "Shutter, Button. Double tap to take a picture, double tap and hold to start recording, release to stop recording."
Mode tabs are `camera_mode_video_tab` "Video" and `camera_mode_video_note_tab` "Video note".
A film strip of recent media thumbnails sits above the shutter.
Tapping the shutter opens the same editor used for gallery photos.
The editor there carries `filter_swipe_button` "Edit with AI", `add_button` "Add media", `view_once_toggle`, a recipients layout, and send button `send`.
Editor tool descriptions are "Cancel", "Save to gallery", "HD quality, off", "Crop and rotate", "Add a sticker", "Add text", and "Draw", with ids `back`, `download_button`, `media_upload_quality_settings`, `crop`, `shape_tool_button_container`, `text`, and `pen`.
Leaving the editor with its top left icon returned to the camera activity, and a further back press returned to the conversation.
The captured photo was not sent.
No discard confirmation dialog was observed.
Camera video recording and video note capture were not exercised.

Voice note playback state.
Tapping play on a 55 second incoming note started playback.
Screenshots during playback show a pause icon in place of the play triangle.
The elapsed counter under the waveform counts up, for example 0:18 part way through.
The waveform knob moves along the wave and turns blue.
A speed pill appears on the right side of the bubble where the sender avatar sits when idle.
The pill shows "1x" at first.
Tapping the pill cycles the speed, observed changing to "1.5x".
The pill stays visible after pausing, still showing the chosen speed while the bubble shows the play triangle again.
After the note finishes, the play triangle returns and the knob rests at the end of the wave.
The duration text still shows the total length.
Accessibility dumps during conversation playback are stale.
The `control_btn` description stayed "Play voice message" and the `audio_seekbar` description stayed "Voice message, 0 seconds elapsed" while the note was audibly playing.
The speed pill and the pause state do not appear in dumps at all.
Only screenshots show the playing state.
In the view-once voice viewer the seek bar description did update during playback, reading "Voice message, 15 seconds elapsed" with the duration text beside it.
That inconsistency between the conversation player and the viewer player is recorded as observed.

Sending view-once voice and video.
In the locked recording screen the view-once toggle showing "1" sits at the top right of the recording bar.
Tapping it applies view once to the recording.
A toast confirms "Voice message set to view once".
Sending then produces a small sender bubble with `view_once_media_type_small` reading "Voice" plus an invisible character.
A view-once video sent from the gallery produces the same small sender bubble with type "Video".
There is no view-once option for text messages.
The compose bar has no such toggle, and the toggle appears only in the gallery tray, the media editor, the camera, and the voice recording bar.

Receiving view-once items.
The incoming large bubble row is `conversation_row_view_once_media_incoming`.
Its container `view_once_media_container_large` is clickable with a spoken description like "View once photo, 117 kB, 11:33" or "View once video, 1.5 MB, 12:57".
Inside are `view_once_download_large`, `view_once_control_icon`, `view_once_media_type_large` reading Photo, Voice, or Video, and `view_once_file_size`.
The first tap downloads the media instead of opening it.
After that tap the download icon changes to the view-once circle icon, the size line disappears, and the container description loses the size.
The second tap opens the viewer.
View-once photos and videos open in `MediaViewActivity`, the same activity as normal media.
The view-once toolbar has only Back, a title holder, an "About view once" button, and the overflow button.
There are no Save, Forward, or Status buttons like the normal media viewer.
The quick reactions reply bar at the bottom is the same as in the normal viewer.
View-once voice notes open in `ViewOnceViewerActivity`, not in the media viewer.
That screen has `view_once_viewer_layout`, a back button, `menu_view_once_info` "About view once", an overflow item "More options", and `view_once_fragment_container` holding its own `control_btn` and `audio_seekbar` player.
The "About view once" button opens a bottom sheet.
The sheet title id is `vo_sp_title` and reads "This is a view once photo so it's more private".
Its bullets are `vo_sp_first_bullet_summary` "It will disappear from the chat after you close it." and `vo_sp_second_bullet_summary` "You can't share, forward, copy, save, or take a screenshot of it."
Buttons are `vo_sp_bottom_sheet_ok_button` "OK" and a Learn more button, under a drag handle `wds_bottom_sheet_handle_view`.
Screenshots taken inside any view-once viewer come back as zero byte files.
Screencap is blocked there for photo, video, and voice viewers alike.
Conversation screenshots elsewhere are unaffected.
The view-once viewer overflow menu has only two items, Delete (`menuitem_media_view_delete`) and Report (`menuitem_media_view_report_message`).
The normal media viewer overflow has nine items.
The video viewer exposes `video_view`, `video_frame`, and `subtitles` nodes.
Its `controlView` and `playback_control_root` frames contain no child nodes in dumps, even after tapping the frame to show controls.
Closing a viewer after opening consumes the item.
The bubble shrinks to a small row, `view_once_media_container_small`, which is not clickable.
Its type text becomes "Opened" and the text renders grey and italic.
The sender side bubble also flips to the same small "Opened" row once the recipient opens it.
No way to reopen was observed, because the small row takes no clicks and long-pressing it only enters selection mode.

Receiving other bubble types.
Tapping a received current location bubble `thumb_button` "Location" leaves WhatsApp.
It opens the system resolver activity with the installed map and travel apps as choices.
No default is preselected, so a tap on the bubble alone does not open a map.
Tapping a received live location bubble `thumb_button` "Live location" stays inside WhatsApp.
It opens `GroupChatLiveLocationsActivity2` with a full screen Google Map, a marker view described "Location marker for NAME", an overflow button, and Back.
Tapping a received contact card `contact_card` stays inside WhatsApp too.
It opens `ViewSharedContactArrayActivity`.
That screen shows `primary_action_btn` holding `title_tv` with the number and `subtitle_tv` "Mobile".
Beside it are `secondary_action_btn` "Voice call NAME" and `third_action_btn` "Video call NAME".
A received document first needs its `control_btn` "Download" tapped.
After downloading, the download button disappears from the bubble.
Tapping the downloaded document frame then opens the system resolver activity with external viewer apps.
The incoming document bubble shows the same `file_size` and `file_type` parts as the outgoing one.

Selection mode and delete dialogs.
Long-pressing any bubble enters selection mode.
The top bar becomes `action_mode_bar` with the count in `action_bar_title` and an `action_mode_close_button`.
Its action buttons are description-only Buttons named Reply, Star message, Delete, and Forward, told apart only by their descriptions and bounds.
Button positions shift with the selection.
For a single text message the order left to right is Reply, Star, Delete, Forward.
When the selection includes a location bubble, Reply disappears and Star, Delete, and Forward slide right.
With seven or eight messages selected, only Delete remains, at the far right.
A tap aimed at the Delete slot from a different selection shape hit Star instead and starred two messages, which then showed a star glyph beside their times.
Delete dialogs differ by batch composition.
A batch of only incoming messages shows "Delete N messages?" with a Delete for me button.
A batch of only own messages shows the same title with "Delete for everyone" stacked above "Delete for me".
A mixed batch of own and incoming messages offers only Delete for me.
Single incoming delete titles the dialog "Delete message from NAME?".
Single own delete titles it "Delete message?".
When the batch contains gallery media, the dialog adds `delete_media_checkbox` labelled "Also delete media in this chat from the device gallery".
The checkbox was left unchecked in every cleanup batch, so gallery originals stayed in place.
Delete for everyone converts the sender bubbles into `conversation_row_revoked` placeholders reading "You deleted this message", and the other side reads "This message was deleted".
Those placeholders cannot be removed.

Cleanup performed at the end of this round.
On the main account, today's received test items were deleted for me in batches of 3, 8, and 2, plus the view-once video on its own.
That covers the normal photo, the document, both locations, the contact card, three voice notes, two view-once photos, the view-once voice note, and the older clone text and shade reply text.
On the clone account, its own sent items were deleted for everyone in batches of 3, 7, 1, and 1, plus the view-once video.
Its received copy of the shade reply was deleted for me.
Revoked placeholders remain on the clone side where its sends were deleted for everyone.
The group poll from the previous round had already been deleted for everyone.
Live location sharing was stopped and device Location was turned back off.
Older real messages in both chats were left untouched.

Recents card menu.
The centred card "More" button `oplus_task_header_menu_button` opens an Oplus launcher popup menu.
Its rows are plain linear layouts with a `text` label and no resource ids.
The items are Lock, Split screen, and Manage.
None of them was tapped.

Account switching by shell launch.
Launching the main account home activity with `--user 0` lands on the system chooser activity.
The chooser items are `resolver_item_name` "WhatsApp" and "WhatsApp (Clone)".
Tapping the main item opens the existing main task at its chat list.
The same applies with `--user 999` for the clone item.

W71. Wakeup keyevent 224 moves from asleep to the lock screen. Menu keyevent 82 unlocked this credential-free device when swipes and dismiss-keyguard failed.
W72. After a first unlock, sleep and wake returned straight to the launcher with no keyguard on this device.
W73. The sender live bubble Stop sharing path is confirm dialog, then the label becomes "Live location ended".
W74. The in-app camera shutter description spells out tap for photo and hold for video, and the editor after capture matches the gallery editor.
W75. Conversation voice playback state is invisible to accessibility dumps. Pause icon, elapsed counter, and speed pill appear only in screenshots.
W76. The playback speed pill starts at 1x, cycles on tap (1.5x observed), and persists on the paused bubble.
W77. The view-once voice player seek bar description updates during playback, unlike the conversation player.
W78. Received view-once items need two taps to open: first downloads, second opens the viewer.
W79. The view-once media toolbar drops Save, Forward, and Status, keeping only About view once and overflow. Its overflow has only Delete and Report.
W80. View-once voice opens in its own viewer activity with an info button and its own player.
W81. Screencap returns zero byte files inside every view-once viewer.
W82. An opened view-once bubble becomes a small non-clickable "Opened" row on both sides.
W83. There is no view-once text message. The toggle exists only for media and voice recording.
W84. Received current location and downloaded documents leave WhatsApp through the system app chooser. Live location and contact cards open in-app screens.
W85. Selection action button positions shift with selection size and type, so a fixed coordinate can hit Star instead of Delete.
W86. Delete dialogs branch by ownership: everyone only for all-own batches, for-me for incoming and mixed batches, with an optional gallery media checkbox when media is included.
W87. The recents card More menu is Lock, Split screen, and Manage, with no resource ids on its rows.
W88. Shell launches per user land on the system chooser, and tapping the account item opens that account's existing task.

## Not captured

Removing a reaction by tapping it again.
The plus button full emoji picker from the reaction pill.
A delivered-but-unread Message Info screen with a Delivered section.
Node IDs for the locked voice recording screen. Only a screenshot was captured.
View-once items opened a second time. The small Opened row takes no clicks, so no reopen path was found to test.
Credential unlock on a device with a PIN, pattern, or biometrics. This device has none set.
Camera video recording and the video note tab.
Video playback control nodes. The control frames expose no children in dumps.
Payments flows beyond their entry buttons.
QR code scanning.
Placing or receiving a call.
Group creation screens. Group info was captured, creation was not.
Status viewing and posting screens.
Meta AI chat screens.
Business account screens.
Edit profile and username screens.
Deep screens under Settings rows such as Privacy and Chats settings.
Scroll behaviour beyond one swipe in long lists.
Recents card swipe-to-close, the Split screen and Manage and Lock menu actions, and Close all behaviour. Close all was deliberately not tapped while a backup ran.
Mark as read and Mute notification actions. Reply was captured.
WhatsApp backup screens and progress. A backup was running on the device during an earlier round and was left alone.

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
27-media-start to 27-poll-deleted2: poll create, send, vote, details, and delete, including the poll info detour.
28-clone-mainchat: clone account chat with the main number.
28-notification-dumpsys: notification records while a clone message arrived, local only.
28-shade: notification shade with main and clone rows.
28-shade-reply: inline reply field in the shade.
28-clone-after-shadereply: clone chat list preview after the shade reply.
29-gallery and 29-gallery2: gallery grid in group and one-to-one chats.
29-photo-editor: editor tool buttons.
29-gallery-tray and 29-caption-typed: selection tray with caption entered.
29-photo-sent-clone: outgoing photo bubble with caption.
30-recents to 30-recents4: recents cards, switching between accounts by centred card taps.
30-photo-viewer and 30-photo-viewer2: media viewer toolbar and quick reactions.
30-viewer-overflow: media viewer overflow menu.
31-doc-picker: WhatsApp document picker rows.
31-doc-system and 31-doc-roots: system picker recent list and roots drawer screenshot.
31-doc-downloads: Downloads folder grid.
31-doc-search and 31-doc-search2: Downloads search load failure.
31-doc-confirm and 31-doc-captioned: document preview with caption.
31-doc-sent-clone: outgoing document bubble.
32-location-perm: system location permission dialog.
32-location-settings and 32-location-on: Android Settings location page off and on.
32-location-picker3: location picker map and bottom sheet.
32-location-sent-clone: outgoing current location bubble.
32-live-duration and 32-live-duration2: live location explainer and duration sheet.
32-live-sent-clone: outgoing live location bubble.
33-contact-picker to 33-contact-sent-clone: contact picker, selection, confirm, and sent card bubble.
34-voice-recording: idle compose after a tap, no recording.
34-voice-locked: sent voice note bubble after hold and release.
34-voice-playing: play tap on a 1 second note.
35-viewonce-gallery to 35-viewonce-sent-clone: toggle, explainer sheet, on state, sent view-once photo bubble.
35-voiceonce-mode: screenshot of the locked recording screen with view-once toggle visible.
36-lock-screen to 36-relock: lock screen notifications, wake, swipe attempts, MENU unlock, and sleep plus wake back.
37-clone-stop-find to 37-stopped: clone chat live bubble and the stop sharing confirmation.
37-gps-page and 37-gps-off: Settings Location page switching the master switch off.
38-camera and 38-camera2: camera permission dialog and camera screen controls.
38-camera-shot: editor after a shutter tap.
38-camera-cancel and 38-after-camera: leaving the editor and returning to the conversation.
38-voiceonce-rec: screenshot of the locked recording screen before sending.
38-vo-photo-on to 38-vo-photo-sent2: view-once photo toggle, explainer sheet, and sent bubble.
38-vo-voice-rec and 38-vo-voice-sent: locked recording with the view-once toast, then the sent small Voice bubble.
39-main-switch-try and 39-main-list: system chooser and main chat list after switching accounts.
39-main-selfjio and 39-main-bottom: received items in the main account from top and bottom positions.
39-voice-playing and 39-voice-playing2: dumps during playback showing stale player state, with screenshot 39-voice-playing.png showing pause, elapsed, and the 1x pill.
39-voice-speed: screenshot showing the pill cycled to 1.5x.
39-vo-voice-open and 39-vo-voice-playing: view-once voice viewer, its player, and the zero byte screenshot.
39-vo-voice-after: the small Opened bubble after consumption.
39-vo-photo-open2: view-once photo opened in the media viewer with the reduced toolbar.
39-vo-about: About view once bottom sheet.
39-vo-overflow: view-once viewer overflow with only Delete and Report.
39-recv-top: received location, live location, contact, and voice rows.
39-location-open: system chooser after tapping a received current location.
39-live-open: in-app live map for a received live location.
39-contact-open: shared contact screen after tapping a received contact card.
39-recv-doc2, 39-doc-downloaded, and 39-doc-open: document download state and the system chooser on open.
40-del-photo-sel to 40-after-del2: main side multi-select batches, the star-by-mistap, and delete dialogs.
41-resume-chooser to 41-after-del: resuming after a pause, re-selecting the last 2 items, and deleting them.
42-clone-switch to 42-after-del4: clone side delete-for-everyone batches and final cleanup state.
43-vo-video-attach to 43-vo-video-sent: gallery video picked, view-once toggled on, and sent small Video bubble.
43-main-bottom and 43-vo-video-dl: incoming view-once video bubble before and after download.
43-vo-video-open2 and 43-vo-video-controls: video viewer nodes with a zero byte screenshot, and the empty control frames.
43-vo-video-after: the small Opened row after the video was opened.
43-del-main-sel to 43-after-main-del: deleting the opened video on the main side.
43-clone-chat to 43-after-clone-del: deleting the video for everyone on the clone side.
44-recents and 44-recents-more: recents cards and the card More menu with Lock, Split screen, and Manage.
Screenshots: 01-home.png, 04-chat.png, 20-react-bar.png, 20-reacted.png, 21-message-info.png, 30-photo-tap.png, 30-recents.png, 31-doc-roots.png, 31-doc-search2.png, 32-location-picker3.png, 35-voiceonce-mode.png, 38-voiceonce-rec.png, 39-main-bottom.png, 39-voice-playing.png, 39-voice-speed.png, 39-vo-voice-after.png, 39-vo-photo-open.png, 40-del-dialog1.png, local only.
Zero byte screenshots where screencap was blocked: 39-vo-voice-open.png, 39-vo-photo-open2.png, 43-vo-video-open2.png.
