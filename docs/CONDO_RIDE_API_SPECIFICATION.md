# Condo Ride — API Specification

**Version:** 3.0
**Status:** Normative for conventions, resource model, critical contracts and error codes. The machine-readable OpenAPI 3.1 document is generated from the backend and published to `api/openapi.yaml`. Where it differs from this document, fix whichever one is wrong in the same pull request.
**Date:** 2026-12-24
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
- **Capabilities.** `GET /v1/me` returns `roles` and `capabilities` (for example `CAN_PUBLISH_RIDES`, `CASH_ELIGIBLE`). The server enforces them on every call; the app uses them only to shape the UI.

### 1.4 Idempotency

Every state-changing endpoint marked **(I)** requires the `Idempotency-Key: <uuid>` header (16–64 characters of `A-Z a-z 0-9 -`; clients send a UUID). A missing or malformed key returns `400 IDEMPOTENCY_KEY_REQUIRED`.

- The server stores `(caller, method, path, key) → request hash, response` for 24 hours. Keys are scoped per caller, so two users cannot collide.
- Repeating a request with the same key and body returns the stored response, including business errors (4xx), with the header `Idempotent-Replayed: true`.
- Reusing the same key with a different body returns `409 IDEMPOTENCY_KEY_REUSED`.
- A repeat that arrives while the first request is still running returns `409 REQUEST_IN_PROGRESS`; retry after a short delay.
- Server errors (5xx) are not stored, so the same key can be retried.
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

- Every response carries `X-Correlation-Id`. A client may send its own (8–64 characters of `A-Z a-z 0-9 . _ -`); otherwise the server creates one. The same value appears in `correlationId`.
- Validation failures add `errors: [{ "field": "seats", "message": "…" }]`.
- `title` and `detail` follow `Accept-Language` (`am`, `en`; English until the Amharic catalogue is reviewed).
- 5xx responses never include internal details.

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
| GET/POST/DELETE | `/v1/me/saved-places` | Saved places |
| GET/POST/PATCH/DELETE | `/v1/me/saved-routes` | Saved routes and **route alerts** (each saved route has an `alertsEnabled` flag) |
| POST | `/v1/me/consents` | Record consent grants and withdrawals |
| POST | `/v1/me/data-export`, `/v1/me/deletion-request` | Data subject rights |
| GET | `/v1/app-config` | Public, cacheable for 5 minutes. `minSupportedVersion`, `latestVersion`, `languages` (`am`, `en`), `defaultLanguage` (`am`), `features` (client-visible flags only, `{key: boolean}`), `policies` (`termsVersion`, `privacyVersion`), `emergencyNumbers` (`[{key, number}]`) |

### 2.2 Reference data

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/communities` | Communities (cacheable, ETag) |
| GET | `/v1/places?query=&near=&type=` | Place search: Amharic, English and aliases (trigram) |
| GET | `/v1/pickup-zones?communityId=` | Optional pickup-zone groupings; exact places remain authoritative |
| GET | `/v1/routes?communityId=` | Active registered routes with direction, reverse-route link, versions and ordered route locations |
| GET | `/v1/routes/{id}/locations` | Ordered route locations with pickup/drop-off permissions and offsets |
| GET | `/v1/routes/{id}/timeline` | **Route timeline view**: upcoming departures on this route with seat availability, fares and ETAs |
| GET | `/v1/vehicle-categories` | Categories |
| POST | `/v1/communities/{id}/membership` | Join a community |

### 2.3 Discovery (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/rides/search` | **Browse rides**: filters `tab=NEW\|SCHEDULED\|DEPARTING_SOON\|ON_THE_WAY\|AVAILABLE_SEATS` |
| POST | `/v1/rides/smart-search` | **Smart search**: ranked published and active rides with trade-off explanations |
| GET | `/v1/rides/smart-search/{searchId}` | Refresh Smart search results (rides may have changed since the original search) |
| GET | `/v1/rides/{rideId}` | Ride details for a passenger (route, section availability, **waiting time and ETA** for active rides) |
| GET | `/v1/rides/{rideId}/stops` | Planned stops with pickup/drop-off permissions, ETAs and **estimated waiting times** |

Route alerts are managed through `/v1/me/saved-routes` (§2.1). When a matching ride is published, the system sends a push notification (and SMS fallback) to the passenger.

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
| PATCH | `/v1/driver/preferences` | Notification preferences, default vehicle, pickup/detour limits |
| POST | `/v1/driver/locations` | Batched location points (rate-limited) |
| POST | `/v1/driver/rides` **(I)** | **Publish a ride** on a registered route with departure time, pickup locations, seats, payment methods |
| POST | `/v1/driver/recurring-schedules` **(I)** | Create a schedule (optionally with a linked but independent return) |
| GET/PATCH | `/v1/driver/recurring-schedules/{id}` | Edit, pause or end |
| GET | `/v1/driver/rides?scope=` | My rides, filterable by status/direction |
| GET | `/v1/driver/rides/{id}` | Ride detail: collection/service locations, segment inventory, economics |
| GET | `/v1/driver/rides/{id}/manifest` | Passenger manifest with signed boarding payloads (cache offline) |
| POST | `/v1/driver/rides/{id}/ready` **(I)** | → `READY_TO_DEPART` |
| POST | `/v1/driver/rides/{id}/start` **(I)** | → `IN_PROGRESS` / start pickup operation |
| POST | `/v1/driver/rides/{id}/events` **(I per event)** | Batched boarding, drop-off, no-show and cash-collection events (online or offline replay) |
| POST | `/v1/driver/rides/{id}/complete` **(I)** | → `COMPLETED`; returns the earnings and liability summary |
| POST | `/v1/driver/rides/{id}/cancel` **(I)** | Cancel with a reason |
| POST | `/v1/driver/bookings/{bookingId}/accept` **(I)** | Accept an **en-route booking** requiring driver approval |
| POST | `/v1/driver/bookings/{bookingId}/reject` **(I)** | Reject with a reason |
| GET | `/v1/driver/earnings/estimate?rideDraft=…` | Earnings forecast including revenue, commission and net |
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

- **Operations:** `communities`, `places` (including the hub compliance check), `pickup-zones`, `routes` and versions/locations, reverse-route links, `fare-tables` (draft → approval → activate), `directional-pricing-rules`, `commission-rules`, `policies`, `feature-flags`, `notification-templates`.
- **Drivers and passengers:** `drivers` (queue, review, approve, suspend), `vehicles` (approve capacity), `passengers` (restrict, unrestrict).
- **Rides:** `rides` (monitor by status/route/direction, cancel, complete-on-behalf with evidence), `bookings` (including segment allocations and en-route participation tracking).
- **Finance:** `payments`, `refunds` (create, approve, record manual), `payouts` (batches, approve), `liabilities` (adjust, reverse, write-off via approvals), `cash-positions` (override via approval), `ledger/journals` (read; manual journal via approval), `reconciliation` (runs, exceptions, resolve).
- **Rewards:** `reward-programmes`, `campaigns`, `awards`, `waivers`, promotion/reward spend versus commission and contribution margin.
- **Support and safety:** `support-cases`, `incidents`, `sos-events`.
- **Reporting and audit:** `reports/*` including directional demand/supply, peak-hour demand heatmaps, unfulfilled route alerts, `regulatory-exports/*`, `audit-logs`, `approvals` (list, approve, reject).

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

`origin` and `destination` each accept either `placeId` or `point`. The same object is used by `/v1/rides/search` and `/v1/rides/smart-search` **[AGREED: criteria preserved across paths]**. Route alerts reuse the same criteria shape in their saved route definition.

### 3.2 Browse — `POST /v1/rides/search`

Request: `{ "criteria": {…}, "tab": "DEPARTING_SOON", "sort": "BEST_MATCH", "limit": 20 }`

```json
{
  "searchId": "0193…",
  "items": [{
    "candidateType": "PUBLISHED_RIDE",
    "rideId": "0193…",
    "route": { "code": "AYT-BOL", "name": "Ayat → Bole", "direction": "OUTBOUND" },
    "pickup":  { "placeId": "…", "name": "Ayat Site 2 Gate 3", "walkMeters": 240, "plannedDepartureAt": "2026-12-08T04:25:00Z" },
    "dropoff": { "placeId": "…", "name": "Bole Medhanialem", "walkMeters": 380, "plannedArrivalAt": "2026-12-08T05:10:00Z" },
    "vehicle": { "category": "CAR", "colour": "White", "model": "Toyota Vitz", "plateMasked": "3-A••••7" },
    "driver":  { "firstName": "Dawit", "rating": 4.8, "verified": true },
    "seatsAvailable": 3,
    "seatsAvailableOnRequestedSections": 3,
    "departureCommitment": "GUARANTEED",
    "farePerSeat": { "amountMinor": 9000, "currency": "ETB" },
    "total":       { "amountMinor": 18000, "currency": "ETB" },
    "paymentMethods": ["CASH", "GATEWAY"],
    "conditionalDeparture": {
      "status": "NOT_APPLICABLE",
      "minimumPassengers": null,
      "minimumJourneyRevenue": null,
      "decisionDeadlineAt": null,
      "currentConfirmedPassengers": null,
      "currentCommittedRevenue": null
    },
    "enRoute": {
      "isEnRoute": false,
      "waitingTimeMinutes": null,
      "estimatedPickupAt": null,
      "stopsAway": null
    },
    "tabs": ["DEPARTING_SOON", "AVAILABLE_SEATS"],
    "score": 0.86,
    "reasons": ["PICKUP_IN_WINDOW", "WALK_240M"],
    "tradeOffs": []
  }],
  "emptyState": null,
  "nextCursor": null
}
```

When there are no results, `emptyState` is `{ "code": "NO_MATCH", "actions": ["SMART_SEARCH", "CREATE_ROUTE_ALERT", "WIDEN_WINDOW"] }`.

For a conditional departure, `conditionalDeparture.status` is `CONDITIONAL` and the numeric/revenue fields and decision deadline are populated before booking. Passengers must never discover the condition only after paying.

For rides in `ON_THE_WAY` tab, the `enRoute` block is populated with real-time waiting time and ETA at the passenger's pickup stop.

### 3.3 Smart search — `POST /v1/rides/smart-search`

Request: `{ "criteria": {…} }`

```json
{
  "searchId": "0193…",
  "items": [{
    "candidateType": "PUBLISHED_RIDE",
    "rideId": "0193…",
    "route": { "code": "AYT-BOL", "name": "Ayat → Bole", "direction": "OUTBOUND" },
    "pickup": { "placeId": "…", "name": "Ayat Site 2 Gate 3", "walkMeters": 240, "plannedDepartureAt": "2026-12-08T04:25:00Z" },
    "dropoff": { "placeId": "…", "name": "Bole Medhanialem", "walkMeters": 380, "plannedArrivalAt": "2026-12-08T05:10:00Z" },
    "vehicle": { "category": "CAR", "colour": "White", "model": "Toyota Vitz", "plateMasked": "3-A••••7" },
    "driver": { "firstName": "Dawit", "rating": 4.8, "verified": true },
    "seatsAvailable": 3,
    "seatsAvailableOnRequestedSections": 3,
    "farePerSeat": { "amountMinor": 9000, "currency": "ETB" },
    "total": { "amountMinor": 18000, "currency": "ETB" },
    "paymentMethods": ["CASH", "GATEWAY"],
    "enRoute": {
      "isEnRoute": false,
      "waitingTimeMinutes": null,
      "estimatedPickupAt": null,
      "stopsAway": null
    },
    "score": 0.92,
    "reasons": ["PICKUP_IN_WINDOW", "SAME_ROUTE", "WALK_240M", "CHEAPEST"],
    "tradeOffs": []
  }],
  "emptyState": null,
  "nextCursor": null
}
```

Smart search returns the same item shape as Browse but with richer ranking (`score`, `reasons[]`, `tradeOffs[]`). Results include both published and active rides. Active rides carry `enRoute` data with waiting time and ETA.

- When there are no results, `emptyState` is `{ "code": "NO_MATCH", "actions": ["CREATE_ROUTE_ALERT", "WIDEN_WINDOW"] }`. The app offers to save the criteria as a route alert.
- **No driver dispatch.** Smart search ranks existing rides; it does not contact or dispatch drivers. **Nothing in this response is a booking.** **[AGREED]**

### 3.4 Route alerts

Route alerts are saved routes with `alertsEnabled: true`, managed through the `/v1/me/saved-routes` endpoints.

**Create a route alert — `POST /v1/me/saved-routes`**

```json
{
  "originPlaceId": "0193…",
  "destinationPlaceId": "0194…",
  "daysOfWeek": 31,
  "windowStart": "04:00:00",
  "windowEnd": "05:00:00",
  "alertsEnabled": true
}
```

Response `201`:

```json
{
  "id": "0193…",
  "originPlaceId": "0193…",
  "destinationPlaceId": "0194…",
  "daysOfWeek": 31,
  "windowStart": "04:00:00",
  "windowEnd": "05:00:00",
  "alertsEnabled": true,
  "createdAt": "2026-12-08T03:30:00Z"
}
```

When a matching ride is published, the system evaluates active route alerts and sends push (and SMS fallback) notifications. The notification includes the ride summary and a deep link to the ride detail or booking screen.

Operations sees aggregated unfulfilled-alert data to identify underserved routes and times and recruit drivers.

### 3.5 Create a booking — `POST /v1/bookings` **(I)**

```json
{
  "rideId": "0193…",
  "pickup": { "placeId": "…" },
  "dropoff": { "placeId": "…" },
  "seats": 2,
  "fareQuoteId": "0193…",
  "paymentMethod": "GATEWAY",
  "applyPromoCredit": true,
  "source": "SMART_SEARCH",
  "searchId": "0193…"
}
```

`pickup` and `dropoff` each use the shared `{placeId}` or `{point}` representation. For a route-location pickup, the server derives the route sequence/offset; for an exact pin, it projects the point onto the route, conservatively allocates the containing MVP segments and stores the exact boarding coordinates. `pickupSeq`/`dropoffSeq` remain accepted as a backwards-compatible shorthand where the client already has route-location sequences.

`source` is one of `BROWSE`, `SMART_SEARCH`, `ROUTE_ALERT`, `RECURRING`, `WAITLIST` (P2), `ADMIN`.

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
    "cashCollectionStatus": "NOT_APPLICABLE",
    "participationType": "ADVANCE",
    "pickupRouteOffsetMeters": 1200,
    "dropoffRouteOffsetMeters": 8900,
    "enRoute": null
  },
  "nextAction": { "type": "PAY", "href": "/v1/bookings/…/payments" }
}
```

- A cash booking returns `status: CONFIRMED`, `paymentStatus: NOT_REQUIRED`, `cashCollectionStatus: PENDING`, `nextAction: null`, and includes `boarding: { "pin": "4821", "qrPayload": "…" }`.
- For an **en-route booking** on an active ride requiring driver approval, the response can be `status: PENDING_DRIVER_APPROVAL` with `driverResponseExpiresAt`. Seats remain allocated while pending. A later `POST /v1/driver/bookings/{id}/accept` moves a cash booking directly to `CONFIRMED`, or a digital booking to `HELD` for payment.
- `participationType` is `ADVANCE` (booked before departure) or `EN_ROUTE` (booked on an active ride at an upcoming stop).
- For en-route bookings, the response includes `enRoute: { "waitingTimeMinutes": 8, "estimatedPickupAt": "2026-12-08T04:33:00Z", "stopsAway": 2 }`.
- If the final pickup differs from the requested pickup, it is only accepted after explicit passenger consent and the response includes `pickupAlternativeAcceptedAt`.
- Errors: `QUOTE_EXPIRED`, `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `INVALID_STOPS`, `ROUTE_INCOMPATIBLE`, `PICKUP_NOT_REACHABLE`, `DETOUR_LIMIT_EXCEEDED`, `PICKUP_DISTANCE_EXCEEDED`, `CASH_NOT_AVAILABLE`, `PAYMENT_METHOD_NOT_ALLOWED`, `PASSENGER_RESTRICTED`, `DIGITAL_PAYMENT_REQUIRED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING`.

### 3.6 Start payment — `POST /v1/bookings/{id}/payments` **(I)**

Request: `{ "provider": "AUTO", "method": "TELEBIRR", "flow": "DIRECT_CHARGE", "phone": "+251911234567" }`

Response `201` for a direct charge:

```json
{ "intentId": "…", "status": "PENDING", "flow": "DIRECT_CHARGE", "instruction": "APPROVE_ON_PHONE", "expiresAt": "…" }
```

Response `201` for hosted checkout: `{ "intentId": "…", "status": "PENDING", "flow": "HOSTED_CHECKOUT", "checkoutUrl": "https://checkout.chapa.co/…", "expiresAt": "…" }`

- The app then polls `GET /v1/payments/{intentId}` every 3 s, for up to the hold expiry, or receives a `BookingConfirmed` push or WebSocket message.
- Calling again while an intent is `PENDING` returns the same intent.
- Errors: `BOOKING_NOT_HELD`, `HOLD_EXPIRED`, `METHOD_UNAVAILABLE` (for example below the M-Pesa minimum), `PROVIDER_UNAVAILABLE` (the response suggests cash if the ride allows it).

### 3.7 Driver ride events (offline-safe) — `POST /v1/driver/rides/{id}/events`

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

### 3.8 Complete a ride — `POST /v1/driver/rides/{id}/complete` **(I)**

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

### 3.9 Driver wallet — `GET /v1/driver/wallet`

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

### 3.10 Publish a ride — `POST /v1/driver/rides` **(I)**

```json
{
  "vehicleId": "0193…",
  "routeVersionId": "0193…",
  "departureAt": "2026-12-09T04:30:00Z",
  "serviceLocations": [
    { "placeId": "0193…", "pickup": true, "dropoff": false, "initialCollection": true },
    { "placeId": "0195…", "pickup": true, "dropoff": true }
  ],
  "seatsOffered": 4,
  "paymentMethods": ["CASH", "GATEWAY"],
  "departureCommitment": "CONDITIONAL",
  "minimumPassengers": 2,
  "minimumJourneyRevenue": { "amountMinor": 18000, "currency": "ETB" },
  "conditionalDeadlineAt": "2026-12-09T04:00:00Z",
  "maxPickupDistanceMeters": 2500,
  "maxRouteDetourMeters": 3000,
  "allowJoinInProgress": true,
  "publish": true
}
```

`routeVersionId` is **required** — all rides operate on a platform-defined registered route selected by the driver. At least one service location with `pickup: true` and `initialCollection: true` is required. Response includes the ride id, lifecycle status (`PUBLISHED`), fare/economic preview and policy snapshots.

Errors: `COLLECTION_LOCATION_INVALID`, `ROUTE_INCOMPATIBLE`, `JOURNEY_CONFLICT`, `SEATS_EXCEED_CAPACITY`, `INVALID_DEPARTURE_POLICY`.

### 3.11 En-route booking driver decision

`POST /v1/driver/bookings/{bookingId}/accept` and `/reject` apply to en-route bookings in `PENDING_DRIVER_APPROVAL`.

```json
{ "decisionNote": "Can collect at Summit without delaying confirmed passengers" }
```

Acceptance response returns the booking in `HELD` for digital payment or `CONFIRMED` for cash. Rejection/expiry releases all segment allocations exactly once. Errors: `INVALID_STATE`, `PICKUP_NO_LONGER_REACHABLE`, `ROUTE_INCOMPATIBLE`, `DETOUR_LIMIT_EXCEEDED`, `SEATS_UNAVAILABLE`.

### 3.12 WebSocket topics

| Destination | Subscriber | Payload |
|---|---|---|
| `/topic/rides/{rideId}/location` | Booked passengers, trip-share viewers | `{lat, lng, heading, at}` (throttled) |
| `/topic/rides/{rideId}/status` | Booked passengers, driver | Ride state changes |
| `/user/queue/bookings` | Passenger | Booking and payment state changes |
| `/user/queue/route-alerts` | Passenger | A matching ride was published for one of the passenger's route alerts |
| `/user/queue/en-route-requests` | Driver | New en-route booking request requiring driver approval |

The server authorises every `SUBSCRIBE`. WebSocket messages are hints: clients refetch the REST resource for the authoritative state.

## 4. Error code catalogue (core)

| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Field errors in `errors[]` |
| `MALFORMED_REQUEST` | 400 | Unreadable body, wrong parameter type or missing parameter |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | Missing or malformed `Idempotency-Key` on an (I) endpoint |
| `UNAUTHENTICATED` / `TOKEN_EXPIRED` | 401 | |
| `FORBIDDEN` / `NOT_OWNER` | 403 | Role or ownership check failed |
| `NOT_FOUND` | 404 | Also returned for resources the caller may not see (avoids enumeration) |
| `IDEMPOTENCY_KEY_REUSED` | 409 | |
| `REQUEST_IN_PROGRESS` | 409 | The first request with this idempotency key has not finished |
| `METHOD_NOT_ALLOWED` / `NOT_ACCEPTABLE` / `UNSUPPORTED_MEDIA_TYPE` / `PAYLOAD_TOO_LARGE` / `PRECONDITION_FAILED` | 405 / 406 / 415 / 413 / 412 | HTTP-level errors |
| `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING` | 409 | Booking conflicts |
| `QUOTE_EXPIRED`, `QUOTE_CHANGED` | 409 | Re-quote required |
| `CASH_NOT_AVAILABLE` | 409 | Driver cash-ineligible or the ride is digital-only |
| `DIGITAL_PAYMENT_REQUIRED`, `PASSENGER_RESTRICTED` | 403 | Passenger restrictions |
| `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_APPROVED`, `DOCUMENT_EXPIRED` | 403 | Driver capability failures |
| `SEATS_EXCEED_CAPACITY` | 422 | Driver input outside policy |
| `ROUTE_INCOMPATIBLE`, `PICKUP_NOT_REACHABLE`, `DETOUR_LIMIT_EXCEEDED`, `PICKUP_DISTANCE_EXCEEDED` | 409 | Route/distance hard-filter failures |
| `JOURNEY_CONFLICT` | 409 | Conflicting driver journey commitment |
| `COLLECTION_LOCATION_INVALID`, `INVALID_DEPARTURE_POLICY` | 422 | Journey publication validation |
| `HOLD_EXPIRED`, `BOOKING_NOT_HELD`, `METHOD_UNAVAILABLE`, `PROVIDER_UNAVAILABLE` | 409 / 503 | Payment |
| `PREPAID_LIMIT_EXCEEDED`, `PAYOUT_BELOW_MINIMUM`, `PAYOUT_DESTINATION_COOLING_OFF` | 422 | Driver finance |
| `BOOKINGS_UNRESOLVED`, `INVALID_STATE` | 409 | Ride operations |
| `FEATURE_DISABLED` | 403 | Flag-gated capability (for example wallet top-ups) |
| `RATE_LIMITED` | 429 | |
| `PENDING_APPROVAL` | 202 | Admin dual control |
| `INTERNAL_ERROR` / `SERVICE_UNAVAILABLE` | 500 / 503 | Unexpected failure; quote the `correlationId` to support |

## 5. Security requirements per endpoint

- Every `/v1` handler resolves the resource and checks ownership or relationship before acting:
  - a passenger may access only their own bookings, saved routes and route alerts;
  - a driver may access only their own rides, wallet and the manifests of their rides;
  - a passenger sees a driver's details only for a booked ride.
- Personal data in responses is minimal:
  - phone numbers only inside the contact window (product §20);
  - masked plates in search results, with the full plate after booking;
  - no exact passenger pins in driver search lists, only the hub or the nearest landmark until booking is confirmed.
- Webhook endpoints accept only `POST` with a size limit. They never return internal details, and they are processed with a verify call.

---

**End of API Specification**
