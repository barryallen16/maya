# Paths that skip the app UI

Checked on the study device (OnePlus 7T) on 2026-12-28.
Method: `dumpsys shortcut`, `dumpsys package`, `dumpsys appwidget`, and the `sysui_qs_tiles` setting.

## How to check an app

List launcher shortcuts with `adb shell dumpsys shortcut <package>`.
List deep-link schemes and tile services with `adb shell dumpsys package <package>`.
List widget providers and bound instances with `adb shell dumpsys appwidget`.
List enabled Quick Settings tiles with `adb shell settings get secure sysui_qs_tiles`.
Shortcut labels that contain private names or addresses are never copied into notes.

## WhatsApp (`com.whatsapp`)

33 launcher shortcuts exist, all dynamic.
Most are per-chat shortcuts published by the app itself.
Their ids are chat identifiers, so no labels or ids are recorded here.
Long-pressing the WhatsApp icon opens those chats directly.
Schemes include `whatsapp://`, `whatsapp-consumer://`, and `whatsapp-sheet://`, plus sms, smsto, upi, http, and https.
No Quick Settings tile service exists in the package.
Widget providers exist for a chat list widget and a Meta AI widget.
None is bound on this launcher.

## YouTube, Morphe build (`app.morphe.android.youtube`)

Three manifest shortcuts exist: subscriptions, shorts, and search.
Schemes include `vnd.youtube.launch`, `vnd.youtube`, http, and https.
No Quick Settings tile service exists.
No widget provider was found.
The official YouTube package is disabled on the study device, so official-build paths may differ.

## YouTube Music, Morphe build (`app.morphe.android.apps.youtube.music`)

One dynamic shortcut exists for quick search.
Schemes include `vnd.youtube.music.launch` and `vnd.youtube.music`.
No Quick Settings tile service exists.
No widget is bound.
The shade media controls captured in the YouTube Music study work without opening the app, including pause and next from the QS panel.

## Google Maps (`com.google.android.apps.maps`)

Two manifest shortcuts exist for the saved Home and Work places.
Schemes include `geo:`, `google.navigation:`, `google.maps:`, and `geo.action`.
Navigation and geo intents opened by an agent land directly in routing or place views.
No Quick Settings tile service exists.
Search and Traffic widget providers exist, but none is bound on this launcher.

## Instagram (`com.instagram.android`)

Five dynamic shortcuts exist.
Recorded ids cover post, messages, camera, and activity surfaces, plus one numeric-id shortcut.
No labels were recorded.
Schemes include `instagram://` and `ig`, plus http and https.
Deep links to posts, reels, and profiles open the matching destination directly.
No Quick Settings tile service exists.
A QuickSnap camera widget provider exists, but it is not bound on this launcher.

## Settings (`com.android.settings`)

One manifest shortcut opens Settings search from the launcher icon.
Schemes include `settings` and `android_secret_code`.
Secret-code dialler entries open hidden Settings pages.
Several Quick Settings tile services exist in the package for display features such as dark mode, eye comfort, video enhancement, and Dolby sound.
None of them is in the enabled `sysui_qs_tiles` list on this device.
Settings pages are also reachable with standard `android.settings.*` intent actions, which were not fired one by one in the study.

## Clock (`com.google.android.deskclock`)

Four dynamic shortcuts exist: alarm creation, timer creation, stopwatch, and screensaver.
They carry dynamic flags, so the app publishes them at runtime.
Schemes include `clock-app` and `wear`.
No Quick Settings tile service exists.
Analog, digital, digital stacked, stopwatch, and cities widget providers exist, but none is bound on this launcher.
DeskClock is also the system handler for the standard Android clock intents such as set-alarm and set-timer.
Those intents were not fired in the study.

## Google Tasks (`com.google.android.apps.tasks`)

See the "Without opening the app" section in `google-tasks/REQUIREMENTS.md` for the full findings.
Headlines: the official Tasks API covers lists and tasks server-side with OAuth.
A manifest "New task" launcher shortcut exists but its activity is not exported to shell callers.
A large list widget is bound on this launcher.
Reminder notification actions exist in the manifest.
No Quick Settings tile, no public tasks provider, and no custom deep-link schemes exist.
