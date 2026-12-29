# Wave 0 device probe results

Date: 2026-12-28.
Device: OnePlus 7T (`HD1901`, `c94f6691`).
Maya installed build: `app.maya.agent` `0.3.2` (`DEBUGGABLE`).
Accessibility service state: enabled and bound (`app.maya.agent/.service.MayaService`, `capabilities=169`).

## Check A: Rapido live flags on `ComposeView`

Live `AccessibilityService` flags (`isEditable`, `ACTION_SET_TEXT`) could not be read yet because Maya's accessibility service is disabled on the device.
Below is what `uiautomator dump` observed on the live device for `com.rapido.passenger`:

- `RAPIDO_INPUT_IS_EDITABLE = false` (confirmed live on OnePlus 7T with Maya's accessibility service enabled: `EditText` count is `0`, `focused` count is `0`, and `drop_text` stays `View click=false focus=false focusable=false txt_len=0` even with keyboard open `mInputShown=true`)
- `RAPIDO_DROP_HAS_ACTION_SET_TEXT = false` (no editable or focused node appears in `trip_search` even after tapping `drop_text` and confirming `mInputShown=true`; IME `input text cmbt` DID land and returned `5` `address_list_item*` suggestions)
- `RAPIDO_FARE_ROW_IS_CLICKABLE = false` (confirmed on `06-fares.xml`: all five `fe_list_item_*` rows, `fe_payment_method_btn`, and `fe_book_now_btn` have `clickable="false"`)
- `RAPIDO_FARE_ROW_HAS_VIEW_ID = true` (confirmed on `06-fares.xml`: `fe_list_item_*`, `fe_payment_method_btn`, and `fe_book_now_btn` carry resource IDs with empty text/desc, and child `View` holds the description)

Live `trip_search` details after tapping `drop_text` (`[181,537][944,650]`):
- Keyboard opens (`mShowRequested=true mShowExplicitlyRequested=true mInputShown=true`).
- Both `pickup_text` and `drop_text` remain plain `View` nodes with `clickable=false`, `focused=false`, `focusable=false`, and `txt_len=0`.
- Typing `cmbt` produced `5` `address_list_item*` suggestion nodes and a matching `TextView` at `[164,1426][278,1473]`.

Branch note for Wave 1 Packet 1.2:
- **Build `typeViaFocusOrPaste` in `service/ActionExecutorInput.kt`.**
- Tap target bounds center, wait `200ms`, try `service.findFocus(FOCUS_INPUT)` with `ACTION_SET_TEXT` + clipboard paste fallback, and note that Rapido's `ComposeView` exposes no focused node in `uiautomator dump` so verify on device during Wave 2 whether `findFocus(FOCUS_INPUT)` finds an `InputConnection`-backed node or whether `paste` / IME action is required.

## Check B: DeskClock intent resolution

All 5 actions were queried with `adb shell cmd package query-activities`.
Two clock apps are installed: `com.oneplus.deskclock` and `com.google.android.deskclock`.

| Intent action | Resolved activities |
|---|---|
| `android.intent.action.DISMISS_ALARM` | `com.oneplus.deskclock/.HandleApiCalls` (requires `SET_ALARM`), `com.google.android.deskclock/com.android.deskclock.HandleApiCalls` |
| `android.intent.action.SNOOZE_ALARM` | `com.oneplus.deskclock/.HandleApiCalls` (requires `SET_ALARM`), `com.google.android.deskclock/com.android.deskclock.HandleApiCalls` |
| `android.intent.action.SHOW_ALARMS` | `com.oneplus.deskclock/.HandleApiCalls` (requires `SET_ALARM`), `com.google.android.deskclock/com.android.deskclock.HandleApiCalls` |
| `android.intent.action.DISMISS_TIMER` | `com.google.android.deskclock/com.android.deskclock.HandleApiCalls` (only handler) |
| `android.intent.action.SHOW_TIMERS` | `com.oneplus.deskclock/.HandleApiCalls` (requires `SET_ALARM`), `com.google.android.deskclock/com.android.deskclock.HandleApiCalls` |

Important manifest and chooser findings:
- `app/src/main/AndroidManifest.xml:14` already declares `com.android.alarm.permission.SET_ALARM`.
- Installed `app.maya.agent` `queriesIntents` includes `SET_TIMER`, `SET_ALARM`, `SHOW_TIMERS`, and `SHOW_ALARMS`, and omits `DISMISS_ALARM`, `SNOOZE_ALARM`, and `DISMISS_TIMER`.
- On Android 11+ (`targetSdk = 35`), `resolveActivity()` returns `null` for those three actions until they are added to `<queries>` in `app/src/main/AndroidManifest.xml`.
- Four of the five actions resolve to two clock apps, so firing them without `setPackage(...)` opens an Android app chooser.

Branch note for Wave 1 Packet 1.6:
- Add `DISMISS_ALARM`, `SNOOZE_ALARM`, and `SHOW_ALARMS` to `NoUiRegistry.kt` targeting `com.google.android.deskclock` (or the user's preferred clock package), plus `DISMISS_TIMER` (`com.google.android.deskclock` is the only handler).
- Add `<action>` entries for `DISMISS_ALARM`, `SNOOZE_ALARM`, and `DISMISS_TIMER` inside `<queries>` in `app/src/main/AndroidManifest.xml` before calling `resolveActivity()`.
