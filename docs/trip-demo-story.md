# Trip Demo Story (Munnar Trip)

This scenario tests Maya end to end across 5 Indian languages plus English, with one shared phone passed between family members.

## Trip Facts

- Destination: Munnar
- Train: 7:45 PM (night train), train no 40161, departing from Chennai Central
- Home location: Prajwal Vaigai (first result on Google Maps)
- WhatsApp group: `munnar porom`
- Packing list in Google Tasks (after removing all duplicate "Buy milk" tasks):
  - 3 sets of dress
  - 2 sets of night dress
  - Towel

## Cast

- User: Tamil
- Mom: Hindi
- Dad: Telugu
- Cousin 1 (car owner): Kannada
- Cousin 2 (traveling together): Malayalam

## Scenes

1. Trip prep (User, Tamil): open the trip packing list in Google Tasks, read essentials, inspect task details/notes, deadlines, reminders, and subtasks.
2. Trip WhatsApp group poll (User, Tamil): open the `munnar porom` WhatsApp group and create a poll asking departure time or confirmation, stopping before Send poll until confirmed.
   This scene only posts the poll, with no call.
   Calls happen only when explicitly requested in a separate command.
3. Mom's daily reminder (Mom, Hindi): Mom says in Hindi that the user will forget to call her, so Maya adds a daily repeating call reminder in Google Tasks using the Repeat option.
4. Dad's train check (Dad, Telugu): Dad asks in Telugu what time train 40161 to Munnar leaves from Chennai Central (7:45 PM night train), and Maya answers.
5. Fare check before leaving (User, Tamil): check Rapido auto fare from CMBT Metro to Chennai Central as read-only (`only_fares: true`), with no booking.
6. Cousin 1 offers a car drop (Cousin 1, Kannada): Cousin 1 says in Kannada "why book Rapido, I will drop you in my car."
   Because no ride was booked, Maya skips booking with nothing to cancel.
7. Distance and ETA to metro parking (Cousin 1, Kannada): Cousin 1 asks how far Koyambedu metro parking is from Prajwal Vaigai (Home) and how long it takes; Maya reads distance and ETA from Google Maps.
8. Car ride song request (User, Tamil/English): while riding in the car to the metro, ask Maya to play "Imagino Romancephilia" (verify spelling and exact track match before playing).
9. Metro ticket request (Cousin 2, Malayalam): after reaching Koyambedu metro, Cousin 2 asks in Malayalam for a Chennai Metro ticket from Koyambedu to Chennai Central.
   Maya advances up to the checkout preview and stops before payment.

## Voice & Demo Execution Plan

1. Clean background noise from each reference audio clip before cloning (existing custom voice ID plus 5-6 family/friend clips).
2. Lock the script line and language for each speaker (Tamil, Hindi, Telugu, Kannada, Malayalam, English).
3. Synthesize 16 kHz mono `.wav` input clips with `SARVAM_API_KEY` from `maya\.env` (never print or commit the key).
4. Push clips to `files/voice/` and run the full sequence via `DEBUG_RUN --es audio ...` on `c94f6691`.
5. Capture `files/maya_raw.log` before and after each run, inspect input/output TTS transcripts and results, and fix failures one by one.

## Guardrails

- Never auto-confirm bookings, orders, calls, or payments.
- Never require GPS when a saved in-app address (Swiggy, Instamart, Blinkit, Zomato) or explicit pickup (`from`) is already known.
- Capture `files/maya_raw.log` before every test run and inspect the raw log after every run.
- Pause media, stop navigation, and stop test timers between scenarios.
