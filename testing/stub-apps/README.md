# Stub apps for Maya's end-to-end tests

Test doubles for the apps Maya drives. Each one has the real app's package name, launcher and
the intent filters Maya uses, and a minimal UI with the view ids and labels Maya reads. Each one
records every intent and user action, so a test can check what Maya did without a real account
and without messaging anyone. Install them on emulators only.

| Module | Package | Handles | Records (besides `intent`) |
|---|---|---|---|
| `whatsapp` | `com.whatsapp` | `https://api.whatsapp.com/send?phone=&text=`, `https://wa.me/<phone>?text=`, `whatsapp://send` | `chat_opened`, `sent`, `call`, `call_ended`, `contact_info`, `chat_picker`, `invalid_link`, `open_chat` |
| `youtube` | `com.google.android.youtube` | `ACTION_SEARCH` + `query`, `youtube.com/results?search_query=`, `/@handle`, `/watch?v=`, `youtu.be`, `vnd.youtube:` | `results`, `search`, `play`, `playback`, `pause`, `resume`, `channel`, `subscribe` |
| `swiggy` | `in.swiggy.android` | `https://www.swiggy.com/search?query=`, `swiggy://` | `search`, `open_restaurant`, `add_to_cart`, `view_cart`, `place_order` |
| `spotify` | `com.spotify.music` | `https://open.spotify.com/search/<q>`, other `open.spotify.com` pages, `spotify:` | `search`, `play`, `playback`, `pause`, `resume` |
| `maps` | `com.google.android.apps.maps` | `google.navigation:q=`, `geo:`, `maps.google.com`, `google.com/maps` | `navigate`, `search`, `place_selected` |
| `instagram` | `com.instagram.android` | launcher, `instagram.com/<handle>/`, `instagram://user` | `open`, `profile`, `follow` |

`core` holds the shared code: the event log and its content provider, the link parsers, the
deterministic fake catalogs, UI helpers and a media playback service.

## Build and install

```
scripts/build.sh                          # offline, JDK 17; unit tests, then build/apks/<module>.apk
scripts/install.sh emulator-5554          # every stub (adb install -r -g -t); emulators only
scripts/install.sh emulator-5554 whatsapp spotify
```

`install.sh` refuses non-emulators and skips a package that is a system app on the image
(YouTube and Maps on Google APIs images); see Limits.

`scripts/selftest.sh emulator-5554 [stub…]` checks installed stubs without Maya. It sends each
one the intent Maya sends, taps where Maya's agent would, and checks the records and, for the
players, the media session state. To check a stub built with `-PstubIdSuffix=.check`, run
`SUFFIX=.check scripts/selftest.sh emulator-5554 youtube`.

## Reading the records

Every record is one JSON object: `seq`, `time` (epoch ms), `iso` (UTC), `pkg`, `type`, then the
fields of that type. An `intent` record has `activity`, `delivery` (`create` or `new_intent`),
`action`, `data`, `mime`, `categories`, `extras`, `flags` and `referrer` (for example
`android-app://app.maya.agent`).

```
adb shell content query  --uri content://com.whatsapp.stub.events/events
adb shell content query  --uri content://com.whatsapp.stub.events/events --where type=sent
adb shell content query  --uri content://com.whatsapp.stub.events/events --where "'seq>3'"
adb shell content delete --uri content://com.whatsapp.stub.events/events     # clear
adb shell run-as com.whatsapp cat files/stub-events.jsonl                    # same data, raw
scripts/events.sh emulator-5554 whatsapp [type|--clear]                      # JSON lines only
```

Each row has `seq`, `type` and `json` (the whole record). The authority is
`<package>.stub.events` for every stub. The provider requires `android.permission.DUMP`, which
only the shell and the system hold, so other apps cannot read or clear the records.
`content insert --uri ... --bind type:s:marker --bind note:s:scenario-3` adds a marker record.

Between scenarios, clear the records and `adb shell am force-stop <package>`.

## Smoke test

```
scripts/smoke-test.sh emulator-5554 [path/to/maya/app-debug.apk]   # Maya sends for real
scripts/smoke-test.sh emulator-5554 --direct                       # stub only
```

The test sends Maya the command "Vikram-kku message pannu naan late-aa varen" with confirm=yes and
dryrun=false, then checks that the WhatsApp stub recorded `sent` with Vikram's number and the
text. Maya needs its accessibility service and Sarvam key (the E2E bootstrap sets both), and the
run makes a few real Sarvam requests. Without them the test falls back to `--direct`.

## Adding a stub

1. Copy `instagram/` (the smallest), and set `namespace` and `applicationId` to the real
   package. The namespace must match so that view ids read `<package>:id/<name>`.
2. Add `include(":<module>")` to `settings.gradle.kts` and the module to `MODULES` in
   `scripts/build.sh` and `STUBS` in `scripts/common.sh`.
3. In the manifest, declare a `MAIN`/`LAUNCHER` entry; Maya's `<queries>` only sees packages
   that have one. Then add the intent filters Maya sends. Use an `activity-alias` to reuse the
   real app's component name.
4. Extend `StubActivity`, which records every intent. Call `record(type, ...)` for actions.
   Put the ids Maya reads in `res/values/ids.xml`, and give icon buttons a content description
   and no text.
5. Put link parsing and fake content in `core` (`Links.kt`, `Catalog.kt`) with unit tests.

## Limits

- **Signatures.** The stubs are signed with the debug key, so a real app with the same package
  must be absent. Uninstall it, or for system apps use an image without Google apps (the
  `default` system image) or remove them once from a `-writable-system` AVD. On the current
  Google APIs AVDs, YouTube and Maps are system apps, so their stubs cannot be installed there.
  `-PstubIdSuffix=.check` builds them under another package for UI checks only.
- **Fidelity.** The view ids and labels Maya depends on match the real apps: WhatsApp `entry`,
  `send` (shown only while there is text), `conversation_contact*`, "Voice call"; YouTube
  `search_query`, `linearLayout`/`text` and the result descriptions. Layout, styling, other ids,
  dialogs and network states are simplified. Content is generated from the query, so the same
  query always gives the same results.
- Playback is silence from a real `MediaSession` and `AudioTrack`. It never requests audio
  focus.
- Records contain the test texts in plain form; they stay on the emulator.
