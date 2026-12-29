# Trip Demo Story

This scenario tests Maya end to end across 5 Indian languages plus English, with one shared phone passed between family members.

## Cast

- User: Tamil
- Mom: Hindi
- Dad: Telugu
- Cousin 1 (car owner): Kannada
- Cousin 2 (traveling together): Malayalam

## Scenes

1. Trip prep (User, Tamil): open the trip packing list in Google Tasks, read essentials, inspect task details/notes, deadlines, reminders, and subtasks.
2. Unread WhatsApp messages (User, Tamil): read unread notifications from the trip WhatsApp group, skip promo emails/SMS, remember which group and person are active across turns, and call the person when asked (with spoken confirmation).
3. Mom's daily reminder (Mom, Hindi): Mom says in Hindi that the user will forget to call her, so Maya adds a daily repeating call reminder in Google Tasks using the Repeat option.
4. Dad's train check (Dad, Telugu): Dad asks in Telugu what time the train leaves, and Maya answers.
5. Fare check before leaving (User, Tamil): check Rapido auto fare from CMBT Metro to Chennai Central as read-only (`only_fares: true`), with no booking.
6. Cousin 1 offers a car drop (Cousin 1, Kannada): Cousin 1 says in Kannada "why book Rapido, I will drop you in my car."
   Because no ride was booked, Maya skips booking with nothing to cancel.
7. Distance and ETA to metro parking (Cousin 1, Kannada): Cousin 1 asks how far Koyambedu metro parking is and how long it takes; Maya reads distance and ETA from Google Maps.
8. Metro ticket request (Cousin 2, Malayalam): after reaching Koyambedu metro, Cousin 2 asks in Malayalam for a Chennai Metro ticket from Koyambedu to Chennai Central.
   Maya advances up to the checkout preview and stops before payment.

## Guardrails

- Never auto-confirm bookings, orders, calls, or payments.
- Never require GPS when a saved in-app address (Swiggy, Instamart, Blinkit, Zomato) or explicit pickup (`from`) is already known.
- Capture `files/maya_raw.log` before every test run and inspect the raw log after every run.
- Pause media, stop navigation, and stop test timers between scenarios.
