# Condo Ride — API Specification

**Version:** 2.1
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
| GET | `/v1/pickup-zones?communityId=` | Optional pickup-zone groupings; exact places remain authoritative |
| GET | `/v1/routes?communityId=` | Active registered routes with direction, reverse-route link, versions and ordered route locations |
| GET | `/v1/routes/{id}/locations` | Ordered route locations with pickup/drop-off permissions and offsets |
| GET | `/v1/vehicle-categories` | Categories |
| POST | `/v1/communities/{id}/membership` | Join a community |

### 2.3 Discovery (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/rides/search` | **Browse rides**: filters `tab=NEW\|SCHEDULED\|DEPARTING_SOON\|ON_THE_WAY\|AVAILABLE_SEATS` |
| POST | `/v1/matching/searches` | **Find me a ride**: ranked published rides, optional `askDrivers` |
| GET | `/v1/matching/searches/{id}` | Refresh results, including live offers of the linked instant request |
| GET | `/v1/rides/{rideId}` | Ride details for a passenger (public fields only, including route/direction and section availability) |
| POST | `/v1/ride-requests` **(I)** | **Request a ride** (`mode=SCHEDULED`), or ask drivers (`mode=INSTANT`) |
| GET | `/v1/ride-requests?status=` | My requests |
| GET | `/v1/ride-requests/{id}` | Request with its offers and any active opportunity participation state |
| POST | `/v1/ride-requests/{id}/cancel` **(I)** | Cancel a request |
| POST | `/v1/ride-requests/{id}/pickup-alternatives/{placeId}/accept` **(I)** | Explicitly accept a proposed alternative pickup place |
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
| GET/PATCH | `/v1/driver/modes` | View/configure independent Schedule and Instant mode defaults and limits |
| PUT | `/v1/driver/modes/{mode}` **(I)** | Enable or disable one mode (`SCHEDULE` or `INSTANT`) without affecting the other |
| PUT | `/v1/driver/availability/status` **(I)** | `{state: AVAILABLE\|OFFLINE, vehicleId, routeSelection?}`; starting Instant Mode returns the `MATCHING` ride/session id |
| GET/POST/DELETE | `/v1/driver/availability/windows` | Planned availability by mode, route/service area and vehicle |
| PATCH | `/v1/driver/preferences` | `instantMatchingOptIn`, `requestNotificationsOptIn`, mode defaults |
| POST | `/v1/driver/locations` | Batched location points (rate-limited) |
| POST | `/v1/driver/rides` **(I)** | Create/publish a Schedule Mode journey, or create a route-undecided matching journey |
| POST | `/v1/driver/recurring-schedules` **(I)** | Create a schedule (optionally with a linked but independent return) |
| GET/PATCH | `/v1/driver/recurring-schedules/{id}` | Edit, pause or end |
| GET | `/v1/driver/rides?scope=` | My rides, filterable by mode/status/direction |
| GET | `/v1/driver/rides/{id}` | Ride detail: mode, route-selection state, collection/service locations, segment inventory, economics |
| GET | `/v1/driver/rides/{id}/manifest` | Passenger manifest with signed boarding payloads (cache offline) |
| POST | `/v1/driver/rides/{id}/ready` **(I)** | → `READY_TO_DEPART` |
| POST | `/v1/driver/rides/{id}/start` **(I)** | → `IN_PROGRESS` / start pickup operation |
| POST | `/v1/driver/rides/{id}/events` **(I per event)** | Batched boarding, drop-off, no-show and cash-collection events (online or offline replay) |
| POST | `/v1/driver/rides/{id}/complete` **(I)** | → `COMPLETED`; returns the earnings and liability summary |
| POST | `/v1/driver/rides/{id}/cancel` **(I)** | Cancel with a reason |
| GET | `/v1/driver/requests/inbox` | Compatible open requests (and instant dispatches), never route-incompatible requests |
| POST | `/v1/driver/requests/{requestId}/offers` **(I)** | Submit an offer; on a route-undecided journey this establishes a contingent route lock |
| POST | `/v1/driver/offers/{offerId}/withdraw` **(I)** | Withdraw an offer |
| GET | `/v1/driver/opportunities` | Demand-aggregation opportunities compatible with this driver |
| POST | `/v1/driver/opportunities/{opportunityId}/accept` **(I)** | Accept an opportunity; creates/attaches ride and passenger offers |
| POST | `/v1/driver/opportunities/{opportunityId}/reject` **(I)** | Reject an opportunity |
| POST | `/v1/driver/opportunities/{opportunityId}/confirm-revised` **(I)** | Accept revised economics after partial passenger confirmation |
| POST | `/v1/driver/bookings/{bookingId}/accept` **(I)** | Accept a joining/approval-required booking |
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
- **Rides and demand:** `rides` (monitor by mode/route-selection state, cancel, complete-on-behalf with evidence), `bookings` (including segment allocations), `ride-requests` (open demand), `journey-opportunities` (inspect, intervene, manually recruit), directional demand clusters.
- **Finance:** `payments`, `refunds` (create, approve, record manual), `payouts` (batches, approve), `liabilities` (adjust, reverse, write-off via approvals), `cash-positions` (override via approval), `ledger/journals` (read; manual journal via approval), `reconciliation` (runs, exceptions, resolve).
- **Rewards:** `reward-programmes`, `campaigns`, `awards`, `waivers`, promotion/reward spend versus commission and contribution margin.
- **Support and safety:** `support-cases`, `incidents`, `sos-events`.
- **Reporting and audit:** `reports/*` including directional demand/supply, `regulatory-exports/*`, `audit-logs`, `approvals` (list, approve, reject).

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
    "route": { "code": "AYT-BOL", "name": "Ayat → Bole", "direction": "OUTBOUND", "selectionStatus": "LOCKED" },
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

For a conditional departure, `conditionalDeparture.status` is `CONDITIONAL` and the numeric/revenue fields and decision deadline are populated before booking. Passengers must never discover the condition only after paying.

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
  "pickup": { "name": "Ayat Site 2 Gate 1", "driverEtaMinutes": 6, "estimatedPickupAt": "2026-12-08T04:12:00Z" },
  "route": { "code": "AYT-BOL", "direction": "OUTBOUND", "selectionStatus": "LOCKED" },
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

Existing journey (including a route-undecided Instant or Schedule Mode journey):

```json
{
  "kind": "EXISTING_RIDE",
  "rideId": "0193…",
  "pickup": { "placeId": "…" },
  "dropoff": { "placeId": "…" },
  "routeVersionId": "…"
}
```

- `routeVersionId` is omitted when the journey already has a selected/locked route. It is required only if the journey is `UNDECIDED` and more than one registered route can serve the request; otherwise the platform infers the single compatible route.
- For a locked route, pickup and drop-off must be enabled, forward-order and compatible. For a route-undecided journey, submitting this offer is the driver's first acceptance and creates the contingent route lock in the same transaction.
- The platform computes route offsets, pickup driving distance/time and journey detour using road-network routing. The driver cannot override those measurements.

Proposed standalone ride (when the driver is not already operating a matching journey):

```json
{
  "kind": "PROPOSED_RIDE",
  "vehicleId": "…",
  "operatingMode": "SCHEDULE",
  "routeVersionId": "…",
  "pickup": { "placeId": "…" },
  "dropoff": { "placeId": "…" },
  "departureAt": "2026-12-08T04:20:00Z",
  "seatsOffered": 4,
  "fareAdjustmentBps": 500,
  "cashAllowed": true,
  "maxPickupDistanceMeters": 2500,
  "maxRouteDetourMeters": 3000
}
```

Response `201`:

```json
{
  "offerId": "…",
  "fareQuote": {…},
  "expiresAt": "…",
  "routeSelection": {
    "strategy": "FIRST_ACCEPTED_REQUEST",
    "status": "LOCKED",
    "routeVersionId": "…",
    "pendingPassengerConfirmation": true
  }
}
```

Errors: `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_APPROVED`, `CASH_NOT_AVAILABLE`, `SEATS_INSUFFICIENT`, `FARE_OUT_OF_BAND`, `REQUEST_NOT_OPEN`, `OFFER_ALREADY_PENDING`, `TOO_MANY_PENDING_OFFERS`, `ROUTE_REQUIRED`, `ROUTE_INCOMPATIBLE`, `OPPOSITE_DIRECTION`, `PICKUP_DISTANCE_EXCEEDED`, `DETOUR_LIMIT_EXCEEDED`, `JOURNEY_CONFLICT`.

### 3.6 Accept an offer — `POST /v1/ride-offers/{offerId}/accept` **(I)**

Request: `{ "paymentMethod": "GATEWAY", "seats": 2 }`

Response `201`, the same shape as booking creation (§3.7), plus `"rideRequestStatus": "ACCEPTED"`.

Errors: `OFFER_EXPIRED`, `OFFER_NOT_PENDING`, `REQUEST_NOT_OPEN`, `DRIVER_NOT_ELIGIBLE`, `CASH_NOT_AVAILABLE`, `SEATS_UNAVAILABLE`, `QUOTE_CHANGED` (includes the new quote; the passenger must resend with `acceptedQuoteId`). Each error response includes refreshed `alternatives`.

### 3.7 Create a booking — `POST /v1/bookings` **(I)**

```json
{
  "rideId": "0193…",
  "pickup": { "placeId": "…" },
  "dropoff": { "placeId": "…" },
  "seats": 2,
  "fareQuoteId": "0193…",
  "paymentMethod": "GATEWAY",
  "applyPromoCredit": true,
  "source": "FIND_ME_A_RIDE",
  "searchId": "0193…"
}
```

`pickup` and `dropoff` each use the shared `{placeId}` or `{point}` representation. For a route-location pickup, the server derives the route sequence/offset; for an exact pin, it projects the point onto the route, conservatively allocates the containing MVP segments and stores the exact boarding coordinates. `pickupSeq`/`dropoffSeq` remain accepted as a backwards-compatible shorthand where the client already has route-location sequences.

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
    "participationType": "SCHEDULED",
    "pickupRouteOffsetMeters": 1200,
    "dropoffRouteOffsetMeters": 8900
  },
  "nextAction": { "type": "PAY", "href": "/v1/bookings/…/payments" }
}
```

- A cash booking returns `status: CONFIRMED`, `paymentStatus: NOT_REQUIRED`, `cashCollectionStatus: PENDING`, `nextAction: null`, and includes `boarding: { "pin": "4821", "qrPayload": "…" }`.
- For an instant or joining request requiring driver approval, the response can be `status: PENDING_DRIVER_APPROVAL` with `driverResponseExpiresAt`. Seats remain allocated while pending. A later `POST /v1/driver/bookings/{id}/accept` moves a cash booking directly to `CONFIRMED`, or a digital booking to `HELD` for payment.
- The response always includes `participationType` (`SCHEDULED`, `INSTANT` or `JOINING_EXISTING`) and the final pickup/drop-off representation (`routeSeq` or exact pin plus route offsets). If the final pickup differs from the requested pickup, it is only accepted after explicit passenger consent and the response includes `pickupAlternativeAcceptedAt`.
- Errors: `QUOTE_EXPIRED`, `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `INVALID_STOPS`, `ROUTE_INCOMPATIBLE`, `PICKUP_NOT_REACHABLE`, `DETOUR_LIMIT_EXCEEDED`, `PICKUP_DISTANCE_EXCEEDED`, `CASH_NOT_AVAILABLE`, `PAYMENT_METHOD_NOT_ALLOWED`, `PASSENGER_RESTRICTED`, `DIGITAL_PAYMENT_REQUIRED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING`.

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

### 3.12 Driver modes — `GET/PATCH /v1/driver/modes`

```json
{
  "modes": {
    "SCHEDULE": {
      "enabled": true,
      "defaultVehicleId": "0193…",
      "defaultRouteSelectionStrategy": "FIRST_ACCEPTED_REQUEST",
      "maxPickupDistanceMeters": 2500,
      "maxPickupTravelTimeSeconds": 900,
      "maxRouteDetourMeters": 3000,
      "maxRouteDetourTravelTimeSeconds": 600,
      "platformCaps": { "maxPickupDistanceMeters": 5000, "maxRouteDetourMeters": 4000 }
    },
    "INSTANT": {
      "enabled": false,
      "defaultVehicleId": null,
      "defaultRouteSelectionStrategy": null
    }
  }
}
```

Driver values may only tighten platform caps. Enabling or disabling one mode must not change the other. Errors: `MODE_CONFLICT`, `LIMIT_EXCEEDS_PLATFORM_CAP`, `VEHICLE_NOT_APPROVED`.

### 3.13 Create a Schedule Mode journey — `POST /v1/driver/rides` **(I)**

```json
{
  "operatingMode": "SCHEDULE",
  "vehicleId": "0193…",
  "departureAt": "2026-12-09T04:30:00Z",
  "routeSelectionStrategy": "FIRST_ACCEPTED_REQUEST",
  "routeVersionId": null,
  "initialCollectionPlaceIds": ["0193…", "0194…"],
  "serviceLocations": [
    { "placeId": "0193…", "pickup": true, "dropoff": false, "initialCollection": true },
    { "placeId": "0195…", "pickup": true, "dropoff": true }
  ],
  "seatsOffered": 4,
  "fareAdjustmentBps": 0,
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

For `DRIVER_SELECTED`, `routeVersionId` is required. For `FIRST_ACCEPTED_REQUEST`, it must be null. At least one initial collection place is required for Schedule Mode. Response includes the ride id, lifecycle status (`PUBLISHED` or `MATCHING`), route-selection status, fare/economic preview and policy snapshots.

Errors: `COLLECTION_LOCATION_INVALID`, `ROUTE_REQUIRED`, `ROUTE_NOT_ALLOWED`, `JOURNEY_CONFLICT`, `SEATS_EXCEED_CAPACITY`, `FARE_OUT_OF_BAND`, `INVALID_DEPARTURE_POLICY`.

### 3.14 Instant availability — `PUT /v1/driver/availability/status` **(I)**

```json
{
  "state": "AVAILABLE",
  "vehicleId": "0193…",
  "routeSelectionStrategy": "FIRST_ACCEPTED_REQUEST",
  "routeVersionId": null,
  "matchingWindowSeconds": 300,
  "maxPickupDistanceMeters": 2500,
  "maxRouteDetourMeters": 3000,
  "location": { "lat": 9.005, "lng": 38.79, "accuracyMeters": 20, "recordedAt": "2026-12-09T03:55:00Z" }
}
```

Response:

```json
{
  "state": "AVAILABLE",
  "instantRideId": "0193…",
  "rideStatus": "MATCHING",
  "routeSelectionStatus": "UNDECIDED",
  "matchingExpiresAt": "2026-12-09T04:00:00Z",
  "locationSharing": true
}
```

`matchingExpiresAt` is the request-matching window only. It is not a promised pickup-arrival time. Errors: `LOCATION_REQUIRED`, `LOCATION_STALE`, `JOURNEY_CONFLICT`, `DOCUMENT_EXPIRED`.

### 3.15 Demand opportunity — driver contracts

`GET /v1/driver/opportunities` returns grouped demand opportunities:

```json
{
  "items": [{
    "opportunityId": "0193…",
    "mode": "INSTANT",
    "status": "OPEN",
    "expiresAt": "2026-12-09T04:05:00Z",
    "passengerCount": 3,
    "seatsRequired": 3,
    "pickups": [{ "sequence": 1, "placeName": "Ayat Gate 3" }, { "sequence": 2, "placeName": "Summit" }],
    "dropoffs": [{ "sequence": 1, "placeName": "Megenagna" }, { "sequence": 2, "placeName": "Bole" }],
    "route": { "routeVersionId": "…", "name": "Ayat → Bole", "direction": "OUTBOUND" },
    "estimatedDistanceMeters": 14200,
    "estimatedDurationSeconds": 2400,
    "detour": { "addedDistanceMeters": 1200, "addedDurationSeconds": 300 },
    "totalPassengerFares": { "amountMinor": 27000, "currency": "ETB" },
    "estimatedCommission": { "amountMinor": 3240, "currency": "ETB" },
    "estimatedDriverNet": { "amountMinor": 23760, "currency": "ETB" }
  }]
}
```

`POST /v1/driver/opportunities/{id}/accept` is idempotent and transactional. Response includes the attached/created ride and the passenger offers created. Passenger bookings are **not** created until passengers accept those offers. Errors: `OPPORTUNITY_EXPIRED`, `OPPORTUNITY_ALREADY_ACCEPTED`, `JOURNEY_CONFLICT`, `ROUTE_INCOMPATIBLE`, `SEATS_INSUFFICIENT`.

### 3.16 Joining-booking driver decision

`POST /v1/driver/bookings/{bookingId}/accept` and `/reject` apply to bookings in `PENDING_DRIVER_APPROVAL`.

```json
{ "decisionNote": "Can collect at Summit without delaying confirmed passengers" }
```

Acceptance response returns the booking in `HELD` for digital payment or `CONFIRMED` for cash. Rejection/expiry releases all segment allocations exactly once. Errors: `INVALID_STATE`, `PICKUP_NO_LONGER_REACHABLE`, `ROUTE_INCOMPATIBLE`, `DETOUR_LIMIT_EXCEEDED`, `SEATS_UNAVAILABLE`.

### 3.17 Route lock release semantics

Every offer/opportunity decision response affecting a `FIRST_ACCEPTED_REQUEST` journey includes:

```json
"routeSelection": {
  "strategy": "FIRST_ACCEPTED_REQUEST",
  "status": "LOCKED",
  "routeVersionId": "…",
  "pendingPassengerConfirmation": true
}
```

If the dependent passenger confirmation fails and no other commitment exists, a subsequent authoritative fetch returns `status: "UNDECIDED"` and `routeVersionId: null` (or `SELECTED` for a driver-selected route). Clients must not infer route state from WebSocket hints; they must refetch the ride/offer.

### 3.18 WebSocket topics

| Destination | Subscriber | Payload |
|---|---|---|
| `/topic/rides/{rideId}/location` | Booked passengers, trip-share viewers | `{lat, lng, heading, at}` (throttled) |
| `/topic/rides/{rideId}/status` | Booked passengers, driver | Ride state and route-selection state changes |
| `/user/queue/bookings` | Passenger | Booking and payment state changes |
| `/user/queue/ride-requests` | Passenger | Offer received, expired or superseded; opportunity proposal available |
| `/user/queue/driver-dispatch` | Driver | New instant dispatch, request or journey opportunity; offer accepted or superseded |
| `/user/queue/driver-route-lock` | Driver | Authoritative hint that a route lock changed; client must refetch |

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
| `FARE_OUT_OF_BAND`, `SEATS_EXCEED_CAPACITY`, `LIMIT_EXCEEDS_PLATFORM_CAP` | 422 | Driver input outside policy |
| `ROUTE_INCOMPATIBLE`, `OPPOSITE_DIRECTION`, `PICKUP_NOT_REACHABLE`, `DETOUR_LIMIT_EXCEEDED`, `PICKUP_DISTANCE_EXCEEDED` | 409 | Route/distance hard-filter failures |
| `JOURNEY_CONFLICT`, `MODE_CONFLICT` | 409 | Conflicting driver journey or mode commitment |
| `OPPORTUNITY_EXPIRED`, `OPPORTUNITY_ALREADY_ACCEPTED`, `OPPORTUNITY_NOT_OPEN` | 409 | Demand-opportunity conflicts |
| `COLLECTION_LOCATION_INVALID`, `ROUTE_REQUIRED`, `ROUTE_NOT_ALLOWED`, `INVALID_DEPARTURE_POLICY` | 422 | Journey publication validation |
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
