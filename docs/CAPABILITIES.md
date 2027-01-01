# Maya capabilities

This file tracks what Maya can do across Android built-ins, supported third-party apps, and actions Maya refuses.
Keep it in sync with [AppCapabilities.kt](../app/src/main/java/app/maya/agent/core/AppCapabilities.kt).

## Works without extra apps

Maya handles these actions locally or through built-in Android services:

- Timers, alarms, and reminders (exact alarms when permitted, Clock alarm fallback otherwise).
- Torch on/off, volume adjustments, mute/unmute, and media playback controls (play, pause, next, previous).
- Current time, date, day, and quick arithmetic.
- Regular phone calls, answer/decline/speaker/end during calls, and system settings panels (Wi-Fi, Bluetooth, display, sound, battery, location, NFC, apps, notifications).
- On-device "Hey Maya" wake word and headphone triple-tap trigger when enabled.

## Supported third-party apps

| App | Category | Package ID(s) | Play Store ID | What Maya can do | Notes |
| --- | --- | --- | --- | --- | --- |
| WhatsApp | messaging | `com.whatsapp`, `com.whatsapp.w4b` | `com.whatsapp` | Send messages, read alerts, reply, make calls, and draft group polls | Messages and replies need confirmation; polls stop before Send poll. |
| YouTube | video | `com.google.android.youtube`, `app.morphe.android.youtube` | `com.google.android.youtube` | Search and play videos or open a channel's latest upload | Morphe YouTube counts as installed. |
| YouTube Music | music | `com.google.android.apps.youtube.music`, `app.morphe.android.apps.youtube.music` | `com.google.android.apps.youtube.music` | Search and play songs, albums, and playlists | Morphe YT Music counts as installed. |
| Spotify | music | `com.spotify.music` | `com.spotify.music` | Search and play songs and playlists | Deep link search with playback guard. |
| Swiggy | food | `in.swiggy.android` | `in.swiggy.android` | Search food and Instamart groceries up to checkout | Stops before final order placement. |
| Zomato | food | `com.application.zomato` | `com.application.zomato` | Search restaurants and dishes up to checkout | Stops before final order placement. |
| Blinkit | groceries | `com.grofers.customerapp` | `com.grofers.customerapp` | Search groceries and daily essentials | Stops before final order placement. |
| Rapido | rides | `com.rapido.passenger` | `com.rapido.passenger` | Check fares and book bike, auto, or cab rides | Stops to confirm ride before booking. |
| Uber | rides | `com.ubercab` | `com.ubercab` | Check fares and book auto or cab rides | Alternative ride app; hidden from main unlock list if another ride app is installed. |
| Ola | rides | `com.olacabs.customer` | `com.olacabs.customer` | Check fares and book auto or cab rides | Alternative ride app; hidden from main unlock list if another ride app is installed. |
| Namma Yatri | rides | `in.juspay.nammayatri` | `in.juspay.nammayatri` | Check fares and book auto or cab rides | Alternative ride app; hidden from main unlock list if another ride app is installed. |
| Chennai One | metro | `in.mobility.cumta` | `in.mobility.cumta` | Look up fares and prepare Chennai metro tickets | Regional: Chennai metro tickets. Stops before UPI payment. |
| Google Tasks | tasks | `com.google.android.apps.tasks` | `com.google.android.apps.tasks` | Read checklists, add new tasks, and check off confirmed items | Never deletes tasks automatically. |
| Google Maps | maps | `com.google.android.apps.maps` | `com.google.android.apps.maps` | Start navigation, check routes, and search nearby places | Supports bike, car, and walk modes. |
| Netflix | video | `com.netflix.mediaclient` | `com.netflix.mediaclient` | Search movies and shows | Deep link search. |
| Instagram | social | `com.instagram.android` | `com.instagram.android` | Open profiles and DMs | Stops on DM list or profile. |
| Telegram | messaging | `org.telegram.messenger` | `org.telegram.messenger` | Open chats by username | Handle deep link. |
| Gmail | email | `com.google.android.gm` | `com.google.android.gm` | Open compose drafts to an email address | Never sends email automatically. |
| Amazon | shopping | `in.amazon.mShop.android.shopping` | `in.amazon.mShop.android.shopping` | Open Amazon and search products | Stops before checkout. |
| Flipkart | shopping | `com.flipkart.android` | `com.flipkart.android` | Open Flipkart and search products | Stops before checkout. |

## Missing-app behavior

- Users can ask *"what can you do?"*, *"which apps work?"*, or *"enna panna mudiyum?"* to hear up to 4 installed categories plus a pointer to Settings for the full list.
- In Settings under **What Maya can do**, Maya lists built-ins, installed supported apps (**Ready now**), missing apps (**Unlock by installing**), and optional ride alternatives when at least one ride app is already installed.
- When a task needs an app that is not installed, Maya tells the user which app to install, asks *"Open Play Store to install X?"*, and shows an **Open Play Store** button card.
- Tapping the button or saying yes opens `market://details?id=<storePackage>` and never taps Install automatically.
- Alternate builds like Morphe YouTube and Morphe YouTube Music count as installed so Maya never pushes the stock app unnecessarily.

## Never supported (hard-blocked)

- Payments, UPI transfers, bank balance checks, recharges, and bill payments (GPay, PhonePe, Paytm, BHIM, and banking apps).
- Password managers, authenticators, DigiLocker, crypto wallets, and sensitive health apps.
- Silent auto-installs or background actions without a user request.
- Automatic sends for WhatsApp, email, orders, or bookings without confirmation.

## Music search strategy

Maya does not use MCP servers for YouTube, YouTube Music, or Spotify.
It uses Android deep links plus media keys today, and tracks a live-device spike for `MEDIA_PLAY_FROM_SEARCH` and `MediaController.transportControls.playFromSearch()` in [TODO.md](../TODO.md).
