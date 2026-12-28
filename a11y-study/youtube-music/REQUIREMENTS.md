# YouTube Music accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `app.morphe.android.apps.youtube.music`, the Morphe patched build.
No official YouTube Music package (`com.google.android.apps.youtube.music`) is installed on this device.
The Morphe build is patched from the official app, so most ids match the official code.
System dialogs and the notification shade name this app "YT Music Morphe".

## Home

The top bar shows the Music logo text, `top_bar_menu_item_image_view` "Activity feed" with a count badge, and `avatar_menu_button` "Account".
Search is a bottom tab in this app, not a top bar icon.
Mood chips scroll horizontally under the top bar, observed: Podcasts, Romance, Relax, Feel good.
Below that, a carousel grid shows three columns of playlist and album cards.
Each card is a ViewGroup described with its title, and the bottom strip of each card is a separate inner clickable block.
Carousel pages have clickable dot indicators described "Page indicator 0, selected", "Page indicator 1", and so on.
Shelves follow, for example "Song mixes" with a "Play all" pill button at the shelf header right.
Track rows inside shelves show artwork, title, artist line, and a three-dot "Action menu" at the right edge.
The bottom pivot bar `pivot_bar` has three equal zones: Home, Search, Library.
The tab labels are TextViews with id `text1` and zero bounds in dumps, so the click zones are the unnamed LinearLayouts.
A miniplayer sits directly above the pivot bar whenever a track is loaded, even while paused.

## Miniplayer

Miniplayer ids in dumps: `mini_player_metadata` (tap expands the full player), `mini_player_media_route_button` "Cast. Disconnected", `mini_player_previous_button` "Previous video", `mini_player_play_pause_replay_button` ("Play video" when paused, "Pause video" while playing), `mini_player_next_button` "Next video".
Title and artist are `mini_player_title` (selected, marquee) and `mini_player_subtitle`.
Play state descriptions update live in dumps.
The miniplayer has no close button of its own in this build; swiping it away was not tested.

## Now Playing player

Expanding the miniplayer opens the full player page.
Top row: `player_collapse_button` "Minimise" at the left, `audio_video_switch_toggle` described "Now playing songs" in the centre (song versus video mode toggle), `media_route_button` "Cast. Disconnected", and `contextual_menu` "Menu" at the right.
The artwork area is inside `player_page_draggable_area`.
The seek bar is `time_bar`, and its description is only the elapsed time, like "0:43".
Title is TextView `title` (selected, marquee) and artist is TextView `artist`.
Transport row: `playback_queue_shuffle_button_view` "Shuffle off", `player_control_previous_button` "Previous track", `player_control_play_pause_replay_button` "Pause video", `player_control_next_button` "Next track", `playback_queue_loop_button_view` "Repeat off".
Shuffle and repeat descriptions include their state.
Below the title sits a row of context actions.
Like is described "like this video along with N other people".
Dislike is described "Dislike this video, along with N other people".
Then "Lyrics", and a fourth slot that changes by track: "Save to playlist" on one track, "View 13 comments" on another.
At the very bottom, `player_bottom_sheet` is a peek bar.
Dragging it up opens the queue.

## Queue sheet

The queue sheet header shows the source title truncated, with a Save button (`generic_button_text_item` "Save") at the top right.
The current track row is highlighted and carries a drag handle at its right edge.
Under it, filter chips read Familiar, Popular, Discover, Deep cuts.
Upcoming rows show title, then "ARTIST • DURATION", with a drag handle at the right.
Every row is a `swipe_layout` frame, so sideways swipes act on rows (remove or reorder was not exercised).
The miniplayer strip stays visible above the sheet header while the sheet is open.
Dragging the sheet back down closes it to the player.

## Song overflow menu

Every track row's three-dot button ("Action menu" or contextual_menu_anchor) opens the same bottom sheet menu.
The header shows the track title and artist, a "Like this video" thumb toggle, and a "Close" X.
Quick actions under the header are three large buttons: "Play next", "Save to playlist", "Share".
List items below (TextView `text`): Start mix, Add to queue, Save to library, Download, Go to album, Go to artist, View song credits, Pin to speed dial.
The Download row label was missing from dumps and was identified from the screenshot, so its node text may use a different id.

## Lyrics sheet

The Lyrics action opens a lyrics sheet over the player.
Its header is the word "Lyrics" with a Close X and a drag handle.
The miniplayer strip remains at the top of the sheet.
Lyrics render as one TextView per line, with the current line highlighted in screenshots.
Bottom action pills: "Copy", then three icon-only pills with empty descriptions in dumps (translate, transliterate, and resync by their icons), and "Edit duet colors".
The empty descriptions on those three pills are an accessibility gap worth recording.

## Search tab

The search screen toolbar has `toolbar_back_navigation` "Search back", `search_edit_text` with hint "Type to search", `voice_search` "Voice search", and `sound_search` "Sound Search".
Sound Search is a tap-to-identify feature with no equivalent on the YouTube search screen.
While typing, voice search is replaced by `search_clear` "Clear search", and Sound Search stays.
Suggestion rows match the YouTube pattern, including trailing `edit_suggestion` "Edit suggestion QUERY" buttons.
A direct song result can appear inline in the suggestion list with its own Action menu.
Idle search shows explore tiles: "New releases", "Charts", "Moods and genres", "Podcasts".
In search mode the bottom pivot bar is gone, and the keyboard covers the lower screen.
The back navigation returns to the tab you came from.

## Search results

Submitting a query opens results with a filter chip row behind any open sheet.
Observed chips: Artists, Songs, Featured playlists, Albums.
The top result can be an artist card with avatar, artist name, monthly audience text, and a chevron.
Under it sit two wide buttons: "Shuffle play" and "Start mix".
Song rows then list tracks, each with a trailing "Action menu".
Section spelling and ordering details are in the captures.

## Library tab

The Library toolbar has `history_menu_item` "History", `action_search_button` "Search", and the Account avatar.
Filter chips are desc-only ViewGroups: "Show downloads", "Show playlists", "Show podcasts", "Show songs", "Show albums" (the last one partially offscreen).
A sort dropdown button `music_sort_filter_button_button` is described "Sort by - Recent activity selected, drop-down, menu collapsed", with inner text "Recent activity".
A "Show in grid view" ToggleButton sits at the right of the sort row.
List rows show artwork, title, and a subtitle like "Playlist • OWNER • N tracks".
System rows include Liked music described as an auto playlist.
Every row ends with a `contextual_menu_anchor` "Action menu".
A floating "New" pill button `floating_action_button` sits above the miniplayer at the bottom right.
Creating a playlist from it was not exercised.

## Account menu

The avatar opens a full-screen account panel with a "Close" button.
The header row `account_container` shows the current account, and `switch_account` "Switch accounts" sits at its right.
`manage_account` is a full-width "Manage your Google Account" button.
Menu rows are LinearLayouts with `title` texts: Your channel, Downloads, History, Your Recap, Badges, Switch account, Settings, Help and feedback.
Footer links are `privacy_footer` "Privacy Policy" and `tos_footer` "Terms of Service".

## Notification shade miniplayer (QS media controls)

Playing music (or a YouTube video) also surfaces a media card in the quick settings shade.
The shade is the SystemUI window, root `notification_panel`.
Expand it with `cmd statusbar expand-notifications`, a swipe down from the very top edge, or the usual gesture.
The media card container is `qs_media_controls`, itself clickable.
Its top row shows the app `icon`, `app_name` text such as "YT Music Morphe", and `media_seamless` on the right.
The seamless button shows `media_seamless_text` "Speaker", the current output device.
Below are `album_art`, `header_title` (track or video title), and `header_artist`.
Transport buttons are desc-only ImageButtons with spacer Views between them.
For YouTube Music the ids are `action1` "Previous", `action2` "Pause" or "Play", `action3` "Next".
For a YouTube video the ids shift by one: `action0` "Previous", `action1` "Pause" or "Play", `action2` "Next".
Tapping Pause flips the description to Play and back, verified for both apps.
Tapping Next changes the track, verified from the shade.
The QS card has no seek bar, so scrubbing from the shade is not possible there.
When both apps have sessions, a `media_page_indicator` sits under the card and swiping the card pages between players.
Tapping `media_seamless` opens the media output dialog.
That dialog (`media_output_dialog`) shows the track in its header, a device list `device_list`, and the current device row with `two_line_title` "Speaker" and a `volume_seekbar`.
A "Pair new device" row starts Bluetooth pairing.
A DONE button (`done`) closes the dialog.
The full notifications list below the QS panel is a separate section with its own rows.

## Requirements distilled

M1. Music tabs are Home, Search, Library in a pivot bar with zero-bounds labels. Target the zones, not the texts.
M2. Miniplayer transport descriptions update live with play state, and prev/next say "video" even for songs in the miniplayer.
M3. The player seek bar description is only elapsed time. Total duration is not in that description.
M4. Shuffle and repeat buttons announce their state in their descriptions.
M5. The fourth player action slot varies by track (Save to playlist versus View comments). Position alone cannot identify it.
M6. Queue rows are swipe layouts with drag handles. The queue sheet keeps a miniplayer strip on top.
M7. The song menu Download row has no text node in dumps. Screenshot evidence was needed.
M8. Lyrics sheet has three icon-only action pills with empty descriptions.
M9. Sound Search exists only in Music search. It sits beside voice search and survives typing while voice search is replaced by Clear.
M10. Search mode hides the pivot bar, so tab taps cannot leave search until you back out.
M11. Library sorting is a dropdown button whose description carries the selected sort and collapsed state.
M12. The shade media card ids shift between apps (Music action1-3, video action0-2). Identify buttons by description, never by id alone.
M13. The shade card has no seek bar. Output switching lives under the seamless button, with a volume slider for the phone speaker.

## Not captured

Now Playing contextual Menu contents (the tap landed on queue row menus instead).
Audio versus video mode switch behaviour in the player.
Queue row swipe actions and drag reorder.
Add to queue, Start mix, and Save flows from the song menu.
New playlist creation from the Library New button.
Activity feed panel contents.
History page from the Library toolbar.
Settings sub-screen from the account menu.
Incognito mode entry.
Full-screen badges, recap, and timeline pages.

## Capture index

All captures are local files under `youtube-music/captures/`.
They are gitignored and are not part of the repo.

01-home and 01b-home: home grid, shelves, miniplayer.
02-playing: miniplayer play toggle verified.
03-now-playing: full player transport, actions row, seek bar.
04-shade: QS media card for Music, app name, output button.
04-shade-paused and 04-shade-playing2: shade pause and resume verified.
04-shade-next: next track from the shade.
04-shade-output: media output dialog with volume seekbar and Pair new device.
05-search: search screen with voice and sound search, explore tiles.
05-search-typed: typed state, Clear replacing voice button.
05-search-results: artist card, Shuffle play and Start mix, song rows, filter chips behind sheets.
06-song-menu: song overflow sheet, quick actions and list items.
07-library: Library chips, sort dropdown, playlist rows, New button.
08-account: account panel rows and footers.
09-player: expanded player nodes.
10-lyrics: lyrics sheet lines and bottom pills, screenshot.
11-queue: queue sheet with Save, current track, filter chips, upcoming rows.
12-player-menu: tap landed on queue menus, kept as a state record.
