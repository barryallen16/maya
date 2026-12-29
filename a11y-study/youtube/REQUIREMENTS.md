# YouTube accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `app.morphe.android.youtube`, the Morphe patched build the owner uses daily.
The official package `com.google.android.youtube` is installed on this device but disabled by user action (enabled state 3), so it has no launcher activity and cannot be opened.
Morphe is a patched build of the official app, so node IDs and layout come from the official code.
The Settings screen has a Morphe-only section at the top, and system dialogs name the app "YouTube Morphe".
Dialogs in this study that say YouTube Morphe would say YouTube on the official build.

## Home feed

The activity is the single watch-while activity with fragment panes for each tab.
The toolbar holds the `youtube_logo` image, `media_route_button` described "Cast. Disconnected", `menu_item_view` "Notifications, N" with a `new_content_count` badge text, and `menu_item_view` "Search".
Below the toolbar sits a chips bar.
Its first item is a compass ViewGroup described "Explore menu".
The chips themselves are `chip_cloud_chip_modern_text` texts in clickable rows, observed: All (selected), New to you, Hyped, Podcasts.
The feed is a scrolling list of video rows.
Each row is one large clickable ViewGroup whose description packs the whole metadata.
The row description pattern is "TITLE – DURATION – – CHANNEL, verified - VIEWS - AGE – play video".
Verified channels include the word verified in the description.
Inside each row are two small buttons.
`Go to channel NAME` opens the channel page.
`Action menu for TITLE` opens the video action sheet.
A row can also autoplay a muted inline preview while it sits at the top of the feed.

## Video action menu

The three-dot button on any feed row opens a bottom sheet list.
Rows are Buttons with empty ids, told apart by `list_item_text` labels.
Observed items in order: Play on a different device, Play next in queue, Play last in queue, Save to Watch Later, Save to playlist, Download, Share, Not interested, Don't recommend channel, Report.
A back keyevent dismisses the sheet.
Tapping the scrim above the sheet did not dismiss it in one attempt, while the back key did.

## Watch page

Opening a video replaces the feed with the watch page inside the same activity.
Tapping a video row first tries to expand into the full watch page.
In this build the player often settles into the minimised ("floaty") miniplayer over the feed instead, and dragging the miniplayer up expands it.
The minimised player bar is `floaty_bar_controls_view` described "Minimised player".
It carries `floaty_bar_time_bar_view` as a SeekBar whose description reads like "1 minute 36 seconds of 4 minutes 50 seconds".
Its buttons are `modern_miniplayer_overlay_action_button` described "Pause video" or "Play video", and `modern_miniplayer_close` described "Close minimised player".
Back from the watch page returns to the feed with the minimised player still playing.
The miniplayer seek bar bounds sit at the bottom right, so taps aimed at the feed bottom can hit the player instead.

### Player controls overlay

Controls appear over the video when the player area is tapped, then fade.
They are often missing from dumps taken a few seconds later, so the overlay was captured by screenshot and by one late dump.
Top row, left to right: `player_collapse_button` "Minimise", `autonav_toggle` holding Switch `autonav_toggle_button` described "Auto-play is off" or on, `player_mdx_entry_point_button` "Cast", `player_subtitle_button` "Captions", `player_overflow_button` "More options".
Centre row: `player_control_previous_button` "Previous video", `player_control_play_pause_replay_button` "Play video" or "Pause video", `player_control_next_button` "Next video".
Bottom left: `timestamps_container` described "2 minutes 24 seconds elapsed of 4 minutes 49 seconds".
Tapping the timestamps likely toggles remaining time.
Bottom right: `fullscreen_button` "Enter full screen".
The seek bar is a SeekBar with no resource id, full width under the video, description "2 minutes 23 seconds of 4 minutes 49 seconds".
Chapter titles appear as a pill over the seek bar area in screenshots.
Player control descriptions update live, unlike the WhatsApp voice player.

### Title, channel, and actions

Under the player sits an info block (title, views, age).
Then a channel row: avatar and name ViewGroup described "CHANNEL N subscribers", plus a `Subscribe to CHANNEL.` pill when not subscribed.
The action row holds four pills.
Like is a ViewGroup described "like this video along with N other people".
Dislike is described "Dislike this video, along with N other people".
Then Share and Download pills.
In this build the action row sticks at the bottom of the screen while the middle content scrolls.
Below the channel row are filter chips for the up-next list, observed: All (selected), From CHANNEL, Related.
A description preview block sits under the title area.
Tapping it did not expand the description in one attempt, so the expanded description sheet was not captured.
Up-next rows use the same video row pattern as the home feed, including the in-row Action menu.
Channel blocks inside the feed mix in rows that are a channel avatar, a channel name button, and their own Subscribe pill.

### Comments

The Comment pill opens a comments bottom sheet over the player.
The header row is a LinearLayout described "Post comments. N" with `modern_title` "Post comments".
Header controls are `sort_menu_anchor` "Sort comments", a "Search comments" frame, and `close_button` "Close".
A drag handle sits above the header.
Each comment row carries an author avatar described with the handle.
Rows may show a "Translate to Tamil" button when the comment language differs.
Per-comment actions are "Like this comment along with N other people", "Dislike this comment", Reply, and a small "Action menu" at the row's top right.
Playback continues behind the sheet, and the player seek bar keeps advancing in dumps.

## Shorts tab

The Shorts tab fills the screen with a vertical pager of short videos.
Top right controls are a Search icon and a "More actions" overflow.
The right rail is a stack of desc-only ViewGroups, top to bottom: "Clear Screen", "Download", like described "like this video along with N other people", "Share this video", a save button described only by its count number such as "4,289", "View N comments", "Remix", and "See more videos using this sound".
The save button in Shorts has no label beyond the count, which is ambiguous to a screen reader.
Bottom left shows the channel avatar and handle, the title (clickable text), and a "New" badge when freshly pushed.
A full-width SeekBar at the very bottom reports position like "0 minutes 3 seconds of 2 minutes 23 seconds".
The bottom navigation bar stays visible under Shorts in this build.

## Subscriptions tab

The top shows a horizontal shelf of channel avatars.
Each avatar ViewGroup is described with just the channel name, or "NAME has new content" when there is fresh content.
An "All" circle at the shelf end opens the full channel list.
Below it, filter chips (desc-only ViewGroups) read All Selected, Today, Videos, Shorts, Live, Podcasts.
The feed below uses the same video rows as Home.

## You tab

The toolbar here swaps Cast for Settings.
Left to right: `Accounts` avatar button, "Notifications, N", Search, and `menu_item_view` "Settings".
The profile header shows the avatar, the channel name, a subtitle block, a "View channel" button, and a "Get Premium" button.
A Year-in-review promo card sits below with its own Close button.
The History section has a header row and a horizontal rail of history items described "... – play Short" or "... – play video", each with a small Action menu.
Filter chips read Recent, Downloaded, Playlists, Music.
Playlist rows are described like "Liked videos - Private - N videos - Updated today" with a trailing Action menu.

## Create button

The centre bottom-nav button is desc-only "Create".
Tapping it first asks for the system camera permission.
The dialog text is "Allow YouTube Morphe to take pictures and record video?" with buttons "While using the app", "Only this time", and "Don't allow".
Denying the camera permission opens an in-app unified permissions screen over the Shorts camera.
Its title is "To record, let YouTube access your camera and microphone".
It offers `unified_permissions_primary_button` "Add from gallery" and `unified_permissions_open_settings_button` "Open settings", plus a Close button.
Behind it, the Shorts camera shows a duration toggle described "Record up to 15 seconds. Toggle to record up to 180 seconds."
Creation mode tabs at the bottom are `creation_mode_button` buttons: Video, Short (selected by default), Live, Post.
No upload was started during the study.

## Search

The toolbar Search icon opens a search screen.
It has a "Navigate up" back button, `search_edit_text` with hint "Search YouTube", and `voice_search` "Voice search".
History and suggestion rows are full-width clickable rows.
Each row's trailing icon is `edit_suggestion` described "Edit suggestion QUERY", which loads the query into the box without searching.
While typing, the voice button is replaced by `search_clear` "Clear".
Submitting opens results.
The results toolbar shows `search_query` (the query as clickable text), Clear, Voice search, Cast, and a "More options" overflow.
That overflow menu holds only "Search filters" and "Help and feedback".
The first result can be a channel card with three buttons: "Subscribe to CHANNEL.", "View Channel", and "YouTube Music" (opens the music app).
A "Mix – TITLE - Curated by YouTube - N videos" row appears for music queries.
Normal result rows keep the feed row pattern with a trailing Action menu.
Bottom navigation stays visible on the results screen, and tab taps do not leave the results until the Navigate up button is used.

## Voice search

Voice search first asks for the microphone permission.
The dialog text is "Allow YouTube Morphe to record audio?".
Its deny button id is `permission_deny_and_dont_ask_again_button`, unlike the camera dialog's `permission_deny_button`.
Granting "Only this time" opens a listening screen.
A top toggle switches between `voice_toggle` "Voice" (selected) and `song_toggle` "Song", the latter identifying music playing nearby.
State text reads "Listening…".
The microphone area is a large clickable `microphone_container` with a `pulsing_circle` and a `speaking_gif` described "Speak to the mic animation".
A `back_button` "Close" exits.

## Channel page

Channel avatars anywhere open the channel page.
The header shows the avatar block, a name and handle block, and a description preview described "Description. TEXT…tap for more."
Below it, a bell ViewGroup describes the current notification setting, for example "Current setting is personalised notifications. Tap to change your notification setting for NAME".
Beside it sits a "Join this channel" button when memberships are offered.
Channel tabs are `tabs_bar_text_tab_view` Buttons.
Home is selected at first, Videos is next, and the rest scroll off to the right.
The "Show more" overflow opens a bottom sheet with list items: Share, About channel, Hide user from my channel, Report user, Help and feedback.
About channel opens a page titled with the channel name.
It has Cast, Search, and More options in the toolbar.
Sections are "Description" with the full text, then "More info" rows for the channel URL, country, joined date, and total views.
Info row text was sparse in dumps and is mainly screenshot evidence.

## Notifications inbox

The bell toolbar icon opens the inbox page.
Its toolbar has Navigate up, Cast, Search (`menu_search`), and More options.
Filter chips use `chip_cloud_chip_modern_text`: All (selected), Comments, Mentions.
Each row is one ViewGroup described "New notification CHANNEL Uploaded: TITLE AGE" or "New notification CHANNEL posted 'POST' AGE".
Other row types exist, for example "You got 1 like 'COMMENT EXCERPT' AGE".
Every row has a small trailing "Action menu".

## Settings

The You tab gear opens Settings.
Sections and rows observed, top to bottom: a Morphe section (Morphe build only), then Account section with General, Switch or manage account, Family Centre, Languages, Time management, Notifications, Try YouTube Premium for ₹0, Purchases and memberships, Billing and payments, Manage all history, Badges, Your data in YouTube, Privacy, Connected apps, Try experimental new features.
Then a Video and audio preferences section with Quality, Playback, Captions, Data saving, Background and downloads, Live chat.
Rows are plain LinearLayouts with `title` TextViews and no row ids.
Only the list itself was mapped, no sub-screen was opened.

## Background play dialog (Morphe)

When playback continues into the background, this build shows a dialog titled "Background play is on".
The text explains that with YouTube Premium videos keep playing with the screen off and points to settings.
Buttons are "Edit Settings" and "OK".
It appeared unbidden when switching between this app and YouTube Music during the study.
The same dialog does not exist in the official build, where background play is a Premium feature gate instead.

## Ads and promos noted

No in-feed ad breaks were running during capture.
Promos seen as ordinary cards: the Year-in-review card on the You tab, "Try YouTube Premium for ₹0" in Settings, "Get Premium" on the You tab, and the engine-type fuel promo lives in Maps, not here.
Inline hover previews autoplay muted on the top feed row.

## Requirements distilled

Y1. Official YouTube may be disabled on a device in favour of a patched build. A study agent must resolve the actually-enabled package before assuming entry points.
Y2. Feed rows carry full metadata in one description. Channel and action-menu targets are small buttons inside the row, not separate rows.
Y3. Bottom navigation buttons are description-only with empty ids, Home, Shorts, Create, Subscriptions, You. Create and Subscriptions carry state in their descriptions.
Y4. The video action sheet has ten fixed items and desc-only buttons told apart by `list_item_text`.
Y5. Opening a video can land in the minimised miniplayer. Expanding takes a drag up.
Y6. The watch seek bar has no id and is told apart by its position description.
Y7. Player overlay controls fade quickly and are often absent from dumps. Screenshots catch them reliably.
Y8. Like and Dislike descriptions embed counts in words ("along with N other people"), so counts are readable without opening anything.
Y9. Shorts save button description is only its count number. That label is ambiguous and needs position context.
Y10. Comments keep playing in the background behind the sheet.
Y11. Search edit-suggestion buttons load text into the box without submitting. Row taps submit.
Y12. Search results keep bottom navigation, and tab taps are ignored until Navigate up.
Y13. Voice search has a Voice/Song mode toggle. Song identifies nearby music.
Y14. Channel notification state is fully described on its bell button, including the current setting.
Y15. Settings row titles are plain texts with no ids. Position and text are the only handles.
Y16. Morphe adds a Background play dialog and a Morphe settings section that the official build does not have.

## Not captured

Fullscreen player layout.
Cast device picker.
Share sheet contents.
Download flow and downloads section contents.
Like, Dislike, Subscribe, and Save actions, deliberately not tapped to avoid changing the account.
Expanded video description sheet.
Comment reply composer, comment action menu contents, and sort menu contents.
Shorts comments sheet (assumed same shape as watch comments).
Miniplayer swipe gestures beyond expand and close (swipe sideways to switch videos was not tested).
Channel tabs beyond Home and Videos, and channel Search.
Watch Later and Liked videos playlist pages from the You tab.
Any Settings sub-screen.
Premium purchase flows behind Get Premium or Try Premium rows.

## Capture index

All captures are local files under `youtube/captures/`.
They are gitignored and are not part of the repo.

01-home: home feed, chips absent in first load.
02-action-menu: video row action sheet with ten items.
02b-home and 03-watch to 03c: miniplayer discovery, accidental Shorts landing.
03-watch and 06-watch-paused screenshots: watch page bottom actions and layout.
04-home and 04-state: home again after leaving Shorts.
05-shorts: Shorts page nodes during transition.
07-comments: comments sheet over the playing video.
08-watch-scrolled and 08b-watch-top: watch info block, channel row, up-next.
09-description: tap on description block, no expansion happened.
10-player-controls: player overlay by screenshot, dump expired.
11-after-back and 11b-home-clean: back to feed with minimised player, then closed.
12-shorts-tab: Shorts tab rail and header controls.
13-subscriptions: channel shelf and filter chips.
14-you: You tab profile header, history rail, playlists.
15-create, 15-create-menu, 15-create-perm: camera permission dialog.
15-create-denied and 15-create-camera: unified permissions screen over Shorts camera.
16-search: search box, voice button, history suggestions.
16-search-typed: typed state with Clear replacing voice.
16-search-results: results with channel card, Mix row, normal rows.
16-search-overflow: Search filters and Help and feedback items.
17-voice-search: microphone permission dialog.
17-voice-listening: listening screen with Voice and Song toggle.
18-home-again and 19-channel: home and channel page header, tabs, bell state.
19-channel-overflow: channel sheet with Share, About, Hide, Report, Help.
19-about-channel: description and more info page.
20-settings and 20-settings2: Settings list, two scroll positions.
21-notifications: inbox rows and chips.
22-home, 22-watch, 22-shade, 22-shade-paused: video open, then its shade card and pause toggle.
23-yt-again and 24-bg-dialog: player controls dump with all overlay buttons, and the background play dialog screenshot.
