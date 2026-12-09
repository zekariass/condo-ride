# Condo Ride — Technical Design Specification

**Document:** Technical architecture and engineering design
**Version:** 2.0
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions in the decision register
**Date:** 2026-12-07
**Initial market:** Addis Ababa, Ethiopia · **Currency:** ETB
**Related documents:** [Product requirements](CONDO_RIDE_PRODUCT_REQUIREMENTS.md) · [Database design](CONDO_RIDE_DATABASE_DESIGN.md) · [API specification](CONDO_RIDE_API_SPECIFICATION.md) · [Payments and financial architecture](CONDO_RIDE_PAYMENTS_AND_FINANCIAL_ARCHITECTURE.md) · [Regulatory and market review](CONDO_RIDE_ETHIOPIA_REGULATORY_AND_MARKET_REVIEW.md) · [Roadmap and decision register](CONDO_RIDE_ROADMAP_AND_DECISION_REGISTER.md)

Labels **[AGREED]**, **[VERIFIED]**, **[ASSUMPTION]**, **[RECOMMENDATION]** and **[OPEN D-xx]** have the meanings defined in the [README](README.md).

---

## 1. Instructions for the engineering team

1. The product requirements define *what*; this document defines *how* and the engineering quality bar. The database, API and payments documents are the detailed contracts — keep them in step with code (update the document in the same pull request as the change).
2. Build vertical slices in the roadmap order. Each milestone ends with working, tested, deployable software.
3. Prefer the technologies already in the repository (Section 2). Add a new technology only with a recorded reason.
4. Use a **modular monolith**. Do not introduce microservices, Kafka or a separate message broker without measured evidence (Section 23).
5. Validate provider capabilities (Chapa, ArifPay, SMS, maps) in their sandboxes before building on them. Do not infer gateway behaviour.
6. Never activate passenger credit, the passenger deposited wallet or deposited-fund withdrawals without the recorded regulatory decision.

## 2. Current repository assessment (2026-12-07)

The monorepo `condo-ride` contains three freshly generated projects and no business code yet.

| Project | Current state | Assessment |
|---|---|---|
| `condo-backend-api` | Spring Boot **4.2.0**, Java **25**, Maven wrapper. Starters: webmvc, websocket, security, oauth2-resource-server, validation, **jOOQ**, **Flyway** (PostgreSQL), **Quartz**, **data-redis**, actuator, restclient. Package `com.condoride.api`. Empty `application.yaml`. | A good fit for this design. Notable choices: **jOOQ instead of JPA** (good for ledger SQL, conditional updates, row locking and PostGIS SQL); **Quartz** is available for durable, clustered scheduling; **OAuth2 resource server** implies JWT validation. Missing: PostGIS/JTS binding, OpenAPI generation, Testcontainers, Spring Modulith, a local `docker-compose`. |
| `condo-mobile` | Expo SDK **58**, Expo Router, React Native **0.88**, React 19.3, TypeScript 6; template screens only. Its `AGENTS.md` requires reading versioned Expo docs before using any API. | Fits the "one app, two roles" design. Missing: maps, location/background tasks, notifications, secure storage, i18n, data fetching/caching, offline queue, Ethiopian calendar/time utilities. |
| `condo-website` | Next.js **16.5.1**, React 19.3, Tailwind 4; template page only. | Its role is not defined. **[RECOMMENDATION, OPEN D-15]** Use it for the **public site**: landing pages, driver recruitment, legal pages (terms, privacy), payment return pages, and the **trip-sharing web page**. Create a separate **`condo-admin`** Next.js app for the operations console, deployed on a separate hostname with staff-only authentication. |
| Root | Root `.gitignore`; no workspace tooling, CI or infrastructure files. | Add: `docs/` (this set), `infra/` (docker-compose, deployment manifests), `api/` (generated OpenAPI spec), CI workflows. Keep each app's own toolchain; do not add a JavaScript monorepo tool until shared TypeScript code justifies it. |

**Version note.** Spring Boot 4.2 / Java 25 and Expo SDK 58 are recent. Check that every library added (jOOQ codegen plugin, springdoc or equivalent, Spring Modulith, Testcontainers, MapLibre/react-native-maps, expo-location) is compatible with these versions before adoption, and pin versions.

## 3. Architecture goals and constraints

The system must be:

- **Correct** under concurrent bookings and financial operations.
- **Reliable** in poor connectivity: idempotent client retries, offline boarding, SMS fallback.
- **Secure and private** for identity, location, documents and money.
- **Auditable** for every financial, verification and administrative action.
- **Configurable** for fares, commission, policies, thresholds, matching weights and campaigns without deployment.
- **Extendable** from fixed corridors to segment inventory, in-progress joining and flexible pooling without schema rewrites.
- **Explainable** in matching, and never assigning without passenger acceptance. **[AGREED]**
- **Economical:** affordable to host and run for a pilot, with low per-request third-party costs and minimal foreign-currency SaaS dependencies.

## 4. Technology baseline

| Layer | Choice | Status / notes |
|---|---|---|
| Mobile (passenger + driver) | React Native, Expo SDK 58, Expo Router, TypeScript | In repo. Android-first testing. |
| Backend | Java 25, Spring Boot 4.2, Spring MVC (REST), Spring Security | In repo. |
| Data access | jOOQ (code generated from Flyway-migrated schema) | In repo. Do not add JPA alongside it. |
| Migrations | Flyway | In repo. |
| Database | PostgreSQL 17+ with PostGIS 3.5+ and `pg_trgm` | **[RECOMMENDATION]** Pin to the managed/host-supported versions. |
| Module boundaries + outbox | **Spring Modulith** (module verification, event publication registry as a transactional outbox) | **[RECOMMENDATION]** Adopt if compatible with Boot 4.2; otherwise implement the outbox table described in Section 11. |
| Scheduling | Quartz with JDBC job store (clustered) | In repo. |
| Cache / transient state | Redis (latest driver locations, rate limits, short-lived caches, WebSocket fan-out) | In repo. Never authoritative for money, seats or eligibility. |
| Real-time | Spring WebSocket (STOMP), with push notifications and polling fallback | In repo. |
| Auth | Backend-issued JWT access tokens (asymmetric signing) + rotating refresh tokens; phone OTP | Resource-server starter in repo. See Section 20. |
| Routing / ETA / matrix | **Self-hosted OSRM or Valhalla on the OpenStreetMap Ethiopia extract** behind a `RoutingProvider` interface | **[RECOMMENDATION, OPEN D-23]** Lower cost and no foreign-currency per-request fees; validate accuracy on pilot corridors. |
| Places / geocoding | **Curated gazetteer** (communities, hubs, landmarks, aliases) in PostGIS as the primary source; third-party geocoder as fallback | **[RECOMMENDATION]** Street addressing is weak in Addis. |
| Map display (mobile) | `react-native-maps` (Google Maps on Android) or MapLibre with OSM tiles | **[OPEN D-23]** Decide after a device and cost test. |
| Admin web | Next.js (`condo-admin`) | New project (`D-15`). |
| Public web | Next.js (`condo-website`) | In repo. |
| Push | Expo push service or FCM/APNs direct, behind a `PushProvider` interface | |
| SMS / OTP | Local Ethiopian SMS aggregator behind an `SmsProvider` interface | **[OPEN D-24]** Validate delivery to both Ethio Telecom and Safaricom numbers, Amharic Unicode support and sender ID registration. |
| Payments | Chapa and ArifPay adapters behind `PaymentProvider` | **[AGREED]** See the payments document. |
| Object storage | S3-compatible storage for documents and photos, server-side encryption, signed URLs | |
| Observability | Structured JSON logs, Micrometer metrics, OpenTelemetry traces, error tracking | |
| API contract | OpenAPI 3.1 generated from the backend; TypeScript clients generated for mobile and admin | **[RECOMMENDATION]** |

## 5. High-level architecture

```text
 +-------------------------+   +-------------------------+   +------------------------+
 | Mobile app (Expo)       |   | condo-admin (Next.js)   |   | condo-website (Next.js)|
 | passenger + driver      |   | staff console, MFA      |   | public, trip-share page|
 | offline queue, i18n     |   |                         |   | payment return pages   |
 +-----------+-------------+   +------------+------------+   +-----------+------------+
             | HTTPS REST /v1, WebSocket     | HTTPS /admin/v1             | HTTPS /public/v1
             +---------------+---------------+-----------------------------+
                             |
                 +-----------v------------------------------------------+
                 | condo-backend-api  (Spring Boot modular monolith)     |
                 |  API layer -> application services -> domain modules  |
                 |  Outbox / event publication registry, Quartz jobs     |
                 +---+-----------+------------+-------------+-----------+
                     |           |            |             |
             +-------v---+ +-----v----+ +-----v------+ +----v-------------------------+
             | PostgreSQL| | Redis    | | Object     | | External adapters             |
             | + PostGIS | | locations| | storage    | | Chapa, ArifPay (payments)     |
             | source of | | rate lim.| | documents  | | OSRM/Valhalla (routing)       |
             | truth     | | ws fanout| |            | | SMS aggregator, Push (FCM/APNs)|
             +-----------+ +----------+ +------------+ +-------------------------------+
```

PostgreSQL is the single source of truth for users, rides, seats, bookings, requests, offers, ledger, liabilities, rewards and audit. Losing Redis loses only latest-location caches and rate-limit counters, which rebuild automatically.

**Deployment units (MVP):** one backend service (two or more instances behind a load balancer for availability), one worker profile of the same artifact (runs Quartz jobs and outbox consumers; can be co-located in the pilot), one PostgreSQL primary with point-in-time recovery, Redis, a routing engine container, and the two Next.js apps.

## 6. Backend modules

### 6.1 Module list and ownership

Each module owns its tables (in its own PostgreSQL schema, Section 6.3), exposes an application-service API and publishes domain events. Other modules never write to its tables.

| # | Module (package) | Owns | Phase |
|---|---|---|---|
| 1 | `identity` | Users, roles, OTP, sessions, devices, consents, staff users | MVP |
| 2 | `passenger` | Passenger profile, saved places, saved routes/alerts, trusted contacts, reliability | MVP |
| 3 | `driver` | Driver profile, onboarding, verification cases, documents, availability, presence, assistants (P2) | MVP |
| 4 | `fleet` | Vehicle categories, vehicles, owner authorisations, approved capacity | MVP |
| 5 | `geo` | Communities, memberships, places/hubs, aliases, service areas, corridors, corridor versions and stops; routing/geocoding adapters | MVP |
| 6 | `ride` | Recurring schedules, rides, ride stops, ride lifecycle, location trail | MVP |
| 7 | `booking` | Bookings, travellers, seat holds, recurring seat bookings, boarding, attendance, waitlist (P2) | MVP |
| 8 | `demand` | Searches, ride requests, dispatch batches, ride offers, matching and ranking | MVP |
| 9 | `pricing` | Fare tables, distance rules, commission rules, quotes, policies | MVP |
| 10 | `payment` | Payment intents, provider adapters, provider events, refunds, payouts, provider settlement imports | MVP |
| 11 | `ledger` | Accounts, journals, postings, balances, holds | MVP |
| 12 | `settlement` | Ride earnings, cash commission liabilities, allocations, cash positions and eligibility | MVP |
| 13 | `reward` | Driver programmes, progress, awards, waivers; passenger campaigns, promo lots, referrals | MVP |
| 14 | `notification` | Templates (AM/EN), preferences, inbox, push/SMS dispatch, delivery tracking | MVP |
| 15 | `safety` | Ratings, support cases, incidents, SOS, trip-share links, disputes | MVP |
| 16 | `admin` | Staff RBAC, audit log, approvals (dual control), feature flags, configuration | MVP |
| 17 | `reporting` | Read models and aggregates for analytics; **regulatory exports** (Transport Bureau/Ministry trip, vehicle, driver and GPS data sharing — REG-01/02; tax-authority driver-earnings exports — REG-13) with access logging | MVP (basic) |
| 18 | `credit` | Disabled module; schema only behind a kill switch | P3 |

### 6.2 Package layout (per module)

```text
com.condoride.api.<module>
  ├── api/            REST controllers, request/response DTOs (public HTTP contract)
  ├── application/    application services (transaction boundaries, authorisation checks)
  ├── domain/         entities/records, value objects, state machines, domain events, policies
  ├── infrastructure/ jOOQ repositories, provider adapters, Quartz jobs
  └── package-info.java  (module declaration; allowed dependencies)
```

Cross-module calls go through another module's `application` interfaces or through events, never through its repositories. If Spring Modulith is adopted, an `ApplicationModules.verify()` test enforces this.

### 6.3 Database schemas

One PostgreSQL database with one schema per module (`identity`, `passenger`, `driver`, `fleet`, `geo`, `ride`, `booking`, `demand`, `pricing`, `payment`, `ledger`, `settlement`, `reward`, `notification`, `safety`, `admin`, `reporting`, `credit`) plus `platform` (outbox, idempotency, processed events) and `quartz`. Foreign keys across schemas are allowed for referential integrity (for example `booking.bookings.ride_id → ride.rides.id`), but writes stay within the owning module. Details are in the database design.

## 7. Domain model summary

See the database design for full tables. The key relationships:

```text
User 1─* Role ── PassengerProfile / DriverProfile
DriverProfile 1─* DriverVehicleAuthorisation *─1 Vehicle *─1 VehicleCategory
Community 1─* Place(HUB/LANDMARK) ; Corridor 1─* CorridorVersion 1─* CorridorStop *─1 Place
RecurringSchedule 1─* Ride ; Ride 1─* RideStop ; Ride *─1 CorridorVersion, Vehicle, Driver
Ride 1─* Booking 1─* BookingTraveller ; Booking *─1 FareQuote
RecurringSeatBooking 1─* Booking (one per generated ride)
RideRequest 1─* RideOffer ; RideOffer 0..1─1 Ride ; RideRequest 0..1─1 Booking
PaymentIntent *─1 Booking|DriverDeposit|Settlement ; PaymentIntent 1─* ProviderEvent ; Refund *─1 PaymentIntent
LedgerJournal 1─* LedgerPosting *─1 LedgerAccount
Ride(cash, completed) 1─0..1 CommissionLiability 1─* SettlementAllocation
DriverRewardProgramme 1─* DriverRewardAward 1─* CommissionWaiver 1─1 Ride
```

## 8. State machines

All transitions run in backend application services, inside a database transaction that also writes a history row (actor, actor type, reason, correlation ID, timestamp) and an outbox event. Clients request transitions; they never set states.

### 8.1 Ride

States: `DRAFT`, `PUBLISHED`, `READY_TO_DEPART`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`, `NOT_OPERATED`.

| From → To | Trigger / actor | Preconditions | Side effects | Reversible |
|---|---|---|---|---|
| (new) → `DRAFT` | Driver saves without publishing; offer proposal | Approved driver | — | — |
| `DRAFT` → `PUBLISHED` | Driver publishes; system on accepted proposed offer; schedule generator | Driver approved, documents valid, vehicle approved, seats ≤ capacity, fare within band, departure in the future and within horizon | `RidePublished`; route alerts evaluated | Yes, to `CANCELLED` |
| `PUBLISHED` → `READY_TO_DEPART` | Driver "Ready" or system at T-15 min (configurable) | — | Manifest refreshed; passengers notified "driver getting ready" | No |
| `READY_TO_DEPART`/`PUBLISHED` → `IN_PROGRESS` | Driver "Start ride" | Not before T-30 min; every booking boarded, no-show or still pending (pending may board at later stops) | `RideStarted`; live tracking on | No |
| `IN_PROGRESS` → `COMPLETED` | Driver "Complete"; operations on behalf with evidence | Every booking is `COMPLETED`, `NO_SHOW` or `CANCELLED`; cash collection recorded for each cash booking | `RideCompleted` → earnings, liabilities, waivers, reward progress, cashback | No (corrections via adjustments) |
| `PUBLISHED`/`READY_TO_DEPART` → `CANCELLED` | Driver, operations, system (driver suspended) | Not started | All active bookings cancelled with driver-fault refunds; driver reliability event | No |
| `PUBLISHED`/`READY_TO_DEPART` → `NOT_OPERATED` | System at the minimum-occupancy deadline (driver declined to operate) or at departure + grace with no start | — | Bookings cancelled without passenger fault; refunds | No |
| `IN_PROGRESS` (stale) | Not completed by planned arrival + 3 h | — | Operations alert; **no automatic completion** (protects cash-liability accuracy) | — |

**Bookability** (computed): `PUBLISHED` or `READY_TO_DEPART`, `now < booking_cutoff_at`, free seats ≥ requested. In P2, `IN_PROGRESS` with joining enabled and a pickup stop still ahead.

**Discovery filters** (computed, never stored as states) **[AGREED]**: Newly published (`published_at > now − N h`), Scheduled (`departure_at > now + departing_soon_window`), Departing soon (`departure_at ≤ now + window`), On the way (P2), Available seats (`seats_total − seats_reserved ≥ n`).

### 8.2 Booking

The booking `status` tracks reservation and attendance only. Payment, cash collection and refunds have their own fields and tables. **[AGREED]**

States: `HELD`, `PENDING_DRIVER_APPROVAL` (optional; off by default), `CONFIRMED`, `BOARDED`, `COMPLETED`, `NO_SHOW`, `CANCELLED`, `EXPIRED`, `REJECTED`.

| From → To | Trigger | Notes |
|---|---|---|
| (new) → `HELD` | Passenger chooses a digital/wallet method | Seats reserved; `hold_expires_at = now + 10 min` |
| (new) → `CONFIRMED` | Passenger chooses cash and the driver is cash-eligible | Seats reserved; cash eligibility checked in the same transaction |
| `HELD` → `CONFIRMED` | Payment verified | `BookingConfirmed` |
| `HELD` → `EXPIRED` | Hold-expiry job | Seats released exactly once |
| `EXPIRED` → `CONFIRMED` | Late payment success and seats still free | Otherwise automatic refund (Section 8.4) |
| `HELD`/`CONFIRMED` → `PENDING_DRIVER_APPROVAL` → `CONFIRMED`/`REJECTED` | Optional per-ride approval | Rejection triggers a full refund |
| `CONFIRMED` → `CANCELLED` | Passenger, driver (ride cancelled), operations, system | Cancellation policy computes the refund; seats released |
| `CONFIRMED` → `BOARDED` | Driver/assistant verifies PIN/QR (online or offline) | Offline events carry device time and are accepted if within the ride window |
| `CONFIRMED` → `NO_SHOW` | Driver after the grace period at the pickup stop | Driver must be within a configured distance of the stop (location check), else flagged for review |
| `BOARDED` → `COMPLETED` | Ride completion (or drop-off confirmation in P2) | Cash booking requires `cash_collection_status ∈ {COLLECTED, NOT_COLLECTED}` |

Payment status (`payment_status`): `NOT_REQUIRED` (cash), `PENDING`, `PAID`, `PARTIALLY_REFUNDED`, `REFUNDED`, `FAILED`.
Cash collection status: `NOT_APPLICABLE`, `PENDING`, `COLLECTED`, `NOT_COLLECTED`, `DISPUTED`.

### 8.3 Ride request and ride offer

Request states: `OPEN`, `OFFERED`, `ACCEPTED`, `FULFILLED`, `CANCELLED`, `EXPIRED`.

```text
OPEN ──(first pending offer)──> OFFERED ──(passenger accepts)──> ACCEPTED ──(booking CONFIRMED)──> FULFILLED
 │                                │  ▲                              │
 │                                │  └──(all offers expired/withdrawn)                │
 │                                │                                 └─(booking failed/expired)─> OFFERED/OPEN (if not expired)
 └──────────────── passenger cancels ──> CANCELLED ;  expiry job ──> EXPIRED
```

Offer states: `PENDING`, `ACCEPTED`, `DECLINED`, `WITHDRAWN`, `EXPIRED`, `SUPERSEDED`, `FAILED`.

Rules:

- An offer stores an immutable snapshot (vehicle, corridor version, pickup/drop-off, departure, seats, fare quote, expiry) and either `ride_id` (existing ride) or the proposed ride fields.
- Acceptance (single transaction, locking the request row `FOR UPDATE`): request in `OPEN`/`OFFERED` and not expired → offer `PENDING` and not expired → revalidate the driver (approved, documents valid, cash-eligible if cash), vehicle, seats and fare → if proposed, create and publish the ride → create the booking (`HELD` or `CONFIRMED`) → request `ACCEPTED` → other pending offers `SUPERSEDED`. Any failure marks the offer `FAILED` with a reason and returns refreshed alternatives.
- A driver may have at most one pending offer per request, and a configurable maximum of concurrent pending offers overall (default 3), so they cannot over-commit seats.
- Idempotency: accepting the same offer twice with the same key returns the same booking.

### 8.4 Payment intent

States: `CREATED`, `PENDING`, `SUCCEEDED`, `FAILED`, `EXPIRED`, `CANCELLED`. Verification sources: `WEBHOOK`, `POLL`, `RECONCILIATION`. A `SUCCEEDED` intent for an `EXPIRED` booking triggers late-confirmation handling: confirm if seats are free, otherwise refund automatically. Full detail is in the payments document.

### 8.5 Commission liability

`OPEN` → `PARTIALLY_SETTLED` → `SETTLED`; `OPEN`/`PARTIALLY_SETTLED` → `REVERSED` (ride invalidated or dispute upheld) or `WRITTEN_OFF` (finance approver, dual control).

### 8.6 Driver verification

`APPLICANT` → `SUBMITTED` → `UNDER_REVIEW` → `APPROVED` | `CHANGES_REQUESTED` (→ `SUBMITTED`) | `REJECTED`. `APPROVED` → `SUSPENDED` (document expiry, safety, finance) → `APPROVED`. Any state → `DEACTIVATED`. Vehicles follow the same pattern independently.

## 9. Search, matching and dispatch

### 9.1 Principles

- Three paths, one engine **[AGREED]**: Browse and Find me a ride share the candidate generator; Find me a ride adds ranking explanations and driver dispatch; Request a ride reuses dispatch with a longer expiry.
- Recommendation is not assignment **[AGREED]**.
- Hard filters run before scoring; a score never overrides a failed eligibility, safety, capacity, cutoff or detour rule.
- Every result carries a candidate type: `PUBLISHED_RIDE`, `DRIVER_OFFER` (concrete, from a driver), and for display only `DRIVERS_BEING_ASKED` (a count, no identities).

### 9.2 Place resolution

1. Origin and destination arrive as `placeId` or as a point (`lat,lng`).
2. For a point, find candidate hubs within the passenger's walking distance: `ST_DWithin(place.location, :point, :maxWalkMeters)` on `geography`, ordered by distance (GiST index).
3. Walking distance is straight-line × a configurable detour factor (default 1.3) in MVP; routed walking distance in P2.

### 9.3 Published-ride candidate generation (fixed corridors)

```sql
-- conceptual; implemented with jOOQ
SELECT r.id, ps.seq AS pickup_seq, ds.seq AS dropoff_seq, ...
FROM ride.rides r
JOIN ride.ride_stops ps ON ps.ride_id = r.id AND ps.place_id = ANY(:originHubIds) AND ps.pickup_allowed
JOIN ride.ride_stops ds ON ds.ride_id = r.id AND ds.place_id = ANY(:destHubIds) AND ds.dropoff_allowed
WHERE r.status IN ('PUBLISHED','READY_TO_DEPART')
  AND ps.seq < ds.seq
  AND ps.planned_departure_at BETWEEN :windowStart AND :windowEnd
  AND r.booking_cutoff_at > now()
  AND r.seats_total - r.seats_reserved >= :seats
  AND (:category IS NULL OR r.vehicle_category_code = :category)
  AND (:payment <> 'CASH' OR (r.cash_allowed AND driver_cash_eligible(r.driver_id)))
```

Indexes: `ride_stops (place_id, planned_departure_at)` and a partial index on `rides (status, departure_at) WHERE status IN ('PUBLISHED','READY_TO_DEPART')`.

Time semantics: *leave after* — pickup ≥ window start; *arrive by* — planned arrival at drop-off ≤ target; *around* — |pickup − target| ≤ half window.

### 9.4 Ranking (Find me a ride; also the default Browse sort)

`score = Σ wᵢ · sᵢ`, each `sᵢ ∈ [0,1]`. Weights live in configuration (`matching.weights.*`), are versioned, and the version is stored with each search for analysis.

| Factor | Signal `sᵢ` | Default weight |
|---|---|---|
| Time fit | `1 − min(|pickup − target| / halfWindow, 1)` | 0.30 |
| Origin walk | `1 − min(walk_o / maxWalk, 1)` | 0.20 |
| Destination walk | `1 − min(walk_d / maxWalk, 1)` | 0.15 |
| Fare | `(maxFare − fare) / (maxFare − minFare)` within the result set (1 if all equal) | 0.15 |
| Reliability | Bayesian on-time rate: `(onTime + α) / (rides + α + β)`, prior α=8, β=2, so new drivers are not penalised | 0.10 |
| Occupancy fill | Rewards rides close to their minimum occupancy or with confirmed passengers (helps rides operate) | 0.10 |

Each result returns `reasons[]` (for example `PICKUP_IN_WINDOW`, `WALK_250M`, `CHEAPEST`, `FILLS_MINIMUM`) and `tradeOffs[]` (for example `LEAVES_12_MIN_LATER`). Ties are broken by earlier departure, then a stable random seed per search, to avoid always favouring the same driver. **[AGREED fairness]**

### 9.5 Driver dispatch (instant requests from Find me a ride, and scheduled requests)

**Eligibility filters (all must pass):** driver `APPROVED` with valid documents; instant-matching opt-in (instant) or request-notification opt-in (scheduled); not on another conflicting ride; has an approved vehicle with capacity ≥ seats and an allowed category; cash-eligible if the passenger chose cash; under notification cooldown and request limits; not blocked by or blocking the passenger.

**Instant (presence-based):**

1. Candidates from `driver.driver_presence` where `state = 'AVAILABLE'` and `updated_at > now − 3 min` and `ST_DWithin(location, :pickupPoint, :instantRadius)` (default 4 km).
2. Direction compatibility: if the driver set an intended destination, require `angle(driver→intendedDest, pickup→passengerDest) ≤ 60°` **or** the passenger destination within a 1.5 km buffer of the driver's intended route. If no intended destination is set, the driver is treated as free-roaming and eligible.
3. ETA from the routing matrix for the top 20 by straight-line distance; drop candidates with ETA above the configured maximum (default 15 min).
4. Notify the best K (default 5) at once (batch), with a response window (default 90 s). If there are no offers, send a second batch, up to the request expiry.

**Scheduled (availability-based):** candidates whose availability windows overlap the requested window, whose service area or corridor covers the origin and destination, and who pass eligibility; ranked by corridor match and reliability; notified in batches (default 10) and listed in the driver request inbox.

**Anti-spam:** a per-driver cooldown per passenger (default 10 min), a maximum of notifications per hour (default 20), and deduplication by `(request_id, driver_id)`.

**Offer pricing:** the system computes a reference fare (fare table if the pair matches a corridor, otherwise the distance rule). The driver can adjust within the band. The passenger sees only the final quote.

### 9.6 Revalidation at acceptance

Re-check: ride bookable or offer pending and unexpired; driver and vehicle eligible; seats free (conditional update); fare quote not expired, re-quoting if it is, and requiring consent if the fare increased; cash eligibility under lock. Stale results fail gracefully with refreshed alternatives. **[AGREED]**

### 9.7 In-progress joining (P2)

Uses corridor geometry: `ST_LineLocatePoint(route, pickup) > currentFraction + safetyMargin`; seat free on the remaining segment (requires segment inventory); added time from the routing provider within the detour policy; driver confirmation.

### 9.8 Flexible pooling and clustering (P3)

Insertion heuristics over route matrices with time windows, capacity and maximum-detour constraints; bounded runtime; benchmarked on recorded pilot demand. A grouped proposal is never confirmed until the driver commits and each passenger accepts. **[AGREED]**

### 9.9 Corridor overlap for route alerts and admin demand analysis (MVP)

For saved routes and open requests, a ride matches if both the origin and destination lie within a buffer (default 800 m) of the corridor geometry and `ST_LineLocatePoint(origin) < ST_LineLocatePoint(destination)`. This also powers the admin "request clusters" view.

## 10. Seat inventory and booking consistency

- **MVP model: whole-ride capacity.** `rides.seats_total` (≤ approved capacity) and `rides.seats_reserved`, with `CHECK (seats_reserved BETWEEN 0 AND seats_total)`.
- **Atomic reservation** via a conditional update, which needs no explicit lock and is safe under concurrency:

```sql
UPDATE ride.rides
   SET seats_reserved = seats_reserved + :n, version = version + 1
 WHERE id = :rideId
   AND status IN ('PUBLISHED','READY_TO_DEPART')
   AND booking_cutoff_at > now()
   AND seats_reserved + :n <= seats_total
RETURNING seats_reserved;
-- 0 rows => SEATS_UNAVAILABLE or NOT_BOOKABLE
```

- **Release exactly once:** release happens in the same transaction as the booking transition from an active state (`HELD`, `CONFIRMED`, `PENDING_DRIVER_APPROVAL`) to an inactive one. The transition uses `UPDATE … WHERE status IN (active) RETURNING`, so a duplicate cancel finds no row and releases nothing.
- **Seat holds** expire through a Quartz job every 30 seconds (`HELD` and `hold_expires_at < now()`), processed in small batches with `FOR UPDATE SKIP LOCKED`.
- **Duplicate booking guard:** a partial unique index on `(ride_id, booker_user_id)` where the status is active.
- **Segment inventory (P2):** bookings already store `pickup_seq` and `dropoff_seq`. P2 adds `ride.ride_segment_inventory(ride_id, segment_seq, seats_reserved)` and reserves across `[pickup_seq, dropoff_seq)` with ordered row locks.
- **Idempotency keys** are required on booking creation, cancellation, offer acceptance and payment initiation (API specification §1.4).
- Seat numbers are not assigned; capacity units only. **[AGREED]**

## 11. Background processing and events

### 11.1 Transactional outbox

Every state change that has side effects writes an event in the same transaction:

- With Spring Modulith: `@ApplicationModuleListener` handlers and the JDBC event publication registry, which persists events and republishes incomplete ones.
- Without it: `platform.outbox_events(id, aggregate_type, aggregate_id, event_type, payload jsonb, occurred_at, available_at, attempts, published_at, last_error)`, polled by a worker using `FOR UPDATE SKIP LOCKED`.

Consumers are idempotent: `platform.processed_events(consumer, event_id)` has a primary key on both columns, and financial consumers additionally use ledger idempotency keys.

### 11.2 Scheduled jobs (Quartz, clustered JDBC store)

| Job | Frequency | Notes |
|---|---|---|
| Recurring ride generation | Hourly | Idempotent via `UNIQUE (schedule_id, occurrence_date)`; also generates recurring seat bookings |
| Seat-hold expiry | 30 s | |
| Request/offer expiry and next dispatch batch | 15 s | |
| Ride transitions (ready-to-depart, minimum-occupancy deadline, not-operated, stale ride alerts) | 1 min | |
| Reminders | 1 min | |
| Payment status polling for `PENDING` intents | 1 min with backoff | Covers missed webhooks |
| Provider settlement import and reconciliation | Daily (configurable) | |
| Payout batch | Weekly (configurable) | Requires finance approval above a threshold |
| Cash position recompute (safety net) | Hourly | Recomputes from liabilities; alerts on drift |
| Reward period close and award issuance | Hourly / at period end | |
| Document expiry reminders and suspension | Daily | |
| Location trail retention purge | Daily | |
| Analytics aggregates | Hourly / daily | |

### 11.3 Event catalogue (initial)

`RidePublished`, `RideReadyToDepart`, `RideStarted`, `RideCompleted`, `RideCancelled`, `RideNotOperated`, `ScheduleInstancesGenerated`, `BookingHeld`, `BookingConfirmed`, `BookingCancelled`, `BookingExpired`, `PassengerBoarded`, `PassengerNoShow`, `CashCollectionRecorded`, `CashCollectionDisputed`, `RideRequestCreated`, `RideRequestDispatched`, `RideOfferSubmitted`, `RideOfferAccepted`, `RideOfferDeclined`, `RideOfferExpired`, `RideRequestFulfilled`, `RideRequestExpired`, `DriverAvailabilityChanged`, `DriverApproved`, `DriverSuspended`, `DriverDocumentExpiring`, `DriverDocumentExpired`, `PaymentSucceeded`, `PaymentFailed`, `RefundCompleted`, `PayoutCompleted`, `PayoutFailed`, `DriverDepositPosted`, `CommissionLiabilityCreated`, `CommissionLiabilitySettled`, `DriverCashEligibilityChanged`, `DriverRewardQualified`, `DriverRewardAwarded`, `CommissionWaived`, `PassengerRewardAwarded`, `PassengerRewardReversed`, `SosTriggered`, `IncidentReported`.

Each event has `eventId` (UUID), `type`, `version`, `occurredAt`, `aggregateId`, `correlationId`, `actor` and a payload. Treat event schemas as versioned contracts.

## 12. Pricing engine

- **Inputs:** corridor version and stop pair (or two points), vehicle category, seats, departure time, campaign context and the passenger's promotions.
- **Reference fare:** fare-table entry for (fare table version, from stop, to stop, category) → else the distance rule `max(min, base + perKm·km + perMin·min)` capped at the maximum → driver adjustment within the band → rounding to the configured step.
- **Discounts:** driver-funded (reduce the fare) and platform-funded (reduce what the passenger pays, not the driver's fare or the commission base) **[RECOMMENDATION, D-09]**.
- **Commission:** the matching `commission_rules` row by priority (driver programme > corridor > category > global) and effective date; `rate_bps` and/or `fixed_minor` on the configured base; optional tax lines (`D-14`).
- **Quote:** stored in `pricing.fare_quotes` with a full breakdown (`lines jsonb`), rule versions and expiry (default 10 minutes). The booking copies the totals and references the quote **[AGREED snapshot]**.
- **Money:** `bigint` minor units (santim), with currency on every amount. Integer arithmetic only; percentages are basis points; rounding is half-up to the configured step and documented in tests.

## 13. Financial architecture (summary)

The full design is in the payments document. Key decisions:

- Double-entry, append-only ledger; balances materialised and reconciled. **[AGREED principles]**
- Separate accounts for passenger deposited balance, passenger promotional balance, driver prepaid balance, driver earnings payable, driver commission receivable, booking funds held, gateway clearing per provider, platform revenue, incentive expense, taxes and payout clearing.
- Gateway payments are captured at booking and held as a liability until completion or refund.
- Cash commission liabilities are created at ride completion, settled FIFO from three sources, and drive the cash-eligibility row (`settlement.driver_cash_positions`), which is locked during cash booking confirmation.
- Payouts of driver earnings go through the provider payout API or a manual bank batch.

## 14. Rewards engine

- **Driver reward types** are restricted at the database level: `CHECK (reward_type IN ('CASH_REWARD','COMMISSION_FREE_JOURNEY'))`. **[AGREED]**
- **Progress:** the `RideCompleted` consumer evaluates the active programmes the driver is eligible for, inserts `driver_reward_qualifying_rides (programme_id, ride_id)` (primary key prevents double counting), increments progress for the period key, and issues an award when the threshold is met: `UNIQUE (programme_id, driver_id, period_key)`.
- **Budget:** award issuance decrements the programme budget with a conditional update (`budget_used + amount ≤ budget`); if exhausted, the award is not issued and the programme pauses.
- **Waiver:** at completion, *before* commission posting, the settlement service selects an available `COMMISSION_FREE_JOURNEY` award (oldest expiry first) under `FOR UPDATE`, writes `commission_waivers (award_id, ride_id UNIQUE)` and posts zero commission for that ride (capped by `max_waiver_minor` if set; any remainder is charged normally).
- **Reversal:** if a ride is later invalidated, its qualifying-ride row is marked reversed, progress is decremented, and an already issued award is reversed only if the programme's reversal policy says so (default: reverse unpaid cash rewards; restore waivers).
- **Passenger campaigns** use the same idempotent pattern with `promo_credit_lots`.

## 15. Real-time tracking

- **Driver location** is sent only while the driver is `AVAILABLE` (presence) or on an active ride. Interval: 15 s when moving on a ride, 30–60 s when available, with no send when stationary. Updates are batched over HTTPS (or WebSocket when connected) to keep data use low.
- **Mobile:** foreground location during rides, plus an Android foreground service for background updates (`expo-location` with `expo-task-manager`; verify the SDK 58 APIs). The driver is clearly informed when location is shared.
- **Storage:** latest location in Redis (`GEOADD`, with a TTL) plus `driver.driver_presence` updated at most every 30 s for matching; ride trail points in `ride.ride_location_points` (monthly partitions), sampled at 30 s. **[ASSUMPTION]** Retained for 90 days, then aggregated or deleted (`D-21` data retention).
- **Fan-out:** passengers on the ride and trip-share viewers subscribe to `/topic/rides/{id}/location`; the server authorises each subscription by booking or share token. With more than one backend instance, fan-out goes through Redis pub/sub (or a STOMP broker relay when justified).
- **Fallback:** if the WebSocket connection fails, poll `GET /v1/rides/{id}/live` every 10–15 s. Push notifications carry important state changes. WebSocket delivery is never the source of truth.

## 16. Notifications

- Templates are keyed by `(event, channel, language)`, with placeholders for both Ethiopian and international time formats.
- Dispatch goes through the outbox → notification module → channel adapters (push, SMS, in-app), with per-message delivery records and retries.
- **Channel policy:** in-app always; push for all user-facing events; SMS for critical events or when push is undeliverable (no valid token, or the device has been inactive for more than 7 days). SMS cost is tracked per event type.
- Nothing is sent before the transaction commits (the outbox guarantees this).

## 17. Mobile application architecture

- **Structure:** Expo Router with route groups `(auth)`, `(passenger)`, `(driver)` and a role switch; the driver group is enabled only for approved drivers (the server-provided capabilities list drives this).
- **Data layer:** a generated TypeScript API client; TanStack Query (or equivalent) for caching with persisted cache for reference data; secure token storage (`expo-secure-store`).
- **Offline queue:** driver actions (board, no-show, cash collected, complete, location batch) are stored locally with an idempotency key and device timestamp and replayed in order. The server accepts them if they are consistent with the ride state and the timestamps are plausible.
- **Offline boarding:** before departure, the manifest includes, per booking, a boarding PIN and a QR payload signed by the server (`bookingId`, `rideId`, `seats`, `exp`, Ed25519 signature). The driver app verifies the signature offline with the server's public key.
- **i18n:** all strings externalised (Amharic and English in MVP); Ethiopic fonts verified on low-end devices; numbers, currency (`ETB 120` / `120 ብር`) and dates through a single formatting utility.
- **Ethiopian time and calendar:** one well-tested utility. Ethiopian hour = `(hour24 − 6) mod 12` (0 shown as 12), with day-period words (ጠዋት morning, ከሰዓት afternoon, ማታ evening, ሌሊት night). Ethiopian-calendar conversion uses a vetted algorithm (13 months; the new year falls on 11 or 12 September depending on the leap year), with unit tests against reference dates. The backend never stores Ethiopian-format times.
- **Payments UX:** open the provider checkout URL in an in-app browser (`expo-web-browser`); on return, poll the backend for verification. Never treat a return URL as success. Show "Waiting for telebirr confirmation…" with a timeout consistent with the seat hold.
- **Low-data mode:** static map snapshots or a text-only list instead of live tiles; reduced polling.
- **Release:** EAS Build; OTA updates (`eas update`) for JavaScript fixes; a minimum supported version is enforced via `/v1/app-config`.

## 18. Admin console and public website

- **`condo-admin`:** separate hostname, staff authentication with MFA (TOTP), short sessions, optional IP allowlisting for finance roles. It uses `/admin/v1` endpoints only. Every page that shows personal data logs access.
- **`condo-website`:** public pages, terms and privacy in Amharic and English, driver recruitment, payment return landing (deep link back to the app), and the trip-share page `/(share)/t/{token}`, which shows the live map, driver first name, vehicle and ETA, and expires at ride end.

## 19. Maps, routing and places

- **Interfaces:** `RoutingProvider` (route, ETA, matrix), `GeocodingProvider` (search, reverse), `MapTileProvider` (client configuration). Provider DTOs stay in adapters.
- **[RECOMMENDATION]** Self-host OSRM (car profile) or Valhalla on the OSM Ethiopia extract, refreshed monthly. Validate ETAs on pilot corridors at peak hours against real trips, and apply corridor-level time-of-day multipliers learned from ride trails (P2).
- **Corridor geometry:** created by operations, routed by the provider, adjusted by hand where needed, and stored as `geography(LineString)` in a corridor version with stop offsets.
- **jOOQ and PostGIS:** **[ASSUMPTION — verify]** the open-source jOOQ edition does not provide built-in PostGIS types. Use a custom `Binding` to JTS `Geometry` (WKB), or keep spatial predicates in SQL fragments and views. Use `geography` for distance predicates in metres and `geometry` (SRID 4326, or a projected SRID such as UTM 37N) for line-locate operations.
- **Failure handling:** if routing is unavailable, fixed-corridor search still works (planned stop times exist); instant dispatch falls back to straight-line ETA with a clear "approximate" label. ETAs are never fabricated as precise.

## 20. Identity, security and privacy

### 20.1 Authentication

- **Passengers and drivers:** phone number + 6-digit OTP via SMS (5-minute expiry, 5 attempts, rate-limited per phone, device and IP). Then an access JWT (15 min, signed RS256/EdDSA by the backend; the `oauth2-resource-server` starter validates it) and a rotating refresh token (30 days, stored hashed, with token-family reuse detection).
- **Staff:** separate realm; email + password + TOTP MFA, or SSO later; 8-hour sessions.
- Changing the phone number requires OTP on both the old and new numbers or a support identity check.
- **[OPEN D-16]** Fayda (national digital ID) verification for drivers if authorised relying-party access is obtainable; otherwise manual document review.

### 20.2 Authorisation

- Role-based (`PASSENGER`, `DRIVER`, staff roles with scope) plus resource ownership checks in every application service. This prevents IDOR/BOLA: every access to a booking, ride, wallet, document, request or offer checks the caller's relationship to it.
- Driver capabilities are evaluated server-side: approved, documents valid, vehicle approved, cash-eligible.

### 20.3 Data protection [see regulatory review, D-21]

- **Data minimisation:** exact home locations are stored only as private saved places; drivers see hubs, pickup pins and the passenger's first name only.
- Phone numbers are masked in the UI and revealed only within the contact window.
- **Encryption:** TLS 1.2+ everywhere; encrypted database storage and backups; field-level encryption (application-managed keys in a KMS or secret manager) for national ID numbers, licence numbers, payout account numbers and document metadata. Document files live in private object storage with short-lived signed URLs.
- **Retention (proposed, `D-21`):** ride location trails 90 days; KYC documents for the duration of the driver relationship plus the legally required period; financial records for the statutory period (assume 10 years until confirmed); OTP logs 30 days.
- **Data subject rights:** export and deletion workflows (deletion = pseudonymisation where financial or legal retention applies).
- **Consent records** for location sharing, marketing, trusted contacts and terms versions.
- **Hosting location [VERIFIED — secondary, REG-08]:** Proclamation 1321/2024 Art. 22 requires locally collected personal data to be stored on a server or data centre in Ethiopia, and cross-border transfers are restricted. **[RECOMMENDATION, D-25]**
  - Host production PostgreSQL, object storage, backups, Redis and the backend in an Ethiopian data centre or a cloud region located in Ethiopia.
  - Keep the architecture cloud-agnostic: containers, PostgreSQL, S3-compatible storage, no proprietary managed services that cannot run locally.
  - Foreign processors (push delivery via FCM/APNs/Expo, crash reporting, routing if not self-hosted) receive only minimal data:
    - push payloads carry an event type and short text, never addresses or phone numbers;
    - crash reports are scrubbed of personal data;
    - routing requests are anonymous coordinates.
  - Document each transfer in the ECA records.
- **Data-protection operations:**
  - ECA controller registration before processing;
  - a named DPO;
  - a DPIA for location tracking;
  - a breach runbook with notification to the ECA and data subjects within 72 hours;
  - a register of access and erasure requests (product §20.1).

### 20.4 Application security

- Validate all input; the server owns fares, capacity, roles, rewards and payment results.
- Rate limits (Redis token bucket) on OTP, login, search, booking, requests, offers, payments, referrals and location.
- **Webhooks:** provider signature verification, a timestamp/replay window where supported, an idempotent event store, and an allowlist of provider IPs if published.
- **Secrets:** in a secret manager or environment, never in the repository or the mobile bundle. The mobile app holds only public keys and configuration.
- Dependency scanning and static analysis (SAST) in CI.
- A mobile security checklist aligned with OWASP MASVS **and INSA's Mobile and Web Application Security Testing Requirements** (REG-18).
- A pre-pilot penetration test. Use an INSA audit if the Transport Bureau or ECA permit requires one (`D-27`).
- **Audit:** all staff actions and all access to sensitive records.

## 21. Data integrity standards

- Constraints for keys, foreign keys, states (`CHECK` lists or lookup tables), money (`amount_minor > 0` for postings) and capacity.
- UTC `timestamptz` everywhere; local time only for schedule definitions (`departure_local_time` + `timezone = 'Africa/Addis_Ababa'`).
- Money in `bigint` santim plus a `currency char(3)`.
- Optimistic locking (`version` columns) for user-editable aggregates; conditional updates or row locks for seats and money.
- No soft-deletion of ledger, payment or audit records.
- Reviewed, forward-only Flyway migrations. Expand-and-contract pattern for zero-downtime changes.
- Monthly partitions for high-volume tables (location points, notifications, audit logs, provider events).

## 22. Configuration and feature flags

- `admin.policy_settings(key, scope_type, scope_id, value jsonb, version, effective_from, created_by, approved_by)`, resolved from the most specific scope (driver > corridor > category > community > global). Every booking or quote stores the policy versions it used.
- Feature flags (`admin.feature_flags`) for: instant dispatch, the passenger deposited wallet, promotion redemption on cash rides, in-progress joining, waitlist, segment inventory, ArifPay availability, passenger credit (kill switch, off in every environment until `D-07` is approved).
- Configuration changes are audited; finance-relevant changes (commission, cash thresholds) require an approver.

## 23. Performance, scalability and resilience

**Pilot sizing assumption [ASSUMPTION]:** fewer than 2,000 daily rides, 10,000 daily active users, 500 concurrent drivers sending location every 15–30 s (about 30 writes/s). A single PostgreSQL instance and two backend instances comfortably handle this. Re-evaluate at 10× this level.

- Search: p95 < 300 ms on indexed queries; paginate results.
- Routing matrix calls are bounded (at most 20 candidates per dispatch) and cached briefly per area.
- Timeouts, retries with jitter and circuit breakers on every external call (payments, SMS, routing, push).
- Degraded modes: payments unavailable → cash only, with a banner; routing unavailable → fixed-corridor search continues; push unavailable → SMS for critical events.
- Backups: continuous WAL archiving with point-in-time recovery; a monthly restore drill.
- Scale path: read replica for reporting → partitioning → extract matching or location ingestion into separate deployables only if measured load requires it.

## 24. Observability and operations

- Correlation ID per request, propagated to events, journals and provider calls.
- **Dashboards:** API latency and errors; booking conflicts; hold expiries; payment success rate per provider and method; webhook lag; outbox backlog; Quartz misfires; SMS delivery rate; dispatch-to-first-offer time; location ingestion rate; reconciliation exceptions.
- **Alerts:** payment success rate drop, outbox backlog above threshold, reconciliation mismatch, ledger imbalance (must never happen), stale in-progress rides, SOS events (paged to the safety desk).
- Logs never contain OTPs, tokens, full phone numbers, ID numbers or payout account numbers.

## 25. Testing strategy

- **Unit:** pricing and rounding; commission and waivers; state machines (ride, booking, request, offer, payment, liability); ranking and filters; dispatch eligibility; cash thresholds; FIFO allocation; reward qualification and budget; Ethiopian time/calendar conversion.
- **Integration (Testcontainers with PostGIS and Redis):** spatial queries; constraints; concurrent last-seat booking (N threads); concurrent cash bookings at the threshold; concurrent offer acceptance; outbox redelivery; webhook duplicates and replays; late payment after hold expiry; ledger balancing per journal; recurring generation idempotency.
- **Provider contract tests:** against the Chapa and ArifPay sandboxes (recorded fixtures for CI).
- **End-to-end (staging):** every acceptance criterion in product requirements Section 25, including offline boarding (airplane mode) and SMS fallback.
- **Non-functional:** authorisation/IDOR suite; rate limits; load test of search, booking bursts at morning peak and location ingestion; low-end Android performance; accessibility; restore drill.
- **Financial invariants (run continuously in staging and nightly in production):** every journal balances; materialised balances equal the sum of postings; liability outstanding equals amount minus allocations; the cash position equals the recomputation from liabilities.

## 26. Deployment and environments

- **Environments:** `local` (docker-compose: PostgreSQL+PostGIS, Redis, OSRM with an Addis extract, mock SMS, provider sandboxes), `staging` (provider sandboxes; anonymised data), `production`.
- **CI:** build, unit and integration tests, jOOQ codegen check, OpenAPI diff check, migration dry-run, container image, deploy to staging; production deployment requires manual approval.
- Flyway migrations run as a separate step before rollout.
- Health and readiness endpoints via Actuator; graceful shutdown that drains WebSocket sessions.
- Feature flags enable phased rollout per community.
- **Hosting:** production and staging (when it contains real data) run in Ethiopia per `D-25` (data localisation, REG-08). Use a provider with an SLA, PostgreSQL point-in-time recovery, encrypted storage, and an off-site backup copy also within Ethiopia unless transfer is authorised.
- **Regulator access:** if the Transport Bureau requires read-only database access (as the 2019 directive did), provide a dedicated read-only reporting replica or views with column-level restrictions and audit, never the primary database.

## 27. Technical readiness for the pilot

The system is ready for a controlled pilot when all MVP acceptance criteria pass in staging, plus:

- Financial invariants hold over a two-week staging soak with simulated traffic.
- Chapa and ArifPay payments, refunds and payouts are verified in sandbox and in a small live test with real money.
- Recovery from backup has been rehearsed.
- The penetration test has no open high-severity findings.
- Offline boarding and SMS fallback work on the reference low-end Android device.
- Monitoring, alerting and the on-call/safety-desk rota are live.
- The regulatory gates in the decision register are recorded as cleared for the pilot scope.

---

**End of Technical Design Specification**
