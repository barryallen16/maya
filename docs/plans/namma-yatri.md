# Plan: Namma Yatri support for Maya

Status: `NY-0`, `NY-1`, `NY-2`, `NY-3`, and `NY-5` are done (`NY-0` in `a11y-study/nammayatri/REQUIREMENTS.md`; `NY-1` redacted fixtures in `core/testkit/src/main/resources/fixtures/`; `NY-2` in `DeepLinks.kt` and `namma_yatri.txt`; `NY-3` in `core/appmodels/src/main/resources/apps/namma_yatri.json` and `NammaYatriModelTest.kt`; `NY-5` in `docs/nammayatri-beckn-spike.md`).
`NY-4` remains unbuilt.
Inputs: `a11y-study/nammayatri/REQUIREMENTS.md`, `app/src/main/java/app/maya/agent/task/AppTask.kt`, `app/src/main/java/app/maya/agent/task/RideFlow.kt`, `app/src/main/java/app/maya/agent/task/MetroFlow.kt`, `app/src/main/java/app/maya/agent/task/TaskRunner.kt`, and `app/src/main/java/app/maya/agent/core/DeepLinks.kt`.

## Why this branch exists

Agents on `vikram-work` are already executing the main 4-wave rebuild in `PLAN.md`, which models 11 apps and omits Namma Yatri (`in.juspay.nammayatri`).
This file defines isolated packets (`NY-0` through `NY-5`) that add Namma Yatri ride and metro support without duplicating or colliding with `PLAN.md` packets.
Track A uses the same compiled app model and `FlowRunner` pipeline as the rest of Maya so it works on the Play Store app (`3.3.32`) with zero root and zero re-signing.
Track B tracks an optional Beckn/ONDC headless API adapter based on `nammayatri/nammayatri`'s 8-phase rider lifecycle.

## Current state on `nammayatri-work`

- `AppTask.kt:33` already defines `TaskApps.NAMMA_YATRI = "in.juspay.nammayatri"`.
- `AppTask.kt:37` already lists `NAMMA_YATRI` last in `TaskApps.forKind[TaskKind.RIDE]` after Rapido, Uber, and Ola.
- `AppTask.kt:45` already defines `TaskApps.names[NAMMA_YATRI] = "Namma Yatri"`.
- `DeepLinks.kt` has no `NAMMA_YATRI` constant or alias phrases (`"namma yatri"`, `"ny"`).
- `app/src/main/assets/playbooks/` has no `namma_yatri.txt` fallback playbook.
- `app/src/main/assets/apps/` does not exist yet (created in `PLAN.md` Wave 2).
- `a11y-study/nammayatri/REQUIREMENTS.md` covers the Play Store `3.3.32` launch WebView, login screen, manifest schemes (`geo`, `http`, `https`, `com.mobility.movingtech`, `juspay`, `genericidp`, `recaptcha`, `fbconnect`), and the open-source 8-phase rider lifecycle from `nammayatri/nammayatri`.
- Post-login Android screens (`Home`, `Search`, `Autocomplete`, `Estimates/Offers`, `Payment`, `Active Ride`, `Cancel`, `Metro/FRFS`) are captured in `a11y-study/nammayatri/REQUIREMENTS.md` (`NY-0` complete).

## Global rules for every packet

1. Do not edit `PLAN.md`, `docs/app-model-schema.md`, or files owned by active `PLAN.md` Wave 1-3 packets unless this packet explicitly lists them under Owned files and that Wave has merged into `nammayatri-work`.
2. Create or edit only the files listed under your packet's Owned files.
3. Never commit raw captures under `a11y-study/nammayatri/captures/` and never record real names, phone numbers, addresses, or OTPs.
4. Keep every real booking, payment, and cancellation action behind explicit spoken confirmation (`confirm_before`), and stop before payment on Metro tickets.
5. Never place a real dispatch request to a live driver during automated testing; run automated tests on redacted fixtures and stub apps only.
6. Add zero Gradle dependencies; use `org.json` and stdlib Kotlin/Python.
7. Run `.\gradlew.bat :app:testDebugUnitTest` on Windows (or `python3 -I testing/run_tests.py unit` on Linux/macOS/CI) after every code packet.
8. Commit each completed packet as one small lowercase one-line commit with no agent co-author line.

## Execution overview

| Packet | Depends on | Mode | Goal | Gate before next packet |
|---|---|---|---|---|
| NY-0 | Phone signed in to Namma Yatri | Serial (1 agent + OnePlus 7T) | Capture post-login screens and finish `a11y-study/nammayatri/REQUIREMENTS.md` | Every post-login screen has exact IDs, roles, `clickable`/`editable` flags, and capture index |
| NY-1 | NY-0 | Parallel with NY-2 | Generate redacted JSON fixtures under `app/src/test/resources/fixtures/` | `fixture.py` redaction test passes with zero PII leaks |
| NY-2 | NY-0 | Parallel with NY-1 | Add `NAMMA_YATRI` alias, `geo:` deep link intent check, and short `namma_yatri.txt` playbook | `DeepLinksTest` and `PlaybooksTest` pass |
| NY-3 | NY-0, `PLAN.md` Wave 1 + P2.1 merged | Serial | Add `app/src/main/assets/apps/namma_yatri.json` and `NammaYatriModelTest.kt` | Model loads, selector lint passes, fixture state/flow tests pass |
| NY-4 | NY-3, `PLAN.md` Wave 3 merged | Parallel with NY-5 | Wire `namma_yatri` E2E scenarios, safety tests, and Metro (`FRFS`) handoff tests | Unit suite green, `ModelSafetyTest` green, privacy logcheck green |
| NY-5 | NY-0 | Independent (optional Track B) | Design and prototype Beckn/ONDC API adapter (`NoUiHandler` spike) against mock server | Mock `/search -> /select -> /init -> /confirm` flow tested with zero network credentials committed |

## Packet NY-0: post-login device accessibility capture (serial, 20 to 30 min)

- Prerequisite: user signs into `in.juspay.nammayatri` (`3.3.32`) on the OnePlus 7T (`HD1901`, Android 12).
- Inputs: `a11y-study/nammayatri/REQUIREMENTS.md`, `a11y-study/tools/a11y.py`, `a11y-study/NO_UI_PATHS.md`.
- Owned files: `a11y-study/nammayatri/REQUIREMENTS.md` (edit).
  Raw dumps stay in gitignored `a11y-study/nammayatri/captures/`.
- Forbidden files: all Kotlin files, all JSON models, `PLAN.md`.
- Exact steps:
  1. Check `LocationSettingsCheckerActivity` behavior with device location off (tap `"No, thanks"` if manual pickup is supported, and record both buttons).
  2. Capture and inspect the post-login WebView or native Home screen, checking whether `webview_close` appears again and recording the destination entry node.
  3. Capture Pickup and Drop search, typing a short test query, and recording `EditText` vs non-editable `View`, `ACTION_SET_TEXT` support, suggestion rows, and favourite/saved rows.
  4. Select a pickup and drop pair to capture the Estimate screen; record every vehicle row (`Auto`, `Cab`, `Bike`, `Mini`, `Sedan`, etc.), exact `clickable`/`focusable` flags, price/ETA wording, surge text, and whether driver offers appear in auto-assign or manual-pick mode.
  5. Open the Payment method sheet without paying; record whether it renders native nodes or an opaque WebView/Juspay sheet, and verify whether `Cash` is selectable and labeled.
  6. Stop before tapping the final booking button unless the user explicitly starts a ride themselves; if the user runs a live ride and cancels, passively dump searching/assigned/OTP/chat/cancel screens via `uiautomator dump` every 2 seconds.
  7. Open Metro/Public Transport inside Namma Yatri (if available in Chennai for this account); capture station search, single/return toggle, passenger count, fare, and stop before payment.
  8. Run `adb shell cmd package query-activities -a android.intent.action.VIEW -d "geo:13.0827,80.2707"` to verify whether `geo:` opens Namma Yatri directly on a destination screen.
  9. Re-run `adb shell dumpsys shortcut in.juspay.nammayatri` after login to record any dynamic saved-place shortcuts without copying private labels.
  10. Update `a11y-study/nammayatri/REQUIREMENTS.md` with sections matching `a11y-study/rapido/REQUIREMENTS.md` plus a capture index and explicit `NY_INPUT_IS_EDITABLE`, `NY_DROP_HAS_ACTION_SET_TEXT`, `NY_FARE_ROW_IS_CLICKABLE`, `NY_FARE_ROW_HAS_VIEW_ID`, and `NY_PAYMENT_SHEET_IS_READABLE` booleans.
- Done criteria: `REQUIREMENTS.md` covers all reachable post-login screens with zero private text and all 5 probe booleans recorded.

## Packet NY-1: redacted Namma Yatri fixtures (15 min)

- Inputs: `docs/app-model-schema.md` section 5, `a11y-study/tools/fixture.py` (from `PLAN.md` P1.3), local `a11y-study/nammayatri/captures/*.xml`.
- Owned files (create):
  - `app/src/test/resources/fixtures/nammayatri_home.json`
  - `app/src/test/resources/fixtures/nammayatri_search_results.json`
  - `app/src/test/resources/fixtures/nammayatri_estimates.json`
  - `app/src/test/resources/fixtures/nammayatri_payment_sheet.json` (only if NY-0 shows readable nodes)
  - `app/src/test/resources/fixtures/nammayatri_metro_form.json` (only if Metro exists in NY-0)
- Forbidden files: all Kotlin files, `a11y-study/nammayatri/captures/*` (read-only).
- Exact steps:
  1. Run `python a11y-study/tools/fixture.py --input <xml> --app namma_yatri --screen <name> --out <json>` for each captured screen.
  2. Confirm exit code `0` on every fixture (zero 10+ digit numbers, zero emails, zero real addresses or contact names).
  3. Add one smoke check verifying `parentId` links and synthetic rupee amounts survived redaction.
- Done criteria: all generated fixtures pass `fixture.py` checks and `python -B -m unittest a11y-study/tools/test_fixture.py`.

## Packet NY-2: `DeepLinks`, alias resolution, and fallback playbook (15 to 20 min)

- Inputs: `a11y-study/nammayatri/REQUIREMENTS.md` (updated by NY-0), `app/src/main/java/app/maya/agent/core/DeepLinks.kt`, `app/src/main/java/app/maya/agent/core/Playbooks.kt`.
- Owned files (edit/create):
  - `app/src/main/java/app/maya/agent/core/DeepLinks.kt` (add `const val NAMMA_YATRI = "in.juspay.nammayatri"`, alias phrases `"namma yatri"`, `"nammayatri"`, `"ny"`, and `geo:` entry only if NY-0 verified it resolves to a booking/destination view)
  - `app/src/main/assets/playbooks/namma_yatri.txt` (create concise fallback tips verified strictly by NY-0, under 12 lines)
  - `app/src/test/java/app/maya/agent/core/DeepLinksTest.kt` (add alias and `geo:` intent test)
  - `app/src/test/java/app/maya/agent/core/PlaybooksTest.kt` (add load check if playbooks are enumerated)
- Forbidden files: `PLAN.md`, `RideFlow.kt`, `FlowRunner.kt`, `Planner.kt`.
- Conflict warning: coordinate with `PLAN.md` P1.5 if `DeepLinks.kt` or `Playbooks.kt` is edited on `vikram-work` at the same time; rebase onto `vikram-work` first.
- Exact steps:
  1. Add `NAMMA_YATRI` constant and alias phrases in `DeepLinks.kt`.
  2. Add a `geo:` `IntentSpec` builder only if NY-0 step 8 verified it lands on a usable screen; otherwise leave `NAMMA_YATRI` out of `ENTITY_APPS` and note why in `REQUIREMENTS.md`.
  3. Write `namma_yatri.txt` covering only verified NY-0 facts: dismissing the initial WebView/promo, `"No, thanks"` on the location dialog if manual entry works, selecting Cash, and stopping before booking/payment.
  4. Add unit tests for alias matching and playbook loading.
- Done criteria: `.\gradlew.bat :app:testDebugUnitTest --tests "app.maya.agent.core.DeepLinksTest" --tests "app.maya.agent.core.PlaybooksTest"` passes.

## Packet NY-3: compiled app model `namma_yatri.json` and unit tests (30 to 45 min)

- Prerequisite: `PLAN.md` Wave 1 (`AppModel`, `Selector`, `StateMatcher`, `rawTree`) and Packet 2.1 (`FlowRunner`) merged into `nammayatri-work`, plus NY-0 and NY-1 complete.
- Inputs: `docs/app-model-schema.md` sections 2, 3, 4; `a11y-study/nammayatri/REQUIREMENTS.md`; `app/src/test/resources/fixtures/nammayatri_*.json`.
- Owned files (create):
  - `app/src/main/assets/apps/namma_yatri.json`
  - `app/src/test/java/app/maya/agent/core/apps/NammaYatriModelTest.kt`
- Forbidden files: `RideFlow.kt`, `MetroFlow.kt`, `FlowRunner.kt`, `Planner.kt`, `SafetyGate.kt`, `assets/apps/rapido.json`.
- Exact steps:
  1. Model every verified state from NY-0 in `namma_yatri.json`: `webview_promo`, `login_required`, `play_location_accuracy`, `home`, `trip_search`, `autocomplete`, `estimates`, `driver_offers` (if separate), `payment_sheet`, `active_ride`, `cancel_sheet`, and `metro_form` (if present).
  2. Set `gestureOnly` on any selector where NY-0 recorded `clickable=false`, and set `inputStrategy` according to `NY_INPUT_IS_EDITABLE` and `NY_DROP_HAS_ACTION_SET_TEXT` (`a11y_ime` or `focus_set_text` fallback if non-editable).
  3. Define three flows mapped directly to the 8-phase lifecycle from `nammayatri/nammayatri`:
     - `read_fares`: open -> dismiss WebView/location dialog -> set drop (and pickup if requested) -> read estimates -> return fares without booking.
     - `book_ride`: same as `read_fares` -> let user pick vehicle/offer (ask when missing or tied) -> select Cash (stop and hand over if Cash unavailable or payment sheet unreadable) -> explicit spoken confirmation -> tap Book -> wait for assigned ride/OTP.
     - `book_metro` (only if Metro exists in NY-0): open Metro -> set stations -> set single/return and passenger count -> read fare -> explicit spoken confirmation -> stop at payment sheet handover.
  4. Mark `login_required` as an immediate user-handover state so Maya never attempts to enter phone numbers or OTPs.
  5. Mark final booking, payment, and cancellation confirm controls under `safety.confirm` or `safety.blocked`.
  6. Write `NammaYatriModelTest.kt` verifying schema validation, state matching on every fixture from NY-1, `read_fares` reading all synthetic vehicle prices without tapping Book, `book_ride` stopping on `login_required` and declining on `"no"`, and `book_ride` aborting cleanly when `Cash` is unavailable.
- Done criteria: `NammaYatriModelTest` passes and `python a11y-study/tools/lint_selectors.py` (when Wave 4 tool exists) reports zero errors for `namma_yatri.json`.

## Packet NY-4: E2E scenarios, safety checks, and `RideFlow` parity (20 to 30 min)

- Prerequisite: NY-3 and `PLAN.md` Wave 3 (`AppModelRegistry`, `AppFlowDispatcher`, `ModelSafetyTest`) merged into `nammayatri-work`.
- Inputs: `testing/e2e/scenarios/app_flows.json`, `app/src/test/java/app/maya/agent/core/ModelSafetyTest.kt`, `app/src/main/java/app/maya/agent/task/TaskRunner.kt`, `app/src/main/java/app/maya/agent/task/RideFlow.kt`.
- Owned files (edit/create):
  - `testing/e2e/scenarios/nammayatri_flows.json` (create)
  - `app/src/test/java/app/maya/agent/task/NammaYatriRideFlowTest.kt` (create: tests legacy `RideFlow` fallback only if `namma_yatri.json` cannot cover a screen)
  - `app/src/test/java/app/maya/agent/core/ModelSafetyTest.kt` (add Namma Yatri irreversible booking, payment, and cancel assertions)
  - `app/src/main/java/app/maya/agent/task/AppTask.kt` (edit only when NY-0 proves `namma_yatri.json` should move ahead of Rapido or join `TaskKind.METRO` alongside `CHENNAI_ONE`)
- Forbidden files: `Planner.kt`, `AgentLoop.kt`, `MayaService.kt`, `SafetyGate.kt`.
- Exact steps:
  1. Add replay scenarios in `nammayatri_flows.json`: read fares (stops before booking), book ride denied on `"no"`, login screen handover, Cash unavailable handover, and Metro fare stop-before-pay (if supported).
  2. Add safety tests verifying final booking, cancellation, and payment buttons in `namma_yatri.json` never execute without confirmation.
  3. Decide `TaskApps.forKind[TaskKind.RIDE]` priority order based on NY-0 reliability results vs Rapido `8.139.0` (only change order after live OnePlus 7T dry-run parity passes on Namma Yatri).
  4. Verify privacy checks (`testing/e2e/maya_e2e/logcheck.py`) pass with zero leaked addresses, OTPs, or driver phone numbers.
- Done criteria: full unit suite passes, `nammayatri_flows.json` validates, `ModelSafetyTest` passes, and live OnePlus 7T dry-run reads real fares without booking.

## Packet NY-5: optional Beckn/ONDC headless API spike (Track B, independent, 1 to 2 hours)

- Status: optional R&D spike; does not block Track A.
- Inputs: `nammayatri/nammayatri` docs (`docs/backend/03-rider-app.md`, `05-beckn-protocol-flow.md`, `06-ride-flow.md`, `10-frfs-public-transport.md`), `a11y-study/nammayatri/REQUIREMENTS.md`.
- Owned files (create):
  - `docs/nammayatri-beckn-spike.md` (document exact request/response payloads for `/search`, `/on_search`, `/select`, `/on_select`, `/init`, `/on_init`, `/confirm`, `/on_confirm`, `/cancel`, and FRFS metro endpoints)
  - `testing/beckn-mock/` (optional local stdlib Python mock server simulating the 8-phase callback loop for offline Maya tests)
- Forbidden files: all production Kotlin files until onboarding credentials and buyer-app architecture are decided.
- Scope limits:
  - Production rides on Namma Yatri's live network require Beckn/ONDC buyer-app onboarding (signing keys, registry entry, callback HTTPS endpoint) or a self-hosted `nammayatri` sandbox.
  - Never hardcode API keys, signing keys, or user tokens in the repo.
  - Keep money movement out of scope: Maya may only create Cash rides or hand over payment links to the user.
- Done criteria: `docs/nammayatri-beckn-spike.md` specifies exact JSON contracts, confirmation gates, and onboarding prerequisites so a later branch can decide whether to build a `NoUiHandler` backend client.

## Coordination with `vikram-work`

- Merge or rebase `vikram-work` into `nammayatri-work` before starting NY-3 and NY-4 so `namma_yatri.json` compiles against the exact finalized `AppModel`, `Selector`, `FlowRunner`, and `AppModelRegistry` signatures.
- Keep NY-0 and NY-1 independent so they can run immediately once the phone is logged into Namma Yatri.
- Do not touch `rapido-rev` (`morphe-rapido/` is a separate experiment on Rapido `8.138.0`).
