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
| `/public/v1` | `condo-website` (trip share, list of routes), also from the visitor's browser: only the website's origin may read it there (`GET`; `condoride.network.website-origin`, `CONDO_WEBSITE_URL`) | None or share token |
| `/webhooks/{provider}` | Chapa, ArifPay | Provider authentication + server verify |
| `/ws` | Mobile | STOMP over WebSocket; JWT on CONNECT |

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
- Staff (`/admin/v1`): `Authorization: Bearer <accessToken>` from the MFA step, valid for the 8-hour session and checked against the server-side session on every request (§2.9).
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

- Mutable resources return an `ETag` (version), except `GET /v1/me` (§2.1). Updates that edit an aggregate send `If-Match`; a stale version returns `412`. `If-Match` follows RFC 9110: `*` matches any version, a comma-separated list matches if any entry matches, and the comparison is strong, so a weak tag (`W/"3"`) never matches. A malformed header is `412` too.
- Rate limits return `429` with `Retry-After` (seconds left in the window, rounded up). Limits are per user, device and IP; the values are in configuration. IP limits count per IPv4 address or per IPv6 /64. Behind a load balancer the client address comes from `X-Forwarded-For` only when the connection comes from a proxy listed in `condoride.network.trusted-proxies` (`CONDO_TRUSTED_PROXIES`); otherwise the header is ignored.
- When the server has more requests than it can serve, a request that finds no database connection within 5 seconds (`CONDO_DB_WAIT_MS`) returns `503 SERVICE_UNAVAILABLE` with `Retry-After: 5`. Nothing was done, and an `Idempotency-Key` can be used again. Sign-in codes, code checks and staff login also return `503` while their limits cannot be counted.

## 2. Endpoint catalogue (MVP unless marked)

### 2.1 Identity and profile

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/auth/otp` | Request a sign-in code `{phone, deviceId}` → 202 `{challengeId, expiresAt, resendAvailableAt, codeLength}`. The response is the same for new and existing numbers. `phone` as typed (`0911 234 567`, `+251…`); only Ethiopian mobile ranges (9x, 7x), else `VALIDATION_FAILED`. Rate-limited per phone (one per 60 s, 5/h), device (10/h) and IP (30/h), and by a platform-wide ceiling on sign-in SMS (500 per 10 min, against SMS pumping), all `RATE_LIMITED`. A new code replaces the open one once it has been sent. `SERVICE_UNAVAILABLE` when no SMS can be sent; the open code then keeps working and the 60-second cooldown does not apply |
| POST | `/v1/auth/otp/verify` | `{challengeId, code, deviceId, platform, appVersion?, language?, termsVersion, privacyVersion}` → `{accessToken, accessTokenExpiresAt, refreshToken, refreshTokenExpiresAt, newUser, restored, user}`. `restored`: this sign-in stopped the deletion of the account; what was paused stays paused. The code is valid only from the device that requested it. Creates the passenger on first sign-in and records the TERMS and PRIVACY consents; ends earlier sessions on the same device. `termsVersion` and `privacyVersion` must be the current ones from `/v1/app-config` `policies`, else `VALIDATION_FAILED` with `errors[{field}]` (checked before the code, so no attempt is used). Errors `OTP_INVALID` (with `attemptsRemaining`), `OTP_EXPIRED`, `OTP_ATTEMPTS_EXCEEDED`, `ACCOUNT_DISABLED` |
| POST | `/v1/auth/token/refresh` | `{refreshToken, deviceId}` → new token pair. Each refresh token works once: reuse, use from another device, or presenting a revoked token revokes the whole family (`UNAUTHENTICATED`). **Retry grace:** the same device may present the old token again within 60 s of the rotation (`condoride.identity.refresh-retry-grace`) while the token it was exchanged for is unused, for example after a lost response; it gets a new pair and the unused token is revoked, so one live token remains. An expired token is `UNAUTHENTICATED`; a suspended or closed account is `ACCOUNT_DISABLED` and its family is revoked |
| POST | `/v1/auth/logout` | `{refreshToken}` → 204; revokes the token's family. Always 204, also for an unknown token |
| GET/PATCH | `/v1/me` | Profile, language, time and calendar display, `roles`, `capabilities`, `version`, `newPolicies`. `newPolicies` = `[{document: TERMS\|PRIVACY, version, from?, changeEn?, changeAm?}]`: the version in force of a document of which this person has agreed only to an earlier one, with the first day it applies to them and what changes; empty otherwise. The app shows it and answers with `POST /v1/me/consents`; nothing is refused until then. GET has no `ETag`: roles, capabilities and policies change without a new version, so it must never be answered with `304`. Send `If-Match: "<version>"` on PATCH to reject a concurrent edit (`PRECONDITION_FAILED`, matching as in §1.6). `firstName` and `lastName` lose surrounding space (Unicode: also no-break spaces and invisible format characters), then must be 1–60 characters with no control or invisible formatting characters, `<` or `>`; else `VALIDATION_FAILED` with `errors[{field}]` |
| PUT | `/v1/me/devices/{deviceId}` | Register a push token `{platform, pushToken?, appVersion?}`. Without `pushToken` the stored one is kept; `""` removes it (messages turned off on the phone). A token belongs to one account and device: registering it takes it away from any other. Signing out removes it |
| GET | `/v1/me/messages` | The inbox, newest first: `{items: [Message], nextCursor?, unread}` (§3.13) |
| POST | `/v1/me/messages/read` | `{upTo}`: the id of the newest message seen; marks it and all older ones read → 204 |
| GET/PATCH | `/v1/me/message-settings` | `{routeAlerts, reminders, news}`: booleans (§3.13) |
| GET | `/v1/me/trusted-contacts` | `[{id, name, phone}]` in the order they were added: who gets an SMS when I call for help (§2.6). For passengers and drivers |
| POST | `/v1/me/trusted-contacts` | `{name, phone}` → 201 TrustedContact. `name` 1–60 characters, `phone` as typed (Ethiopian mobile, not my own), else `VALIDATION_FAILED` with `errors[{field}]`. At most 3 (`INVALID_STATE`); a number that is there gets the new name. The first one records the consent `TRUSTED_CONTACT_SHARING`. No idempotency key: safe to repeat, and the numbers are not stored a second time |
| DELETE | `/v1/me/trusted-contacts/{id}` | → 204, also when it is gone already. Removing the last one withdraws the consent |
| GET/POST/DELETE | `/v1/me/saved-places` | Saved places |
| GET/POST | `/v1/me/saved-routes`, GET/PATCH/DELETE `/v1/me/saved-routes/{id}` | Saved routes and **route alerts** (§3.4) |
| POST | `/v1/me/consents` | Record consent grants and withdrawals. A `TERMS` or `PRIVACY` grant must name the current document version (`/v1/app-config` `policies`), else `VALIDATION_FAILED` with `errors[{field: "grants[i].documentVersion"}]` |
| POST | `/v1/me/data-export` | Everything Condo Ride keeps about me, as one HTML page (`text/html`, an attachment, `no-store`) in the language of my account. Without what would tell about others: who rated a driver what, who used my invitation. Of ID and licence numbers only the last four characters; the files of papers are not in it. At most 5 a day (`RATE_LIMITED`). The page is not kept on the server |
| GET | `/v1/me/deletion-request` | What deleting my account would mean now: `{open: [OpenBusiness], creditLost: Money, daysToChangeMind}`. `open` is empty when it can be deleted; else `CALL_FOR_HELP`, `BOOKED_RIDES`, `PLANNED_RIDES`, `COMMISSION_OWED`, `MONEY_HELD` |
| POST | `/v1/me/deletion-request` | Closes my account at once → `{eraseAfter}`. `ACCOUNT_IN_USE` with `open` while something is open. All sessions end, push tokens go, repeating bookings and repeating rides are paused, and an SMS says so. Signing in before `eraseAfter` keeps the account (`restored`). After it the account is erased (technical design §20.3). No idempotency key: closing twice changes nothing |
| GET | `/dev/v1/sms-inbox?phone=` | **Local and test only** (`condoride.sms.provider=dev-inbox`; the application refuses to start with it unless the `local` or `test` profile is active, and the path is public only while the inbox exists). The last SMS sent to a number, so sign-in can be exercised without an SMS aggregator. Not in the OpenAPI document |
| GET | `/v1/app-config` | Public, cacheable for 5 minutes. `minSupportedVersion` (an older app only asks for the update, TDR §17), `latestVersion`, `languages` (`am`, `en`), `defaultLanguage` (`am`), `features` (client-visible flags only, `{key: boolean}`), `policies` (`termsVersion`, `privacyVersion`), `appStoreUrl?` and `playStoreUrl?` (the app in the stores), `websiteUrl` (where the terms and the privacy policy are: `{websiteUrl}/{am\|en}/terms` and `/privacy`), `emergencyNumbers` (`[{key, number}]`) |

### 2.2 Reference data

Reference reads need a user token like the rest of `/v1` (the app loads them after sign-in and caches them; nothing here is personal data, so they may move to public later). They return `Cache-Control: private, max-age=300`; `/v1/communities` and `/v1/vehicle-categories` also return a content `ETag` and answer `If-None-Match` with 304.

Shapes: bilingual names are `nameEn` / `nameAm`; points are `{lat, lng}`; route geometry is GeoJSON `{"type": "LineString", "coordinates": [[lng, lat], …]}`. Null members are omitted.

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/communities` | PILOT and ACTIVE communities: `[{id, slug, nameEn, nameAm, subcity, woreda, centroid, status, membershipMode}]` (ETag) |
| GET | `/v1/places?query=&near=lat,lng&type=&communityId=&limit=` | Place search over ACTIVE places: English and Amharic names and aliases (`en`, `am`, `am-Latn` transliterations such as "Megenagna"), ranked by trigram `word_similarity` with a boost for substring matches; `near` biases towards closer places and adds `distanceM` (straight line). Without `query`: nearest first with `near`, else by name. `limit` 1–100 (default 20). Items: `{id, type, communityId, nameEn, nameAm, instructionsEn, instructionsAm, location, pickupAllowed, dropoffAllowed, aliases:[{alias, lang}], distanceM}`. A malformed `near` is `VALIDATION_FAILED` |
| GET | `/v1/pickup-zones?communityId=` | ACTIVE pickup-zone groupings `[{id, communityId, nameEn, nameAm, centroid, status, placeIds}]`; exact places remain authoritative |
| GET | `/v1/routes?communityId=` | ACTIVE routes that have a version in effect, as `RouteDetail` (see §2.9): direction, reverse-route link, current version, geometry, ordered locations and service windows |
| GET | `/v1/routes/{id}/locations` | Ordered locations of the current version of an ACTIVE route: `[{seq, placeId, place:{nameEn, nameAm, type, location}, offsetM, typicalOffsetS, pickupAllowed, dropoffAllowed}]`; `NOT_FOUND` for other routes |
| GET | `/v1/routes/{id}/timeline` | **Route timeline view**: departures of an ACTIVE route that can be booked, and rides on their way that can be joined, each with driver, vehicle, seats and fare, as shown on Home (§3.2.1) |
| GET | `/v1/routes/{id}/peak` | The peak hours of an ACTIVE route that are going on or come next, and how many people look for a ride then (§3.16) |
| GET | `/v1/vehicle-categories` | Active categories `[{code, nameEn, nameAm, defaultMaxSeats}]`, smallest first (ETag). `defaultMaxSeats` is a default only; each vehicle's capacity comes from verification |
| POST | `/v1/communities/{id}/membership` | Join a community |

### 2.3 Discovery (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/rides/search` | **Browse rides**: filters `tab=NEW\|SCHEDULED\|DEPARTING_SOON\|ON_THE_WAY\|AVAILABLE_SEATS` and the order (§3.2) |
| POST | `/v1/rides/smart-search` | **Smart search**: ranked published and active rides with trade-off explanations |
| GET | `/v1/rides/smart-search/{searchId}` | The same search again with its stored criteria: ranked anew, under a new `searchId` (§3.3) |
| GET | `/v1/rides/{rideId}` | Ride details for a passenger: route, section, fare, seats, whether and why not it can be booked; for rides on their way also waiting time and ETA (§3.2.1) |
| GET | `/v1/rides/{rideId}/stops` | Planned stops with this ride's pickups and drop-offs and free seats (§3.2.1). Planned times only; estimates are in `live` |
| GET | `/v1/rides/{rideId}/live` | **Follow a ride** → RideLive. For its driver and for passengers with an active booking on it; `NOT_FOUND` for everybody else. 60 per user and minute |
| GET | `/v1/me/usual-ride` | **Quick rebook**: a ride like the passenger's last ones, on the next day that fits (§3.16). Books nothing |

**RideLive** = `{rideId, status, startedAt?, position?: {lat, lng, headingDeg?, recordedAt, stale}, stops:[{seq, placeId, nameEn, nameAm, location, plannedAt, eta?, approximate, arrivedAt?, departedAt?, passed, waitsUntil?}], waitMinutes, serverTime}`. `waitMinutes`: how long the driver waits at a pickup, as staff have set it for the vehicle category (§2.9.14); the driver's phone counts with it while it has no network.

- `position` is there from `READY_TO_DEPART` until the ride ends. `stale`: older than 60 seconds.
- `eta` is absent once the vehicle has arrived or passed. `approximate`: the planned time (shifted by the known delay) or straight lines instead of roads.
- `waitsUntil`: until when the driver waits at the stop for missing passengers; absent until the vehicle arrives.
- An ended ride has its status, no position and no stops. Poll every 10–15 s when the WebSocket (§3.12) is not connected; the app takes twice as long when its user has chosen "Use less data" (TDR §17).

Route alerts are managed through `/v1/me/saved-routes` (§2.1). When a matching ride is published, the passenger gets a message (§3.13).

### 2.4 Bookings and payments (passenger)

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/fare-quotes` | Quote for `{rideId, pickupPlaceId, dropoffPlaceId, seats, blockPickup?}`; reserves nothing (§3.5). 30 per minute |
| POST | `/v1/bookings` **(I)** | Create a booking from a quote and payment method |
| GET | `/v1/bookings?scope=upcoming\|past` | My bookings, `{items, nextCursor?}` (`limit` 20, max 100). Upcoming (default): active, also when the ride runs late, soonest first. Past: all others, newest first |
| GET | `/v1/bookings/{id}` | Booking (§3.5) with payment, boarding and cash state; somebody else's is `NOT_FOUND` |
| GET | `/v1/bookings/{id}/cancellation-preview` | `{previewToken, expiresAt, fee, refund, freeUntil?, countsAgainstPassenger}` if cancelled now (§3.5) |
| POST | `/v1/bookings/{id}/cancel` **(I)** | Cancel with `{previewToken, reason?}`, so the fee shown is the fee charged → Booking |
| POST | `/v1/bookings/{id}/payments` **(I)** | No body → 201 OnlinePayment: starts the payment of a `HELD` booking, or gives the one that is running (§3.6) |
| GET | `/v1/payments/{id}` | → OnlinePayment: what became of my payment (§3.9a) |
| POST | `/v1/bookings/{id}/rating` **(I)** | Rate the driver: `{stars, tags?, comment?}` → 201 Rating (below) |
| GET | `/v1/bookings/{id}/receipt` | Receipt (AM/EN) |
| POST | `/v1/bookings/{id}/share-links` | Make a link to follow this trip → 201 `{id, url, expiresAt}` with `no-store`. `url` is returned only here. The booking must be `CONFIRMED` or `BOARDED`, with fewer than 10 working links, else `INVALID_STATE`. No idempotency key: the stored answer would hold the link in clear; a repeat makes another link |
| GET | `/v1/bookings/{id}/share-links` | `{activeLinks}`: how many links work now, without those of a call for help |
| DELETE | `/v1/bookings/{id}/share-links` | Every link of the trip stops working at once → 204. Those of a call for help stay |
| PUT | `/v1/bookings/{id}/leave-reminder` | `{walkMinutes}` or `{walkMinutes: null}` to turn it off → Booking (§3.15) |
| POST | `/v1/recurring-seat-bookings/preview` | What repeating a ride would book and cost (§3.14). 30 per minute |
| POST | `/v1/recurring-seat-bookings` **(I)** | Repeat a seat on a driver's schedule → 201 RecurringSeatBooking (§3.14) |
| GET | `/v1/recurring-seat-bookings` | A plain array: active and paused, oldest first; ended ones are left out |
| GET/PATCH | `/v1/recurring-seat-bookings/{id}` | View; change days or end, pause, resume, end. `If-Match` with `version` |
| PUT/DELETE | `/v1/recurring-seat-bookings/{id}/skips/{date}` | Skip one day (`YYYY-MM-DD`), or take the skip back → RecurringSeatBooking |
| GET | `/v1/wallet` | → RideCredit: ride credit, how to earn it, the own invitation code (§3.17) |
| POST | `/v1/wallet/top-ups` **(I)** | *Flag-gated* (`D-05`) |
| POST | `/v1/referrals` | `{code}`: I was invited by somebody → RideCredit (§3.17). 10 per hour |

**Rating** = `{stars, tags, comment?, createdAt}`. `stars` 1–5; up to 4 `tags` of `ON_TIME`, `SAFE_DRIVING`, `CLEAN_CAR`, `FRIENDLY`, `LATE`, `UNSAFE_DRIVING`, `DIRTY_CAR`, `RUDE` (repeated ones count once); `comment` up to 500 characters.

- Once per booking and final: only a `COMPLETED` booking, until 7 days after the drop-off. Otherwise `INVALID_STATE`, and `detail` says whether the trip is not completed, already rated or too long ago. Somebody else's booking is `NOT_FOUND`.
- The booking shows it as `rating: {stars}`; `canRate` says whether to offer it (§3.5).
- Passengers see the driver's average and how many ratings it comes from, from 5 ratings on (§3.2). A rating counts there from the next day on (Addis Ababa): if the number went up right after a trip, the driver would know who rated, and could work out the stars. The driver is never shown who rated, or a comment.

### 2.5 Driver

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/driver/operator-types` | → `[{code, nameEn, nameAm, vehicleCategories, requiredDocuments:[{type, ownerType, expiryRequired, numberRequired}]}]`, enabled types only |
| POST | `/v1/driver/application` | `{operatorType}` → 201 DriverProfile. `409` when the account has already applied |
| GET | `/v1/driver/profile` | → DriverProfile; `404` before applying |
| GET | `/v1/driver-photos/{photoId}` | Any signed-in person → `image/jpeg`, 256 by 256 pixels, `Cache-Control: private, max-age=86400`. `404` once the photo is replaced or rejected, or the driver may not drive |
| PATCH | `/v1/driver/profile` | `{firstName?, lastName?, licenceGrade?}` → DriverProfile, only in `APPLICANT` and `CHANGES_REQUESTED` |
| POST | `/v1/driver/documents` | `{type, vehicleId?, contentType, sizeBytes, documentNumber?, issuedOn?, expiresOn?}` → 201 `{documentId, upload:{method:"PUT", url, headers, expiresAt}}` |
| POST | `/v1/driver/documents/{id}/submit` | Checks the uploaded file → Document. Repeating it is harmless |
| POST | `/v1/driver/application/submit` | → DriverProfile; `409` while `missing` is not empty |
| GET | `/v1/driver/vehicles` | Vehicles the caller may drive, oldest first: `[Vehicle]`. `Vehicle` = `{id, categoryCode, plateCode, plateRegion, plateNumber, make, model, colourEn, colourAm?, modelYear, relation: OWNER\|AUTHORISED_DRIVER, status: PENDING\|APPROVED\|REJECTED\|SUSPENDED\|RETIRED, approvedPassengerSeats?, reviewNote?, registeredByMe}`; `reviewNote` is the rejection reason or, while SUSPENDED, the suspension reason |
| POST | `/v1/driver/vehicles` | `{categoryCode, plateCode, plateRegion, plateNumber, make, model, colourEn, colourAm?, modelYear, relation}` → 201 Vehicle (PENDING). The plate is stored in one spelling: upper case, no spaces or punctuation, Latin digits (also from Ethiopic numerals), `አአ` → `AA`. `modelYear` from 1980 to next year; `categoryCode` must be active. A plate that is already registered is `VALIDATION_FAILED` on `plateNumber`, with the same message for every caller, claimed relation and vehicle status; nothing is stored. A second driver of that vehicle is added by staff (§2.9.4). `RATE_LIMITED`: 20 registrations and edits per driver per hour |
| PATCH | `/v1/driver/vehicles/{id}` | Any member of the POST body → Vehicle, while PENDING or REJECTED (REJECTED returns to PENDING); otherwise `INVALID_STATE`. Absent members stay; `colourAm: ""` clears it. Only the driver who registered the vehicle: another driver of it gets `NOT_OWNER`, anyone else `NOT_FOUND` |
| PATCH | `/v1/driver/preferences` | Notification preferences, default vehicle, pickup/detour limits |
| POST | `/v1/driver/locations` | `{rideId, points:[{lat, lng, recordedAt, headingDeg?, speedMps?, accuracyM?}]}`, 1–50 points in any order → 204. For the driver's own ride in `READY_TO_DEPART` or `IN_PROGRESS`, otherwise `NOT_FOUND` / `INVALID_STATE`: stop sending then. Repeating a batch is harmless. Points that cannot count (older than 24 h or than boarding, more than 2 minutes in the future) are ignored without an error. `RATE_LIMITED`: 60 per driver and minute |
| GET/PUT | `/v1/driver/availability` | `{online}` → the same. Offline, nobody new can ask to join the driver's rides on their way; published rides, bookings and requests already sent are not affected (technical design §8.3). Online unless changed. Setting it twice is harmless |
| POST | `/v1/driver/rides` **(I)** | **Publish a ride** on a registered route → 201 DriverRide (§3.10) |
| GET | `/v1/driver/block-pickup` | **Pickup from the block** as the driver can offer it: `{allowed, surcharge, maxDistanceMetres, minutesBefore, maxPerRide}` (§3.10) |
| GET | `/v1/driver/payment-ways` | How passengers can pay at present, for the form of a new trip: `{online, cash}`. `cash` is the platform's switch (rule `cash`, §2.9.14); the driver still decides for each trip (§3.10) |
| POST | `/v1/driver/recurring-schedules` **(I)** | Create a schedule, optionally with a linked but independent return → 201 `{schedule: Schedule, returnSchedule?: Schedule}` |
| GET | `/v1/driver/recurring-schedules` | → `[Schedule]`, oldest first |
| GET/PATCH | `/v1/driver/recurring-schedules/{id}` | → Schedule. PATCH: change, pause, resume or end |
| GET | `/v1/driver/rides?scope=upcoming\|past&cursor=&limit=` | → `{items:[DriverRide], nextCursor?}`. `upcoming` (default), soonest first: under way, or published and not past the planned arrival. `past`, newest first: everything else, cancelled future rides included |
| GET | `/v1/driver/demand` | Peak hours that lack seats and at which the driver is free, at most 3 (§3.16) |
| GET | `/v1/driver/rides/{id}` | → DriverRide |
| GET | `/v1/driver/rides/{id}/manifest` | Stops and passengers, with what is needed to check codes offline (§3.7) |
| POST | `/v1/driver/rides/{id}/ready` **(I)** | Opens boarding → DriverRide (`READY_TO_DEPART`). From 60 minutes before the departure, otherwise `INVALID_STATE`; repeating it returns the ride. Happens by itself 15 minutes before |
| POST | `/v1/driver/rides/{id}/start` **(I)** | `{deviceRecordedAt?}` → DriverRide (`IN_PROGRESS`): the vehicle leaves the first pickup stop. From 10 minutes before the departure, otherwise `INVALID_STATE`. `BOOKINGS_UNRESOLVED` with `bookingIds` while a passenger of the first stop is neither boarded, no-show nor cancelled; `DRIVER_NOT_ELIGIBLE` |
| POST | `/v1/driver/rides/{id}/operate-anyway` **(I)** | A `CONDITIONAL` ride operates whatever its minimum says → DriverRide. Before `conditionalDeadlineAt`, otherwise `INVALID_STATE`; repeating it is harmless |
| POST | `/v1/driver/rides/{id}/events` **(I per event)** | Batched stop, boarding, no-show, cash and drop-off events, online or offline replay (§3.7) |
| POST | `/v1/driver/rides/{id}/complete` **(I)** | → `COMPLETED`; settles the ride; returns the passengers, earnings and commission owed (§3.8) |
| GET | `/v1/driver/rides/{id}/requests` | Passengers who ask to join the ride on its way (§3.11) |
| POST | `/v1/driver/rides/{id}/cancel` **(I)** | `{reason}` (1–500 characters) → DriverRide. Only before the ride starts, otherwise `INVALID_STATE` |
| POST | `/v1/driver/bookings/{bookingId}/accept` **(I)** | Accept a request to join the ride on its way (§3.11) |
| POST | `/v1/driver/bookings/{bookingId}/reject` **(I)** | Decline it, with an optional reason |
| POST | `/v1/driver/earnings/estimate` | RideDraft → Estimate: planned times, fares, full-occupancy earnings (§3.10). Stores nothing |
| GET | `/v1/driver/wallet` | Commission owed, prepaid and earnings balance, cash eligibility, where to pay (§3.9) |
| GET | `/v1/driver/wallet/transactions?cursor=&limit=` | What changed the commission owed and the prepaid balance, newest first (§3.9) |
| GET | `/v1/driver/liabilities?status=OPEN\|CLOSED&cursor=&limit=` | Commission by ride: `OPEN` (default) oldest first, `CLOSED` newest first (§3.9) |
| GET | `/v1/driver/earnings?period=DAY\|WEEK\|MONTH&date=` | Fares, commission and trips of a period (§3.9) |
| POST | `/v1/driver/deposits` **(I)** | `{amountMinor}` → 201 OnlinePayment: starts a deposit to the prepaid balance (§3.9a) |
| POST | `/v1/driver/settlements` **(I)** | `{liabilityIds?}` → 201 OnlinePayment: starts a payment of the commission owed (§3.9a) |
| POST | `/v1/driver/prepaid-refund-requests` **(I)** | Request a refund of the unused prepaid balance |
| GET/PUT | `/v1/driver/payout-destination` | View or change (OTP step-up; 48 h cooling-off) |
| POST | `/v1/driver/payouts` **(I)** | On-request payout (≥ minimum) |
| GET | `/v1/driver/payouts` | Payout history |
| GET | `/v1/driver/rewards` | → DriverRewards: free journeys, goals with progress, what was received (§3.17) |
| POST | `/v1/driver/wallet/pay-from-earnings` **(I)** | Pays the commission owed from the earnings balance, as much as possible, the oldest first → Wallet. `INVALID_STATE` with nothing to pay or to pay with |

**Driver onboarding (M2)**

- **DriverProfile** = `{status, operatorType, photoId?, firstName?, lastName?, licenceGrade?, reviewNote?, suspensionReason?, submittedAt?, approvedAt?, canSubmit, missing, documents:[{type, ownerType, vehicleId?, required, document?: Document}], vehicles:[Vehicle], capabilities}`. `missing` holds codes: `firstName`, `lastName`, `licenceGrade`, `vehicle` or a document type. One vehicle with its documents is enough. `suspensionReason` is free text, or `DOCUMENT_EXPIRED: <types, comma-separated>`.
- **Document** = `{id, status: AWAITING_UPLOAD|PENDING|APPROVED|REJECTED|EXPIRED, expiresOn?, rejectionReason?, uploadedAt?}`. It never carries the document number.
- **Files:** `image/jpeg`, `image/png` or `application/pdf`, at most 10 MB. The upload URL is valid for 15 minutes and pins the content type and the exact length, so storage answers `403` to anything else. Submitting compares size and file signature with what was declared (`VALIDATION_FAILED` on `sizeBytes` or `contentType`). 60 uploads per driver and hour.
- **When:** uploads are open in `APPLICANT`, `CHANGES_REQUESTED`, `APPROVED` and `SUSPENDED` (renewals), otherwise `409`.
- **Numbers:** required for `NATIONAL_ID` and `DRIVING_LICENCE`. A number another driver uses is `VALIDATION_FAILED` on `documentNumber`, without saying whose it is.
- **Renewals:** a new upload does not end a still valid approved document. The checklist shows the new one, and the old one stays in force until the new one is approved.
- **Shared vehicles:** `Vehicle` carries `registeredByMe`. Only the driver who registered a vehicle uploads its `LIBRE`, `BOLO_INSPECTION`, `THIRD_PARTY_INSURANCE` and `VEHICLE_PHOTO`. A second driver uploads only their own `OWNER_AUTHORISATION`, and `documents` and `missing` list only that for the vehicle. The shared documents still count for the second driver's capability.
- `capabilities` (also in `GET /v1/me`) holds `CAN_PUBLISH_RIDES` while the driver may publish (technical design §8.6).

### 2.6 Safety and support

| Method | Path | Purpose |
|---|---|---|
| POST | `/v1/sos` | Call for help: `{rideId, location?: {lat, lng, accuracyM?}}` → 201 Sos. Tells the safety desk and the trusted contacts |
| GET | `/v1/sos?rideId=` | `{sos?}`: my call on this ride that the safety desk has not closed |
| PUT | `/v1/sos/{id}/location` | `{lat, lng, accuracyM?}` → Sos. Where the phone is now; 30 per minute. Changes nothing once closed |
| POST | `/v1/sos/{id}/safe` | "I am safe" → Sos. The contacts are told; the safety desk still checks and closes it |
| POST | `/v1/support-cases` **(I)** | Ask for help or report something: `{topic, role, bookingId?, rideId?, message}` → 201 SupportConversation |
| GET | `/v1/support-cases` | `[SupportCase]`: mine, the latest first, at most 50 |
| GET | `/v1/support-cases/{id}` | SupportConversation; somebody else's is `NOT_FOUND` |
| POST | `/v1/support-cases/{id}/messages` **(I)** | `{text}` → 201 SupportConversation |

**Sos** = `{id, rideId, raisedAt, seenAt?, safeAt?, closed, contacts: [{name, status}]}`. `seenAt`: somebody at the safety desk took it. `status` of the SMS: `PENDING` (on its way or tried again), `SENT` (accepted by the SMS provider, not yet read), `FAILED`.

- For the driver of the ride and for anybody who was ever booked on it; for others the ride is `NOT_FOUND`. Nothing else refuses a call: no rate limit, no ride that has ended, no missing position. Send it without `location` rather than wait for one.
- **No idempotency key.** Calling again on the same ride is the same call, so the app repeats it until it is answered (every 5 s). After "I am safe" a new call opens the same one again (`safeAt` is cleared) and tells everybody again.
- While a call is open the app sends the position every 10 s and reads from the answer whether it was seen or closed.
- "I am safe" is told to contacts whose first SMS was sent or tried. An SMS that was not tried yet is dropped instead.
- How it reaches people: technical design §15.1.

**SupportCase** = `{id, code, topic, status, trip?, createdAt, lastMessageAt, canReply}`. **SupportConversation** = `{supportCase: SupportCase, messages: [{id, mine, text, at}]}`, oldest message first.

- `topic`: `LOST_ITEM`, `PAYMENT`, `TRIP`, `ACCOUNT`, `OTHER` go to the support desk; `ACCIDENT`, `HARASSMENT`, `UNSAFE_DRIVING` go to the safety desk. A payment that the driver recorded wrongly is a `PAYMENT` case: there is no separate dispute, and no time limit.
- `role`: `PASSENGER` or `DRIVER`, in which the person asks. A passenger names a trip with `bookingId`, a driver with `rideId`; both are optional, the other one is `VALIDATION_FAILED`, and somebody else's trip is `NOT_FOUND`.
- `trip` = `{bookingId?, rideId, code?, fromEn, fromAm, toEn, toAm, departureAt}`; `bookingId` and `code` are absent for a driver.
- `status`: `OPEN` (the user waits for an answer), `ANSWERED`, `CLOSED`. Writing makes it `OPEN` again, also within 14 days after closing (`canReply`); later it is `INVALID_STATE`.
- `INVALID_STATE` with 5 cases that are not closed; `RATE_LIMITED` above 20 messages in 10 minutes. Text: 1–2,000 characters.
- The user never sees who answered, notes of the staff, or why a case was closed. The person who is reported is not told.
- An answer and a closing send a message (§3.13).

### 2.7 Public and web

| Method | Path | Purpose |
|---|---|---|
| GET | `/public/v1/trip-shares/{token}` | The shared trip as it is now → SharedTrip (below). `NOT_FOUND` alike for a link that never was, has expired or was stopped. 600 per minute and address |
| GET | `/public/v1/routes` | The routes that run now, by code → `[{code, nameEn, nameAm, direction: OUTBOUND\|RETURN\|OTHER, minutes, fareFrom?: Money, stops: [{nameEn, nameAm}]}]`. `fareFrom` is one seat for the whole way in the cheapest vehicle category, with taxes and fees; absent while no fare is in effect. No ids and no positions. Cacheable for 5 minutes, 120 per minute and address |

There is no endpoint for the way back from a payment: the website's page `/payment-return` only leads back to the app (`condoride://`), ignores what the address says and **never confirms a payment**. The app asks for the state of its payment (§3.6).

**SharedTrip** = `{state, name, driverSharing, endedAt?, details?, help?, serverTime}`, with `no-store` and `X-Robots-Tag: noindex`.

- `state`: `WAITING` (for the vehicle), `ON_BOARD`, `ARRIVED`, `ENDED` (cancelled, or did not travel). `name` is the first name of who shares, empty when the account has none; `driverSharing` when that is the driver.
- `details` = `{driverFirstName, vehicle: {make?, model?, colourEn?, colourAm?, plate}, routeNameEn, routeNameAm, from, to, position?}`; `from` and `to` are the person's own stops `{nameEn, nameAm, location, at, expectedAt?}`. The plate is complete: it is what somebody needs to find the vehicle. `position` `{lat, lng, headingDeg?, recordedAt}` only while the ride is under way and the person has not got off.
- Once the trip is over `details` is absent, so an old link says only how it ended.
- `help` = `{calledAt, safeAt?, location?, locationAt?}`: only on links that trusted contacts got by SMS with a call for help; `location` is that of the phone. These links keep `details` after the trip, until the safety desk closes the call. A link the passenger made never says that they called for help.
- The page asks again every 15 s. It does not use `/ws`.

### 2.8 Webhooks

| Method | Path | Notes |
|---|---|---|
| POST | `/webhooks/chapa` | Verify HMAC (`x-chapa-signature` / `chapa-signature`) over the raw body; store the event; verify by `tx_ref`; respond 200 |
| POST | `/webhooks/arifpay` | No signature: store the event, then always `verify` by session ID before acting; respond 200 |
| POST | `/webhooks/chapa/payouts` | `payout.*` events (if a separate URL is configured). Not built |

- The address is built (`/webhooks/{provider}`), the adapters are not: `NOT_FOUND` for a provider that is not configured.
- A webhook only makes the server ask the provider at once. What it says is never believed (payments document §5), so the answer `200` means "heard", not "paid".
- `UNAUTHENTICATED` when the signature is missing or wrong, `PAYLOAD_TOO_LARGE` above 64 KiB, `RATE_LIMITED` above 1,200 a minute from one address.
- Not in `openapi.json`: the apps never call it.

### 2.9 Admin (`/admin/v1`, summary)

**Staff sign-in.** Email and password, then a TOTP code (technical design §20.1). The four sign-in endpoints are public; the others need a staff token. Responses carry `Cache-Control: no-store`. Staff tokens (`aud=condo-ride-admin`) never work on `/v1`, and user tokens never work on `/admin/v1`.

| Method | Path | Request → response | Errors |
|---|---|---|---|
| POST | `/admin/v1/auth/login` | `{email, password}` → 200 `{mfaToken, mfaTokenExpiresAt, mfaEnrolled}`. `mfaToken` is an opaque 43-character string, valid for 5 minutes and only for the MFA endpoints below; it is not an access token. `mfaEnrolled: false` → continue with `mfa/enrol`; `true` → `mfa/verify` | `INVALID_CREDENTIALS` (401) for an unknown email and a wrong password alike; `ACCOUNT_DISABLED` (403), only after a correct password; `RATE_LIMITED` (10 per email and 30 per IP per 15 min); `VALIDATION_FAILED` |
| POST | `/admin/v1/auth/mfa/enrol` | `{mfaToken}` → 200 `{secret, otpauthUri}`. `secret` is base32 (32 characters); `otpauthUri` is `otpauth://totp/Condo%20Ride:<email>?secret=…&issuer=Condo%20Ride&algorithm=SHA1&digits=6&period=30`, for a QR code. Only for accounts without MFA; calling it again with the same `mfaToken` replaces the secret | `INVALID_STATE` (409) when MFA is already enrolled; `UNAUTHENTICATED` for an unknown, used, expired or exhausted `mfaToken`; `ACCOUNT_DISABLED` |
| POST | `/admin/v1/auth/mfa/enrol/confirm` | `{mfaToken, code}` → 200 `StaffSession`. Saves the encrypted secret and marks the account enrolled | `MFA_INVALID` (401) with `attemptsRemaining`; `INVALID_STATE` when `mfa/enrol` was not called with this token, or MFA is already enrolled; `UNAUTHENTICATED`; `ACCOUNT_DISABLED` |
| POST | `/admin/v1/auth/mfa/verify` | `{mfaToken, code}` → 200 `StaffSession` | `MFA_INVALID` (401) with `attemptsRemaining`; `MFA_REQUIRED` (401) when the account has not enrolled MFA yet (use `mfa/enrol`); `UNAUTHENTICATED`; `ACCOUNT_DISABLED` |
| GET | `/admin/v1/me` | → 200 `StaffProfile` | `UNAUTHENTICATED` |
| POST | `/admin/v1/me/password` | `{currentPassword, newPassword}` (12–256 characters) → 204. Keeps this session and ends the person's others | `VALIDATION_FAILED` on `currentPassword` (wrong) or `newPassword` (too short, or the same); `RATE_LIMITED` (5 per person per 15 min) |
| POST | `/admin/v1/auth/logout` | no body → 204. Revokes the session: the same token gets `401 UNAUTHENTICATED` afterwards | `UNAUTHENTICATED` |

- `code` is 6 digits. Each `mfaToken` allows 5 wrong codes: the fifth returns `MFA_INVALID` with `attemptsRemaining: 0`, and the token is then dead (`UNAUTHENTICATED`); sign in again. A correct code consumes the token. A code that was already accepted once is refused (`MFA_INVALID`), even inside its 30 seconds.
- `StaffSession` = `{accessToken, accessTokenExpiresAt, staff: StaffProfile}`. The access token lives as long as the session (8 hours); there is no refresh token. Every `/admin/v1` request checks the session, so logout, expiry or a disabled account end it at once (`401 UNAUTHENTICATED`).
- `StaffProfile` = `{id, email, fullName, mustChangePassword, roles: [{role, scopeType, scopeId}]}`. `mustChangePassword: true` means a temporary password is in use: until it is changed, every `/admin/v1` call except `me`, `me/password` and `auth/*` returns `403 FORBIDDEN` with a `detail` that says so; `role` is a staff role (`PLATFORM_ADMIN`, `OPERATIONS_MANAGER`, `VERIFICATION_OFFICER`, `FINANCE_OFFICER`, `FINANCE_APPROVER`, `SUPPORT_AGENT`, `SAFETY_OFFICER`, `ANALYST`), `scopeType` is `GLOBAL` or `COMMUNITY`, and `scopeId` is the community id (absent for `GLOBAL`).
- **Local development:** the `local` profile seeds `admin@condoride.local` / `condo-ride-local-admin` (PLATFORM_ADMIN) into an empty database, and `officer@condoride.local` / `condo-ride-local-officer` (VERIFICATION_OFFICER), `finance@condoride.local` / `condo-ride-local-finance` (FINANCE_OFFICER) and `approver@condoride.local` / `condo-ride-local-approver` (FINANCE_APPROVER); the first sign-in enrols MFA.

**Resources** (later milestones):

- **Operations:** `communities`, `places` (including the hub compliance check), `pickup-zones`, `routes` and versions/locations, reverse-route links, `directional-pricing-rules`, `feature-flags`, `notification-templates`. Rules such as cancellation and waiting times: §2.9.14.
- **Passengers:** `passengers` (restrict, unrestrict). Drivers: §2.9.2. Staff: §2.9.3. Vehicles: §2.9.4. Fares and commission: §2.9.5.
- **Rides:** reading: §2.9.6. `rides` (cancel, complete-on-behalf with evidence), `bookings` (including segment allocations and en-route participation tracking).
- **Finance:** cash commission and refunds: §2.9.8. Not built: `payments`, `payouts` (batches, approve), `ledger/journals` (read; manual journal via approval), `reconciliation` (runs, exceptions, resolve).
- **Finance checks (M4):** `GET /admin/v1/finance/checks` (FINANCE_OFFICER, FINANCE_APPROVER, PLATFORM_ADMIN) → `{ "lastRun"?: { "at", "ok", "findings": [{ "check", "count", "repaired" }] } }`; `POST /admin/v1/finance/checks/run` (FINANCE_OFFICER, FINANCE_APPROVER) runs them now, returns the same and is audited. Only failed checks are listed: `JOURNALS_BALANCE`, `BALANCES_MATCH_POSTINGS`, `LIABILITIES_MATCH_ALLOCATIONS`, `RECEIVABLES_MATCH_LIABILITIES`, `POSITIONS_MATCH_LIABILITIES`, `RIDES_SETTLED` (payments document §10). `repaired` is above zero for cash positions only.
- **Rewards:** §2.9.12.
- **Support and safety:** calls for help: §2.9.10. Requests and reports: §2.9.11.
- **Reporting and audit:** reports and files for the authorities: §2.9.13. Audit log: §2.9.15. Data protection: §2.9.16. Demand and supply in peak hours, unmet alerts: §2.9.9. Approvals: §2.9.7.

Every admin mutation writes to `admin.audit_logs`. Endpoints that need a second person change nothing: they create an approval request and return it with `202` (§2.9.7).

#### 2.9.1 Geography and routes (M1)

Roles: `PLATFORM_ADMIN` or `OPERATIONS_MANAGER` (others get `403 FORBIDDEN`). `FINANCE_OFFICER` and `FINANCE_APPROVER` may also read `GET /admin/v1/routes`, `/routes/{id}` and `/routes/{id}/versions`, and nothing else here; `ANALYST` may read `GET /admin/v1/routes/peak-hours` and `GET /admin/v1/communities`. Community-scoped assignments are not yet enforced. Each mutation runs in one transaction with one audit row (`GEO_COMMUNITY_CREATED|UPDATED`, `GEO_PLACE_CREATED|UPDATED|ALIASES_REPLACED|COMPLIANCE_CHECKED`, `GEO_PICKUP_ZONE_CREATED|UPDATED|PLACES_REPLACED`, `GEO_ROUTE_CREATED|UPDATED|VERSION_CREATED|REVERSE_LINKED|SERVICE_WINDOWS_REPLACED|PEAK_HOURS_REPLACED`) holding before/after views. POSTs that create return `201`. In PATCH bodies an absent or `null` member leaves the value unchanged. Rule failures are `VALIDATION_FAILED` with `errors[{field, message}]`; a taken route `code` or community `slug` is `409 INVALID_STATE` with `errors[{field}]`.

Shapes:

- **Community** `{id, slug, nameEn, nameAm, subcity, woreda, centroid:{lat,lng}, status: PLANNED|PILOT|ACTIVE|PAUSED, membershipMode: OPEN|INVITE_CODE|ADMIN_APPROVAL|RESIDENCY_EVIDENCE}`.
- **Place** `{id, type: HUB|LANDMARK|DESTINATION|STOP, communityId, nameEn, nameAm, instructionsEn, instructionsAm, subcity, woreda, location:{lat,lng}, pickupAllowed, dropoffAllowed, complianceCheckedAt, status: DRAFT|ACTIVE|SUSPENDED|RETIRED, aliases:[{alias, lang: en|am|am-Latn}]}`.
- **PickupZone** `{id, communityId, nameEn, nameAm, centroid, status, placeIds}`.
- **RouteSummary** `{id, code, nameEn, nameAm, originCommunityId, directionType: OUTBOUND|RETURN|OTHER, reverseRouteId, status: DRAFT|ACTIVE|PAUSED|RETIRED, stopCount, currentVersion: {id, version, distanceM, typicalDurationS, effectiveFrom, routingSource: OSRM|STRAIGHT_LINE} | null}`. The current version is the newest one already in effect; `STRAIGHT_LINE` means the routing fallback answered, so distances and times are approximate.
- **RouteDetail** = RouteSummary + `{geometry, locations:[{seq, placeId, place:{nameEn, nameAm, type, location}, offsetM, typicalOffsetS, pickupAllowed, dropoffAllowed}], serviceWindows:[{weekday, start:"HH:mm", end:"HH:mm"}]}` (geometry `null` and locations empty without a current version). Weekday is ISO (Monday = 1); times are Addis Ababa wall-clock.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/communities` | → `[Community]`, every status |
| POST | `/admin/v1/communities` | `{slug, nameEn, nameAm, subcity?, woreda?, centroid, status? (PLANNED), membershipMode? (OPEN)}` → Community |
| PATCH | `/admin/v1/communities/{id}` | any Community member except `id` → Community |
| GET | `/admin/v1/places?query=&type=&communityId=&status=&cursor=&limit=` | → `{items:[Place], nextCursor}`, by English name |
| GET | `/admin/v1/places/{id}` | → Place |
| POST | `/admin/v1/places` | `{type, communityId?, nameEn, nameAm, instructionsEn?, instructionsAm?, subcity?, woreda?, location, pickupAllowed, dropoffAllowed? (true), status? (ACTIVE), aliases?}` → Place. `pickupAllowed: true` is refused until the compliance check has passed |
| PATCH | `/admin/v1/places/{id}` | any Place member except `id`, `aliases`, `complianceCheckedAt` → Place. `communityId: ""` clears the community. `pickupAllowed: true` needs the compliance check; pickup or drop-off must stay allowed. `INVALID_STATE`, with the route codes in `detail`, when the change takes the place out of ACTIVE while the current version of an ACTIVE route stops there, or removes a permission that version uses |
| PUT | `/admin/v1/places/{id}/aliases` | `[{alias, lang}]` (replaces the set; a repeated alias is a validation error) → Place |
| POST | `/admin/v1/places/{id}/compliance-check` | `{note?}` (the note becomes the audit reason) → Place with `complianceCheckedAt` |
| GET | `/admin/v1/pickup-zones?communityId=&status=` | → `[PickupZone]` |
| POST | `/admin/v1/pickup-zones` | `{communityId?, nameEn, nameAm, centroid, status? (ACTIVE)}` → PickupZone |
| PATCH | `/admin/v1/pickup-zones/{id}` | any member except `id`, `placeIds` → PickupZone |
| PUT | `/admin/v1/pickup-zones/{id}/places` | `{placeIds:[]}` → PickupZone |
| GET | `/admin/v1/routes?communityId=&status=` | → `[RouteSummary]`, by code |
| POST | `/admin/v1/routes` | `{code (A-Z 0-9 -, 2–20), nameEn, nameAm, originCommunityId?, directionType}` → RouteSummary (DRAFT) |
| GET | `/admin/v1/routes/{id}` | → RouteDetail |
| PATCH | `/admin/v1/routes/{id}` | `{nameEn?, nameAm?, directionType?, status?}` → RouteSummary. DRAFT→ACTIVE needs a version; ACTIVE↔PAUSED; any→RETIRED (final). Other moves are `INVALID_STATE`, and so is activating a route whose current version uses a place that is not ACTIVE or no longer allows what the route needs (`detail` names the places) |
| POST | `/admin/v1/routes/{id}/versions` | `{locations:[{placeId, pickupAllowed, dropoffAllowed}], effectiveFrom? (now; not in the past)}` → RouteDetail. Rules: 2–50 locations, no repeated or unknown place, all places ACTIVE, each location allows pickup or drop-off, the first allows pickup and the last drop-off, and no location allows what its place does not (pickup only at compliance-checked pickup places). The line is routed through the places; `offsetM = ST_LineLocatePoint × distanceM` and never decreases; `typicalOffsetS` from routed leg durations (proportional on fallback). `INVALID_STATE` on a RETIRED route |
| GET | `/admin/v1/routes/{id}/versions` | → `[{id, version, distanceM, typicalDurationS, effectiveFrom, routingSource, approvedBy, createdAt, stopCount, current}]`, newest first |
| POST | `/admin/v1/routes/preview` | `{locations:[…]}` → `{geometry, distanceM, typicalDurationS, routingSource, locations:[{seq, placeId, offsetM, typicalOffsetS}]}`. Nothing is saved; only the structural rules apply (≥ 2 known places, none repeated) so a draft can be drawn while its permissions are being fixed |
| PUT | `/admin/v1/routes/{id}/reverse` | `{reverseRouteId: uuid \| null}` → RouteSummary. Sets the link on both routes and clears earlier links of either; never to itself or to a RETIRED route; `null` removes the link on both sides |
| PUT | `/admin/v1/routes/{id}/service-windows` | `[{weekday 1–7, start "HH:mm", end "HH:mm"}]` (replaces the set; `end` after `start`, no overlap on one day) → `[{weekday, start, end}]` |
| GET | `/admin/v1/routes/peak-hours` | → `[RoutePeakHours]`, every route that is not RETIRED, by code. **RoutePeakHours** = `{id, code, nameEn, nameAm, directionType, status, own, windows:[{weekday, start, end}]}`; with `own: false` the windows are the usual ones (`condoride.peak-hours.usual`: Monday–Friday 06:30–09:00 and 17:00–19:30) |
| PUT | `/admin/v1/routes/{id}/peak-hours` | `{windows: [{weekday, start, end}] \| null}` → RoutePeakHours. Replaces the set, under the rules of the service windows; `[]`: no peak hours; `null` or absent: the usual ones again. The apps follow within a minute |

#### 2.9.2 Driver verification (M2)

Decisions need `VERIFICATION_OFFICER`. Reading, suspending and reinstating need `VERIFICATION_OFFICER` or `OPERATIONS_MANAGER`. `PLATFORM_ADMIN` alone gets `403`. Community-scoped assignments are not yet enforced. Every decision writes one audit row without document numbers, and so does every read of a driver's detail or file. A move that the state machine does not allow is `409 INVALID_STATE` with a `detail` to show.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/drivers?status=&query=&cursor=&limit=` | → `{items:[{id, name, phoneMasked, operatorType, status, submittedAt?, documentsApproved, documentsRequired, vehicle?:{plate, categoryCode}}], nextCursor}`, oldest submission first. `query` is part of a name or a whole phone number |
| GET | `/admin/v1/drivers/counts` | → `{<status>: n}`, every status |
| GET | `/admin/v1/drivers/{id}` | → DriverDetail |
| POST | `/admin/v1/drivers/{id}/start-review` | `SUBMITTED` → `UNDER_REVIEW` |
| POST | `/admin/v1/drivers/{id}/request-changes` | `{note}`; `UNDER_REVIEW` → `CHANGES_REQUESTED` |
| POST | `/admin/v1/drivers/{id}/approve` | `UNDER_REVIEW` → `APPROVED`. `409` with `blockers` while something is missing |
| POST | `/admin/v1/drivers/{id}/reject` | `{reason}`; `UNDER_REVIEW` → `REJECTED` (final) |
| POST | `/admin/v1/drivers/{id}/suspend` | `{reason}`; `APPROVED` → `SUSPENDED` |
| POST | `/admin/v1/drivers/{id}/reinstate` | `SUSPENDED` → `APPROVED`, under the same conditions as an approval |
| GET | `/admin/v1/documents/{id}/view` | → `{url, contentType, expiresAt}`, a signed link for 5 minutes |
| POST | `/admin/v1/documents/{id}/approve` | `{expiresOn?}` (corrects the date) → Document. From `PENDING` |
| POST | `/admin/v1/documents/{id}/reject` | `{reason}` → Document. From `PENDING`, or from `APPROVED` to correct a mistake |
| POST | `/admin/v1/vehicles/{id}/approve` | `{passengerSeats}` (1 to the category maximum) → AdminVehicle. From `PENDING`; `409` with `blockers` while a required vehicle document is not approved and valid |
| POST | `/admin/v1/vehicles/{id}/reject` | `{reason}` → AdminVehicle. From `PENDING` |

- **DriverDetail** = `{id, name, phoneMasked, operatorType, status, licenceGrade?, reviewNote?, suspensionReason?, submittedAt?, approvedAt?, canApprove, blockers, documents:[{type, ownerType, vehicleId?, required, document?}], vehicles:[AdminVehicle], history:[{from?, to, reason?, actorType: STAFF|USER|SYSTEM, actorName?, at}]}`. `document` is a Document plus `{documentNumber?, contentType, reviewedAt?, reviewedByName?}`; this is the only place a number is returned. `blockers` are sentences in the request language.
- **Documents** can be decided while their uploader is `UNDER_REVIEW`, `APPROVED` or `SUSPENDED`.
- **Changed vehicles:** a vehicle document approved before the vehicle's details last changed shows as `PENDING` again, counts nowhere, and must be approved once more.

#### 2.9.3 Staff management (M2)

Role: a `PLATFORM_ADMIN` with GLOBAL scope, checked against the current assignments; others get `403 FORBIDDEN`. `StaffMember` = `{id, email, fullName, status: ACTIVE|DISABLED, mfaEnrolled, lastSignedInAt?, roles:[{role, scopeType, scopeId?}]}`.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/staff` | → `[StaffMember]`, by name |
| GET | `/admin/v1/staff/{id}` | → StaffMember |
| POST | `/admin/v1/staff` | `{email, fullName, roles}` → 201 `{staff: StaffMember, temporaryPassword}`. An email in use is `409 INVALID_STATE` with `errors[{field: "email"}]` |
| PUT | `/admin/v1/staff/{id}/roles` | `[{role, scopeType, scopeId?}]` (replaces the set) → StaffMember. `scopeId` only with COMMUNITY scope (not checked against the communities); `PLATFORM_ADMIN` is always GLOBAL; no repeated role |
| POST | `/admin/v1/staff/{id}/disable`, `/enable`, `/revoke-sessions`, `/reset-mfa` | no body → StaffMember. Disabling a disabled account, or enabling an active one, changes nothing |
| POST | `/admin/v1/staff/{id}/reset-password` | no body → `{temporaryPassword}` |

- A temporary password is random, returned once with `Cache-Control: no-store`, and must be changed at the next sign-in (`mustChangePassword`).
- A role change, disable, MFA reset or password reset ends the person's sessions and half-finished sign-ins at once.
- `409 INVALID_STATE`: on one's own account, everything except `revoke-sessions` (use `/admin/v1/me/password` for one's own password); any change that would leave no active `PLATFORM_ADMIN`.
- Audit actions: `STAFF_USER_CREATED|DISABLED|ENABLED`, `STAFF_ROLES_CHANGED`, `STAFF_SESSIONS_REVOKED`, `STAFF_MFA_RESET`, `STAFF_PASSWORD_RESET|CHANGED|CHANGE_FAILED`.

#### 2.9.4 Vehicles (M2)

Roles: `VERIFICATION_OFFICER` or `OPERATIONS_MANAGER`; adding and removing drivers needs `VERIFICATION_OFFICER`. `PLATFORM_ADMIN` alone does not pass; community scopes are not yet enforced. `AdminVehicle` = Vehicle (§2.5; `relation` is that of the driver who registered it) + `{drivers:[{driverId, relation, status: ACTIVE|REVOKED}], createdAt}`.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/vehicles?status=&query=&cursor=&limit=` | → `{items:[AdminVehicle], nextCursor}`, oldest first. `query` matches part of the plate (any spelling), make or model |
| GET | `/admin/v1/vehicles/{id}` | → AdminVehicle |
| POST | `/admin/v1/vehicles/{id}/suspend` | `{reason}` → AdminVehicle. Only from APPROVED |
| POST | `/admin/v1/vehicles/{id}/reinstate` | no body → AdminVehicle (APPROVED, with the seats approved before). Only from SUSPENDED |
| POST | `/admin/v1/vehicles/{id}/drivers` | `{driverId, reason}` → AdminVehicle. Lets another driver drive an APPROVED vehicle as AUTHORISED_DRIVER, once the officer has seen the owner's authorisation |
| POST | `/admin/v1/vehicles/{id}/drivers/{driverId}/revoke` | `{reason}` → AdminVehicle. Not for the driver who registered the vehicle (suspend it instead) |

A move from another status is `INVALID_STATE`. Audit actions: `VEHICLE_REGISTERED|UPDATED` (by the driver), `VEHICLE_APPROVED|REJECTED|SUSPENDED|REINSTATED|DRIVER_ADDED|DRIVER_REMOVED`.

#### 2.9.5 Pricing (M3)

Reading and previewing need `FINANCE_OFFICER`, `FINANCE_APPROVER` or `OPERATIONS_MANAGER`; creating, editing and submitting `FINANCE_OFFICER`; approving and returning `FINANCE_APPROVER`. `PLATFORM_ADMIN` alone gets `403`. Community-scoped assignments are not yet enforced.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/fare-tables?routeId=&categoryCode=&status=` | → `[FareTable]`, newest first |
| GET | `/admin/v1/fare-tables/{id}` | → FareTable |
| POST | `/admin/v1/fare-tables` | `{routeId, categoryCode, effectiveFrom?, roundingStepMinor? (100), changeNote?, entries:[{fromPlaceId, toPlaceId, farePerSeat}]}` → 201 FareTable (`DRAFT`) |
| GET | `/admin/v1/distance-rules?categoryCode=&status=` | → `[DistanceRule]`, newest first |
| POST | `/admin/v1/distance-rules` | `{categoryCode, base, perKm, perMinute, minFare, maxFare, roundingStepMinor? (100), effectiveFrom?, changeNote?}` → 201 DistanceRule |
| GET | `/admin/v1/commission-rules` | → `[CommissionRule]`, newest first |
| POST | `/admin/v1/commission-rules` | `{scopeType: GLOBAL\|CATEGORY\|ROUTE, scopeRef?, rateBps, fixed?, effectiveFrom?, changeNote?}` → 201 CommissionRule. `scopeRef` is the category code or the route id, absent for GLOBAL |
| PUT | `/admin/v1/{fare-tables\|distance-rules\|commission-rules}/{id}` | the POST body, replacing the content of a `DRAFT`. What it applies to cannot change (create a new draft) |
| POST | `…/{id}/submit` | no body; `DRAFT` → `PENDING_APPROVAL`. A fare table is checked against the route's current version again |
| POST | `…/{id}/approve` | no body; `PENDING_APPROVAL` → `ACTIVE` |
| POST | `…/{id}/return` | `{reason}`; `PENDING_APPROVAL` → `DRAFT`, with `returnReason` until it is submitted again |
| POST | `/admin/v1/fares/preview` | `{routeId, categoryCode, at? (now), draftFareTableId?, draftDistanceRuleId?}` → FarePreview. Stores nothing |

- **FareTable** = `{id, routeId, routeCode, categoryCode, roundingStepMinor, entries:[{fromPlaceId, fromNameEn, toPlaceId, toNameEn, farePerSeat}]}` + version fields. **DistanceRule** and **CommissionRule** = their POST body + version fields (`fixed` is absent when zero).
- **Version fields** = `{id, version, status: DRAFT|PENDING_APPROVAL|ACTIVE|RETIRED, effectiveFrom, effectiveTo?, changeNote?, returnReason?, createdById?, createdByName?, submittedById?, submittedByName?, approvedByName?, createdAt}`. Versions count per route and category, per category, or per commission scope.
- **FarePreview** = `{routeVersionId, fullRoute: Price, sections:[{fromPlaceId, fromNameEn, toPlaceId, toNameEn, distanceM, source: FARE_TABLE|DISTANCE_RULE, price: Price}]}` for every bookable pair of the route's current version, one seat. Price = `{farePerSeat, commission, driverNet, lines:[{code, amount}]}`; the lines (`FIXED_FARE`, `BASE`, `DISTANCE`, `TIME`, `MINIMUM_FARE`, `MAXIMUM_FARE`, `DIRECTIONAL`, `ROUNDING`) add up to `farePerSeat`. Draft ids may be `DRAFT` or `PENDING_APPROVAL` and must fit the route and category. `FARE_NOT_AVAILABLE` when a pair has no price or no commission rule applies.
- **Two people:** whoever created, edited or submitted a version gets `403 FORBIDDEN` when approving or returning it, whatever roles they hold.
- **When it applies:** `effectiveFrom` absent, or already past at approval, means from the moment of approval; at most 366 days ahead. Approval ends the version in effect at that instant. If another approved version is already scheduled later, the new one runs until then (`effectiveTo`); to replace the scheduled one, use the same `effectiveFrom`. An `ACTIVE` version may still lie in the future, and a replaced one stays `ACTIVE` until its `effectiveTo`.
- **Fare table entries** are forward pairs of the route's current version, with pickup allowed at `from` and drop-off at `to`, without repeats. Pairs left out are priced by the distance rule; an empty table hands the whole route back to it.
- **Amounts** are whole santim in ETB, at most 10,000,000 (a decimal such as `120.75` is `MALFORMED_REQUEST`). Entry fares and `minFare`/`maxFare` are above zero and multiples of the rounding step.
- A move from another status is `409 INVALID_STATE`. Audit actions: `PRICING_{FARE_TABLE|DISTANCE_RULE|COMMISSION_RULE}_{CREATED|UPDATED|SUBMITTED|RETURNED|APPROVED}`, and `…_REPLACED` on the version that an approval ends.

#### 2.9.6 Rides (M3c)

Roles: `PLATFORM_ADMIN` or `OPERATIONS_MANAGER`. Read only. Nothing about passengers but how many seats they take.

| Method | Path | Response |
|---|---|---|
| GET | `/admin/v1/rides?status=&routeId=&from=&to=&cursor=&limit=` | → `{items:[AdminRide], nextCursor?}`, latest departure first. `from` (included) and `to` (excluded) are departure times |
| GET | `/admin/v1/rides/live` | → `{items:[AdminLiveRide], serverTime}`: every ride in `READY_TO_DEPART` or `IN_PROGRESS` |

- The console shows them as *Trips* (filters and pages) and *Live map* (list and map, asked again every 15 s while the tab is visible).
- **AdminRide** = `{id, status, route:{id, code, nameEn, nameAm, directionType}, driver:{id, firstName}, vehicle:{id, categoryCode, make, model, plate}, departureAt, arrivalAt, startedAt?, completedAt?, seatsTotal, seatsBooked, departureCommitment, enRouteBookingEnabled}`.
- **AdminLiveRide** = `{ride: AdminRide, position?, nextStop?, delayMinutes, attention?}` with `position` and `nextStop` as in RideLive (§2.3). `delayMinutes` is measured at the next stop, 0 when on time or early.
- **attention**, the most urgent one: `OVERDUE` (3 hours after the planned arrival), `LATE_START` (not started 10 minutes after the departure), `STALE_POSITION` (under way, no position for 5 minutes).

#### 2.9.7 Approvals (M4)

Changes that need two people. A finance officer asks (§2.9.8, §2.9.12), somebody else decides, and approving carries the change out in the same transaction.

| Method | Path | Role | Body → response |
|---|---|---|---|
| GET | `/admin/v1/approvals?status=&type=&targetId=&cursor=&limit=` | `FINANCE_OFFICER`, `FINANCE_APPROVER` | → `{items:[Approval], nextCursor?}`, newest first. `status`: one of the five below, or `DECIDED` for all that are not `PENDING`, latest decision first |
| GET | `/admin/v1/approvals/{id}` | the same | → Approval |
| POST | `/admin/v1/approvals/{id}/approve` **(I)** | `FINANCE_APPROVER` | `{version}` → Approval (`EXECUTED`) |
| POST | `/admin/v1/approvals/{id}/reject` **(I)** | `FINANCE_APPROVER` | `{version, reason}` (5–500 characters) → Approval (`REJECTED`) |
| POST | `/admin/v1/approvals/{id}/withdraw` **(I)** | the requester | `{version}` → Approval (`WITHDRAWN`) |

- **Approval** = `{id, type, status: PENDING|EXECUTED|REJECTED|WITHDRAWN|EXPIRED, target:{type: DRIVER|LIABILITY|GENERAL|REWARD_PROGRAMME|REWARD_GIVEN|REFUND, id, label}, details, reason, requestedBy:{id, name}, requestedAt, expiresAt, decidedBy?:{id, name}, decidedAt?, decisionReason?, version, mine}`. `label` is the driver's name, also for a liability; the general limits have the target id `GENERAL`. For a programme it is its English name, for a given reward and a refund the person (the masked phone number when there is no name). `mine`: the caller asked for it.
- **details**, as things were when the request was made; which members are there depends on `type`:

| `type` | `details` |
|---|---|
| `MANUAL_SETTLEMENT` | `amount, method, reference, paidOn, evidenceUrlAvailable, outstanding` (owed by the driver) |
| `LIABILITY_REVERSAL`, `LIABILITY_WRITE_OFF` | `rideId, routeCode, amount, outstanding` (of the liability) |
| `CASH_OVERRIDE` | `until?` (absent: end the override), `currentMaxRides, currentMaxAmount, outstanding` |
| `CASH_LIMITS` | `maxRides?, maxAmount?` (absent: back to the general limits), `currentMaxRides, currentMaxAmount, outstanding?` (not for the general limits) |
| `REWARD_START` | `programmeId, programmeKind, amount` (the budget) |
| `REWARD_BUDGET` | `programmeId, programmeKind, amount` (the new budget), `previousAmount` |
| `REWARD_REVERSAL` | `programmeId, programmeKind, amount?, journeys?` (what is left of free journeys) |
| `REFUND_SENT` | `amount, method, reference, paidOn, evidenceUrlAvailable, bookingCode` (`paidOn`: the day it was sent) |

- **Two people:** the requester gets `403 OWN_REQUEST` when approving or rejecting, whatever roles they hold. Withdrawing somebody else's request is `403 NOT_OWNER`.
- **One decision:** of two people deciding at once, one wins and the other gets `409 INVALID_STATE`. So does any decision on a closed or overdue request. A wrong `version` on an open one is `412 PRECONDITION_FAILED`.
- **When the change is no longer possible** (for example the liability was closed meanwhile), approving fails with the reason of the change itself, mostly `INVALID_STATE`; nothing changes and the request stays `PENDING`, to be rejected or withdrawn.
- One open request per type and target; another one is `409 INVALID_STATE`. Requests expire after 14 days (`condoride.approvals.open-for`).
- Audit actions: `APPROVAL_{REQUESTED|APPROVED|REJECTED|WITHDRAWN|EXPIRED|EVIDENCE_VIEWED}`. They name type and target, never the bank reference.

#### 2.9.8 Finance (M4)

Reading the summary and drivers' positions needs `FINANCE_OFFICER`, `FINANCE_APPROVER` or `OPERATIONS_MANAGER`; everything else a finance role; asking for a change `FINANCE_OFFICER`. `PLATFORM_ADMIN` alone gets `403`. Phone numbers are masked, except in `/refunds/{id}/contact`.

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/finance/summary` | → `{outstanding, driversOwing, driversRestricted, driversNearLimit, pendingApprovals, refundsToSend, commissionThisMonth, settledThisMonth}` |
| GET | `/admin/v1/cash-positions?status=OWING\|NEAR_LIMIT\|RESTRICTED\|OWN_LIMITS\|ALL&query=&cursor=&limit=` | → `{items:[CashPosition], nextCursor?}`, most owed first. `query`: part of the name, or at least the last 4 digits of the phone number |
| GET | `/admin/v1/cash-positions/{driverId}` | → CashPosition + `{pending?:[Approval], history:[{at, eligible, reason, unsettledRides, outstanding, by?}]}` (the last 20 changes). `pending` includes requests about the driver's liabilities |
| GET | `/admin/v1/cash-positions/{driverId}/liabilities?status=OPEN\|CLOSED&cursor=&limit=` | → `{items:[{id, rideId, route:{code, nameEn, nameAm}, plate, completedAt, cashFares, amount, outstanding, status}], nextCursor?}`. `OPEN` oldest first (the order in which they are paid), otherwise newest first |
| GET | `/admin/v1/cash-positions/{driverId}/transactions?cursor=&limit=` | → the driver's statement (§3.9) with `approvalId?` and `reference?` |
| POST | `/admin/v1/finance/evidence` **(I)** | `{contentType: image/jpeg\|image/png\|application/pdf, sizeBytes}` (at most 10 MB) → 201 `{evidenceId, upload:{url, headers, expiresAt}}`; PUT the file to `url` with these headers |
| GET | `/admin/v1/approvals/{id}/evidence` | → `{url, contentType, expiresAt}`, valid for 5 minutes. Audited |
| POST | `/admin/v1/cash-positions/{driverId}/settlements` **(I)** | `{amount, method: BANK_TRANSFER\|TELEBIRR, reference, paidOn, evidenceId, reason?}` → 202 Approval |
| POST | `/admin/v1/cash-positions/{driverId}/override` **(I)** | `{until, reason}`, an instant at most 30 days ahead, or `{end: true, reason}` to end the active override → 202 Approval |
| POST | `/admin/v1/cash-positions/{driverId}/limits` **(I)** | `{maxRides, maxAmount, reason}` or `{useGeneral: true, reason}` → 202 Approval |
| GET | `/admin/v1/cash-limits` | → `{maxRides, maxAmount, since?, pending?: Approval, driversWithOwnLimits, warningAtPercent}`; `since` is absent while the configured limits apply |
| POST | `/admin/v1/cash-limits` **(I)** | `{maxRides, maxAmount, reason}` → 202 Approval |
| POST | `/admin/v1/liabilities/{id}/reversal` **(I)** | `{reason}` → 202 Approval. The ride should not have cost commission; what was paid for it becomes prepaid balance |
| POST | `/admin/v1/liabilities/{id}/write-off` **(I)** | `{reason}` → 202 Approval. Gives up what is still unpaid |
| GET | `/admin/v1/refunds?status=TO_SEND\|SENT&query=&cursor=&limit=` | → `{items:[Refund], nextCursor?}`. `TO_SEND` (default, also those that wait for an approval): who waits longest first; `SENT`: the latest first. `query`: a booking code, or at least the last 4 digits of the phone number |
| GET | `/admin/v1/refunds/summary` | → `{toSend, amountToSend, waitingSince?, sentThisMonth, amountSentThisMonth, approvalAbove}` |
| GET | `/admin/v1/refunds/{id}` | → Refund |
| GET | `/admin/v1/refunds/{id}/contact` | `FINANCE_OFFICER` → `{phone}`, the whole number, never cached. Audited (`REFUND_CONTACT_VIEWED`) |
| GET | `/admin/v1/refunds/{id}/evidence` | → `{url, contentType, expiresAt}`, valid for 5 minutes; `404` before it was sent. Audited (`REFUND_EVIDENCE_VIEWED`) |
| POST | `/admin/v1/refunds/{id}/sent` **(I)** | `FINANCE_OFFICER`: `{method: BANK_TRANSFER\|TELEBIRR, reference, sentOn, evidenceId}` → 200 Refund, `SENT` or `WAITS_FOR_APPROVAL` |

- **CashPosition** = `{driver:{id, name, phoneMasked}, unsettledRides, maxRides, outstanding, maxOutstanding, prepaid, state, overrideUntil?, oldestOwedSince?, ownLimits}`. **state:** `OVERRIDE` (cash is allowed until `overrideUntil`, whatever is owed), `RESTRICTED` (a limit is reached), `NEAR_LIMIT` (80% of either limit, `condoride.settlement.warning-at-percent`) or `OK`. Drivers who never had a cash ride are not listed; their detail shows zeros.
- **Operations managers** get no `pending`, and neither `approvalId` nor `reference` in transactions.
- **This month** starts on the first in Addis Ababa. `commissionThisMonth` is the commission of the rides completed since then, without what was reversed; `settledThisMonth` is commission paid since then, by transfer or from prepaid balances.
- **Transfers:** ETB 1 to ETB 100,000, paid today or at most 60 days ago. What is more than the driver owes becomes prepaid balance. The reference is stored in capitals without spaces and must then have 3–64 letters, digits or `/ . _ # -`. A reference that is open or was approved with the same method is `409 REFERENCE_ALREADY_USED`; after a rejection, withdrawal or expiry it is free again.
- **Evidence** belongs to the officer who uploaded it and to one request. Sending the request checks size and content: `400 VALIDATION_FAILED` on `evidenceId`, `409 INVALID_STATE` when the file has not arrived or was used before (also by a request that was turned down: upload it again). At most 60 uploads per person and hour.
- **Limits:** 1 to 100 rides and ETB 100 to ETB 100,000. `reason` has 5–500 characters; for a transfer it is optional.
- **Refund** = `{id, state: TO_SEND|WAITS_FOR_APPROVAL|SENT, passenger:{id, name, phoneMasked}, amount, reason: PAID_TOO_LATE|PAID_TWICE|PASSENGER_CANCELLED|RIDE_CANCELLED|LATE_FEE_RETURNED, owedSince, booking:{id, code, routeCode, pickupAt}, payment:{amount, at, provider, reference, providerReference?}, needsApproval, approvalId?, sent?:{method, reference, sentOn, recordedBy:{id, name}, recordedAt}}`. `payment.reference` is our number, which the provider shows too. `name` is empty when the person gave none or deleted the account.
- **Sending a refund** moves no money: staff send it at the bank or the provider first and record it here. Up to `approvalAbove` (`condoride.finance.refund-alone-up-to-minor`, ETB 1,000) one officer does it alone; above it, this creates an approval request (`REFUND_SENT`) and the refund is sent once somebody else approved. `sentOn` is from the day it was owed to today. Reference and evidence follow the rules above; a reference counts once among refunds. One that was sent already is `409 INVALID_STATE`. Then the passenger gets `MONEY_SENT` and the booking says `refund.sent: true`.

#### 2.9.9 Demand in peak hours (M5c)

Read by `PLATFORM_ADMIN`, `OPERATIONS_MANAGER` and `ANALYST`. Only numbers: no answer says who is waiting. How it is counted: technical design §9.7.

| Method | Path | Response |
|---|---|---|
| GET | `/admin/v1/demand/peak?date=` | → `{date, peopleWaiting, seatsOffered, seatsFree, trips, shortWindows, items:[{route:{id, code, nameEn, nameAm, directionType}, start, end, peopleWaiting, seatsWanted, trips, seatsOffered, seatsFree, seatsShort}]}`: every peak window of every ACTIVE route on that day in Addis Ababa (default today), most seats short first |
| GET | `/admin/v1/demand/unmet` | → `{alerts:[{origin, destination, people, seats, daysOfWeek, windowStart, windowEnd, routes:[…]}], searches:[{origin, destination, people, lastSearchedAt}]}`; `origin` and `destination` are `{placeId, nameEn, nameAm}` |

- `date`: 30 days back to 14 days ahead, otherwise `VALIDATION_FAILED`.
- `peopleWaiting` at the top counts each person once; the other totals are sums over `items`. Somebody who fits several routes or windows is in each of them.
- `seatsFree` counts the fullest section of each trip, so a seat that is free only on a part of the way does not count. `seatsShort` = `seatsWanted − seatsFree`, at least 0; `shortWindows` is how many items are short.
- `alerts`: enabled route alerts that no ride of the next 7 days suits, by way, most people first. `daysOfWeek` and the window span all of them. `routes`: ACTIVE routes that go this way; empty when there is none yet. Looked at are the 100 ways with the most people.
- `searches`: ways searched in the last 30 days that no ACTIVE route joined then or joins now, at most 100.

#### 2.9.10 Safety desk (M7a)

`PLATFORM_ADMIN`, `OPERATIONS_MANAGER` and `SAFETY_OFFICER`. An incident is a call for help (`kind: SOS`). Reports of accidents, harassment and unsafe driving are support cases (§2.9.11).

| Method | Path | Response |
|---|---|---|
| GET | `/admin/v1/incidents/summary` | `{open, inProgress, oldestOpenAt?}`. The console asks every 10 s on every page and shows a red bar while `open` is above 0 |
| GET | `/admin/v1/incidents?closed=&cursor=&limit=` | Cursor page of IncidentItem, newest first: open and handled ones (default), or closed ones |
| GET | `/admin/v1/incidents/{id}` | Incident |
| GET | `/admin/v1/incidents/{id}/contacts` | `{reporter, driver, trustedContacts}`, each `{name, phone}` with the full number, or without one when that account was deleted; `no-store`. Every reading is audited (`INCIDENT_CONTACTS_VIEWED`) |
| GET | `/admin/v1/incidents/{id}/chat` | `[ReportedChat]`: what the reporter and the driver wrote to each other on this trip; with all passengers when the driver called for help. Empty when nothing was written or it is gone. `no-store`. Every reading is audited (`INCIDENT_CHAT_VIEWED`) |
| POST | `/admin/v1/incidents/{id}/take` | "I take care of it" → Incident; also instead of a colleague. `INVALID_STATE` when closed |
| POST | `/admin/v1/incidents/{id}/notes` | `{note}` (1–1,000 characters) → Incident; also after closing |
| POST | `/admin/v1/incidents/{id}/close` | `{outcome: HELPED\|AUTHORITIES\|FALSE_ALARM\|OTHER, note}` → Incident. `INVALID_STATE` unless somebody has taken it. Ends the links of the trusted contacts |

- **IncidentItem** = `{id, kind, status: OPEN|IN_PROGRESS|CLOSED, reporterRole: PASSENGER|DRIVER, reporterName, ride, raisedAt, safeAt?, handledBy?, takenAt?, outcome?, closedAt?}`; `ride` as in §2.9.6.
- **Incident** = `{incident: IncidentItem, reporterPhoneMasked, phoneLocation?: {point, accuracyM?, at}, vehicle?, trip?, texts: [{type: CONTACT_SOS|CONTACT_SAFE|DESK_SOS, contactName?, status, sentAt?}], entries: [{id, type: RAISED|CALLED_AGAIN|SAFE|TAKEN|NOTE|CLOSED, byStaff, by, note?, at}], serverTime}`. `vehicle` is the last position of the ride; `trip` is the reporter's booking, absent for a driver.
- **ReportedChat** = `{bookingId, code, passengerName, driverName, messages: [{id, by: PASSENGER|DRIVER, text, at}]}`, oldest message first. There is no other way for staff to a chat (technical design §15.3).
- Audited: `INCIDENT_TAKEN`, `INCIDENT_NOTE_ADDED` (without the text, which stays with the incident), `INCIDENT_CLOSED`.

#### 2.9.11 Support desk (M7b)

Two desks: `SUPPORT_AGENT` sees the topics of the support desk, `SAFETY_OFFICER` those of the safety desk, `PLATFORM_ADMIN` and `OPERATIONS_MANAGER` both. A case of a desk one does not work at is `NOT_FOUND`, and is not counted or listed.

| Method | Path | Response |
|---|---|---|
| GET | `/admin/v1/support-cases/summary` | `{waiting, waitingForSafety, oldestWaitingSince?}`. The console asks every 20 s |
| GET | `/admin/v1/support-cases?status=&desk=&mine=&q=&cursor=&limit=` | Cursor page of AdminSupportCase. `status` is `OPEN` unless given: who waits longest comes first; `ANSWERED` and `CLOSED`: the latest first. `mine`: assigned to me. `q`: the code, with or without `SC-`, or the last digits of a phone number; the other filters then do not count |
| GET | `/admin/v1/support-cases/{id}` | AdminSupportCaseDetail |
| GET | `/admin/v1/support-cases/{id}/contacts` | `{reporter, driver?}`, each `{name, phone}` with the full number, or without one when that account was deleted; `no-store`. `driver`: when a passenger asks about a trip. Every reading is audited (`SUPPORT_CASE_CONTACTS_VIEWED`) |
| GET | `/admin/v1/support-cases/{id}/chat` | `[ReportedChat]` (§2.9.10), only for a case of the safety desk about a trip; any other is `NOT_FOUND`. `no-store`. Every reading is audited (`SUPPORT_CASE_CHAT_VIEWED`) |
| POST | `/admin/v1/support-cases/{id}/take` | "I take care of it", also instead of a colleague → Detail |
| POST | `/admin/v1/support-cases/{id}/messages` | `{text}` → Detail. The user is told. Whoever answers a case that nobody has takes it |
| POST | `/admin/v1/support-cases/{id}/notes` | `{text}` → Detail. For colleagues only; also after closing |
| PUT | `/admin/v1/support-cases/{id}/topic` | `{topic}` → 204, because the case may have left my desk. A change of desk also takes it from whoever had it |
| POST | `/admin/v1/support-cases/{id}/close` | `{outcome: SOLVED\|NOT_SOLVED\|DUPLICATE, note}` → Detail. The user is told that it is closed, not why |

- **AdminSupportCase** = `{id, code, topic, desk: SUPPORT|SAFETY, status, reporterRole, reporterName, createdAt, lastMessageAt, waitingSince?, assignedTo?, outcome?, closedAt?}`. `waitingSince` is the first message that has no answer yet: writing again does not lose the place in the queue.
- **AdminSupportCaseDetail** = `{supportCase, mine, reporterPhoneMasked, ride?, trip?, entries: [{id, type: MESSAGE|NOTE|TAKEN|MOVED|CLOSED, byStaff, by, text?, at}]}`; `ride` as in §2.9.6, `trip` as in §2.9.10. `text` of `MOVED` is the new topic.
- Everything but a note is `INVALID_STATE` once closed. Only the user can open a case again.
- Audited: `SUPPORT_CASE_TAKEN`, `_ANSWERED`, `_NOTE_ADDED` (both without the text), `_MOVED`, `_CLOSED`.

#### 2.9.12 Rewards (M7c)

Read: `FINANCE_OFFICER`, `FINANCE_APPROVER`, `OPERATIONS_MANAGER`. Write and change: `FINANCE_OFFICER`, `OPERATIONS_MANAGER`. Everything that costs money or takes something away needs a `FINANCE_OFFICER` to ask and a `FINANCE_APPROVER` to agree (§2.9.7).

| Method | Path | Body → response |
|---|---|---|
| GET | `/admin/v1/rewards/summary?month=YYYY-MM` | `{month, commission, driverRewards, passengerCredit, left}` |
| GET | `/admin/v1/rewards/programmes?audience=DRIVERS\|PASSENGERS` | A plain array of RewardProgramme |
| GET | `/admin/v1/rewards/programmes/{id}` | `{programme, createdBy, approvedBy?, activatedAt?, endedAt?, waitingForBudget, openRequests}` |
| GET | `/admin/v1/rewards/programmes/{id}/given?cursor=&limit=` | `{items: [GivenReward], nextCursor?}`: who received what, newest first |
| POST | `/admin/v1/rewards/programmes` **(I)** | RewardProgrammeInput → 201 detail: a draft |
| PUT / DELETE | `/admin/v1/rewards/programmes/{id}` (`?version=` for PUT) | Drafts only, and not while somebody has asked to start it |
| POST | `/admin/v1/rewards/programmes/{id}/start-requests` **(I)** | `{version, reason}` → 202 Approval |
| POST | `/admin/v1/rewards/programmes/{id}/budget-requests` **(I)** | `{budget, reason}` → 202 Approval. Only upwards |
| POST | `/admin/v1/rewards/programmes/{id}/{pause\|resume\|end}` | `{reason}` → detail, at once. `resume` needs a budget for one more reward. What was given stays |
| POST | `/admin/v1/rewards/given/{id}/take-back-requests` **(I)** | `{reason}` → 202 Approval |

- **RewardProgrammeInput** = `{kind, nameEn, nameAm, startsOn, endsOn?, budget, peakOnly, …}`. A member that does not belong to the kind is `VALIDATION_FAILED`:

| `kind` | Members |
|---|---|
| `CASH_REWARD` (drivers) | `metric: COMPLETED_RIDES\|OCCUPIED_SEATS\|ON_TIME_RIDES, threshold, period: WEEKLY\|MONTHLY\|WHOLE, minRiders, stackable, routeIds, vehicleCategories, amount` |
| `COMMISSION_FREE_JOURNEY` (drivers) | the same with `freeJourneys, maxAmount` (per journey)`, validDays` instead of `amount` |
| `CASHBACK` (passengers) | `amount`, or `percent` with `maxAmount`; `routeIds, validDays?, perPersonCap?` |
| `REFERRAL` (passengers) | `threshold` (paid rides of the friend)`, amount` (who invited)`, friendAmount, validDays?, perPersonCap?` |

- Limits: budget at most ETB 5,000,000 and at least one reward; one amount ETB 1 to 20,000; `threshold` up to 1,000 (`REFERRAL` 50), `minRiders` 60, `freeJourneys` 100, `validDays` 730. Empty `routeIds` or `vehicleCategories`: all. A reason has 5 to 500 characters.
- **RewardProgramme** has the terms, `status: DRAFT|ACTIVE|PAUSED|ENDED`, `outOfBudget` (paused by itself), `waitingForApproval`, `budgetUsed` (free journeys count with the most they can cost until they are used), `onTheWay` and `rewarded` (people).
- **GivenReward** = `{id, personId, person, phoneMasked, periodStart?, source?, amount?, freeJourneys?, journeysLeft?, status: PAID|ACTIVE|USED|EXPIRED|TAKEN_BACK, at, expiresAt?, takeBackRequested}`.
- **Taking back:** money only while the driver still has it on the earnings balance, otherwise approving fails with `INVALID_STATE`; of free journeys and credit, what is left.
- **Summary:** `commission` of the rides completed in the month, including what free journeys took off; `driverRewards` is money plus that; `left` may be below zero.
- Audited: `REWARD_PROGRAMME_{CREATED|CHANGED|DISCARDED|STARTED|PAUSED|RESUMED|ENDED|OUT_OF_BUDGET}`, `REWARD_BUDGET_RAISED`, `REWARD_TAKEN_BACK`.

#### 2.9.13 Reports and exports (M7d)

Reports hold numbers only, never who travelled. A trip belongs to the day and hour of its **planned departure** in Addis Ababa.

| Method | Path | Roles | Response |
|---|---|---|---|
| GET | `/admin/v1/reports/overview` | Reports¹ | `{at, date, comparedWith, now: Moment, before: Moment}`: today, and the same weekday last week at the same time of day |
| GET | `/admin/v1/reports/hours?date=` | Reports¹ | `{date, hours: [{hour, trips, seatsTaken, seatsFree, peak}]}`; at least 05–21 h. From 30 days ago to 14 days ahead; today when absent |
| GET | `/admin/v1/reports/routes?from=&to=&communityId=&vehicleCategory=&time=ALL\|PEAK\|OFF_PEAK` | Reports¹ | RouteReport. At most 92 days, none in the future; this month when absent |
| POST | `/admin/v1/reports/exports` | By kind² | `{kind, from, to, recipient ≤120, reason ≤300}` → `200 text/csv` as an attachment `condo-ride-<kind>-<from>-<to>.csv` |
| GET | `/admin/v1/reports/exports?cursor=&limit=` | By kind² | `{items: [{id, kind, from, to, recipient, reason, lines, sha256, madeBy, madeAt}], nextCursor?}`, newest first; only the kinds the caller may make |

¹ `PLATFORM_ADMIN`, `OPERATIONS_MANAGER`, `ANALYST`. ² See the kinds below.

- **Moment** = `{onTheWay, seatsBooked, faresBooked, seatFillPercent?, onTimePercent?}`. The percentages count trips that should have left; absent when there are none.
- **RouteReport** = `{from, to, beforeFrom, beforeTo, total, before, days: [{date, trips, passengers}], directions: [{direction, figures}], routes: [{routeId, code, nameEn, nameAm, direction, figures}]}`. `before` is the same number of days before `from`; while the last day is still running it ends at the same time of day. `communityId` takes the routes that start there and their reverse routes.
- **Figures** (`total`, `before`, and each direction and route):

| Member | Meaning |
|---|---|
| `trips`, `tripsCompleted`, `tripsCalledOff` | Published and not called off; completed; cancelled or not driven |
| `passengers`, `joinedOnTheWay`, `noShows` | One per seat: carried; of them, joined after the start; did not come |
| `bookingsCancelled` | Bookings, not seats |
| `seatsOffered`, `seatsFree` | `seatsFree` is what was free on the fullest section, so for the whole way |
| `seatFillPercent` | Booked seat-metres of all seat-metres offered: a seat used for half the way counts half |
| `onTimePercent` | Left at most 5 minutes after the plan |
| `fares`, `averageFare` | Of the passengers carried; the average is per seat |
| `commission`, `driverEarnings` | Of settled trips. Commission that was waived or reversed is not counted |
| `peopleLooking`, `peopleFoundNone` | Different people who searched for the route; of them, those who found nothing at all on some day. Absent for days whose searches are deleted already (90 days). Somebody who looked on several routes is in each of them but once in `total` |

- **Peak hours** are those of each route (§2.9.1). In `hours`, `peak` means at least half of the active routes have peak hours then.

| `kind` | One line per | Days at most | Roles |
|---|---|---|---|
| `TRIPS` | Trip: route, driver's name, plate, planned and real times, seats, passengers, fares | 92 | `PLATFORM_ADMIN`, `OPERATIONS_MANAGER` |
| `VEHICLES` | Vehicle with a trip in these days | 92 | same |
| `DRIVERS` | Driver with a trip in these days: name, licence grade, state, plates | 92 | same |
| `POSITIONS` | Recorded position of a vehicle during a trip | 7 | same |
| `DRIVER_EARNINGS` | Driver: trips, fares in cash and online, pickups from a block, commission, earnings | 366 | `FINANCE_OFFICER`, `FINANCE_APPROVER` |

- No file holds who the passengers were, a driver's phone number or a licence number. Files are UTF-8 with a byte order mark, times have `+03:00`, money is in ETB, and a cell that a spreadsheet would run as a formula starts with `'`.
- Each file is recorded (with its SHA-256) and audited as `EXPORT_MADE` **before** it is sent. The file itself is not kept. The endpoint has no idempotency key: repeating it makes and records another file.
- Which fields and which format the authorities want is not agreed yet (D-01).

#### 2.9.14 Rules (M7f)

What the app works with and staff may change without a deployment (technical design §22). A rule is a set of whole numbers by name.

| Method | Path | Roles | Response |
|---|---|---|---|
| GET | `/admin/v1/rules` | `PLATFORM_ADMIN`, `OPERATIONS_MANAGER` | `[Rule]` |
| GET | `/admin/v1/rules/{key}/versions` | same | `[{version, values: {name: number}, reason, changedBy: {id, name}, changedAt}]`, the 50 newest. The usual values, which counted before the first change, are not among them |
| PUT | `/admin/v1/rules/{key}` | `PLATFORM_ADMIN` | `{version, values: {name: number}, reason (5–500)}` → `200 Rule`. Counts at once |

- **Rule** = `{key, version, values: [{name, unit, value, usual, min, max}], changedBy?, changedAt?, reason?}`; the last three are absent while the usual values count. `unit` is `MINUTES`, `SECONDS`, `PERCENT`, `POINTS`, `BIRR`, `METRES`, `PICKUPS` or `SWITCH` (0 or 1).

| `key` | Names | Limits |
|---|---|---|
| `cancellation` | `freeUntilMinutes`, `feePercent` | 0 to the usual value: the terms of use promise it, so only kinder |
| `waiting` | One per vehicle category, minutes | The usual value to 15: only longer, for the same reason |
| `joining` | `allowed`, `driverResponseSeconds`, `minPickupLeadSeconds` | Switch; 30–300; 120–1800 |
| `cash` | `allowed`: drivers may take cash, each trip with their own consent. Off as delivered (`condoride.payments.cash`) | Switch. Counts at once for new bookings; those already made in cash stay |
| `block_pickup` | `allowed`, `surchargeBirr`, `maxDistanceMetres`, `maxPerRide`, `detourMinutes` (technical design §8.7) | Switch; 1–100; 100–1000; 1–4; 1–15. Bookings and quotes already made keep their amount |
| `booking_times` | `cutoffMinutes`: when the driver chooses nothing | 0–720 |
| `ranking` | `time`, `originWalk`, `destinationWalk`, `fare`, `reliability`, `fill` | 0–100, `time` at least 5. Only the relation matters |

- `PUT` names every value of the rule. `VALIDATION_FAILED` names `values.<name>`, or `values` when nothing is different or a name is unknown. `INVALID_STATE` (409) when somebody changed the rule since `version`. Audited as `RULES_CHANGED` with the values before and after.

#### 2.9.15 Audit log (M7f)

| Method | Path | Roles | Response |
|---|---|---|---|
| GET | `/admin/v1/audit-logs?action=&actorId=&targetType=&targetId=&from=&to=&cursor=&limit=` | `PLATFORM_ADMIN` | `{items: [AuditEntry], nextCursor?}`, newest first |

- `action` is an action or the words it starts with: `DRIVER` finds `DRIVER_APPROVED` and `DRIVER_DOCUMENT_VIEWED`. `from` and `to` are days in Addis Ababa, both included.
- **AuditEntry** = `{id, at, actorType: STAFF|USER|SYSTEM, actor?: {id, name}, actorRole?, action, targetType?, targetId?, before?, after?, reason?, ip?, correlationId?}`. `actor` names staff only; `before` and `after` are what the module wrote down.
- Entries cannot be changed or deleted, by nobody.

#### 2.9.16 Data protection (M7f)

The log of what people ask about their data, and the register of breaches (REG-08). They record what staff did; they do not delete or send anything themselves. Most people need nobody: the app gives a copy and deletes the account (§2.1). This log is for corrections, for people who cannot sign in, and for everything else.

| Method | Path | Roles | Response |
|---|---|---|---|
| GET | `/admin/v1/data-requests?open=true\|false&cursor=&limit=` | `PLATFORM_ADMIN`, `SUPPORT_AGENT` | `{items: [DataRequest], nextCursor?}`. Open ones: oldest first (the default); answered ones: newest first |
| POST (I) | `/admin/v1/data-requests` | same | `{kind, receivedOn, caseCode?, summary ≤500}` → `201 DataRequest` |
| POST (I) | `/admin/v1/data-requests/{id}/answer` | same | `{status: DONE\|REFUSED, outcome ≤1000}` → DataRequest. For good |
| GET | `/admin/v1/data-breaches?cursor=&limit=` | `PLATFORM_ADMIN` | `{items: [DataBreach], nextCursor?}`, newest first |
| POST (I) | `/admin/v1/data-breaches` | same | BreachEntry → `201 DataBreach` |
| PUT | `/admin/v1/data-breaches/{id}` | same | `{version, entry: BreachEntry, close}` → DataBreach. Replaces the entry |

- **DataRequest** = `{id, kind: COPY|CORRECTION|DELETION|OBJECTION|OTHER, receivedOn, dueOn, caseCode?, summary, status: OPEN|DONE|REFUSED, outcome?, createdBy, createdAt, closedBy?, closedAt?}`. `dueOn` is 30 days after `receivedOn` (`condoride.data-protection.answer-within-days`; our own choice, D-21). `caseCode` is the support request it came with (`SC-7F2KD`).
- **BreachEntry** = `{knownSince, whatHappened, affected, measures?, authorityToldAt? | authorityNotTold?, peopleToldAt? | peopleNotTold?}`. **DataBreach** adds `{id, tellBy, createdBy, createdAt, closedBy?, closedAt?, version}`; `tellBy` is 72 hours after `knownSince`.
- `close: true` needs `measures`, and for the authority and the people when they were told or why not. A closed breach and an answered request cannot be changed (`INVALID_STATE`).
- Texts must not contain a phone or ID number (nine digits or more): `VALIDATION_FAILED`. The audit entries of requests hold the kind, the day and the state, never the texts.

### 2.10 Passenger and driver of a booking (chat and calls)

For the passenger and the driver of a booking, in either app mode; for everybody else, and for a booking that was never confirmed, `NOT_FOUND`. How it works: technical design §15.3.

| Method | Path | Purpose |
|---|---|---|
| GET | `/v1/contacts/{bookingId}` | Contact: the other person of my booking |
| GET | `/v1/driver/rides/{id}/contacts` | `[Contact]` (role `DRIVER`): everybody with a seat on my ride, in the order of getting on |
| GET | `/v1/contacts/{bookingId}/messages` | Chat |
| POST | `/v1/contacts/{bookingId}/messages` **(I)** | `{text}` (1–500 characters) → 201 ChatMessage |
| PUT | `/v1/contacts/{bookingId}/read` | `{until}`: I have seen everything up to this time → 204. Never goes back; also marks the inbox messages about this chat as read |

**Contact** = `{bookingId, rideId, role: PASSENGER|DRIVER, firstName?, canWrite, openUntil?, callFrom, phone?, unread, last?: ChatMessage}`, about the other person. **Chat** = `{contact, trip: {fromEn, fromAm, toEn, toAm, pickupAt}, messages: [ChatMessage]}`, oldest message first. **ChatMessage** = `{id, mine, text, at, read}`; `read` says whether the other person has seen mine.

- `canWrite`: from the confirmation until 1 hour after the passenger got off. A cancelled booking and one that ended as `NO_SHOW` are closed at once. Writing then is `INVALID_STATE`; what was written can still be read.
- `phone` is there only from `callFrom` (30 minutes before the ride departs) and while `canWrite`. Answers with it are `no-store`. Forget it at `openUntil`.
- `openUntil` appears once the passenger got off.
- `RATE_LIMITED` above 40 messages in 10 minutes, in all chats together.
- The other person gets `CHAT_FROM_DRIVER` or `CHAT_FROM_PASSENGER` (§3.13). Ask again every few seconds while a chat is open; there is no WebSocket topic.

## 3. Critical contracts

### 3.1 Shared search criteria

```json
{
  "origin":      { "placeId": "0193…" },
  "destination": { "point": { "lat": 8.9958, "lng": 38.7890 } },
  "window": { "start": "2026-12-08T04:00:00Z", "end": "2026-12-08T05:00:00Z", "semantics": "LEAVE_AFTER" },
  "seats": 2,
  "vehicleCategory": "CAR",
  "maxFarePerSeat": { "amountMinor": 15000, "currency": "ETB" },
  "maxWalkMeters": 500,
  "paymentPreference": "CASH"
}
```

`origin`, `destination` and `seats` (1–60) are required. The same object is used by `/v1/rides/search` and `/v1/rides/smart-search` **[AGREED: criteria preserved across paths]**. Route alerts reuse the same criteria shape in their saved route definition.

| Member | Rule |
|---|---|
| `origin`, `destination` | Exactly one of `placeId` (an ACTIVE place) and `point`. A place means that stop plus the other stops within walking distance of it. The two places must differ |
| `window` | Both ends included. Default: from now to the end of tomorrow in Addis Ababa. At most 7 days long, ending in the future and starting at most 30 days ahead |
| `window.semantics` | `LEAVE_AFTER` (default) and `AROUND`: the pickup time lies in the window, wanted near its start or its middle. `ARRIVE_BY`: the drop-off time lies in the window, wanted near its end |
| `vehicleCategory` | A category code; absent for any |
| `maxFarePerSeat` | ETB; absent for any |
| `maxWalkMeters` | To the pickup, and from the drop-off: 0–2000, default 500. Walking distance = straight line × 1.3; label it as approximate |
| `paymentPreference` | `CASH` (only rides that accept cash) or `ANY` (default) |

Anything else is `VALIDATION_FAILED` with `errors[{field}]`, for example `criteria.window.end`.

### 3.2 Browse — `POST /v1/rides/search`

Request: `{ "criteria": {…}, "tab": "DEPARTING_SOON", "sort": "EARLIEST", "limit": 20, "cursor": "…" }`. Only `criteria` is required; `limit` is 1–50 (default 20). Answers `200`. At most 60 searches per user and minute, pages included (`RATE_LIMITED`).

```json
{
  "searchId": "0193…",
  "rideCount": 4,
  "items": [{
    "candidateType": "PUBLISHED_RIDE",
    "rideId": "0193…",
    "route": { "id": "…", "code": "AYT-BOL", "nameEn": "Ayat → Bole", "nameAm": "አያት → ቦሌ", "directionType": "OUTBOUND" },
    "pickup":  { "seq": 0, "placeId": "…", "nameEn": "Ayat Site 2 Gate 3", "nameAm": "…", "location": { "lat": 9.0207, "lng": 38.8786 }, "walkMeters": 240, "at": "2026-12-08T04:25:00Z" },
    "dropoff": { "seq": 4, "placeId": "…", "nameEn": "Bole Medhanialem", "nameAm": "…", "location": { "lat": 8.9958, "lng": 38.7890 }, "walkMeters": 380, "at": "2026-12-08T05:10:00Z" },
    "vehicle": { "categoryCode": "CAR", "make": "Toyota", "model": "Vitz", "colourEn": "White", "colourAm": "ነጭ", "plateMasked": "3-AA••••7" },
    "driver":  { "firstName": "Dawit", "photoId": "…", "verified": true },
    "seatsTotal": 4,
    "seatsAvailable": 3,
    "farePerSeat": { "amountMinor": 9000, "currency": "ETB" },
    "total":       { "amountMinor": 18000, "currency": "ETB" },
    "paymentMethods": ["CASH"],
    "departureCommitment": "CONDITIONAL",
    "conditionalDeparture": {
      "minimumPassengers": 3,
      "decisionDeadlineAt": "2026-12-08T03:55:00Z",
      "confirmedPassengers": 1,
      "committedRevenue": { "amountMinor": 9000, "currency": "ETB" }
    },
    "waitMinutes": 3,
    "tabs": ["DEPARTING_SOON", "AVAILABLE_SEATS"],
    "reasons": ["PICKUP_IN_WINDOW", "WALK_240M", "FILLS_MINIMUM"]
  }],
  "nextCursor": "…"
}
```

- **One result per ride**, on its best pair of stops: the least walking, then the earliest. `pickup.at` is the planned departure there, `dropoff.at` the planned arrival. `seatsAvailable` counts on that section only; `seatsTotal` is what the driver offers. `waitMinutes` is how long the driver waits at the stop.
- **Order** (`sort`): `BEST_MATCH` (default, technical design §9.5), `EARLIEST` (at the pickup), `CHEAPEST`, `TOP_RATED` (drivers without a shown rating last) or `MOST_SEATS` (free on the section). Rides that are equal stay in the order of the best match.
- **`rideCount`**: the rides of the whole search that can still be booked, on this page or another, at most 100.
- **Two kinds**: `candidateType` is `PUBLISHED_RIDE` before the ride starts and `EN_ROUTE_RIDE` once it is on its way (below).
- **Only rides that can be booked now**: `PUBLISHED` or `READY_TO_DEPART` before the cutoff, or on their way and joinable; enough seats on every requested section, stops this ride serves, and driver, vehicle, documents and route still valid on the departure day. Drivers do not see their own rides. A ride whose section has no fare is left out.
- **Tabs**: `NEW` published in the last 12 hours; `DEPARTING_SOON` departs within 30 minutes; `SCHEDULED` departs later than that; `ON_THE_WAY` started and joinable; `AVAILABLE_SEATS` every result. A ride on its way is never in `DEPARTING_SOON` or `SCHEDULED`. Without `tab`: every ride that fits. Each item lists its own `tabs`.
- **`conditionalDeparture`** is present exactly for `CONDITIONAL` departures that have not started, with one or both of `minimumPassengers` and `minimumJourneyRevenue`. Show it before booking: passengers must never discover the condition later.
- **`driver.rating`** is the average of the stars with one decimal, and **`driver.ratingCount`** how many ratings it comes from. Both are absent while the driver has fewer than 5 ratings; those given today count from tomorrow on (§2.4).
- **`reasons`**: `PICKUP_IN_WINDOW` or `ARRIVES_IN_WINDOW`, `WALK_<metres>M` (to the pickup), `CHEAPEST` (when fares differ), `FILLS_MINIMUM` (these seats complete the minimum of a conditional ride). Ignore unknown ones.
- **No results**: `items` is empty and `emptyState` is `{ "code": "NO_MATCH", "actions": ["WIDEN_WINDOW", "INCREASE_WALK"] }`, with only the actions that can still help: in `ON_THE_WAY`, `WIDEN_WINDOW` only when the window starts later than now. `CREATE_ROUTE_ALERT` comes first when both ends are places (an alert cannot be made from a point).
- **Paging**: send the same `criteria`, `tab` and `sort` with `cursor`; a cursor for another request, or of another user, is `VALIDATION_FAILED`. All pages follow the order of the first one and share its `searchId`, so nothing is repeated or skipped. Seats, fares and validity are read again, and a ride that can no longer be booked is dropped, so a page may end the list early. A ride that has started since then comes as `EN_ROUTE_RIDE` if it can be joined, except in `DEPARTING_SOON` and `SCHEDULED`. One search pages through at most 100 rides.

**Rides on their way** (`EN_ROUTE_RIDE`). Booking one asks the driver, who has to accept (§3.5, §3.11). The item has the same members, plus

```json
"enRoute": { "estimatedPickupAt": "2026-12-08T04:33:00Z", "waitingTimeMinutes": 8, "stopsAway": 2 },
"position": { "lat": 9.021, "lng": 38.871 }
```

- `position` is where the vehicle is to three decimals (about 100 m), for the map. The exact one is only for people on the ride (`live`, §2.3).
- `pickup.at` and `dropoff.at` are the current estimates, and the search window is compared with them.
- Listed only when a request could be made now: the ride takes passengers on its way, the vehicle's position is known and recent, it reaches the pickup in 180 s or more, and enough seats are free on the section. Not for its driver, nor for a passenger who has a booking on it or has already asked, whatever became of the request.
- Search does not check whether the passenger travels elsewhere at that time or whether the driver may take cash; the quote and the booking do, as for other rides.

#### 3.2.1 Ride details, stops and timeline

`GET /v1/rides/{rideId}?pickupPlaceId=&dropoffPlaceId=&seats=` returns the members of a search result for that section (default: first pickup, last drop-off, 1 seat; no `walkMeters`, empty `reasons`) plus:

| Member | Meaning |
|---|---|
| `status` | Ride status. `candidateType` is `EN_ROUTE_RIDE` exactly while it is `IN_PROGRESS` |
| `bookable`, `notBookableReason` | The reason is present exactly when `bookable` is false: `OWN_RIDE`, `ALREADY_ASKED` (started, and the caller has a booking on it or asked to join it before), `NOT_AVAILABLE` (started and takes nobody on its way, or driver, vehicle, documents or route no longer valid, or nobody can pay for it because the platform has cash and online payments off), `CUTOFF_PASSED` (not started), `CASH_NOT_AVAILABLE` (the ride can only be paid in cash, and its driver owes too much commission to take it at present), `NOT_REACHABLE` (started: the pickup is passed or less than 180 s away, or the vehicle's position is not known) or `FULL` (not enough seats for this section), checked in this order |
| `needsDriverApproval` | Booking now asks the driver instead of confirming at once: the ride is on its way and `bookable` |
| `enRoute`, `position` | Only when `needsDriverApproval`. As in §3.2 |
| `bookingCutoffAt` | |
| `stops` | As below |
| `geometry` | GeoJSON line of the ride's route version |
| `cancellationPolicy` | `{freeUntilMinutes, feePercent, cashFree: true}` |
| `blockPickup` | `{surcharge, maxDistanceMetres, minutesBefore}`: the driver can collect the caller at their block (§3.5). Only while `bookable`, before the start, when the driver offers it and has a pickup left; otherwise absent |

Without `pickupPlaceId`, a ride on its way answers for the next stop where the caller can join it, or for its first pickup when there is none. `tabs` is empty for a started ride that cannot be joined; its times are then the planned ones.

A place where this ride does not collect, or does not drop off after the pickup, is `VALIDATION_FAILED` on that parameter. A section without a fare is `FARE_NOT_AVAILABLE`. Drafts and rides that ended or were cancelled are `NOT_FOUND`, unless the caller has a booking on them.

`GET /v1/rides/{rideId}/stops` → `[{seq, placeId, nameEn, nameAm, location, instructionsEn?, instructionsAm?, plannedArrivalAt, plannedDepartureAt, pickup, dropoff, seatsFreeFromHere?}]` in order, with the same visibility. `seatsFreeFromHere` counts on the way to the next stop and is absent at the last one.

`GET /v1/routes/{id}/timeline?from=&days=` → `[{rideId, departureAt, pickup, dropoff, vehicle, driver, seatsTotal, seatsAvailable, farePerSeat, departureCommitment, onTheWay, enRoute?, position?}]`, soonest departure first: the ride cards of Home. `from` is a calendar day in Addis Ababa (`2026-12-08`, default today) and `days` 1–7 (default 2) counts from it. Only rides that can be booked (as in search), on any version of the route.

- `pickup`, `dropoff`, `vehicle` and `driver` are those of a search result (§3.2), without `walkMeters`. The section is from the ride's first pickup to its last drop-off, as the ride's own details show it without a wish.
- `seatsTotal` is what the driver offers, `seatsAvailable` what is free on that section: 0 when only shorter sections still have seats. `farePerSeat` is for that section.
- `onTheWay: true` marks rides that have started and that the caller can ask to join; they come with today, and exactly they have `enRoute` (§3.2) and `position` (to three decimals, about 100 m, as in the details). Their section begins at the next stop where the caller can join and goes as far as a seat is free; its times are estimates.

`NOT_FOUND` for a route that is not ACTIVE.

### 3.3 Smart search — `POST /v1/rides/smart-search`

Request: `{ "criteria": {…}, "sort": "EARLIEST", "limit": 20, "cursor": "…" }`. Criteria, order, paging, limits and the answer are those of Browse (§3.2) without a tab: published rides and rides on their way together, with the same hard filters. Each item has, in addition:

```json
"score": 0.92,
"reasons": ["BEST_MATCH", "PICKUP_IN_WINDOW", "WALK_240M", "CHEAPEST"],
"tradeOffs": ["LEAVES_12_MIN_LATER"]
```

- **`score`**: 0–1, two decimals, only for comparing the results of one search.
- **`reasons`** beyond those of §3.2: `BEST_MATCH` (the highest score, whatever the order, when there are at least two results), `RELIABLE_DRIVER` (on-time rate of 0.9 or more from at least 10 completed rides).
- **`tradeOffs`** compare with what was asked for, and with the best value among the results. At most 3, the most important first: `LEAVES_<n>_MIN_EARLIER` / `LEAVES_<n>_MIN_LATER` (5 minutes or more from the wanted time; for `ARRIVE_BY` `ARRIVES_<n>_MIN_EARLIER`), `WALK_<metres>M` (300 m or more to the pickup, and more than the least), `COSTS_<santim>_MORE` (per seat, than the cheapest), `ONLY_WITH_<n>_RIDERS` (conditional, still short of its minimum), `NEEDS_DRIVER_APPROVAL` (on its way). Ignore unknown ones.
- A walk is either a reason or a trade-off, never both.
- **`GET /v1/rides/smart-search/{searchId}`** runs the stored criteria again, in the same order. `NOT_FOUND` for another passenger's search, a Browse search or one that has been purged; `VALIDATION_FAILED` on `criteria.window.end` once its window is over. Points were stored to about 100 m, so an app that still has the exact criteria should send them again instead. It takes `limit`; a `nextCursor` of its answer is sent as `cursor` together with the `searchId` of that answer.
- **No driver dispatch.** Smart search ranks existing rides; it does not contact or dispatch drivers. **Nothing in this response is a booking.** **[AGREED]**

### 3.4 Route alerts

A saved route is a pair of stops with days and a time of day; with `alertsEnabled` it is a route alert. It names places, not a platform route: several routes can serve the same way, and one that no route serves yet is exactly what operations wants to know.

`POST /v1/me/saved-routes`

```json
{
  "originPlaceId": "0193…", "destinationPlaceId": "0194…",
  "daysOfWeek": 31, "windowStart": "07:00", "windowEnd": "08:30",
  "seats": 1, "maxWalkMeters": 500, "alertsEnabled": true
}
```

→ `201` **SavedRoute** = `{id, origin: {placeId, nameEn, nameAm}, destination: {…}, daysOfWeek, windowStart, windowEnd, seats, maxWalkMeters, alertsEnabled, nextRides, createdAt, version}`.

- `daysOfWeek` 1–127, bit 0 = Monday. Times are the clock in Addis Ababa, `HH:mm`, end after start (a window does not cross midnight). `seats` 1–60, default 1; `maxWalkMeters` 0–2000, default 500; `alertsEnabled` default `true`.
- `nextRides` = `{count, day}`: how many rides can be booked on the next day of the alert that is not over (today or later, within 7 days). Absent when alerts are off. Only in `GET` answers, which therefore have no `ETag` (it changes without a new version); `If-Match` takes `version`.
- `GET /v1/me/saved-routes` → a plain array, oldest first. At most 20 per passenger, and the same way, days and window only once: otherwise `INVALID_STATE`, and `detail` says which.
- `PATCH` takes the members of the request, all optional, and `If-Match` (§1.6). `DELETE` → 204, also when it is gone already.

**When a message is sent.** A ride matches when Browse would show it to this passenger for that day, window, seats and walk; the time compared is the pickup at the passenger's stop. Rides are looked at when they are published, when they start (then with the estimated pickup), and when seats become free again.

- Once per alert and ride, and once per alert and recurring schedule: a driver's weekday schedule is one message, not one a day.
- Rides published together are one message: `count` and the first of them.
- Only rides that depart today or within the next 14 calendar days when they are looked at (one published further ahead is not told later), and never the passenger's own ride or one they have booked.
- A passenger who already has a booking that overlaps in time is not told about that ride.
- Nothing is booked or held. The message opens the ride (one) or the search for that day (several).

Operations sees which alerts no ride suits, to find underserved routes and times (§2.9.9).

### 3.5 Create a booking — `POST /v1/bookings` **(I)**

First a quote, `POST /v1/fare-quotes`:

```json
{ "rideId": "0193…", "pickupPlaceId": "…", "dropoffPlaceId": "…", "seats": 2 }
```

Response `201` (valid for 10 minutes; `lines` are per seat):
```json
{
  "quoteId": "0193…",
  "expiresAt": "2026-12-08T03:52:00Z",
  "farePerSeat": { "amountMinor": 9000, "currency": "ETB" },
  "lines": [ { "code": "DISTANCE", "amount": { "amountMinor": 9000, "currency": "ETB" } } ],
  "total": { "amountMinor": 18000, "currency": "ETB" },
  "platformDiscount": { "amountMinor": 0, "currency": "ETB" },
  "tax": { "amountMinor": 0, "currency": "ETB" },
  "pickupSurcharge": { "amountMinor": 0, "currency": "ETB" },
  "payable": { "amountMinor": 18000, "currency": "ETB" },
  "pickupAt": "2026-12-08T04:10:00Z"
}
```

It makes the same checks as the booking, but reserves nothing: the booking checks everything again.

**Pickup from the block.** With `"blockPickup": { "label": "Site 2, Blk 14", "location": { "lat": 9.0249, "lng": 38.8733 } }` (label 1–40 characters: site and block, never the house number) in the quote **and** in the booking, the driver collects the passenger there. `pickupPlaceId` stays the stop it belongs to. `pickupSurcharge` is then above zero, once per booking and on top of `total`, and `pickupAt` is the time at the block. The two requests must agree: `VALIDATION_FAILED` on `blockPickup` when only one has it. `BLOCK_PICKUP_NOT_AVAILABLE` (from both) when the driver does not offer it, has no such pickup left, the ride has started, or the block is too far from the stop; `detail` says which stop to use instead. Whether it is offered: `blockPickup` in Ride details (§3.2.1).

Then the booking. Ride, section and seats come from the quote:
```json
{ "fareQuoteId": "0193…", "paymentMethod": "CASH", "source": "SMART_SEARCH", "searchId": "0193…" }
```

`source` is `BROWSE`, `SMART_SEARCH` or `ROUTE_ALERT`; the server itself also stores `RECURRING`, `WAITLIST` (P2) and `ADMIN`. `searchId` is optional.

Response `201` (absent members are left out):
```json
{
  "id": "0193…",
  "code": "CR-7KQ2M",
  "status": "CONFIRMED",
  "ride": {
    "id": "0193…",
    "status": "PUBLISHED",
    "route": { "id": "…", "code": "R-01", "nameEn": "Jemo to Bole", "nameAm": "ከጀሞ ወደ ቦሌ", "directionType": "OUTBOUND" },
    "departureAt": "2026-12-08T04:00:00Z",
    "vehicle": { "categoryCode": "SEDAN", "make": "Toyota", "model": "Vitz", "colourEn": "White", "colourAm": "ነጭ", "plate": "3 AA A12345" },
    "driver": { "firstName": "Abel", "photoId": "…" }
  },
  "pickup": { "seq": 1, "placeId": "…", "nameEn": "…", "nameAm": "…", "location": { "lat": 8.96, "lng": 38.71 }, "instructionsEn": "Under the bridge", "at": "2026-12-08T04:10:00Z" },
  "dropoff": { "seq": 3, "placeId": "…", "nameEn": "…", "nameAm": "…", "location": { "lat": 8.99, "lng": 38.78 }, "at": "2026-12-08T04:30:00Z" },
  "seats": 2,
  "fare": { "farePerSeat": {…}, "total": {…}, "platformDiscount": {…}, "tax": {…}, "pickupSurcharge": {…}, "payable": {…} },
  "paymentMethod": "CASH",
  "paymentStatus": "NOT_REQUIRED",
  "cashCollectionStatus": "PENDING",
  "participationType": "ADVANCE",
  "boarding": { "pin": "4821", "qrPayload": "v1.….…" },
  "cancellable": true,
  "canRate": false,
  "createdAt": "2026-12-07T15:00:00Z"
}
```

- A cancelled booking also has `cancelledAt`, `cancelledBy` (`PASSENGER`, `DRIVER`, `SYSTEM`, `STAFF`) and `cancelReason`: the passenger's own words, `DRIVER_CANCELLED`, `RIDE_NOT_OPERATED` (too few passengers by the deadline, or the ride was never started), `REPEAT_PAUSED` (by `SYSTEM`: a repeating booking was paused after missed rides, §3.14), or `RIDE_CANCELLED` for every other reason (that a driver was suspended is not disclosed). There is none when the passenger paused or ended a repeating booking or left a day out.
- `blockPickup: {label, location}` is there when the passenger is collected at the block; `pickup` is still the stop, with `pickup.at` the time at the block.
- `boardedAt` and `droppedOffAt` appear once the driver has recorded them.
- `canRate` is always present: true while the driver of this completed trip can be rated (§2.4). `rating: {stars}` is the caller's own rating, once given.
- `paymentMethod` must be one of the ride's `paymentMethods`, otherwise `PAYMENT_METHOD_NOT_ALLOWED`. `GATEWAY` (online, §3.6) is there on every ride while the platform takes online payments; `CASH` only where the driver takes it and the platform has cash on (rule `cash`). `WALLET` is not built.
- Paid online, the booking starts as `HELD` with `holdExpiresAt`, and `paymentStatus` goes `PENDING` → `PAID`. Afterwards `PARTIALLY_REFUNDED`, `REFUNDED` or `FAILED` (nobody paid in time). `refund: {amount, sent}` is there when money goes back; `sent` is false until finance has sent it.
- The fare charged is always the quote's. A quote belongs to one passenger (otherwise `NOT_FOUND`), expires, and is used once; both later cases are `QUOTE_EXPIRED`.
- The full plate is shown because the passenger must find the car. `plate` is left out until the booking has been confirmed: one that waits for its payment, and a request to join that waits, was refused, expired or was withdrawn, never show it. The driver's first name is the one verified with the documents; the last name is not shown, and the phone number only around the ride (§2.10). `photoId` is of `GET /v1/driver-photos/{photoId}` and left out for a driver without a photo to show (technical design §8.6).
- `boarding` is present only while the booking is `CONFIRMED`. `qrPayload` is `v1.<payload>.<signature>`: payload = base64url JSON `{b: bookingId, r: rideId, s: seats, exp: epoch seconds}` with `exp` 3 hours after the planned arrival; signature = base64url Ed25519 over the ASCII text `v1.<payload>`.
- Errors: `QUOTE_EXPIRED`, `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE` (ride, driver, vehicle, documents or route no longer valid, or the caller's own ride), `BOOKING_CUTOFF_PASSED`, `INVALID_STOPS`, `CASH_NOT_AVAILABLE` (the driver owes too much commission to take cash; quotes answer it too), `PAYMENT_METHOD_NOT_ALLOWED`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING`. A quote also returns `FARE_NOT_AVAILABLE` and `RATE_LIMITED`.
- Later: exact pins (`pickupAlternativeAcceptedAt`, `ROUTE_INCOMPATIBLE`, `PICKUP_DISTANCE_EXCEEDED`), promotional credit, and passenger restrictions (`PASSENGER_RESTRICTED`, `DIGITAL_PAYMENT_REQUIRED`).
- **Joining a ride on its way.** The same two calls accept a ride that is `IN_PROGRESS` with `enRouteBookingEnabled`; the cutoff does not apply then. The booking is `participationType: EN_ROUTE` and `status: PENDING_DRIVER_APPROVAL` with `driverResponseExpiresAt`; its seats are held while the driver decides (§3.11). `pickup.at` and `dropoff.at` are the estimates at that moment. `enRoute: { "estimatedPickupAt": "2026-12-08T04:33:00Z", "waitingTimeMinutes": 8, "stopsAway": 2 }` is current and present until the passenger is on board; `stopsAway` includes the pickup. A quote made before the start stays valid, and the booking then becomes a request.
  Errors: `PICKUP_NOT_REACHABLE` (the stop is passed or less than 180 s away, or the vehicle's position is not known), `JOIN_REQUEST_CLOSED` (one request per passenger and ride, whatever became of it).

**Cancelling.** The preview's token is valid for 5 minutes. `cancel` answers `QUOTE_CHANGED` when the token is wrong, expired or of another booking, or when the fee, the refund or `countsAgainstPassenger` has changed since: show a new preview. Both answer `INVALID_STATE` once the ride has started or the booking has ended. Exception: a request to join can be withdrawn while it is pending, without a fee and without counting against the passenger.

- Free until 60 minutes before the ride's departure (`freeUntil`, absent once it has passed). After that a booking paid online loses the late fee: 50 % of what was paid (`D-10`, still open). The driver gets it when the ride has been driven; if the ride is cancelled, it goes back too. A booking that is `HELD` can be given up without a fee. Cash has no fee and no refund, but a late cancellation has `countsAgainstPassenger: true`.
- The policy the passenger booked under applies, even if it changes later.

### 3.6 Start payment — `POST /v1/bookings/{id}/payments` **(I)**

No body. Response `201`: an **OnlinePayment** (§3.9a) with `purpose: BOOKING`. The money rules are in the payments document (§5, §6.1).

1. The app books with `paymentMethod: GATEWAY`. The booking is `HELD` with `holdExpiresAt`: 10 minutes, but not past the pickup, and never less than 2 minutes. On a ride on its way the driver accepts first; then there are 2 minutes, never past the expected arrival at the stop.
2. The app starts the payment and opens `checkoutUrl` in a browser inside the app. The person picks telebirr, CBE Birr or another method there.
3. Until the booking changes, the app asks `GET /v1/payments/{id}` and the booking every 3 to 4 s. **Coming back from the page says nothing about the money.** Asking makes the server ask the provider, at most every 5 s.
4. Paid: the booking is `CONFIRMED` with `paymentStatus: PAID`.

- Starting again while a payment is `PENDING` gives the same one. After `FAILED` a new one can be started, as long as the seat is held.
- The seat is given up 1 minute after `holdExpiresAt`, so that somebody who paid in the last moment still gets it. Then the booking is `EXPIRED` with `paymentStatus: FAILED`. An `EXPIRED` booking whose driver never answered has `PENDING`.
- **Money that comes after that** books the seat all the same if the ride has not started and the trip can still be booked (`EXPIRED` → `CONFIRMED`, at the old price). Otherwise all of it goes back: `paymentStatus: REFUNDED` and `refund`. A second payment for the same booking goes back too.
- Errors: `BOOKING_NOT_HELD`, `HOLD_EXPIRED`, `METHOD_UNAVAILABLE` (no provider, or the amount is outside its limits), `PROVIDER_UNAVAILABLE` (503, try again while the seat is held), `REQUEST_IN_PROGRESS`, `RATE_LIMITED`.

### 3.7 Driver ride events (offline-safe) — `POST /v1/driver/rides/{id}/events`

```json
{
  "events": [
    { "eventId": "6f1b…", "type": "ARRIVED_AT_STOP", "stopSeq": 1, "deviceRecordedAt": "2026-12-08T04:25:50Z" },
    { "eventId": "6f1c…", "type": "BOARDED", "bookingId": "…", "method": "PIN", "code": "4821", "offline": true, "deviceRecordedAt": "2026-12-08T04:26:10Z" },
    { "eventId": "6f1d…", "type": "NO_SHOW", "bookingId": "…", "deviceRecordedAt": "2026-12-08T04:31:00Z", "location": { "lat": 9.02, "lng": 38.88 } },
    { "eventId": "6f1e…", "type": "CASH_COLLECTED", "bookingId": "…", "amountMinor": 9000, "deviceRecordedAt": "2026-12-08T05:08:00Z" }
  ]
}
```

1–50 events, in the order in which they happened. The response has one result per event, in the same order: `{"results": [{ "eventId": "6f1c…", "result": "APPLIED" | "DUPLICATE" | "REJECTED", "code"?, "flagged"? }]}`. Each event has its own transaction: a rejected one does not affect the others.

- There is no `Idempotency-Key` header: `eventId` (UUID, chosen by the phone) is the key and is stored with its result. Sending an event again gives `DUPLICATE` when it was applied, and the same `REJECTED` with the same code when it was not. A rejection is final, so a corrected event (for example the right PIN) needs a new id. The same id with other content is `EVENT_ID_REUSED`; `code` and `offline` do not count as content.
- `offline`: recorded without a connection. `location` matters for `NO_SHOW`.

| Type | Needs | Effect |
|---|---|---|
| `ARRIVED_AT_STOP` | `stopSeq` | The vehicle is at the stop; the waiting time starts |
| `DEPARTED_STOP` | `stopSeq` | This stop and those before it are passed. Only once the ride has started |
| `BOARDED` | `bookingId`, `method`: `PIN`, `QR` or `MANUAL`; `code` for the first two | `CONFIRMED` → `BOARDED`. The server checks the PIN or QR payload, and never stores it. After 5 wrong codes for a booking every code is refused; `MANUAL` (by name) still works and is recorded as such |
| `NO_SHOW` | `bookingId` | `CONFIRMED` → `NO_SHOW`, from the stop's `waitsUntil` on (by device time); the seats are free again. `flagged` when more than 300 m from the stop, without `location`, or when the vehicle has passed the stop and no arrival was recorded |
| `CASH_COLLECTED` | `bookingId`, `amountMinor` = the booking's payable amount | From `BOARDED` or `COMPLETED`, while the cash is `PENDING` or to correct `NOT_COLLECTED` |
| `CASH_NOT_COLLECTED` | `bookingId` | The same, to correct `COLLECTED` |
| `DROPPED_OFF` | `bookingId` | `BOARDED` → `COMPLETED`, after the cash was recorded. Only once the ride has started |

Everything is refused with `INVALID_STATE` unless the ride is `READY_TO_DEPART` or `IN_PROGRESS`.

Rejection codes: `VALIDATION_FAILED` (a member the type needs is missing), `NOT_FOUND` (no such booking or stop on this ride), `INVALID_STATE`, `TIMESTAMP_IMPLAUSIBLE` (more than 2 minutes ahead of the server, or more than 2 hours before the departure), `EVENT_ID_REUSED`, `CODE_INVALID`, `GRACE_NOT_OVER`, `CASH_AMOUNT_MISMATCH`, `CASH_NOT_RECORDED`. They are not problem codes: the call itself answers `200`. It is `400` only when the batch cannot be read (no `eventId`, `type` or `deviceRecordedAt`, unknown type, too many events), and `404` for somebody else's ride.

**Manifest — `GET /v1/driver/rides/{id}/manifest`**

```json
{
  "rideId": "…", "status": "READY_TO_DEPART", "generatedAt": "2026-12-08T03:50:00Z",
  "publicKey": "11qYAYKxCrfVS_7TyWQHOg7hcvPapiMlrwIaaPcHURo",
  "stops": [ { "seq": 0, "placeId": "…", "nameEn": "…", "nameAm": "…", "plannedAt": "2026-12-08T04:00:00Z", "pickup": true, "dropoff": false } ],
  "passengers": [ { "bookingId": "…", "code": "CR-7KQ2M", "firstName": "Hana", "seats": 2, "status": "CONFIRMED", "participationType": "ADVANCE", "pickupSeq": 0, "dropoffSeq": 3, "pickupAt": "2026-12-08T03:56:00Z", "blockPickup": { "label": "Site 2, Blk 14", "location": {…} }, "pickupSurcharge": {…}, "payable": {…}, "paymentMethod": "CASH", "cashCollectionStatus": "PENDING", "pinCheck": "9f2c…" } ]
}
```

- Bookings in `CONFIRMED`, `BOARDED`, `COMPLETED` and `NO_SHOW`, in the order of getting on; `boardedAt` and `droppedOffAt` once known.
- `publicKey`: the raw 32-byte Ed25519 key, base64url, which verifies QR payloads (§3.5). `pinCheck`: lower-case hex SHA-256 of `<bookingId>:<pin>`. It keeps PINs off the driver's screen and is not a secret.
- `blockPickup` only while the booking is `CONFIRMED` or `BOARDED`: afterwards nobody needs to know where a passenger lives. `payable` contains `pickupSurcharge`.
- Never a PIN, a QR payload, a last name or a phone number.

### 3.8 Complete a ride — `POST /v1/driver/rides/{id}/complete` **(I)**

Request: `{ "deviceRecordedAt"? }`. An implausible time (§3.7) is replaced by the server's. Response `200`:

```json
{
  "rideId": "…",
  "status": "COMPLETED",
  "completedAt": "2026-12-08T05:12:00Z",
  "passengers": 4,
  "noShows": 1,
  "earnings": {
    "cashFares":    { "amountMinor": 18000, "currency": "ETB" },
    "digitalFares": { "amountMinor": 0,     "currency": "ETB" },
    "pickupSurcharges": { "amountMinor": 0, "currency": "ETB" },
    "commission":   { "amountMinor": 1800,  "currency": "ETB" },
    "net":          { "amountMinor": 16200, "currency": "ETB" }
  },
  "commissionStatus": {
    "waived":          { "amountMinor": 0,    "currency": "ETB" },
    "owedForThisRide": { "amountMinor": 1300, "currency": "ETB" },
    "paidFromEarnings": { "amountMinor": 0,   "currency": "ETB" },
    "paidFromPrepaid": { "amountMinor": 500,  "currency": "ETB" },
    "totalOwed":       { "amountMinor": 7200, "currency": "ETB" },
    "cashEligibility": { "eligible": true, "warning": false, "unsettledRides": 3, "maxRides": 10, "…": "as in §3.9" }
  }
}
```

- Only from `IN_PROGRESS`, otherwise `INVALID_STATE`. `BOARDED` bookings with recorded cash become `COMPLETED`; requests to join that nobody answered expire.
- `BOOKINGS_UNRESOLVED` with `bookingIds` while a booking is `CONFIRMED`, or on board without a word about the cash. Nothing has changed then.
- `passengers` and `noShows` count travellers, one per seat. Cash that was not collected counts neither as a fare nor for the commission. `pickupSurcharges` is what passengers paid for pickups from their block; `net` = fares + surcharges − commission.
- The ride is settled in the same transaction (payments document §8.3): if that fails, the ride is not completed. `earnings` and `commissionStatus` come from the amounts stored with the bookings. `waived` is the commission that a free journey took off; `earnings.commission` and `net` are already without it. `paidFromEarnings` is commission of this and earlier cash rides that was taken from the online fares of this ride, the oldest first. `owedForThisRide` is what is left of this ride after that and `paidFromPrepaid`, which is everything the prepaid balance paid at once. `digitalFares` also holds the fares of passengers who paid online and did not come, and late cancellation fees; the commission applies to the first, not to the second.

### 3.9 Driver wallet — `GET /v1/driver/wallet`

```json
{
  "commissionOwed":  { "amountMinor": 7200, "currency": "ETB" },
  "prepaidBalance":  { "amountMinor": 0, "currency": "ETB" },
  "earningsBalance": { "amountMinor": 0, "currency": "ETB" },
  "cashEligibility": {
    "eligible": true, "warning": false,
    "unsettledRides": 3, "maxRides": 10,
    "outstanding":    { "amountMinor": 7200, "currency": "ETB" },
    "maxOutstanding": { "amountMinor": 100000, "currency": "ETB" },
    "warningAtPercent": 80
  },
  "payTo": [ { "bankEn": "…", "bankAm": "…", "accountName": "…", "accountNumber": "…" } ],
  "oldestOwedSince": "2026-12-05T05:12:00Z"
}
```

All endpoints of this section need the role `DRIVER` and only show the caller's own data.

- `cashEligibility`: reaching either limit ends new cash bookings (`eligible: false`, with `reason` `MAX_RIDES`, `MAX_AMOUNT` or `BOTH`). `warning` is true from `warningAtPercent` of either limit on, also after it was reached. `overrideUntil` is present while finance allows cash in spite of the limits.
- `payTo` are Condo Ride's own accounts (`condoride.settlement.pay-to`). Empty: tell the driver to get in touch. `oldestOwedSince` is absent when nothing is owed.
- `earningsBalance` holds what passengers paid online, without the commission, and cash rewards (§3.17). Payouts are not built; until then `pay-from-earnings` is the only use. Paying online: §3.9a.

**Commission by ride — `GET /v1/driver/liabilities`:** `{ "items": [{ "id", "rideId", "route": { "code", "nameEn", "nameAm" }, "completedAt", "cashFares", "amount", "outstanding", "status" }], "nextCursor"? }`. `OPEN` lists `OPEN` and `PARTIALLY_SETTLED`, in the order in which they are paid; `CLOSED` lists `SETTLED`, `REVERSED` and `WRITTEN_OFF`.

**Transactions — `GET /v1/driver/wallet/transactions`:** `{ "items": [{ "id", "at", "type", "amount", "rideId"?, "routeCode"? }], "nextCursor"? }`. Amounts are above zero; the type says what they did. `rideId` is left out when a payment covered several rides.

| Type | Commission owed | Prepaid balance |
|---|---|---|
| `COMMISSION` (a cash ride ended) | + | |
| `PAYMENT` (the part of a payment that paid commission) | − | |
| `FROM_PREPAID` | − | − |
| `TO_PREPAID` (the rest of a payment, or what a correction gave back) | | + |
| `CORRECTION` (the ride should not have cost commission) | − | |
| `WRITE_OFF` | − | |
| `FROM_EARNINGS` (paid from the earnings balance) | − | |
| `FARES` (the online fares of a ride, without commission) | | |
| `REWARD`, `REWARD_TAKEN_BACK` | | |

The last three change only the earnings balance (+, + and −).

**Earnings — `GET /v1/driver/earnings?period=DAY|WEEK|MONTH&date=YYYY-MM-DD`:** `{ "period", "from", "to", "net", "previousNet", "fares", "cashFares", "digitalFares", "pickupSurcharges", "commission", "trips", "riders", "seatFillPercent"?, "days": [{ "date", "net", "trips" }] }`.

- The period contains `date`, in Addis Ababa: that day, the week from Monday, or the Gregorian month. Default: today. A date in the future or more than 13 months ago is `VALIDATION_FAILED`.
- `net` is fares and pickup surcharges minus commission; `fares` is without the surcharges. Commission that was reversed does not count. `previousNet` is that of the period before, to compare with: the whole of it once the asked period is over. While that is still running (it contains today in Addis Ababa), only the same number of days from the start of the period before: on a Wednesday, Monday to Wednesday of last week; on the 12th, days 1 to 12 of last month, at most to the end of that month. `days` has every day of the period, also those without trips and those to come.
- `seatFillPercent` is travellers carried per seat offered, at most 100 (a seat can be sold twice on different sections); absent without trips.

### 3.9a A driver pays online — `POST /v1/driver/deposits`, `POST /v1/driver/settlements` **(I)**

**OnlinePayment** = `{ "id", "purpose": "BOOKING|DRIVER_DEPOSIT|DRIVER_SETTLEMENT", "amount", "status", "checkoutUrl"?, "createdAt", "expiresAt" }`. There is no method in it: the person chooses on the page of the platform's one provider. The money rules are in the payments document (§5, §6.4, §6.5). `METHOD_UNAVAILABLE` while the platform takes no online payments.

1. The app starts the payment and opens `checkoutUrl` in a browser inside the app. It is there only while the status is `PENDING`.
2. When the person is back, the app asks `GET /v1/payments/{id}` every 3 s. Coming back says nothing about the money. Asking makes the server ask the provider, at most every 5 s.
3. `SUCCEEDED`: the commission is paid or the balance has grown; read the wallet again.

- `status`: `PENDING`, `SUCCEEDED`, `FAILED`, `EXPIRED` (30 minutes; for a booking, when the seat is no longer held), `CANCELLED` (another payment was started instead), `UNDER_REVIEW` (the provider confirmed another amount: show the way to support), and `CREATED` for a moment while it starts. After `FAILED`, `EXPIRED` and `CANCELLED` the person can start again. If the money arrives after all, within 72 hours, the payment still becomes `SUCCEEDED`.
- There is one payment at a time for each purpose. Starting the same again returns the one that is `PENDING`; another amount or choice of rides starts a new one.
- **Deposit:** at least ETB 50. It pays what is owed first, and what is left may bring the prepaid balance to ETB 5,000 at most, otherwise `PREPAID_LIMIT_EXCEEDED`. `FEATURE_DISABLED` until deposits are cleared (`D-06`, `condoride.settlement.deposits`).
- **Settlement:** always the whole of what is owed, or of the chosen rides. `INVALID_STATE` when nothing is owed, or when one of `liabilityIds` is closed or somebody else's.
- Errors of both: `METHOD_UNAVAILABLE` (no provider, or the amount is outside its limits), `PROVIDER_UNAVAILABLE` (503, try again), `REQUEST_IN_PROGRESS` (the same is being started at this moment), `RATE_LIMITED` above 20 an hour.

### 3.10 Publish a ride — `POST /v1/driver/rides` **(I)**

All endpoints of this section need the `DRIVER` role. Another driver's ride or schedule is `NOT_FOUND`.

```json
{
  "vehicleId": "0193…",
  "routeVersionId": "0193…",
  "departureAt": "2026-12-09T04:30:00Z",
  "seatsOffered": 4,
  "serviceLocations": [
    { "placeId": "0193…", "pickup": true, "dropoff": false, "initialCollection": true },
    { "placeId": "0195…", "pickup": true, "dropoff": true }
  ],
  "paymentMethods": ["CASH"],
  "enRouteBookingEnabled": true,
  "blockPickupEnabled": false,
  "departureCommitment": "CONDITIONAL",
  "minimumPassengers": 2,
  "minimumJourneyRevenue": { "amountMinor": 18000, "currency": "ETB" },
  "conditionalDeadlineAt": "2026-12-09T04:00:00Z",
  "bookingCutoffMinutes": 10
}
```

- **RideDraft** = `{vehicleId, routeVersionId, departureAt, seatsOffered, serviceLocations?}`, the first four members above plus the locations. `routeVersionId` is **required**: all rides operate on a platform-defined registered route.
- `serviceLocations` left out means every route location with the route's permissions, the first one as initial collection. When given, only these places are served; absent flags are `false`. They must be on the route, not widen its permissions, and hold at least one initial collection pickup with a drop-off after it.
- `paymentMethods`: with `CASH` the driver takes cash as well. Online payment cannot be refused: every ride has `GATEWAY` in its answer while the platform takes online payments, whether it was sent or not. While it does not, a ride without `CASH` is `VALIDATION_FAILED` on `paymentMethods`. `CASH` counts only while the platform allows it (rule `cash`); sent at another time it is left out, not refused and not kept for later, and the answer shows what the ride takes. With neither way open, nothing can be published.
- Defaults: `enRouteBookingEnabled` true, `blockPickupEnabled` false (passengers can ask to be collected at their block; amount and limits: `GET /v1/driver/block-pickup`), `departureCommitment` `GUARANTEED`, `bookingCutoffMinutes` 10 (0–720). `CONDITIONAL` needs `minimumPassengers` (1 to `seatsOffered`) or `minimumJourneyRevenue` (ETB); `conditionalDeadlineAt` defaults to 30 minutes before departure and must be in the future. `GUARANTEED` takes none of the three.

**Estimate** (`POST /v1/driver/earnings/estimate`, RideDraft) = `{stops:[RideStop], arrivalAt, farePerSeatFullRoute, sections:[{fromPlaceId, toPlaceId, farePerSeat}], fullOccupancy:{passengerFares, commission, driverNet}}`. `sections` lists every pair of a pickup and a later drop-off of this ride. Full occupancy = all seats over the full route. Clients label it an estimate. It applies the publish rules below except `JOURNEY_CONFLICT`.

**RideStop** = `{seq, placeId, nameEn, nameAm, plannedArrivalAt, plannedDepartureAt, pickup, dropoff, arrivedAt?, departedAt?}`: every route location, `seq` from 0. `pickup` and `dropoff` say what this ride does there; both are `false` where it only passes.

**DriverRide** (201, `PUBLISHED`) = `{id, status, route:{id, code, nameEn, nameAm, directionType}, routeVersionId, vehicle:{id, categoryCode, make, model, plate}, departureAt, arrivalAt, bookingCutoffAt, seatsTotal, seatsBooked, stops:[RideStop], segments:[{seq, startSeq, endSeq, capacitySeats, seatsReserved}], paymentMethods, enRouteBookingEnabled, blockPickupEnabled, departureCommitment, minimumPassengers?, minimumJourneyRevenue?, conditionalDeadlineAt?, farePerSeatFullRoute, scheduleId?, occurrenceDate?, publishedAt, startedAt?, completedAt?, operateAnyway?, canReady, canStart, cancelReason?}`. `canReady` and `canStart` say whether time and status allow the step now; starting can still fail with `BOOKINGS_UNRESOLVED`. `operateAnyway` is there for `CONDITIONAL` rides. `seatsBooked` is the highest `seatsReserved` of the segments. `farePerSeatFullRoute` is the fare when the ride was published; bookings use their own quote. `cancelReason` is the driver's text, or `DRIVER_SUSPENDED` / `DRIVER_DEACTIVATED`, or for `NOT_OPERATED` `MINIMUM_NOT_REACHED` / `NOT_STARTED`.

Errors, each with a `detail` that names the exact cause:

| Code | When |
|---|---|
| `DRIVER_NOT_ELIGIBLE` | Driver not approved; vehicle not one of the driver's, not approved or of a category the operator type does not allow; a required driver or vehicle document not in force on the departure day (Addis Ababa) |
| `ROUTE_INCOMPATIBLE` | Unknown version, route not `ACTIVE`, not its current version, or departure outside the route's service windows (Addis Ababa time, both ends included) |
| `SEATS_EXCEED_CAPACITY` | More seats than the vehicle is approved for |
| `COLLECTION_LOCATION_INVALID` | The service locations break a rule above |
| `INVALID_DEPARTURE_POLICY` | Departure not in the future or more than 30 days ahead; wrong condition or deadline |
| `JOURNEY_CONFLICT` | Another active ride of the driver or of the vehicle overlaps, counting 15 minutes after each planned arrival |
| `FARE_NOT_AVAILABLE` | The full route or a section of the ride has no fare |

**Recurring schedules** — `POST /v1/driver/recurring-schedules` **(I)**

```json
{
  "vehicleId": "0193…", "routeVersionId": "0193…",
  "daysOfWeek": [1, 2, 3, 4, 5], "departureTime": "07:00",
  "seatsOffered": 4, "paymentMethods": ["CASH"],
  "validFrom": "2026-12-28", "validUntil": "2027-06-30",
  "returnTrip": { "routeVersionId": "0194…", "departureTime": "17:30" }
}
```

- `daysOfWeek` are ISO weekdays (Monday = 1); `departureTime` is `HH:mm` in Addis Ababa. Optional: `serviceLocations`, `enRouteBookingEnabled`, `blockPickupEnabled`, `bookingCutoffMinutes`, `validFrom` (default today), `validUntil` (inclusive), `returnTrip`. The return shares days, vehicle, seats and payment, and serves every location of its own route.
- The publish rules are checked when it is created: eligibility on `validFrom`, seats, route, locations, and service windows on every chosen weekday.
- **Schedule** = `{id, status: ACTIVE|PAUSED|ENDED, route, routeVersionId, vehicle, daysOfWeek, departureTime, seatsOffered, paymentMethods, enRouteBookingEnabled, blockPickupEnabled, bookingCutoffMinutes, validFrom, validUntil?, pairedScheduleId?, nextRides:[{rideId, departureAt, status}], lastSkipReason?}`. `nextRides` holds the rides that have not departed, cancelled ones included. `lastSkipReason` is the error code of the first coming day that could not be published in the latest round, or `INTERNAL_ERROR`.
- Rides for today and the next 14 days are published at once, then hourly (technical design §11.2). A cancelled day is not published again.
- `PATCH` `{daysOfWeek?, departureTime?, seatsOffered?, validUntil?, status?}` affects only rides that do not exist yet; existing rides are cancelled one by one. `ENDED` is final (`INVALID_STATE` afterwards). Resuming a paused schedule needs an eligible driver and vehicle.

### 3.11 En-route booking driver decision

Joining a ride on its way always needs the driver's acceptance; nothing is added automatically. `enRouteBookingEnabled` on publish defaults to `true`. `driverResponseExpiresAt` ends at least 60 s before the pickup ETA. After the acceptance of a booking paid online, `holdExpiresAt` gives 2 minutes to pay, never past that ETA (TDR §8.3).

`GET /v1/driver/rides/{id}/requests` → requests that can still be answered, soonest pickup first:

```json
{
  "serverTime": "2026-12-08T04:25:00Z",
  "items": [ {
    "bookingId": "…", "firstName": "Hana", "seats": 2,
    "pickup": { "seq": 2, "placeId": "…", "nameEn": "…", "nameAm": "…" }, "dropoff": { "seq": 4, … },
    "payable": {…}, "paymentMethod": "CASH", "stopsAway": 2,
    "estimatedPickupAt": "2026-12-08T04:33:00Z", "expiresAt": "2026-12-08T04:27:00Z"
  } ]
}
```

- `POST /v1/driver/bookings/{bookingId}/accept` **(I)** `{}` → `{bookingId, status: "CONFIRMED"}` (`HELD` when it is paid online: the seat is booked once the passenger has paid). Everything is checked again. `PICKUP_NOT_REACHABLE`: the vehicle is less than 60 s away, has passed the stop, or its position is not known; the request has then ended as `EXPIRED` and its seats are free. `INVALID_STATE`: answered, withdrawn or expired before. `CASH_NOT_AVAILABLE`. `PAYMENT_METHOD_NOT_ALLOWED`: it was to be paid in cash, which the platform has switched off since.
- `POST /v1/driver/bookings/{bookingId}/reject` **(I)** `{ "reason"? }` (at most 300 characters) → `{bookingId, status: "REJECTED"}`. No penalty; the passenger is not shown the reason.
- Rejection and expiry release all seats exactly once. `DETOUR_LIMIT_EXCEEDED` is reserved for exact pins: passengers get on and off at the route's own stops, so there is no detour.

### 3.12 WebSocket topics

STOMP 1.2 over WebSocket at `/ws`, text frames. The `CONNECT` frame carries `Authorization: Bearer <access token>`; a token in the address is ignored. Without a valid `CONNECT` within 15 seconds the connection is closed. Heartbeats every 20 seconds.

| Destination | Subscriber | Payload |
|---|---|---|
| `/topic/rides/{rideId}/location` | The ride's driver, passengers with an active booking | `{lat, lng, headingDeg?, recordedAt}` |
| `/topic/rides/{rideId}/status` | The same | `{rideId, status, stopSeq?, at}`: the status changed or, with `stopSeq`, the vehicle reached or left that stop |
| `/user/queue/bookings` | Passenger | `{bookingId, rideId, status, at}` after each change of a booking's status |
| `/user/queue/en-route-requests` | Driver | `{bookingId, rideId, at}`: a request to join came in, or went away. Read §3.11 again |
| `/user/queue/route-alerts` | Passenger | *Later:* a matching ride was published for one of the passenger's route alerts |

- WebSocket messages are hints and can be lost: refetch the REST resource (`GET /v1/rides/{id}/live`) for the authoritative state, also after connecting again.
- The server authorises every `SUBSCRIBE`. Wildcards, other destinations and every frame other than `CONNECT`, `SUBSCRIBE`, `UNSUBSCRIBE` and `DISCONNECT` are refused. Clients cannot send.
- A refusal is an `ERROR` frame whose `message` header and body are a code (`UNAUTHENTICATED`, `FORBIDDEN`, `MALFORMED_REQUEST`, `INTERNAL_ERROR`), and the connection is closed with code `1002` and the same code as its reason. The frame can be missing when the server was still sending something else, so clients read the reason of the closing. Close code `4401`: the access token has expired; refresh it and connect again.
- A passenger who may no longer follow the ride stops receiving positions within 30 seconds, without a message.
- Whoever follows a shared trip on the website polls §2.7 instead.

### 3.13 Messages (notifications)

**Message** = `{id, type, category, title, body, target?, createdAt, read}`. `title` and `body` are written by the server in the user's language and time display at the time of reading. Ignore a `type` you do not know, and still show its text.

| `category` | Types | Can be turned off |
|---|---|---|
| `BOOKING` | `BOOKING_CONFIRMED`, `JOIN_ACCEPTED`, `JOIN_PAY_NOW`, `JOIN_DECLINED`, `JOIN_EXPIRED`, `SEAT_NOT_PAID`, `MONEY_BACK`, `MONEY_SENT`, `RIDE_CANCELLED`, `RIDE_NOT_OPERATED`, `CHAT_FROM_DRIVER`, `DRIVER_ARRIVING`, `DRIVER_HERE` | no |
| `DRIVING` | `JOIN_REQUESTED`, `SEAT_BOOKED`, `SEAT_CANCELLED`, `RIDE_NOT_OPERATED_DRIVER`, `CHAT_FROM_PASSENGER` | no |
| `ACCOUNT` | `DRIVER_APPROVED`, `DRIVER_CHANGES_REQUESTED`, `DRIVER_REJECTED`, `DRIVER_SUSPENDED`, `DOCUMENT_REJECTED`, `DOCUMENT_EXPIRING`, `DOCUMENT_EXPIRED`, `CASH_PAUSED`, `CASH_RESTORED`, `SUPPORT_ANSWERED`, `SUPPORT_CLOSED` (with the code of the case only), `REWARD_MONEY`, `REWARD_FREE_JOURNEYS`, `CREDIT_FOR_RIDE`, `CREDIT_FOR_INVITATION` | no |
| `ROUTE_ALERT` | `ROUTE_ALERT_MATCHED` | `routeAlerts` |
| `BOOKING` (repeating, §3.14) | `REPEAT_STARTED`, `REPEAT_DAYS_MISSED`, `REPEAT_PAUSED_NO_SHOWS`, `REPEAT_PAUSED_CHANGED`, `REPEAT_ENDED` | no |
| `DRIVING` (repeating, §3.14) | `REPEAT_SEAT_BOOKED`, `REPEAT_SEAT_ENDED` | no |
| `REMINDER` (§3.15) | `RIDES_TOMORROW`, `LEAVE_NOW`, `TRIPS_TOMORROW` | `reminders` |
| `NEWS` | later; off unless turned on | `news` |

- `target` = `{kind, id, query?}` says what a tap opens: `BOOKING`, `RIDE` (with `query.pickup`, `query.dropoff`, `query.seats`), `SAVED_ROUTE` (with `query.day`), `RECURRING_BOOKING`, `DRIVER_RIDE`, `DRIVER_APPLICATION`, `DRIVER_WALLET`, `DRIVER_REWARDS`, `RIDE_CREDIT`, `SUPPORT_CASE`, `CHAT` (`id` is the booking). A target that is gone answers `NOT_FOUND`; the message stays.
- `DRIVER_ARRIVING`: about 3 minutes before the vehicle gets to the passenger, by where it is. `DRIVER_HERE`: instead, when the driver said first that they are at the stop. One of the two per booking, or none when nobody knows where the vehicle is. The target is the booking.
- The two chat types say on which trip there is something to read, never what was written or by whom. Reading the chat marks them as read.
- A category that is off sends nothing to the phone; its messages still appear in the inbox.
- **Push** = `{title, body, data: {type, messageId, target}}`. Its text is general ("A ride for your alert is available"), without stop names, people, amounts or booking codes: it passes through Google's and Apple's servers and shows on a locked screen. The app reads the message itself after the tap.
- Users see messages for 12 months.

### 3.14 Repeating seat bookings

A passenger repeats a seat on a driver's recurring schedule. Every ride of the schedule on the chosen days gets a booking of its own, with its own code, payment and cancellation. The passenger agrees to a departure time and to a highest price per day; neither gets worse without asking again.

`repeatable: boolean` in Ride details (§3.4) and Booking (§3.5) says whether the ride belongs to an active schedule of another driver and this passenger does not repeat it yet. Booking also has `recurringBookingId?`.

`POST /v1/recurring-seat-bookings/preview`

```json
{ "rideId": "…", "pickupPlaceId": "…", "dropoffPlaceId": "…", "seats": 1, "daysOfWeek": 31 }
```

- `daysOfWeek`: bit 0 = Monday … bit 6 = Sunday, as in §3.4. Absent: all days of the schedule.
- → `{scheduleId, scheduleDays, daysOfWeek, departureTime, validUntil?, route, pickup, dropoff, vehicle, driver, seats, payablePerDay, days: [Day]}`. `departureTime` (`HH:mm`, Addis Ababa) is that of the schedule now, also when this ride was published before the driver changed it; `validUntil` is the last day of the schedule. `pickup.time` and `dropoff.time` are `HH:mm` and belong to `departureTime`. `days` has every day of the schedule, chosen or not; `payablePerDay` is the highest price of one of the chosen days. All prices in this section are for all seats of one day.
- **Day** = `{date, rideId?, bookingId?, bookingCode?, freeToCancel?, byHand?, state, reason?, payable?}`, soonest first, for the rides that exist (today and 14 days ahead) and have not left. `state`: `BOOKED`, `OPEN` (would be, or is about to be, booked), `SKIPPED`, `MISSED` with `reason` `FULL`, `OVERLAPPING_BOOKING`, `CASH_NOT_AVAILABLE` (also while the platform has cash off: repeating bookings take cash only, so none can be started then either), `OTHER_TIME` (published before the driver changed the time) or `NOT_AVAILABLE`. A booking the passenger made for that ride by hand counts as `BOOKED`, with `byHand: true`; pausing or ending never cancels it. `freeToCancel` (only with `BOOKED`): whether pausing or ending would cancel this day now. A day left over from an earlier repeating booking of the same schedule counts as booked by hand. `payable` is what a booked day costs, else the price now; it is absent when the ride cannot be booked at all or goes at another time.
- `INVALID_STATE`: the ride has no active schedule. `ALREADY_REPEATED` (409, with `recurringBookingId`): the passenger repeats this schedule. `VALIDATION_FAILED`: no chosen day is a day of the schedule. `RIDE_NOT_BOOKABLE`: one's own ride. `INVALID_STOPS`.

`POST /v1/recurring-seat-bookings` **(I)**

```json
{ "scheduleId": "…", "pickupPlaceId": "…", "dropoffPlaceId": "…", "seats": 1, "daysOfWeek": 31,
  "validUntil": "2027-03-31", "paymentMethod": "CASH",
  "agreedDepartureTime": "07:00", "agreedPayable": { "amountMinor": 12000, "currency": "ETB" } }
```

- `QUOTE_CHANGED`: the time of the schedule is not the agreed one, or a day costs more; ask for a preview again. Otherwise 201, with the days that could be booked booked already. That none of them could is no error.
- **RecurringSeatBooking** = `{id, status: ACTIVE|PAUSED|ENDED, pauseReason?: PASSENGER|NO_SHOWS|TIME_CHANGED|FARE_CHANGED, endReason?: PASSENGER|DRIVER|EXPIRED, scheduleId, scheduleDays, daysOfWeek, departureTime, validFrom, validUntil?, scheduleValidUntil?, route, pickup, dropoff, vehicle, driver, seats, paymentMethod, agreedPayable, proposal?, days: [Day], createdAt, version}`.
- `departureTime`, `pickup.time` and `dropoff.time` are those agreed to, also while paused. `proposal` = `{departureTime, pickupTime, dropoffTime, payablePerDay}`: what it would be now, while paused with `TIME_CHANGED` or `FARE_CHANGED`, and while paused for another reason if the time or the price has got worse meanwhile, because resuming needs a new agreement then too.
- While `PAUSED` or `ENDED`, `days` has only the coming days that are still `BOOKED`; when `ENDED`, only those it booked itself.
- `daysOfWeek` keeps only days of the schedule. `scheduleValidUntil` is the last day of the driver's schedule: with or without a `validUntil`, nothing is booked after it. `EXPIRED`: its last day or that of the schedule is over. `vehicle.plate` is there while a day is booked, never in a preview.
- `PATCH` `{status?, daysOfWeek?, validUntil?, agreedDepartureTime?, agreedPayable?}`. `validUntil: null` removes the end. Seats and stops cannot be changed: end it and repeat again.
  - **Pause, end, a day taken out, an earlier end:** the booked days concerned are cancelled as long as that is free (§3.5). A day that is no longer free to cancel stays `BOOKED` and is cancelled by itself, with its preview.
  - **Resume** (`status: ACTIVE`) books the coming days again. After `TIME_CHANGED` or `FARE_CHANGED` it needs `agreedDepartureTime` and `agreedPayable`, else `QUOTE_CHANGED`; after another pause only if what was agreed no longer holds. Both are refused (`VALIDATION_FAILED`) unless it is active afterwards. Added days or a later end that cost more than agreed: `QUOTE_CHANGED`. `ENDED` is final (`INVALID_STATE`).
- `PUT …/skips/{date}`: that day's booking is cancelled if there is one. `INVALID_STATE` when cancelling is no longer free or the day was booked by hand: cancel the booking itself. Cancelling a booked day in any way skips it, so it is not booked again. `DELETE` takes it back and books the day if seats are free. `VALIDATION_FAILED` for a day in the past, more than a year ahead or not one of the chosen days.
- Making or releasing several days sends one message, not one for each day.

### 3.15 Reminders

- `RIDES_TOMORROW`: at 19:00 in Addis Ababa, to every passenger with a confirmed booking the next day; one message however many. `TRIPS_TOMORROW`: the same for drivers with a published ride. The target is the booking (`BOOKING`) or the ride (`DRIVER_RIDE`); with several there is none, and the app opens the list by `type`.
- `LEAVE_NOW`: `walkMinutes` + 5 minutes before the pickup. For a ride on its way the estimate counts, not the plan, so it comes later when the vehicle is late (and earlier when it is early). Not sent when the passenger booked after that time. The target is the booking.
- Booking has `walkMinutes?` (0–60; absent: no `LEAVE_NOW`). A new booking takes that of the passenger's newest booking, 10 for the first one; a day of a repeating booking takes that of its last booked day. A `walkMinutes` that is left out counts as `null`. Settable while the booking is `CONFIRMED` (otherwise `INVALID_STATE`), also after the time of the reminder: with a shorter walk it can still come, but never twice; on a booked day of a repeating booking it also applies to its later days, booked already or not.
- Both belong to the category `REMINDER`.

### 3.16 Peak hours in the app

Peak hours belong to a route, and so to one direction (§2.9.1). None of these endpoints books, holds or publishes anything.

**`GET /v1/routes/{id}/peak`** → `{next?: {start, end, peopleLooking?}}`

- `next`: the peak window going on, or the next one until the end of tomorrow; absent without one. `NOT_FOUND` for a route that is not ACTIVE.
- `peopleLooking`: others who looked for a ride or have a route alert for that time and have no booking then. Absent below 3 (`condoride.demand.fewest-shown`), so that nobody can be made out. The caller is never counted. The number can be a minute old (`board-age`).

**`GET /v1/me/usual-ride`** → `{offer?: {ride: RideResult, seats, lastRodeAt}}`

- Taken from the completed rides of the last 14 days: the same stops, seats and time of day (± 30 minutes) on the next day of the same kind within 3 days, a working day after a working day and a weekend day after a weekend day. The same driver goes first, then the nearest in time. Rides already on their way are not offered.
- `ride` is as in Browse (§3.2), with the fare of now. The app opens the confirmation screen with it filled in; the passenger sees the fare and books with §3.5 like any other ride.
- Absent when nothing fits or the passenger already has a booking around that time.

**`GET /v1/driver/demand`** → `[{route, start, end, peopleWaiting, seatsShort, suggestedDepartureAt, estimate?: {riders, driverNet}}]`

- Peak windows of today and tomorrow that are short of seats, at most 3: routes the driver drove in the last 60 days first, then most seats short. Only with 3 people or more waiting, within the service hours of the route, when the driver has no trip that overlaps and may publish with an approved vehicle that day. Empty for everybody else, `403` without the role `DRIVER`.
- `suggestedDepartureAt`: the start of the window, or 45 minutes from now (`prompt-lead`) if that is later.
- `estimate`: the fares of `riders` over the whole route less commission, with `riders` the smaller of `seatsShort` and the seats of the vehicle. The app labels it as an estimate. Absent when the route has no fare for the vehicle.
- An invitation, not a dispatch: the driver opens the publishing form with route and time filled in, and decides. There is no message or push for it.

### 3.17 Rewards and ride credit

**DriverRewards — `GET /v1/driver/rewards`** (role `DRIVER`) = `{freeJourneys, programmes, awards}`:

- `freeJourneys`: `[{awardId, nameEn, nameAm, left, granted, maxPerJourney, expiresAt}]`. The next completed rides use them by themselves, those that end first first; commission above `maxPerJourney` is owed as usual.
- `programmes`: `[{id, nameEn, nameAm, metric, threshold, value, period, periodEndsOn?, reached, waiting, minRiders, peakOnly, routes, vehicleCategories, reward: {amount?, freeJourneys?, maxPerJourney?, validDays?}}]`. `value` is that of the period that runs now. `waiting`: reached, but the budget is used up; the reward comes when it is raised.
- `awards`: the latest, newest first: `[{id, nameEn, nameAm, amount?, freeJourneys?, status, at}]`.

**RideCredit — `GET /v1/wallet`** = `{balance, usable, offers, invitation?, canEnterCode, enteredCode?, history}`:

- `usable` is `false` until credit can be spent on rides paid online: the app says so instead of promising a discount.
- `offers` are the cashback campaigns that run now. A paid booking gets credit from one of them at most.
- `invitation` = `{code, amount, friendAmount, rides, invited, rewarded}`, absent while no campaign runs. Codes look like `CONDO-7KQ2M`; upper and lower case, spaces and the prefix do not matter when one is entered.
- `enteredCode` = `{amount, rides, ridesMade, rewarded}`.
- `history`: `[{id, type: CASHBACK|INVITED_SOMEBODY|WAS_INVITED|USED|EXPIRED|TAKEN_BACK, amount, at, expiresAt?}]`; the last three lower the balance.

**`POST /v1/referrals`:** within 30 days of signing up (`condoride.rewards.claim-within`), before the first ride, one code per person for good. Unknown code: `NOT_FOUND`. The own code, that of somebody one has invited, or of an account used on the same phone, a second code, somebody who is not new, or no campaign: `INVALID_STATE` with the reason in `detail`.

## 4. Error code catalogue (core)

| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Field errors in `errors[]`. Also a database check or not-null rule that validation missed (`errors` empty) |
| `MALFORMED_REQUEST` | 400 | Unreadable body, wrong parameter type or missing parameter |
| `IDEMPOTENCY_KEY_REQUIRED` | 400 | Missing or malformed `Idempotency-Key` on an (I) endpoint |
| `UNAUTHENTICATED` / `TOKEN_EXPIRED` | 401 | |
| `OTP_INVALID` / `OTP_EXPIRED` / `OTP_ATTEMPTS_EXCEEDED` | 400 | Sign-in code wrong (`attemptsRemaining`), past its 5 minutes, or locked after 5 wrong tries |
| `ACCOUNT_DISABLED` | 403 | The account is suspended or closed (sign-in and token refresh) |
| `INVALID_CREDENTIALS` / `MFA_REQUIRED` / `MFA_INVALID` | 401 | Staff sign-in: wrong email or password; MFA not enrolled yet; wrong or reused code (`attemptsRemaining`). An unusable `mfaToken` is `UNAUTHENTICATED` |
| `FORBIDDEN` / `NOT_OWNER` | 403 | Role or ownership check failed |
| `OWN_REQUEST` | 403 | Admin dual control: the requester cannot approve or reject (§2.9.7) |
| `NOT_FOUND` | 404 | Also returned for resources the caller may not see (avoids enumeration) |
| `IDEMPOTENCY_KEY_REUSED` | 409 | |
| `REQUEST_IN_PROGRESS` | 409 | The first request with this idempotency key has not finished |
| `METHOD_NOT_ALLOWED` / `NOT_ACCEPTABLE` / `UNSUPPORTED_MEDIA_TYPE` / `PAYLOAD_TOO_LARGE` / `PRECONDITION_FAILED` | 405 / 406 / 415 / 413 / 412 | HTTP-level errors |
| `SEATS_UNAVAILABLE`, `RIDE_NOT_BOOKABLE`, `BOOKING_CUTOFF_PASSED`, `INVALID_STOPS`, `DUPLICATE_ACTIVE_BOOKING`, `OVERLAPPING_BOOKING`, `JOIN_REQUEST_CLOSED` | 409 | Booking conflicts. `JOIN_REQUEST_CLOSED`: the passenger has already asked to join this ride. `INVALID_STOPS`: the ride does not collect and drop off at these places in this order |
| `BLOCK_PICKUP_NOT_AVAILABLE` | 409 | The driver cannot collect this passenger at the block (§3.5). Getting on at the stop is still possible |
| `ACCOUNT_IN_USE` | 409 | The account cannot be deleted yet; `open` says why (§2.1) |
| `ALREADY_REPEATED` | 409 | The passenger repeats this schedule already (`recurringBookingId`) (§3.14) |
| `QUOTE_EXPIRED`, `QUOTE_CHANGED` | 409 | Re-quote required. `QUOTE_EXPIRED` also for a quote that was already used; `QUOTE_CHANGED` for a cancellation preview that no longer holds, and for a repeating booking whose time or price has changed |
| `FARE_NOT_AVAILABLE` | 409 | No fare table entry or distance rule, or no commission rule, is in effect for the section at the pickup time |
| `CASH_NOT_AVAILABLE` | 409 | The driver may not take cash at the moment |
| `PAYMENT_METHOD_NOT_ALLOWED` | 409 | The ride does not accept this method, or the platform does not take it now |
| `DIGITAL_PAYMENT_REQUIRED`, `PASSENGER_RESTRICTED` | 403 | Passenger restrictions |
| `DRIVER_NOT_ELIGIBLE`, `VEHICLE_NOT_APPROVED`, `DOCUMENT_EXPIRED` | 403 | Driver capability failures |
| `SEATS_EXCEED_CAPACITY` | 422 | More seats offered than the vehicle is approved for |
| `ROUTE_INCOMPATIBLE`, `PICKUP_NOT_REACHABLE`, `DETOUR_LIMIT_EXCEEDED`, `PICKUP_DISTANCE_EXCEEDED` | 409 | Route/distance hard-filter failures. `PICKUP_NOT_REACHABLE`: joining a ride on its way comes too late for this stop, or the vehicle cannot be located |
| `JOURNEY_CONFLICT` | 409 | Conflicting driver journey commitment |
| `COLLECTION_LOCATION_INVALID`, `INVALID_DEPARTURE_POLICY` | 422 | Journey publication validation |
| `HOLD_EXPIRED`, `BOOKING_NOT_HELD`, `METHOD_UNAVAILABLE`, `PROVIDER_UNAVAILABLE` | 409 / 503 | Payment |
| `PREPAID_LIMIT_EXCEEDED`, `PAYOUT_BELOW_MINIMUM`, `PAYOUT_DESTINATION_COOLING_OFF` | 422 | Driver finance |
| `BOOKINGS_UNRESOLVED`, `INVALID_STATE` | 409 | Ride operations. `BOOKINGS_UNRESOLVED` lists `bookingIds`. `INVALID_STATE` is also a state-machine move that is not allowed (for example a route status change) and a unique natural key already in use (route `code`, community `slug`; with `errors[{field}]`). Any other unique, foreign-key or exclusion conflict with stored data is `INVALID_STATE` without `errors` |
| `FEATURE_DISABLED` | 403 | Flag-gated capability (for example wallet top-ups) |
| `RATE_LIMITED` | 429 | `Retry-After` header and `retryAfterSeconds` member |
| `REFERENCE_ALREADY_USED` | 409 | A transfer with this method and reference is recorded or waiting for approval (§2.9.8) |
| `INTERNAL_ERROR` / `SERVICE_UNAVAILABLE` | 500 / 503 | Unexpected failure; quote the `correlationId` to support |

## 5. Security requirements per endpoint

- Every `/v1` handler resolves the resource and checks ownership or relationship before acting:
  - a passenger may access only their own bookings, saved routes and route alerts;
  - a driver may access only their own rides, wallet and the manifests of their rides;
  - a passenger sees a driver's details only for a booked ride.
- Personal data in responses is minimal:
  - phone numbers only inside the contact window (product §20, §2.10);
  - what passenger and driver write only to the two of them, and to the safety desk when there is a report or a call for help about that trip (§2.9.10, §2.9.11);
  - masked plates in search results, with the full plate after booking;
  - a share link shows no phone number, no surname and no other passenger (§2.7);
  - no exact passenger pins in driver search lists, only the hub or the nearest landmark until booking is confirmed.
- Webhook endpoints accept only `POST` with a size limit. They never return internal details, and they are processed with a verify call.

---

**End of API Specification**
