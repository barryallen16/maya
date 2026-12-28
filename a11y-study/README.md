# Accessibility studies

This folder holds one study per app.
Each study captures what the app's screens look like to an automation agent, screen by screen.
The notes record screens, node IDs, navigation paths, dialogs, ads, and edge cases.
No implementation plans live here.
Planning happens elsewhere, from these notes.

## Method

Captures are made over ADB with `uiautomator dump`.
`uiautomator dump` returns the active window hierarchy.
Maya's AccessibilityService sees all windows separately, including dialogs and the keyboard, so dump results and Maya's view can differ in details.
The study notes say so wherever it matters.

Helper script: `tools/a11y.py`.
It launches apps, dumps and summarises hierarchies, taps by text, ID, or row, sends keys, swipes, and saves screenshots.
Run it with Python 3 from the repo root.
Each study also checks paths that skip the app UI.
That covers deep-link schemes, exported intents, launcher shortcuts, home-screen widgets, Quick Settings tiles, notification actions, content providers, and official server APIs where they exist.
Findings live in a "Without opening the app" section in each study and are indexed in `NO_UI_PATHS.md`.

## Privacy

Raw captures contain real names, numbers, and message text from the study phone.
Each app folder keeps raw captures in a `captures/` directory.
Those directories are gitignored.
Study notes describe structure and patterns only.
Never commit a capture, a screenshot, or quoted private text from a study.

## Studies

WhatsApp: see `whatsapp/REQUIREMENTS.md`.
Status: first study complete, 2026-12-28, with follow-up rounds the same day.

YouTube: see `youtube/REQUIREMENTS.md`.
Status: mapped on the Morphe build, 2026-12-28. The official package is disabled on the study phone.

YouTube Music: see `youtube-music/REQUIREMENTS.md`.
Status: mapped on the Morphe build, including QS shade controls, 2026-12-28.

Google Maps: see `maps/REQUIREMENTS.md`.
Status: mapped including routes and a brief navigation start and exit, 2026-12-28.

Instagram: see `instagram/REQUIREMENTS.md`.
Status: messaging mapped including groups, reactions, reel sharing, and replies, 2026-12-28. Search, settings, activity, and stories viewer not captured.

Settings: see `settings/REQUIREMENTS.md`.
Status: core pages mapped including Apps, Accessibility, Developer options, Display, Wi-Fi, and Notifications, 2026-12-28. Read-only study, nothing changed.

Clock: see `clock/REQUIREMENTS.md`.
Status: all five tabs mapped including alarm add/edit/delete, timer presets, and Clock Settings, 2026-12-28. Test alarm and timer changes were reverted.

Google Tasks: see `google-tasks/REQUIREMENTS.md`.
Status: lists, add/edit/complete/delete, and date picker mapped including API and shortcut paths, 2026-12-28. Test task was deleted again.

Notification shade and phone: see `shade-phone/REQUIREMENTS.md`.
Status: QS tiles, brightness, dialer recents, dialpad, and contacts mapped, 2026-12-28. No call was placed.

Rapido: see `rapido/REQUIREMENTS.md`.
Status: home, place search, autocomplete, and fare estimate mapped, 2026-12-28. No ride was booked.

Swiggy: see `swiggy/REQUIREMENTS.md`.
Status: address sheet, search, restaurant menu, add-to-cart, and cart mapped, 2026-12-28. No order was placed, test item removed.

## App queue

One app at a time, in the order the team picks.
Apps with existing playbooks in `app/src/main/assets/playbooks/` are natural early candidates.
System surfaces Maya touches often are also candidates: Settings, Play Store, Phone, and the notification shade.
The study phone has 106 third-party packages installed.
The full list is available from the device with `adb shell pm list packages -3`.
