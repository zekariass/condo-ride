# Condo Ride — API Specification

**Version:** 2.0 (new document)
**Status:** Normative for conventions, resource model, critical contracts and error codes. The machine-readable OpenAPI 3.1 document is generated from the backend and published to `api/openapi.yaml`. Where it differs from this document, fix whichever one is wrong in the same pull request.
**Related:** [Technical design](CONDO_RIDE_TECHNICAL_DESIGN_REQUIREMENTS.md) · [Database design](CONDO_RIDE_DATABASE_DESIGN.md) · [Payments](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md)

---

## 1. Conventions

### 1.1 Base paths

| Prefix | Clients | Auth |
|---|---|---|
| `/v1` | Mobile app (passenger and driver) | User JWT |
| `/admin/v1` | `condo-admin` | Staff JWT (MFA session) + role/scope |
| `/public/v1` | `condo-website` (trip share, payment return) | None or share token |
| `/webhooks/{provider}` | Chapa, ArifPay | Provider authentication + server verify |
| `/ws` | Mobile, trip-share page | STOMP over WebSocket; JWT or share token on CONNECT |

### 1.2 Format and versioning

- JSON with UTF-8 encoding and camelCase field names. Unknown fields are ignored by clients.
- Additive changes are allowed within `v1`. Breaking changes require `v2`, and `v1` is supported for at least 6 months, enforced through `/v1/app-config.minSupportedVersion`.
- **Times** are ISO-8601 UTC (`2026-12-08T04:30:00Z`). The client formats them for Ethiopian or international display. Server-rendered text (SMS, receipts) uses the user's settings.
- **Money** is sent as an object and never as a float:

  ```json
  { "amountMinor": 12000, "currency": "ETB" }
  ```

- **Language:** `Accept-Language: am | en` selects localised names and messages.
- **Pagination:** cursor-based. Requests take `?limit=20&cursor=…`; responses carry `{ "items": [...], "nextCursor": "…" }`.

### 1.3 Authentication

- `Authorization: Bearer <accessToken>` (JWT, 15 min). Refresh via `POST /v1/auth/token/refresh`.
- **Capabilities.** `GET /v1/me` returns `roles` and `capabilities` (for example `CAN_PUBLISH_RIDES`, `CASH_ELIGIBLE`, `INSTANT_MATCHING_ENABLED`). The server enforces them on every call; the app uses them only to shape the UI.

### 1.4 Idempotency

Every state-changing endpoint marked **(I)** requires the `Idempotency-Key: <uuid>` header.

- The server stores `(user, endpoint, key) → request hash, response` for 24 hours.
- Repeating a request with the same key and body returns the stored response.
- Reusing the same key with a different body returns `409 IDEMPOTENCY_KEY_REUSED`.
- The mobile offline queue relies on this for safe replay.

### 1.5 Errors (RFC 9457 problem details)

```json
{
  "type": "https://api.condoride.et/problems/seats-unavailable",
  "title": "Not enough seats",
  "status": 409,
  "code": "SEATS_UNAVAILABLE",
  "detail": "Only 1 seat is left on this ride.",
  "correlationId": "01JF…",
  "alternatives": { "searchId": "…" }
}
```

`detail` is localised. Clients branch on `code`, never on the text.

### 1.6 Concurrency and rate limits

- Mutable resources return an `ETag` (version). Updates that edit an aggregate send `If-Match`; a stale version returns `412`.
- Rate limits return `429` with `Retry-After`. Limits are per user, device and IP; the values are in configuration.

## 2. Endpoint catalogue (MVP unless marked)

### 2.1 Identity and profile

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/auth/otp` | Request an OTP `{phone, purpose}` (always returns 202; rate-limited) |
| POST | `/v1/auth/otp/verify` | Verify `{challengeId, code, deviceId}` → tokens; creates the user on first login |
| POST | `/v1/auth/token/refresh` | Rotate the refresh token |
| POST | `/v1/auth/logout` | Revoke the refresh-token family for the device |
| GET/PATCH | `/v1/me` | Profile, language, time and calendar display |
| PUT | `/v1/me/devices/{deviceId}` | Register a push token |
| GET/POST/DELETE | `/v1/me/trusted-contacts` | Trusted contacts |
| GET/POST/DELETE | `/v1/me/saved-places`, `/v1/me/saved-routes` | Saved places and route alerts |
| POST | `/v1/me/consents` | Record consent grants and withdrawals |
| POST | `/v1/me/data-export`, `/v1/me/deletion-request` | Data subject rights |
| GET | `/v1/app-config` | Minimum app version, feature flags visible to the client, policy texts, emergency numbers |

### 2.2 Reference data

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/communities` | Communities (cacheable, ETag) |
| GET | `/v1/places?query=&near=&type=` | Place search: Amharic, English and aliases (trigram) |
| GET | `/v1/corridors?communityId=` | Active corridors with stops |
| GET | `/v1/vehicle-categories` | Categories |
| POST | `/v1/communities/{id}/membership` | Join a community |

### 2.3 Discovery (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/rides/search` | **Browse rides**: filters `tab=NEW\|SCHEDULED\|DEPARTING_SOON\|AVAILABLE_SEATS` |
| POST | `/v1/matching/searches` | **Find me a ride**: ranked published rides, optional `askDrivers` |
| GET | `/v1/matching/searches/{id}` | Refresh results, including live offers of the linked instant request |
| GET | `/v1/rides/{rideId}` | Ride details for a passenger (public fields only) |
| POST | `/v1/ride-requests` **(I)** | **Request a ride** (`mode=SCHEDULED`), or ask drivers (`mode=INSTANT`) |
| GET | `/v1/ride-requests?status=` | My requests |
| GET | `/v1/ride-requests/{id}` | Request with its offers |
| POST | `/v1/ride-requests/{id}/cancel` **(I)** | Cancel a request |
| POST | `/v1/ride-offers/{offerId}/accept` **(I)** | Accept an offer → booking |
| POST | `/v1/ride-offers/{offerId}/decline` **(I)** | Decline an offer |

### 2.4 Bookings and payments (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/fare-quotes` | Quote for `{rideId, pickupSeq, dropoffSeq, seats}` |
| POST | `/v1/bookings` **(I)** | Create a booking from a quote and payment method |
| GET | `/v1/bookings?scope=upcoming\|past` | My bookings |
| GET | `/v1/bookings/{id}` | Booking with payment, boarding and cash state |
| GET | `/v1/bookings/{id}/cancellation-preview` | Fee and refund if cancelled now |
| POST | `/v1/bookings/{id}/cancel` **(I)** | Cancel; requires a `previewToken` so the fee shown is the fee charged |
| POST | `/v1/bookings/{id}/payments` **(I)** | Start or resume payment for a `HELD` booking |
| GET | `/v1/payments/{intentId}` | Payment status (the app polls this after checkout or a push prompt) |
| POST | `/v1/bookings/{id}/cash-dispute` **(I)** | Dispute cash collection (within 24 h) |
| POST | `/v1/bookings/{id}/rating` **(I)** | Rate the driver |
| GET | `/v1/bookings/{id}/receipt` | Receipt (AM/EN) |
| POST | `/v1/bookings/{id}/share-links` **(I)** | Create a trip-share link |
| POST | `/v1/recurring-seat-bookings` **(I)** | Subscribe to a recurring schedule |
| GET/PATCH | `/v1/recurring-seat-bookings/{id}` | View, pause, resume or cancel |
| POST | `/v1/recurring-seat-bookings/{id}/skips` **(I)** | Skip a date `{date}` |
| GET | `/v1/wallet` | Promotional balance and lots (plus the deposited balance if enabled) |
| GET | `/v1/wallet/transactions` | History |
| POST | `/v1/wallet/top-ups` **(I)** | *Flag-gated* (`D-05`) |
| GET | `/v1/referrals/me` | Referral code and status |

### 2.5 Driver

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/driver/application` | Start a driver application `{operatorType}` |
| GET | `/v1/driver/profile` | Verification status, document checklist, capabilities |
| POST | `/v1/driver/documents` | Upload metadata → pre-signed upload URL; then `POST /v1/driver/documents/{id}/submit` |
| POST/GET | `/v1/driver/vehicles` | Register and list vehicles; owner authorisation upload |
| PUT | `/v1/driver/availability/status` **(I)** | `{state: AVAILABLE\|OFFLINE, vehicleId, intendedDestination?}` |
| GET/POST/DELETE | `/v1/driver/availability/windows` | Planned availability |
| PATCH | `/v1/driver/preferences` | `instantMatchingOptIn`, `requestNotificationsOptIn` |
| POST | `/v1/driver/locations` | Batched location points (rate-limited) |
| POST | `/v1/driver/rides` **(I)** | Create and publish a ride (`publish=true`) |
| POST | `/v1/driver/recurring-schedules` **(I)** | Create a schedule (optionally with a paired return) |
| GET/PATCH | `/v1/driver/recurring-schedules/{id}` | Edit, pause or end |
| GET | `/v1/driver/rides?scope=` | My rides |
| GET | `/v1/driver/rides/{id}/manifest` | Passenger manifest with signed boarding payloads (cache offline) |
| POST | `/v1/driver/rides/{id}/ready` **(I)** | → `READY_TO_DEPART` |
| POST | `/v1/driver/rides/{id}/start` **(I)** | → `IN_PROGRESS` |
| POST | `/v1/driver/rides/{id}/events` **(I per event)** | Batched boarding, no-show and cash-collection events (online or offline replay) |
| POST | `/v1/driver/rides/{id}/complete` **(I)** | → `COMPLETED`; returns the earnings and liability summary |
| POST | `/v1/driver/rides/{id}/cancel` **(I)** | Cancel with a reason |
| GET | `/v1/driver/requests/inbox` | Compatible open requests (and instant dispatches) |
| POST | `/v1/driver/requests/{requestId}/offers` **(I)** | Submit an offer |
| POST | `/v1/driver/offers/{offerId}/withdraw` **(I)** | Withdraw an offer |
| GET | `/v1/driver/earnings/estimate?rideDraft=…` | Earnings forecast |
| GET | `/v1/driver/wallet` | Earnings, prepaid, commission owed, cash eligibility |
| GET | `/v1/driver/wallet/transactions` | History with ride drill-down |
| GET | `/v1/driver/liabilities?status=` | Liabilities by ride |
| POST | `/v1/driver/deposits` **(I)** | Prepaid deposit → payment intent |
| POST | `/v1/driver/settlements` **(I)** | Direct settlement payment `{liabilityIds?}` → payment intent |
| POST | `/v1/driver/prepaid-refund-requests` **(I)** | Request a refund of the unused prepaid balance |
| GET/PUT | `/v1/driver/payout-destination` | View or change (OTP step-up; 48 h cooling-off) |
| POST | `/v1/driver/payouts` **(I)** | On-request payout (≥ minimum) |
| GET | `/v1/driver/payouts` | Payout history |
| GET | `/v1/driver/rewards` | Programmes, progress, awards, waivers |

### 2.6 Safety and support

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/sos` **(I)** | Trigger SOS `{rideId, location}` → safety desk, trusted contacts |
| POST | `/v1/incidents` **(I)** | Report an incident |
| POST/GET | `/v1/support-cases` | Open and list cases |
| POST | `/v1/support-cases/{id}/messages` | Case messages |

### 2.7 Public and web

| Method | Path | Purpose |
|---|---|---|
| GET | `/public/v1/trip-shares/{token}` | Trip snapshot (driver first name, vehicle, ETA, last location) |
| GET | `/public/v1/payment-return?ref=` | Payment-return landing; returns a deep link back to the app. **Never confirms payment by itself** |

### 2.8 Webhooks

| Method | Path | Notes |
|---|---|---|
| POST | `/webhooks/chapa` | Verify HMAC (`x-chapa-signature` / `chapa-signature`) over the raw body; store the event; verify by `tx_ref`; respond 200 |
| POST | `/webhooks/arifpay` | No signature: store the event, then always `verify` by session ID before acting; respond 200 |
| POST | `/webhooks/chapa/payouts` | `payout.*` events (if a separate URL is configured) |

### 2.9 Admin (`/admin/v1`, summary)

- **Operations:** `communities`, `places` (including the hub compliance check), `corridors` and versions, `fare-tables` (draft → approval → activate), `commission-rules`, `policies`, `feature-flags`, `notification-templates`.
- **Drivers and passengers:** `drivers` (queue, review, approve, suspend), `vehicles` (approve capacity), `passengers` (restrict, unrestrict).
- **Rides and demand:** `rides` (monitor, cancel, complete-on-behalf with evidence), `bookings`, `ride-requests` (open demand, clusters).
- **Finance:** `payments`, `refunds` (create, approve, record manual), `payouts` (batches, approve), `liabilities` (adjust, reverse, write-off via approvals), `cash-positions` (override via approval), `ledger/journals` (read; manual journal via approval), `reconciliation` (runs, exceptions, resolve).
- **Rewards:** `reward-programmes`, `campaigns`, `awards`, `waivers`.
- **Support and safety:** `support-cases`, `incidents`, `sos-events`.
- **Reporting and audit:** `reports/*`, `regulatory-exports/*`, `audit-logs`, `approvals` (list, approve, reject).

Every admin mutation writes to `admin.audit_logs`. Endpoints that move money create an `approval_request` when dual control applies, and return `202 PENDING_APPROVAL`.

## 3. Critical contracts

### 3.1 Shared search criteria

```json
{
  "origin":      { "placeId": "0193…" },
  "destination": { "point": { "lat": 8.9958, "lng": 38.7890 } },
  "window": { "start": "2026-12-08T04:00:00Z", "end": "2026-12-08T05:00:00Z", "semantics": "LEAVE_AFTER" },
  "seats": 2,
  "vehicleCategory": "ANY",
  "maxFarePerSeat": { "amountMinor": 15000, "currency": "ETB" },
  "maxWalkMeters": 500,
  "paymentPreference": "CASH"
}
```

`origin` and `destination` each accept either `placeId` or `point`. The same object is used by `/v1/rides/search`, `/v1/matching/searches` and `/v1/ride-requests` **[AGREED: criteria preserved across paths]**.

### 3.2 Browse — `POST /v1/rides/search`

Request: `{ "criteria": {…}, "tab": "DEPARTING_SOON", "sort": "BEST_MATCH", "limit": 20 }`

```json
{
  "searchId": "0193…",
  "items": [{
    "candidateType": "PUBLISHED_RIDE",
    "rideId": "0193…",
    "corridor": { "code": "AYT-BOL", "name": "Ayat → Bole" },
    "pickup":  { "placeId": "…", "name": "Ayat Site 2 Gate 3", "walkMeters": 240, "plannedDepartureAt": "2026-12-08T04:25:00Z" },
    "dropoff": { "placeId": "…", "name": "Bole Medhanialem", "walkMeters": 380, "plannedArrivalAt": "2026-12-08T05:10:00Z" },
    "vehicle": { "category": "CAR", "colour": "White", "model": "Toyota Vitz", "plateMasked": "3-A••••7" },
    "driver":  { "firstName": "Dawit", "rating": 4.8, "verified": true },
    "seatsAvailable": 3,
    "farePerSeat": { "amountMinor": 9000, "currency": "ETB" },
    "total":       { "amountMinor": 18000, "currency": "ETB" },
    "paymentMethods": ["CASH", "GATEWAY"],
    "minimumOccupancy": null,
    "tabs": ["DEPARTING_SOON", "AVAILABLE_SEATS"],
    "score": 0.86,
    "reasons": ["PICKUP_IN_WINDOW", "WALK_240M"],
    "tradeOffs": []
  }],
  "emptyState": null,
  "nextCursor": null
}
```

When there are no results, `emptyState` is `{ "code": "NO_MATCH", "actions": ["FIND_ME_A_RIDE", "REQUEST_A_RIDE", "WIDEN_WINDOW"] }`.

### 3.3 Find me a ride — `POST /v1/matching/searches` **(I)**

Request: `{ "criteria": {…}, "askDrivers": true }`

```json
{
  "searchId": "0193…",
  "publishedRides": [ { "candidateType": "PUBLISHED_RIDE", "...": "same shape as Browse" } ],
  "driverOutreach": {
    "status": "ASKING",
    "rideRequestId": "0193…",
    "driversAsked": 5,
    "expiresAt": "2026-12-08T04:07:00Z"
  },
  "offers": []
}
```

- `driverOutreach.status` is one of `NOT_ELIGIBLE` (scheduled, outside the instant window, or no area coverage), `ASKING`, `OFFERS_AVAILABLE`, `NO_DRIVERS` or `EXPIRED`.
- **Offers** arrive over WebSocket (`/user/queue/ride-requests/{id}`) and in `GET /v1/matching/searches/{id}`. Each offer looks like this:

```json
{
  "candidateType": "DRIVER_OFFER",
  "offerId": "0193…",
  "status": "PENDING",
  "expiresAt": "2026-12-08T04:05:30Z",
  "driver": { "firstName": "Hana", "rating": 4.9 },
  "vehicle": { "category": "CAR", "colour": "Silver", "plateMasked": "3-B••••2" },
  "pickup": { "name": "Ayat Site 2 Gate 1", "etaMinutes": 6 },
  "dropoff": { "name": "Bole Medhanialem" },
  "farePerSeat": { "amountMinor": 9500, "currency": "ETB" },
  "paymentMethods": ["CASH", "GATEWAY"],
  "confirmation": "REQUIRES_YOUR_ACCEPTANCE"
}
```

- No driver identity is returned before an offer exists. **Nothing in this response is a booking.** **[AGREED]**

### 3.4 Request a ride — `POST /v1/ride-requests` **(I)**

Request: `{ "mode": "SCHEDULED", "criteria": {…}, "expiresAt": "2026-12-08T03:30:00Z", "fromSearchId": "0193…" }`

Response `201`: `{ "id": "…", "status": "OPEN", "expiresAt": "…", "offers": [] }`.

Errors: `REQUEST_LIMIT_REACHED`, `INVALID_WINDOW`, `AREA_NOT_SERVED`.

### 3.5 Driver offer — `POST /v1/driver/requests/{requestId}/offers` **(I)**

Existing ride:

```json
{ "kind": "EXISTING_RIDE", "rideId": "0193…", "pickupSeq": 1, "dropoffSeq": 4 }
```

Proposed ride:

```json
{
  "kind": "PROPOSED_RIDE",
  "vehicleId": "…",
  "corridorVersionId": "…",
  "pickupPlaceId": "…",
  "dropoffPlaceId": "…",
  "departureAt": "2026-12-08T04:20:00Z",
  "seatsOffered": 4,
  "fareAdjustmentBps": 500,
  "cashAllowed": true
}
```

Response `201`: `{ "offerId": "…", "fareQuote": {…}, "expiresAt": "…" }`.

Errors: `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_APPROVED`, `CASH_NOT_AVAILABLE`, `SEATS_INSUFFICIENT`, `FARE_OUT_OF_BAND`, `REQUEST_NOT_OPEN`, `OFFER_ALREADY_PENDING`, `TOO_MANY_PENDING_OFFERS`.

### 3.6 Accept an offer — `POST /v1/ride-offers/{offerId}/accept` **(I)**

Request: `{ "paymentMethod": "GATEWAY", "seats": 2 }`

Response `201`, the same shape as booking creation (§3.7), plus `"rideRequestStatus": "ACCEPTED"`.

Errors: `OFFER_EXPIRED`, `OFFER_NOT_PENDING`, `REQUEST_NOT_OPEN`, `DRIVER_NOT_ELIGIBLE`, `CASH_NOT_AVAILABLE`, `SEATS_UNAVAILABLE`, `QUOTE_CHANGED` (includes the new quote; the passenger must resend with `acceptedQuoteId`). Each error response includes refreshed `alternatives`.

### 3.7 Create a booking — `POST /v1/bookings` **(I)**

```json
{
  "rideId": "0193…",
  "pickupSeq": 1,
  "dropoffSeq": 4,
  "seats": 2,
  "fareQuoteId": "0193…",
  "paymentMethod": "GATEWAY",
  "applyPromoCredit": true,
  "source": "FIND_ME_A_RIDE",
  "searchId": "0193…"
}
```

Response `201`:

```json
{
  "booking": {
    "id": "…",
    "code": "CR-7KQ2M",
    "status": "HELD",
    "holdExpiresAt": "2026-12-08T03:52:00Z",
    "seats": 2,
    "pickup": {…},
    "dropoff": {…},
    "fare": {
      "driverFare": { "amountMinor": 18000, "currency": "ETB" },
      "promoApplied": { "amountMinor": 2000, "currency": "ETB" },
      "tax": { "amountMinor": 0, "currency": "ETB" },
      "youPay": { "amountMinor": 16000, "currency": "ETB" }
    },
    "paymentMethod": "GATEWAY",
    "paymentStatus": "PENDING",
    "cashCollectionStatus": "NOT_APPLICABLE"
  },
  "nextAction": { "type": "PAY", "href": "/v1/bookings/…/payments" }
}
```

- A cash booking returns `status: CONFIRMED`, `paymentStatus: NOT_REQUIRED`, `cashCollectionStatus: PENDING`, `nextAction: null`, and includes `boarding: { "pin": "4821", "qrPayload": "…" }`.
- Errors: `QUOTE_EXPIRED`, `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `INVALID_STOPS`, `CASH_NOT_AVAILABLE`, `PAYMENT_METHOD_NOT_ALLOWED`, `PASSENGER_RESTRICTED`, `DIGITAL_PAYMENT_REQUIRED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING`.

### 3.8 Start payment — `POST /v1/bookings/{id}/payments` **(I)**

Request: `{ "provider": "AUTO", "method": "TELEBIRR", "flow": "DIRECT_CHARGE", "phone": "+251911234567" }`

Response `201` for a direct charge:

```json
{ "intentId": "…", "status": "PENDING", "flow": "DIRECT_CHARGE", "instruction": "APPROVE_ON_PHONE", "expiresAt": "…" }
```

Response `201` for hosted checkout: `{ "intentId": "…", "status": "PENDING", "flow": "HOSTED_CHECKOUT", "checkoutUrl": "https://checkout.chapa.co/…", "expiresAt": "…" }`

- The app then polls `GET /v1/payments/{intentId}` every 3 s, for up to the hold expiry, or receives a `BookingConfirmed` push or WebSocket message.
- Calling again while an intent is `PENDING` returns the same intent.
- Errors: `BOOKING_NOT_HELD`, `HOLD_EXPIRED`, `METHOD_UNAVAILABLE` (for example below the M-Pesa minimum), `PROVIDER_UNAVAILABLE` (the response suggests cash if the ride allows it).

### 3.9 Driver ride events (offline-safe) — `POST /v1/driver/rides/{id}/events`

```json
{
  "events": [
    { "eventId": "6f1c…", "type": "BOARDED", "bookingId": "…", "method": "QR", "offline": true, "deviceRecordedAt": "2026-12-08T04:26:10Z", "location": { "lat": 9.02, "lng": 38.88 } },
    { "eventId": "6f1d…", "type": "NO_SHOW", "bookingId": "…", "deviceRecordedAt": "2026-12-08T04:31:00Z", "location": {…} },
    { "eventId": "6f1e…", "type": "CASH_COLLECTED", "bookingId": "…", "amountMinor": 9000, "deviceRecordedAt": "2026-12-08T05:08:00Z" }
  ]
}
```

- The response is per event: `{ "eventId": "6f1c…", "result": "APPLIED" | "DUPLICATE" | "REJECTED", "code": "…" }`.
- `eventId` is the idempotency key for each event.
- Rejection codes: `INVALID_STATE`, `TIMESTAMP_IMPLAUSIBLE`, `NOT_AT_PICKUP` (no-show far from the stop; flagged for review rather than rejected), `CASH_AMOUNT_MISMATCH`.

### 3.10 Complete a ride — `POST /v1/driver/rides/{id}/complete` **(I)**

Response `200`:

```json
{
  "rideId": "…",
  "status": "COMPLETED",
  "earnings": {
    "digitalFares":       { "amountMinor": 20000, "currency": "ETB" },
    "cashFares":          { "amountMinor": 18000, "currency": "ETB" },
    "commission":         { "amountMinor": 4560,  "currency": "ETB" },
    "commissionWaived":   { "amountMinor": 0,     "currency": "ETB" },
    "creditedToEarnings": { "amountMinor": 17600, "currency": "ETB" },
    "deductedForCommissionOwed": { "amountMinor": 12000, "currency": "ETB" }
  },
  "wallet": {
    "earningsBalance": {…},
    "prepaidBalance": {…},
    "commissionOwed": {…},
    "cashEligibility": { "eligible": true, "unsettledRides": 3, "maxRides": 10, "outstanding": {…}, "maxOutstanding": {…}, "warning": null }
  }
}
```

Errors: `BOOKINGS_UNRESOLVED` (lists the bookings without boarded, no-show or cash status), `INVALID_STATE`.

### 3.11 Driver wallet — `GET /v1/driver/wallet`

```json
{
  "earningsBalance": { "amountMinor": 5600, "currency": "ETB" },
  "nextPayout": { "scheduledAt": "2026-12-14T06:00:00Z", "minimum": { "amountMinor": 20000, "currency": "ETB" } },
  "prepaidBalance": { "amountMinor": 0, "currency": "ETB" },
  "prepaidMaxBalance": { "amountMinor": 500000, "currency": "ETB" },
  "commissionOwed": { "amountMinor": 7200, "currency": "ETB" },
  "liabilities": [ { "rideId": "…", "completedAt": "…", "amount": {…}, "outstanding": {…} } ],
  "cashEligibility": { "eligible": true, "unsettledRides": 3, "maxRides": 10, "outstanding": {…}, "maxOutstanding": {…}, "warningAtPercent": 80 },
  "rewards": { "commissionFreeJourneysRemaining": 2 }
}
```

### 3.12 WebSocket topics

| Destination | Subscriber | Payload |
|---|---|---|
| `/topic/rides/{rideId}/location` | Booked passengers, trip-share viewers | `{lat, lng, heading, at}` (throttled) |
| `/topic/rides/{rideId}/status` | Booked passengers, driver | Ride state changes |
| `/user/queue/bookings` | Passenger | Booking and payment state changes |
| `/user/queue/ride-requests` | Passenger | Offer received, expired or superseded |
| `/user/queue/driver-dispatch` | Driver | New instant dispatch or request; offer accepted or superseded |

The server authorises every `SUBSCRIBE`. WebSocket messages are hints: clients refetch the REST resource for the authoritative state.

## 4. Error code catalogue (core)

| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Field errors in `errors[]` |
| `UNAUTHENTICATED` / `TOKEN_EXPIRED` | 401 | |
| `FORBIDDEN` / `NOT_OWNER` | 403 | Role or ownership check failed |
| `NOT_FOUND` | 404 | Also returned for resources the caller may not see (avoids enumeration) |
| `IDEMPOTENCY_KEY_REUSED` | 409 | |
| `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING` | 409 | Booking conflicts |
| `QUOTE_EXPIRED`, `QUOTE_CHANGED` | 409 | Re-quote required |
| `CASH_NOT_AVAILABLE` | 409 | Driver cash-ineligible or the ride is digital-only |
| `DIGITAL_PAYMENT_REQUIRED`, `PASSENGER_RESTRICTED` | 403 | Passenger restrictions |
| `OFFER_EXPIRED`, `OFFER_NOT_PENDING`, `REQUEST_NOT_OPEN` | 409 | Demand conflicts |
| `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_APPROVED`, `DOCUMENT_EXPIRED` | 403 | Driver capability failures |
| `FARE_OUT_OF_BAND`, `SEATS_EXCEED_CAPACITY` | 422 | Driver input outside policy |
| `HOLD_EXPIRED`, `BOOKING_NOT_HELD`, `METHOD_UNAVAILABLE`, `PROVIDER_UNAVAILABLE` | 409 / 503 | Payment |
| `PREPAID_LIMIT_EXCEEDED`, `PAYOUT_BELOW_MINIMUM`, `PAYOUT_DESTINATION_COOLING_OFF` | 422 | Driver finance |
| `BOOKINGS_UNRESOLVED`, `INVALID_STATE` | 409 | Ride operations |
| `FEATURE_DISABLED` | 403 | Flag-gated capability (for example wallet top-ups) |
| `RATE_LIMITED` | 429 | |
| `PENDING_APPROVAL` | 202 | Admin dual control |

## 5. Security requirements per endpoint

- Every `/v1` handler resolves the resource and checks ownership or relationship before acting:
  - a passenger may access only their own bookings and requests;
  - a driver may access only their own rides, offers, wallet and the manifests of their rides;
  - a passenger sees a driver's details only for a booked or offered ride.
- Personal data in responses is minimal:
  - phone numbers only inside the contact window (product §20);
  - masked plates in search results, with the full plate after booking;
  - no exact passenger pins in driver search lists, only the hub or the nearest landmark until an offer is accepted.
- Webhook endpoints accept only `POST` with a size limit. They never return internal details, and they are processed with a verify call.

---

**End of API Specification**
