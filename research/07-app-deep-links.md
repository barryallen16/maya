# App deep links instead of screen tapping

Tapping through screens is the main source of agent failure. Device logs show 17 tasks hit by
wrong taps and 17 by screen timing (see [02](02-device-log-failure-analysis.md)). API-first agents
avoid most of these taps: MAS-Bench reports that hybrid API+GUI agents are more efficient, and UFO2
reports fewer LLM calls with API-first actions (see [references](references.md)).

## Verified on a POCO F6 (Android 16)

Resolution was checked read-only with `pm resolve-activity` against an explicit package.

| App | Link | Resolves | Confidence |
|---|---|---|---|
| Swiggy | `https://www.swiggy.com/search?query=Q` | yes (`DeepLinkActivity`) | medium (website URL) |
| Zomato | `https://www.zomato.com/search?q=Q` | yes (`WeblinkRouter`) | low-medium |
| Blinkit | `https://blinkit.com/s/?q=Q` | yes | medium |
| Uber | `https://m.uber.com/ul/?action=setPickup&pickup=my_location&dropoff[formatted_address]=D` | yes | medium (Uber docs; lat/long preferred) |
| Spotify | `https://open.spotify.com/search/Q` | yes | medium-high |
| YouTube | `https://www.youtube.com/results?search_query=Q`, `/@handle` | yes | high |
| YouTube Music | `https://music.youtube.com/search?q=Q` | yes | medium |
| Netflix | `https://www.netflix.com/search?q=Q` | yes | medium |
| Instagram | `https://www.instagram.com/<user>/` | yes | high |
| Telegram | `https://t.me/<user>` | yes | high (Telegram docs) |
| Gmail | `ACTION_SENDTO mailto:` | yes | high (framework) |
| Dialer / SMS | `ACTION_DIAL tel:` / `ACTION_SENDTO smsto:` | yes | high (framework) |
| Maps | `geo:0,0?q=` (search), `google.navigation:q=` (navigate) | yes | high (Maps intents docs) |
| Play Store | `market://search?q=`, `market://details?id=` | yes | high |
| Google search | `https://www.google.com/search?q=`, `ACTION_WEB_SEARCH` | yes | high |

**Not included:**
- *Couldn't be checked* (not installed on the test phone): Zepto, Amazon, Flipkart, Myntra, Ola,
  BookMyShow, IRCTC, MakeMyTrip, Hotstar, Prime Video, Keep, Translate.
- *Doesn't resolve:* Rapido (`https://m.rapido.bike/`, `rapido://`) and Instamart search.
- *Resolves but undocumented:* Truecaller and Telegram search.

## Implementation

- `core/DeepLinks.kt` builds an intent spec from a package, an action and a query. Queries are
  RFC 3986-encoded, including Tamil text.
- The planner tools are `app_search` and `app_open`.
- `MayaService.openAppLink` checks that the link resolves, launches it and waits for the app to
  come to the front. The screen agent is then told where it starts ("opened on its search for X")
  and only finishes the last tap.
- When a link doesn't resolve, Maya falls back to opening the app and handing a search task to the
  screen agent.

**Caveat:** "resolves" proves the app accepts the URL, not that it lands on results. The hand-off
goal tells the agent to search if results are not showing.
