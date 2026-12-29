# Namma Yatri Beckn/ONDC API spike

Status: design specification only (Track B).
This document maps the open-source `nammayatri/nammayatri` 8-phase rider lifecycle to Beckn/ONDC buyer-app JSON contracts so a later branch can decide whether to build a `NoUiHandler` backend adapter.
Production traffic stays on the Track A accessibility model until buyer-app credentials and callback hosting are approved.

## Context envelope

Every Beckn request and callback carries a `context` object:

```json
{
  "domain": "ONDC:TRV10",
  "country": "IND",
  "city": "std:044",
  "action": "search",
  "core_version": "2.0.0",
  "bap_id": "<buyer-app-id>",
  "bap_uri": "https://<buyer-callback-host>/beckn",
  "bpp_id": "<seller-app-id>",
  "bpp_uri": "https://<seller-host>/beckn",
  "transaction_id": "<uuid>",
  "message_id": "<uuid>",
  "timestamp": "2026-12-29T19:00:00.000Z",
  "ttl": "PT30S"
}
```

Use `domain: "ONDC:TRV11"` for FRFS metro and public transport requests.
Keep `transaction_id` stable across one ride or ticket attempt and generate a new `message_id` for each request/callback pair.

## Ride lifecycle contracts

### 1. `/search` and `/on_search`

Buyer sends pickup and drop coordinates to discover available vehicle estimates:

```json
{
  "context": { "domain": "ONDC:TRV10", "action": "search" },
  "message": {
    "intent": {
      "fulfillment": {
        "stops": [
          { "type": "START", "location": { "gps": "13.0827,80.2707" } },
          { "type": "END", "location": { "gps": "13.0694,80.2054" } }
        ]
      }
    }
  }
}
```

Seller responds asynchronously on `/on_search` with `message.catalog.providers[]`, each listing `items[]` (vehicle variants such as Auto, AC Cab, and Singapengal Auto), `price.currency` (`"INR"`), `price.value`, and `fulfillments[]` with estimated pickup duration.
`nammayatri` stores this step in `Search.hs` with `SearchRequest` status `ACTIVE`.

### 2. `/select` and `/on_select`

Buyer chooses one provider item (vehicle category or driver offer) returned in `/on_search`:

```json
{
  "context": { "domain": "ONDC:TRV10", "action": "select" },
  "message": {
    "order": {
      "provider": { "id": "<provider-id>" },
      "items": [{ "id": "<item-id>" }],
      "fulfillments": [{ "id": "<fulfillment-id>" }]
    }
  }
}
```

Seller responds on `/on_select` with a quote breakup (`message.order.quote.price` and `breakup[]`) and any distance or waiting charge terms.
`nammayatri` tracks this in `Select.hs` and `Quote.hs`.

### 3. `/init` and `/on_init`

Buyer initializes the booking with rider contact info (never logged) and payment terms:

```json
{
  "context": { "domain": "ONDC:TRV10", "action": "init" },
  "message": {
    "order": {
      "provider": { "id": "<provider-id>" },
      "items": [{ "id": "<item-id>" }],
      "fulfillments": [{
        "id": "<fulfillment-id>",
        "customer": { "person": { "name": "<rider>" }, "contact": { "phone": "<phone>" } }
      }],
      "payments": [{ "collected_by": "BPP", "type": "POST_FULFILLMENT" }]
    }
  }
}
```

Seller responds on `/on_init` with the final quote, billing terms, and cancellation policy.
`nammayatri` records `BookingStatus` `NEW` in `Confirm.hs`.

### 4. `/confirm` and `/on_confirm`

Maya must stop and collect explicit spoken user confirmation before sending `/confirm`.
After approval, the buyer sends the same order structure with the confirmed `payment` block:

```json
{
  "context": { "domain": "ONDC:TRV10", "action": "confirm" },
  "message": {
    "order": {
      "provider": { "id": "<provider-id>" },
      "items": [{ "id": "<item-id>" }],
      "fulfillments": [{ "id": "<fulfillment-id>" }],
      "payments": [{ "collected_by": "BPP", "status": "NOT-PAID", "type": "POST_FULFILLMENT" }]
    }
  }
}
```

Seller replies on `/on_confirm` with `order.id`, `order.status` (`CONFIRMED` then `TRIP_ASSIGNED` via `/on_update`), driver agent details, vehicle registration number, and the 4-digit ride OTP.
`nammayatri` transitions through `Confirm.hs` into `Ride.hs` once the trip starts.

### 5. `/cancel` and `/on_cancel`

Maya must stop and collect explicit spoken user confirmation before sending `/cancel`.
Buyer passes the active `order_id` and a mapped reason code matching the observed mobile reasons (`WAIT_TIME_TOO_LONG`, `GOT_ANOTHER_RIDE`, `WRONG_PICKUP_LOCATION`, `DRIVER_NOT_MOVING`, `OTHER`):

```json
{
  "context": { "domain": "ONDC:TRV10", "action": "cancel" },
  "message": {
    "order_id": "<order-id>",
    "cancellation_reason_id": "001"
  }
}
```

Seller confirms cancellation terms and any fee on `/on_cancel`.
`nammayatri` handles this in `Cancel.hs`.

## FRFS metro endpoints (`ONDC:TRV11`)

Public transport integrations in `nammayatri/ExternalBPP/` cover `CMRL`, `CRIS`, and `EBIX`.
The same asynchronous callback flow applies with station codes instead of arbitrary GPS stops:

- `/search` sends `START` and `END` station codes under `fulfillment.stops[]` with `vehicle.category: "METRO"`.
- `/on_search` returns available route items, single or return journey options, and per-passenger fare.
- `/select` and `/on_select` confirm passenger count (`quantity.selected.count`) and total ticket fare.
- `/init` and `/on_init` return the payment link or Juspay checkout payload.
- Maya stops at `/on_init` for metro tickets and hands the payment step off to the user.

## Confirmation gates and safety boundaries

- Read-only phases (`/search`, `/on_search`, `/select`, `/on_select`) may run automatically when the user asks for fares.
- `/init` may run only to inspect final quote and cancellation policy for Cash (`POST_FULFILLMENT`) rides.
- `/confirm` and `/cancel` require explicit spoken user approval with the vehicle category, fare, and payment mode stated aloud.
- Automated tests must run only against a local mock callback server and never dispatch a live driver request.
- Money movement is out of scope: never store UPI credentials, PINs, or card data, and never auto-confirm digital payment screens.
- Driver phone numbers, rider phone numbers, OTPs, and full street addresses must be redacted from logs.

## Onboarding prerequisites

Before building a production `NoUiHandler` backend client for Namma Yatri:

1. Register a buyer app (`bap_id` and `bap_uri`) on the target ONDC or Namma Yatri registry environment.
2. Generate and store Ed25519 signing keys and X25519 encryption keys in a secret manager or local ignored environment file, never in git.
3. Host a reachable HTTPS callback endpoint to receive signed `/on_search`, `/on_select`, `/on_init`, `/on_confirm`, `/on_update`, and `/on_cancel` webhooks with `Authorization` header signature verification.
4. Decide whether to target a self-hosted `nammayatri` sandbox first before requesting live production registry credentials.
5. Map buyer-app error codes and timeout windows (`ttl` expiry and retry backoff) to Maya's `FlowOutcome` handover path so failed callbacks fall back cleanly to the Track A UI model.
