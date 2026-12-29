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

## Rapido (`com.rapido.passenger`)

See `rapido/REQUIREMENTS.md` for the full findings.
Dynamic launcher shortcuts exist per saved destination.
Their intents are VIEW intents on `rapido://home_bike_taxi/...` deep links.
Long-pressing the icon jumps straight into a saved-destination booking flow.
Saved destination labels are private and are not recorded here.
Schemes include `rapido`, `geo`, http, https, juspay, juspayexternalapp, amzn, and genericidp.
No Quick Settings tile service exists.
No home-screen widget provider was found.
Booking itself needs the fare screen "Double tap to book" action, so an agent must confirm before that tap.

## Swiggy (`in.swiggy.android`)

See `swiggy/REQUIREMENTS.md` for the full findings.
Dynamic shortcuts exist for Transactions, Send Money, Search, Instamart, and Help.
Schemes include `swiggy`, `swiggydiners`, `swiggygeneric`, `swiggyirctc`, http, https, and juspay variants.
Deep links land on matching in-app destinations.
A nav tile widget provider (`SwiggyNavTileWidget`) exists.
No Quick Settings tile service exists.
Cart and checkout are WebView-driven, so hierarchy dumps expose almost nothing there.
An agent must stop at the cart and confirm before ordering.

## Namma Yatri (`in.juspay.nammayatri`)

See `nammayatri/REQUIREMENTS.md` for the full findings.
Two dynamic launcher shortcuts exist after login: `reportBugs` (opens `MainActivity` with `shortcut_type=reportBugs`) and `giveUsAnotherTry` (plain `MainActivity` launch).
Neither shortcut jumps straight into ride booking or saved places.
Schemes include `geo`, `http`, `https`, `com.mobility.movingtech`, `juspay`, `genericidp`, `recaptcha`, `fbconnect`, and `fb923945098916169`.
`query-activities` resolves `geo:13.0827,80.2707` to `in.juspay.nammayatri`, but firing that intent opened `Confirm pick up location` with the previous pickup address instead of applying the passed coordinates.
No Quick Settings tile service exists.
No home-screen widget provider exists.
An agent can paste a Google Maps link into the ride search field (`search-maps-link-tip`), though that still runs through the in-app UI.
The open-source backend (`nammayatri/nammayatri`) documents a Beckn/ONDC API lifecycle (`search`, `select`, `init`, `confirm`, `cancel`, `feedback`) that could serve as a no-UI adapter in `NY-5` if authorized credentials are available.
Booking, payment, and cancellation stay behind explicit spoken confirmation, and Metro checkout hands off to an external UPI app after `btn_pay`.

## System actions without opening any app

Checked on the study device on 2026-12-28.
"No UI" here means the action completes with no target-app screen navigation.
An agent app still needs the listed permission or role granted once by the user.
Shell commands are marked shell-only where an installed app cannot run them.

Media playback control, agent API available.
An app can dispatch media keys with `AudioManager.dispatchMediaKeyEvent`.
It can control a session directly with `MediaController.TransportControls` for play, pause, next, previous, seek, and stop.
Listing other apps' sessions needs notification-listener access on modern Android.
Shell equivalents verified on this device: `cmd media_session dispatch <key>`, `list-sessions`, and `volume --set/--adj/--get`.
No session was active when probed.
Shade media controls, captured in the YouTube Music study, are the UI fallback.

Volume, agent API available.
`AudioManager.adjustStreamVolume` and `setStreamVolume` need the normal `MODIFY_AUDIO_SETTINGS` permission.
This is the same path the QS brightness-adjacent volume changes ultimately use.

Torch, agent API available.
`CameraManager.setTorchMode` toggles the flash without opening the camera.
It fails while another app holds the camera.
The QS Flashlight tile tested in the shade study uses the same system path.

Brightness, rotation, and Do Not Disturb need special access grants.
Writing `Settings.System.SCREEN_BRIGHTNESS`, `ACCELEROMETER_ROTATION`, or `SCREEN_BRIGHTNESS_MODE` needs the `WRITE_SETTINGS` special app access toggle.
Zen mode changes need notification policy access granted by the user.
Reads are cheap: this study read brightness, rotation, and zen values with `settings get`.
QS tiles remain the no-special-access route, and the shade study captured their layout for tap automation.

Wi-Fi, Bluetooth, mobile data, and airplane toggles have no public app API on modern Android.
App calls to enable or disable them are deprecated no-ops for normal apps.
Carrier-privileged or system apps are the exception.
An agent must use QS tile taps or open the matching Settings page by intent.
The shade study captured both tile positions and Settings deep links.

Calling someone, agent API available with permissions.
`TelecomManager.placeCall` places a call with no dialer UI.
It needs the `CALL_PHONE` runtime permission.
The default dialer role on this device is `com.android.contacts`, verified with `cmd role get-role-holders android.app.role.DIALER`.
Default-dialer apps get extra TelecomManager powers such as answering and ending calls.
`ACTION_CALL` on a `tel:` URI routes to the framework `UserCallActivity`, verified with query-activities.
`ACTION_DIAL` only opens the dialer UI with the number prefilled and always needs a tap to call.

Messaging someone, agent API available with permission.
`SmsManager.sendTextMessage` sends SMS with no composer UI.
It needs the `SEND_SMS` runtime permission granted by the user.
Multipart sends use `divideMessage` plus `sendMultipartTextMessage`.
The default SMS role on this device is `com.android.mms`, verified with `cmd role get-role-holders android.app.role.SMS`.
Only the default SMS app owns inbox writes and the incoming-SMS default.
`ACTION_SENDTO` on an `sms:` URI opens a composer in the default messaging app.
Handlers verified here include the stock messaging app and a carrier app.
Reading the inbox needs `READ_SMS` and is heavily restricted for Play-distributed apps.

Screenshots, agent API available through accessibility.
`AccessibilityService.takeScreenshot` returns screen bitmaps with no dialog and no target-app involvement.
This needs Android 11 or newer and an already-enabled accessibility service, which Maya already is.

Clipboard, partially restricted.
An app can write the clipboard with `ClipboardManager.setPrimaryClip`.
Reading it back is restricted on Android 10 and newer to the foreground app and the default IME.
A background agent therefore cannot reliably read clipboard contents it did not just write.
Accessibility copy and paste global actions work through the focused field instead.

Notifications, agent API available.
An app can post its own notifications with `NotificationManager.notify`.
Android 13 and newer need the `POST_NOTIFICATIONS` runtime permission.
Action buttons on those notifications fire PendingIntents with no UI.
This is the headless twin of the shade notification actions.

Text to speech and location, agent APIs available.
`TextToSpeech.speak` talks with no UI.
`LocationManager.getCurrentLocation` returns a fix with location permission and no maps screen.

Settings deep links, agent intents available.
Standard `android.settings.*` actions open the matching Settings page directly.
Examples exist for display, accessibility, notifications, and app settings.
This skips list tapping but still lands in Settings UI.
Shell equivalents verified in this study include `cmd statusbar expand-notifications`, `expand-settings`, and `collapse`.

Accessibility global actions, agent service available.
Maya's own accessibility service can fire HOME, BACK, RECENTS, NOTIFICATIONS, QUICK_SETTINGS, POWER_DIALOG, LOCK_SCREEN, TAKE_SCREENSHOT, and clipboard copy, cut, and paste actions.
These manipulate system UI from the agent with no per-app tapping.
They are the fallback for toggles that have no public API, such as QS tiles.

Shell-only paths, not available to an installed agent app.
`cmd media_session`, `cmd statusbar`, `settings put`, and `svc` toggles need shell identity.
An agent app cannot run them directly.
They are useful study evidence that the capability exists in the system.
Replacement agent APIs are listed per action above.

## Additional Android no-UI actions

A `VoiceInteractionService` can invoke app shortcuts directly with `LauncherApps.startShortcut()`, using `shortcuts.xml` bindings declared under `actions.intent.*`.
This triggers supported app actions without navigating through the app's launcher UI.

Calendar events and contacts support headless inserts through `ContentResolver` with `CalendarContract` and `ContactsContract`.
Both need their matching runtime write permissions granted once by the user.

An enabled `NotificationListenerService` can send quick replies in place by filling a notification action's `RemoteInput` bundle and firing its `PendingIntent`.
This replies inside the notification channel without opening the messaging app.

`AlarmClock.ACTION_SET_ALARM` supports `AlarmClock.EXTRA_SKIP_UI = true` for non-repeating alarms when explicit `EXTRA_HOUR` and `EXTRA_MINUTES` values are provided.
Maya already sets `EXTRA_SKIP_UI = true` in both `MayaPlannerRunner.kt` (for `QuickCommand.SetAlarm` and `QuickCommand.SetAlarmIn`, skipping it only on the `"android"` disambiguation chooser) and `ClockExecutor.kt`.

## Newer Android API roadmap

Android 16 (API 36) adds `AppFunctions` backed by `AppSearch` so apps can expose typed actions for system assistants to discover and invoke without UI.
Android 15 and 16 add accessibility global actions for `GLOBAL_ACTION_MEDIA_PLAY_PAUSE` and `GLOBAL_ACTION_MENU`, which `SystemNoUiActions.kt` gates behind `sdkInt >= 35`.
On Android 15 (API 35) and newer, Do Not Disturb changes require an `AutomaticZenRule` instead of direct global zen-mode writes.
