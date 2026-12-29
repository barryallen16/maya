# Instagram accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.instagram.android`, the official build.
Three accounts belonging to the device owner were logged in on this device during the study.
The notes call them account A, account B, and account C.
All test actions used only these three accounts.
Like and comment testing used a test post created on account A and later deleted.
No other person's post, story, or reel was liked or commented on during the study.

## Dump reliability on video screens

`uiautomator dump` often fails on screens with playing video.
The device error is "could not get idle state".
When that happens the capture tool raises a ValueError or leaves an older dump file in place.
Pausing the video first worked once, in the DM reel viewer.
The Reels tab rail and the reel share sheet could not be dumped and were read from screenshots.
Any fact that came only from a screenshot says so in the text below.

## Account switching

The Direct inbox title is `igds_action_bar_title`, a Button showing the active account name with a chevron.
Tapping it opens the account switcher sheet.
Each account row is a ViewGroup named by its username.
The active row carries the selected flag.
A row description can append a chat count, such as "1 chat and 2 more".
Rows for adding an account sit at the bottom of the sheet.
Switching accounts lands on the new account's Home tab, not back in Direct.
A promo dialog can appear right after a switch.
One observed promo advertised a new camera with "Try it" and "Not now" buttons.
Another promo, seen on account B, announced that notes can now be liked without sending a DM, with a single "OK" button (`primary_button`).

## Home feed

The stories row sits under the top bar.
Each story circle is described with the owner name, a position count, and a seen state.
A post header has `feed_header_avatar_tap_target`, `row_feed_photo_profile_name` with the username, and `media_option_button` described "More actions for this post".
Followed-post headers also carry a secondary label line.
The media frame `row_feed_photo_imageview` is described like "Photo by <user>, N likes, M comments".
Action row ids are `row_feed_button_like`, `row_feed_button_comment`, and `row_feed_button_save`.
The like button description reads "Like" and changes to "Liked" with the selected flag after liking.
The save button reads "Add to Saved".
A share row next to them is described "Send post. Button. Double tap to choose who to send this post to."
Long captions truncate behind a "more" tap target.
The bottom pivot bar uses the centre `direct_tab` frame for Direct messages.
When unread mail exists, the tab description becomes "Message, N unread message".

## Comments sheet

Tapping the comment button opens a bottom sheet over the post.
The sheet title is `title_text_view` with text "Comments".
An end nav button `bottom_sheet_end_nav_button_icon` is described "Show comment controls".
The composer is `layout_comment_thread_edittext_multiline` with hint "Comment as <active account>".
A quick emoji row sits above the composer.
Composer side buttons are `comment_composer_media_picker_button` "Media" and `comment_composer_animated_image_picker_button` "GIF".
After typing, a post button `layout_comment_thread_post_button_icon` appears at the right of the composer, described "Post".
The count text above the post updates after posting.
An own comment row is described as "<user> said <comment text>" with a "Reply" button under it.
Long-pressing an own comment opens a context menu with `context_menu_item` buttons Pin, Share, and Delete.
Tapping Delete removed the comment with no confirmation dialog.

## Creating a post on the test account

The Create button asks for media permission the first time, with "Allow" and "Don't allow" choices.
The picker has POST, STORY, REEL, and LIVE tabs.
The crop screen shows a suggested-audio pill and a filter row.
The caption screen has Poll and Prompt chips.
Caption screen rows include Add audio, Tag people, Add location, and Add link.
Publishing shows a confirmation that the post was posted.
Profile grid cells are `image_button` nodes described "Photo by <user> at Row N, Column N".

## Own post options and delete

The own post "More actions for this post" menu opens a bottom sheet.
The top row has Save and QR code buttons.
List rows use `control_option_text` with these labels in order: Create a cutout sticker, Share to Facebook, Archive, Hide like count, Hide share count, Turn off commenting, Edit, Adjust preview, Pin to your main grid, Delete.
Tapping Delete opens an alert dialog.
The headline `igds_alert_dialog_headline` reads "Delete Post?".
The subtext explains that the post can be archived instead and only the owner will see it.
The primary button `igds_alert_dialog_primary_button` reads "Delete".
The cancel-styled button `igds_alert_dialog_cancel_button` reads "Archive".
After deleting, a dialog explains that deleted photos and videos can be restored for 30 days and stories for 24 hours from Your activity.
That dialog has `auxiliary_button` "Learn more" and `negative_button` "Close".
The test post was deleted this way and no longer appears in the grid.

## Profile tab

The profile header shows post, follower, and following counts.
Edit profile and Share profile buttons sit under the counts.
A Discover people carousel can sit under the header buttons.
Grid cells follow the photo description pattern given above.

## Direct inbox

Direct opens as a main tab page with its own bottom pivot bar, or as a modal with a back button, depending on entry point.
The action bar shows the account title button described above.
An end action button described "New Message" (a pencil icon) sits at the top right.
A search row `search_row` with hint "Search" sits below the action bar.
A notes row sits under search, with `pog_root_view` buttons described "Your note, <note text>" for the active account and plain notes for followed accounts.
The note name label under each avatar is `pog_name`.
Section headers read "Messages" on the left and "Requests" on the right.
Thread rows fill the width and open the thread on tap.
An inner `avatar_container` is separately clickable.
Unread rows are described "<name>, unread, N new messages, <relative time>".
Read rows whose last event was the active account's own send are described "<name>, Sent <relative time>".
Read rows whose last event came from the other side preview the message text or a reel share.
Reel previews read "Sent a reel" for an own send and "Sent a reel by <user>" for an incoming one.
Muted threads carry a mute symbol in the preview text.
A banner can appear above the thread list with `banner_action` "Decide who can message you" and a `permissions_choice_button_mid` "Delete all" row at the bottom.
An "Accounts to follow" section with `igds_people_cell` rows and Follow buttons (`igds_button`) can appear below the threads on some accounts.

## New message and recipient picker

New Message opens a modal activity titled "New message".
The recipients row has `direct_new_chat_to_field` "To:" and `recipients_container` holding the search field `search_edit_text`.
The first entry below the field is Group chat, `direct_ff_group_chat_entry_point` with `ff_group_chat_item_title` "Group chat".
A "Suggested" section (`header_text`) lists people as full-width Buttons.
Each suggestion row shows `row_user_primary_name` and `row_user_secondary_name`, plus a `recipient_typeahead_add` cross described "Dismiss suggestion" at the right edge.
Typing in the search field filters people by name or handle.
Search results can also match an existing group conversation by a member's name.
Such a group result shows the group name as primary text and the member list as secondary text.
Tapping a person adds their username as a chip in the recipients row.
With one person selected, an existing 1:1 thread loads below the picker action bar if one exists.
In that state the action bar title stays "New message" and the thread composer is already usable.
With people selected for a group, a create button appears instead, covered in the next section.

## Group creation

The Group chat entry opens a group form in the same modal.
An optional name field sits at the top inside `group_name_form_field`.
The field container `prism_form_field_container` shows the inline label "Group name (optional)".
Typing a name adds a clear-text `state_icon` at the field right.
Below the name field is a search row with `search_edit_text`.
An entry `direct_open_group_invites_entry_point` offers open group invites.
A Suggested header and person rows follow, in the same shape as the picker.
Selected people appear as removable chips above the list.
Each chip is described "Remove <name> from group".
Once at least one person is selected, a bottom button `create_chat_button` "Create group chat" appears.
Creating the group opens the new thread directly with no extra confirmation.
The thread title shows the chosen group name.

## Group thread screen

The action bar has a back button, `avatar_container`, and `thread_title_container` holding `thread_title`.
Audio call and Video call icon buttons sit at the right edge.
A new group starts with a null state: stacked member avatars (`user_avatar`), the group name (`other_user_full_name_or_username`), and a "Change name and image" link (`change_name_and_photo`).
Four round null-state buttons sit below: `null_state_item_1` Invite link, `null_state_item_2` Add people, `null_state_item_3` Share, and `null_state_item_4` Theme.
Labels sit in `null_state_action_item_text` under each button.
A system line records creation as `message_action_log` with text "<creator> created the group chat.".
Invite link, Add people, and Share were not opened in this study.
Theme opened a Customize sheet instead.
The Customize sheet has `customize_chat_title` "Customize", a Theme row, theme preview cells, and bottom buttons `customize_chat_preview_button` "Preview" and `customize_chat_apply_button` "Apply".
Preview and Apply were not tapped.
If an invited account does not follow the creator, the first open shows a bottom accept banner.
The banner text asks to accept a message request from the creator and explains that accepting enables group calls and read receipts.
Its buttons are Leave, Delete, and Accept.
Tapping Accept dismisses the banner and enables the composer.
The message list is `message_list` inside `message_list_refresh_container`.
A date and time stamp sits above the first message group.

## Composer in a thread

The composer container is `row_thread_composer_container` at the bottom of the thread.
The text field is `row_thread_composer_edittext` with hint "Message...".
The left shortcut slot holds `row_thread_composer_button_camera` "Camera" in the idle state.
While typing, the left shortcut slot shows `row_thread_composer_button_sticker_shortcut` "Sticker" next to the text field.
Idle right-side buttons are `row_thread_composer_voice` "Voice message, press and hold to record", `row_thread_composer_button_gallery` "Gallery", `row_thread_composer_button_sticker` "Stickers", and `row_thread_composer_button_overflow` "More options".
Typing replaces the voice slot with `row_thread_composer_send_button_container`.
The send button background `row_thread_composer_send_button_background` and its icon are both described "Send".
The same composer ids appear in group threads and 1:1 threads.

## Sending and reacting in the test group

A sent text appears as a right-aligned bubble for the sender and a left-aligned bubble for the other accounts after they switch in.
Long-pressing a text bubble opens `reactions_container`.
On first use it shows `long_press_nux` text "Tap and hold to super react".
The row `emoji_reaction_row` holds six ImageViews described "<emoji>Reaction".
The observed order is heart, laughing face, surprised face, sad face, angry face, thumbs up.
A `customize_icon` described "See all emoji" sits at the row right end.
Tapping an emoji attaches a reaction pill under the bubble.
The pill shows the emoji, small avatars of who reacted, and a count when more than one account reacted.
Reacting to your own message works and is allowed.
Account B reacted to account A's group text, and the pill then showed two reactions.
Heads-up notifications can combine events, for example a reaction line and a "Sent a reel" line in one notification for the same group.

## Sharing a reel into a chat

The reel rail Send button is a paper plane icon with no text label in screenshots.
Tapping it opens the share sheet over the reel.
The share sheet has a disclosure line `link_tracking_disclosure_text_view` about links being unique to the sender, with a "Learn more" link.
A search field at the top searches people only.
Typing a group name in that search returned no results in the test.
A suggested grid sits below the search field.
People appear as round tiles with name labels.
A recent group conversation appears as its own tile with stacked member avatars and the group name as its label.
Selecting people tiles marks them and changes the bottom button to "Send separately (N)".
Selecting the group tile shows a check badge on the tile.
With a group tile selected, the bottom button is a plain "Send" with an optional "Write a message..." field above it.
The sheet bottom row has Copy link, Meta AI, Add to story, WhatsApp, and Share actions.
These sheet details come from screenshots because dumps failed on the playing reel behind the sheet.
Sending closes the sheet, returns to the reel, and shows a faint "Sent" label at the centre.
The reel arrives in the thread as `reel_share_item_view`.
The card overlays the reel creator's avatar and handle at the top.
It shows a play triangle in the centre and a small reels icon at the bottom left.
`direct_reel_share_legibility_gradient_footer` covers its bottom edge.
A grey prompt "Try saving to a collection in chat" can appear under a reel card in a group.

## Reacting to a shared reel

Long-pressing the reel card in the thread did not open the reaction bar in the test.
Double-tapping the card opened a full-screen DM reel viewer.
The viewer header has a Back ImageView, `sender_profile_pic`, and `sender_username_or_fullname`.
The sender line reads "You" with a relative time when the active account sent the reel.
A "Create a reel" plus ImageView sits at the top right.
Rail ids from a dump taken while the reel was paused: `like_button` "Like", `comment_button` "Comment", `direct_share_button` "Share", `save_button` "Save", `clips_ufi_more_button_component` "More".
A mute button `clips_mute_button` toggles sound and reads "Turn sound off" while playing.
The author row has `clips_author_profile_pic`, `clips_author_username`, and `inline_follow_button` "Follow".
A "See more" caption area sits under the author row.
The bottom reply bar holds `reply_bar_edittext` with hint "Reply to <sender>".
It reads "Reply to yourself" when the active account sent the reel.
Three quick emoji Buttons `item_emoji` sit at the bar right: heart, laughing face, surprised face.
A plus button `reply_bar_reaction_sheet_button` is described "Open emoji reaction sheet".
Tapping a quick emoji sends a reaction to the reel message.
A centre toast reading "Reaction sent" confirms it.
The reel card in the thread then shows a pill under it with the emoji and the reacting account's avatar.
The quick emoji did not change the rail like button, which stayed unliked.
The rail like button was not tapped anywhere in this study.
Typing in the viewer reply bar was not tested.

## Replying to a message

Swipe right on an incoming bubble starts a reply to that message.
A reply bar appears inside `message_composer_reply_bar_container` as `message_reply_bar`.
`quoted_message_info` reads "Replying to <sender>".
`quoted_message_subtitle` shows the original message text.
`close_reply_bar_icon` "Cancel replying to the message" sits at the bar right.
The composer stays below the reply bar with the same edittext id.
After sending, the thread shows a small grey line "You replied to <sender>".
Under that line sits the quoted message in a dimmed bubble.
The reply itself follows as a normal bubble.
Replying to an own message by swipe was tried earlier without a confirmed reply bar.
The confirmed path is swipe right on an incoming message.

## One-to-one chat

A 1:1 thread uses the same action bar pattern as a group thread.
The title differs by account data.
One side showed only the other account's username as `thread_title`.
The other side showed the full name as the title with the username as a smaller subtitle line.
Audio call and Video call icons sit at the right edge, as in groups.
Existing history opens scrolled to older messages.
Scrolling down through the history reaches the newest messages at the bottom.
A divider line "New messages" separates older history from unread messages, with date stamps between groups.
Reel share cards in a 1:1 thread carry two floating round buttons at the card left.
Their ids are `forwarding_shortcut_button` "Forward message" and `message_riff_cutout_shortcut_button` "Riff cutout icon".
These shortcuts were not tapped.
Composer ids match the group thread set exactly.
No Seen or Delivered text was observed under the last bubble before the other account opened the thread.
The inbox row for a 1:1 thread uses the other person's full name when one is set.
Two-way test: account B sent a direct text to account A.
Account A later opened the thread, saw the incoming bubble, and replied the same way.
Both sends used the standard composer and Send button.

## Disappearing messages variant

One 1:1 thread was in disappearing mode from account A's view.
Its composer hint reads "Disappearing message..." instead of "Message...".
A system notice in the thread says disappearing messages are turned on and that new messages and reactions disappear 24 hours after everyone has seen them.
The notice ends with a "Change" link.
The same notice was not visible in account B's view of the thread.
A hint line "Tap and hold to react" appeared under the newest incoming bubble in that thread.
Sending worked normally in this mode with the same composer and Send button.
The Change flow was not opened.

## Notifications (structural)

Heads-up notifications from Instagram arrived while another account was on screen.
One heads-up combined a reaction event and a reel event for the same group.
The notification title pattern is the app name, the receiving account, the conversation name, and a relative time.
Tapping a notification through was not tested in this round.

## Not captured in this study

Search and Explore tab screen.
Profile overflow menu and the Instagram settings list behind it.
Activity inbox behind the heart icon on Home.
Stories viewer, beyond seeing stories in the Home row.
Reels tab hierarchy, due to the idle-state dump failure.
The "See all emoji" picker and the emoji reaction sheet behind the plus in the DM reel viewer.
Long-press menu items in Direct beyond the reaction bar, such as copy, forward, delete, or unsend.
Forward message and Riff cutout shortcut actions in 1:1 threads.
Invite link, Add people, and Share actions from the group null state.
Theme Customize Preview and Apply outcomes.
Audio and video calls.
Voice messages, gallery sends, and sticker sends in Direct.
The disappearing messages Change flow.
Replying to a reel from the DM reel viewer reply bar.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-home to 06-feed-state: Direct inbox on account A, account switcher, Home feed.
07-picker to 10-posted: creating the test post on account A.
11-profile to 16-after-delete: profile, own post like, own comment, comment delete, post options, post delete.
17-inbox to 19-group-sent: new message entry, group creation, first group text from account A.
20-react-bar to 21-reply-bar: reaction bar on a group text, early swipe-reply attempt.
22-switch2 to 23-share-groupsearch: switch to account B, first reel share attempt with separate sends, group name search with no results.
24-share-reset to 26-acct2-reacted: group accept banner on account B, account B group text, account B reaction.
27-inbox-acct2 to 29-reel-sent: inbox promos, Reels tab, share sheet, group tile selected, reel sent to the group.
30-inbox-group to 32-reply-sent: group thread with the reel card, DM reel viewer, quick emoji reaction, swipe reply sent.
33-new-message to 37-last: 1:1 direct chat in both directions, switch back to account A, disappearing mode thread, reply sent.
