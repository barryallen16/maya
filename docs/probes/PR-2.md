# PR-2: Input strategies per field and API

**Question and method.** Can `ACTION_SET_TEXT`, focus-then-`ACTION_SET_TEXT`, clipboard-`ACTION_PASTE`
and keyboard input land text on the fields in §5.4, on API 30 and API 33 (incl. `set_text` on API 31),
and does the IME keyboard keep a clipboard history? Decides `inputs.strategies`.

**Device / API.** Stock Google APIs arm64 emulators, API 30 and API 33, package `app.maya.probe`
(K0.0 probe app). D1 (OnePlus 7T, API 31) and D2 (Xiaomi/POCO, API 33+) were not available.

**Steps.**

1. Enable the probe accessibility service and the probe IME (`ProbeImeService`).
2. Open the Settings search field and the Messages compose field.
3. For each field, send `app.maya.probe.INPUT` with `kind=setText` and `strategy` in
   `action` (`ACTION_SET_TEXT`), `focusAction` (`ACTION_FOCUS` then `ACTION_SET_TEXT`), `paste`
   (clipboard primary clip, focus, `ACTION_PASTE`), and `ime` (`adb shell input text` with the probe
   IME selected).
4. Capture a fresh dump with `app.maya.probe.CAPTURE` and read the `editable` node text and actions.
   Only structure and synthetic words were recorded.

**Structure-only observations (synthetic text).**

| Field | API 30 node | API 33 node |
|---|---|---|
| Settings search | `android:id/search_src_text`, flags `editable=true`, `showingHintText=true`, `text=""`, hint `Search…`, actions `CLICK, LONG_CLICK, PASTE, SET_TEXT, IME_ENTER` | `com.google.android.settings.intelligence:id/open_search_view_edit_text`, same flags and actions |
| Messages compose | `com.google.android.apps.messaging:id/compose_message_text`, flags `editable=true`, actions `CLICK, LONG_CLICK, PASTE, SET_TEXT, IME_ENTER` | same view id, flags and actions |

- Settings search: `action`, `focusAction`, `paste` and `ime` all returned `performed=true` and the
  synthetic text landed, on both API 30 and API 33.
- Messages compose: `action`, `focusAction` and `paste` returned `performed=true` and text landed on
  both APIs. `ime` landed on API 33. On API 30 the IME text landed; because the unsent draft persisted
  between launches, one `paste` run appended to the restored draft rather than replacing it.
- Clipboard write + `ACTION_PASTE` from the background broadcast receiver succeeded on both APIs in
  these runs (clip label `probe`); no clipboard history per keyboard was checked.
- Hint-as-text: empty Settings search reported `showingHintText=true` with `text=""`, `hint` holding
  the hint and `rawText` keeping the original; Messages compose hint `Text message` behaved the same.
- API 31 `set_text` behavior was not tested (no API 31 emulator image installed in this baseline).

**Decision (baseline).** All four input strategies work on the tested stock fields on API 30 and
API 33; view ids differ between APIs for the Settings search field. D1 pre-API-33 input behavior,
OEM fields, keyboard clipboard history and API 31 `set_text` remain to be probed on D1/D2 before
`inputs.strategies` is fixed.
