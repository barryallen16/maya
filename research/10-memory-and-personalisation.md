# Memory and personalisation

Two kinds of memory, after MobileGPT (task memory and replay) and AutoDroid (app memory). Full
citations are in [references](references.md).

## PlanCache: replaying learned commands (`core/PlanCache.kt`)

- **Learning.** After a plan finishes `done`, the command becomes a word pattern with slots:
  - `{c}`: the contact the plan used;
  - `{t}`: the message text, only when it appears word for word in the command;
  - `{n}`: numbers;
  - `{q}`: a search or place.

  For example, "Vikram-kku message pannu naan late-aa varen" becomes
  `{c0} kku message pannu {t0}`, so "Naga-kku message pannu …" replays with no model call.
- **Tamil endings** are normalised, so "Nagakku", "Naga-ku" and "Naga kku" all match.
- **Never cached:**
  - failed or cancelled plans;
  - questions and answers;
  - rewritten text;
  - message reading or replying;
  - app links;
  - patterns with fewer than two command words.
- **Replay.**
  - Each contact is resolved again with no close second (score ≥ 0.85), or the planner is used.
  - Calls and sends still ask yes/no.
  - Payment words always go to the planner.
  - Any replay that does not end `done` deletes its template.
  - The cache holds up to 64 entries and evicts the least recently used.

## PersonalFacts: things the user teaches by voice (`core/PersonalFacts.kt`)

- **Teach:** "en veedu Anna Nagar", "my home is …", "en office Tidel Park", "Vikram en friend".
- **Forget:** "forget my home", "en veedu-a marandhudu"; "forget everything" asks yes/no first.
- **Use:**
  - The planner gets a short "About the user" block, at most 20 facts of 60 characters each.
  - "veetukku vazhi kaattu" navigates home.
  - "en friend-kku call pannu" adds the friend to the contact candidates.
- **Invalidation:** changing a fact invalidates the plans learned under the old facts.

## Privacy

- Data is stored only in app-private files: `plan_cache.json` and `personal_facts.json`.
- Templates keep the command words and slot references only. Tests check that message bodies and
  names are never stored.
- Logs carry step types, confidence and counts only.

## Next

Learn preferred apps per intent from use and corrections: music on Spotify rather than YouTube,
rides on Rapido rather than Uber.
