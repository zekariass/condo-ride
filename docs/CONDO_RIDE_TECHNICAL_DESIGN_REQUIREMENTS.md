# Condo Ride — Technical Design Specification

**Document:** Technical architecture and engineering design
**Version:** 3.0
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions in the decision register
**Date:** 2026-12-24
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
7. **This is a route-based, schedule-first platform. It is not a taxi-hailing app.** Do not build on-demand instant matching, flexible-destination routing or driver dispatch to arbitrary locations. All rides operate on platform-defined routes.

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
- **Extendable** from registered-route matching and segment inventory to bounded flexibility now and dynamic flexible pooling later, without schema rewrites.
- **Explainable** in matching, and never assigning without passenger acceptance. **[AGREED]**
- **Economical:** affordable to host and run for a pilot, with low per-request third-party costs and minimal foreign-currency SaaS dependencies.

## 4. Technology baseline

| Layer | Choice | Status / notes |
|---|---|---|
| Mobile (passenger + driver) | React Native, Expo SDK 58, Expo Router, TypeScript | In repo. Android-first testing. |
| Backend | Java 25, Spring Boot 4.2, Spring MVC (REST), Spring Security | In repo. |
| Data access | jOOQ (code generated from Flyway-migrated schema) | In repo. Do not add JPA alongside it. |
| Migrations | Flyway | In repo. |
| Database | PostgreSQL 18 with PostGIS 3.6, `pg_trgm`, `pgcrypto`, `citext` | **[AGREED, M0]** Pinned to 18 because open-source jOOQ supports only the latest PostgreSQL release; the managed host must offer 18. Local image `imresamu/postgis:18-3.6.1-bookworm` (native arm64). |
| Module boundaries + outbox | **Spring Modulith 2.2** (module verification, JDBC event publication registry in schema `platform` as the transactional outbox) plus an ArchUnit rule that each module uses only its own jOOQ schema | **[AGREED, M0]** Compatible with Boot 4.2. |
| Scheduling | Quartz with JDBC job store (clustered) | In repo. |
| Cache / transient state | Redis (rate limits, short-lived caches, WebSocket fan-out) | In repo. Never authoritative for money, seats or eligibility. |
| Real-time | Spring WebSocket (STOMP), with push notifications and polling fallback | In repo. |
| Auth | Backend-issued JWT access tokens (asymmetric signing) + rotating refresh tokens; phone OTP | Resource-server starter in repo. See Section 20. |
| Routing / ETA / matrix | **Self-hosted OSRM or Valhalla on the OpenStreetMap Ethiopia extract** behind a `RoutingProvider` interface | **[RECOMMENDATION, OPEN D-23]** Lower cost and no foreign-currency per-request fees; validate accuracy on pilot routes. |
| Places / geocoding | **Curated gazetteer** (communities, hubs, landmarks, aliases) in PostGIS as the primary source; third-party geocoder as fallback | **[RECOMMENDATION]** Street addressing is weak in Addis. |
| Map display (mobile) | **MapLibre React Native** with OpenStreetMap vector tiles in our own style (`condo-mobile/src/map/style.ts`) | No fees per view. Tiles come from OpenFreeMap (free, also commercially, without an availability promise) until hosting is chosen; `EXPO_PUBLIC_MAP_TILES_URL` and `EXPO_PUBLIC_MAP_GLYPHS_URL` point elsewhere (D-23, D-25). Needs a development build. Android still to be tried on a device. |
| Admin web | Next.js (`condo-admin`) | New project (`D-15`). |
| Public web | Next.js (`condo-website`) | In repo. |
| Push | Expo push service or FCM/APNs direct, behind a `PushProvider` interface | |
| SMS / OTP | Local Ethiopian SMS aggregator behind an `SmsProvider` interface | **[OPEN D-24]** Validate delivery to both Ethio Telecom and Safaricom numbers, Amharic Unicode support and sender ID registration. |
| Payments | Chapa and ArifPay adapters behind `PaymentProvider` | **[AGREED]** See the payments document. |
| Object storage | S3-compatible storage for documents and photos, server-side encryption, signed URLs | Local: SeaweedFS S3 gateway (MinIO no longer publishes container images). |
| Observability | Structured JSON logs, Micrometer metrics, OpenTelemetry traces, error tracking | |
| API contract | OpenAPI 3.1 generated from the backend (springdoc 3.3) into `api/openapi.json`, checked in and diffed in CI; TypeScript types via `openapi-typescript` + `openapi-fetch` for mobile and admin | **[AGREED, M0]** Every schema property is `required` unless nullable, so generated types are exact. |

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

PostgreSQL is the single source of truth for users, rides, seats, bookings, ledger, liabilities, rewards and audit. Losing Redis loses only rate-limit counters, which rebuild automatically, and WebSocket messages, which clients read again over REST.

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
| 5 | `geo` | Communities, memberships, places/hubs, pickup zones, aliases, service areas, routes, route versions and ordered route locations; routing/geocoding adapters | MVP |
| 6 | `ride` | Recurring schedules, rides, collection/service locations, ride stops, segment inventory, ride lifecycle, location trail | MVP |
| 7 | `booking` | Bookings, travellers, segment allocations, seat holds, recurring seat bookings, boarding, attendance, waitlist (P2) | MVP |
| 8 | `demand` | Searches, route alert matching and analytics | MVP |
| 9 | `pricing` | Fare tables, distance rules, directional pricing rules, commission rules, quotes, driver earnings estimates, policies | MVP |
| 10 | `payment` | Payment intents, provider adapters, provider events, refunds, payouts, provider settlement imports | MVP |
| 11 | `ledger` | Accounts, journals, postings, balances, holds | MVP |
| 12 | `settlement` | Ride earnings, cash commission liabilities, allocations, cash positions and eligibility | MVP |
| 13 | `reward` | Programmes for drivers and passengers, progress, awards, waivers, ride credit, invitations | MVP |
| 14 | `notification` | Templates (AM/EN), preferences, inbox, push/SMS dispatch, delivery tracking | MVP |
| 15 | `safety` | Ratings, support cases (questions, reports, payment problems), SOS, trip-share links | MVP |
| 16 | `admin` | Staff RBAC, audit log, approvals (dual control), feature flags, configuration | MVP |
| 17 | `reporting` | Dashboard and reports, counted from the other modules when they are read; **regulatory exports** (Transport Bureau/Ministry trip, vehicle, driver and GPS data sharing — REG-01/02; tax-authority driver-earnings exports — REG-13) with access logging | MVP (basic) |
| 18 | `credit` | Disabled module; schema only behind a kill switch | P3 |
| 19 | `contact` | Chat of passenger and driver, and when they see each other's phone number (§15.3) | MVP |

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
Community 1─* Place(HUB/LANDMARK) ; PickupZone *─* Place
Route 1─* RouteVersion 1─* RouteLocation *─1 Place ; Route 0..1─1 reverse Route
RecurringSchedule 1─* Ride
Ride *─1 RouteVersion, Vehicle, Driver                                    -- route is ALWAYS required
Ride 1─* RideServiceLocation (initial collection points and driver-enabled pickup/drop-off)
Ride 1─* RideStop (ordered planned locations)
Ride 1─* RideSegment 1─* BookingSegmentAllocation *─1 Booking
Ride 1─* Booking 1─* BookingTraveller ; Booking *─1 FareQuote
RecurringSeatBooking 1─* Booking (one per generated ride)
SavedRoute (route alert) ─> Route ; SavedRoute 1─* RouteAlertMatch *─1 Ride
PaymentIntent *─1 Booking|DriverDeposit|Settlement ; PaymentIntent 1─* ProviderEvent ; Refund *─1 PaymentIntent
LedgerJournal 1─* LedgerPosting *─1 LedgerAccount
Ride(cash, completed) 1─0..1 CommissionLiability 1─* SettlementAllocation
RewardProgramme 1─* DriverAward 1─* CommissionWaiver 1─1 Ride
```

A ride stores its route version and direction (`OUTBOUND`/`RETURN`/`OTHER`), driver-configured limits and departure policy. The route is always required — there is no undecided or matching state. Bookings store their own boarding/alighting details and segment allocations; passenger bookings never duplicate the route entity. The intended route, driver-enabled locations, passenger-specific pickup/drop-off and the actual GPS route trail are separate concepts.

## 8. State machines

All transitions run in backend application services, inside a database transaction that also writes a history row (actor, actor type, reason, correlation ID, timestamp) and an outbox event. Clients request transitions; they never set states.

### 8.1 Ride lifecycle

States: `DRAFT`, `PUBLISHED`, `READY_TO_DEPART`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`, `NOT_OPERATED`.

`PUBLISHED` means a concrete route/departure exists and compatible passengers may book subject to the rules below. All rides have a route and departure time at publish time — there is no matching or route-undecided state.

| From → To | Trigger / actor | Preconditions | Side effects | Reversible |
|---|---|---|---|---|
| (new) → `DRAFT` | Driver saves without publishing | Approved driver | — | — |
| `DRAFT` → `PUBLISHED` | Driver publishes; schedule generator | See *Publishing* below | `RidePublished`; route alerts evaluated; stops and segments generated | Yes, to `CANCELLED` |
| `PUBLISHED` → `READY_TO_DEPART` | Driver "Ready" from T-60 min, or system at T-15 min (both configurable) | — | `RideReadyToDepart`; the driver's location counts from here | No |
| `PUBLISHED`/`READY_TO_DEPART` → `IN_PROGRESS` | Driver starts the ride: it leaves the first pickup stop | From T-10 min; see *Starting* below | `RideStarted`, `RideStopPassed` for the first pickup stop and any before it; live tracking on; en-route booking becomes available if enabled | No |
| `IN_PROGRESS` → `COMPLETED` | Driver "Complete"; operations on behalf with evidence | Every booking is `COMPLETED`, `NO_SHOW` or `CANCELLED`; cash collection recorded for each cash booking | `RideCompleted` → earnings, liabilities, waivers, reward progress, cashback | No (corrections via adjustments) |
| `DRAFT`/`PUBLISHED`/`READY_TO_DEPART` → `CANCELLED` | Driver, operations, system (driver suspended) | Not started | Active bookings cancelled with applicable refunds; driver reliability event when at fault | No |
| `PUBLISHED`/`READY_TO_DEPART` → `NOT_OPERATED` | System: conditional departure deadline, or T+60 min without a start | See *Not operated* below | Bookings cancelled without passenger fault; full digital/wallet refunds or explicit alternatives; no ride earnings or cash commission liability | No |
| `IN_PROGRESS` (stale) | Not completed by planned arrival + 3 h | — | Operations alert; **no automatic completion** (protects cash-liability accuracy) | — |

**Publishing** (M3a). There is no draft endpoint: `POST /v1/driver/rides` creates the ride as `PUBLISHED`. One transaction, in this order:

1. Lock the driver profile, then the vehicle (`PublishEligibility.lockAndCheck`; same order as §8.6). Two rides of one driver, or of one shared vehicle, are published one after the other.
2. Driver `APPROVED`; this vehicle linked, `APPROVED` and of an allowed category; every required driver and vehicle document in force on the **departure day in Addis Ababa**, not only today.
3. Route `ACTIVE` and the version its current one; 1 ≤ seats ≤ approved seats; valid service locations; departure in the future, at most `condoride.ride.publish-horizon` (30 days) ahead and inside the service windows, if the route has any; valid departure policy.
4. No active ride (`PUBLISHED`, `READY_TO_DEPART`, `IN_PROGRESS`) of the driver or vehicle overlaps, from planned departure to planned arrival plus `turnaround-buffer` (15 minutes).
5. Every bookable section and the full route have a fare.
6. Insert the ride, service locations, stops, segments, history row and `RidePublished`.

Error codes are in API specification §3.10.

**Starting** (M3c). The ride row is locked, then: status `PUBLISHED` or `READY_TO_DEPART`; at most `condoride.ride.run.start-before` (10 minutes) before the planned departure; the driver, vehicle and documents still eligible; no confirmed booking at the first pickup stop is unresolved (`BOOKINGS_UNRESOLVED` otherwise). Passengers of later stops do not matter. The time of the phone counts when it is plausible, otherwise the server's.

**Not operated** (M3c). The `ride-transitions` job decides, and stores the reason in `cancel_reason`:

- `MINIMUM_NOT_REACHED`: at the conditional deadline, unless the driver chose to operate anyway before it. Every minimum that is set must be reached. The decision is made once (`condition_met_at`); later cancellations change nothing.
- `NOT_STARTED`: `not-started-after` (60 minutes) after the planned departure. Not when somebody is on board or the vehicle's position is younger than `recent-position` (10 minutes): then operations are warned once and decide.

A ride that ends in any way (`COMPLETED`, `CANCELLED`, `NOT_OPERATED`) forgets its position in the same transaction (§15).

**Lock order:** the ride row first, then its stops. The routing provider and Redis are never called while a ride is locked, so a slow one cannot hold up bookings.

**Driver suspended or deactivated.** `DriverStatusChanged` cancels the driver's not-started rides (actor `SYSTEM`, reason `DRIVER_SUSPENDED` or `DRIVER_DEACTIVATED`) and pauses the active schedules. The consumer is idempotent, and a late event leaves rides alone that were created after it. A reinstated driver resumes schedules by hand. Rides in progress are left to operations.

**Bookability** (computed): `PUBLISHED` or `READY_TO_DEPART` before cutoff with enough seats on every requested section; `IN_PROGRESS` when en-route booking is enabled and the pickup is still ahead.

**Discovery filters** (computed, never stored as states) **[AGREED]**: Newly published (`published_at > now − N h`), Scheduled (`departure_at > now + departing_soon_window`), Departing soon (`departure_at ≤ now + window`), On the way (`IN_PROGRESS` with en-route booking enabled), Available seats (minimum available capacity over the requested sections ≥ n).

### 8.2 Booking

The booking `status` tracks reservation and attendance only. Payment, cash collection and refunds have their own fields and tables. **[AGREED]**

States: `HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED`, `BOARDED`, `COMPLETED`, `NO_SHOW`, `CANCELLED`, `EXPIRED`, `REJECTED`.

Active states are `HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED` and `BOARDED`. They hold seats, and `COMPLETED` keeps them (§10.2).

| From → To | Trigger | Notes |
|---|---|---|
| (new) → `HELD` | Advance booking paid online | Segment seats reserved; `hold_expires_at` = now + 10 min, not past the pickup, at least 2 min |
| (new) → `CONFIRMED` | Advance booking with cash and driver is cash-eligible | Segment seats reserved; cash eligibility checked in same transaction |
| (new) → `PENDING_DRIVER_APPROVAL` | En-route booking on an active ride, or approval-required ride | Segment seats temporarily reserved; `driver_response_expires_at` set; no payment intent created |
| `PENDING_DRIVER_APPROVAL` → `HELD` | Driver accepts and it is paid online | 2 min to pay (§8.3); `JOIN_PAY_NOW` tells the passenger |
| `PENDING_DRIVER_APPROVAL` → `CONFIRMED` | Driver accepts and payment is cash | Cash eligibility rechecked under lock |
| `PENDING_DRIVER_APPROVAL` → `REJECTED` | Driver rejects | Seats released exactly once; passenger offered alternatives. The driver's reason is kept in the history and not shown |
| `PENDING_DRIVER_APPROVAL` → `EXPIRED` | Driver response deadline passes, the vehicle passes the pickup, the driver accepts when it can no longer be reached, or the ride is completed | Seats released exactly once |
| `HELD` → `CONFIRMED` | Payment verified (`SeatReceipts`) | `BookingConfirmed`; `payment_status` `PAID` |
| `HELD` → `EXPIRED` | Hold-expiry job, 1 min after `hold_expires_at`; or the vehicle passes the pickup | Segment seats released exactly once; `payment_status` `FAILED` |
| `EXPIRED` → `CONFIRMED` | Late payment, ride not started, and everything a new booking needs is still there (seats, cutoff, no other booking) | The price stays. Otherwise the money goes back (§8.4) |
| `HELD` / `PENDING_DRIVER_APPROVAL` / `CONFIRMED` → `CANCELLED` | Passenger before the ride starts, or while a request to join is pending (no fee); driver (ride cancelled), operations, system (ride not operated) | Cancellation policy computes refund; segment seats released. A cancelled ride also cancels `BOARDED` bookings |
| `CONFIRMED` → `BOARDED` | Driver verifies PIN/QR (online or offline), or the name (`MANUAL`, recorded as such) | The server checks the code again and never stores it; after 5 wrong codes for a booking only `MANUAL` is left. Events carry device time: from 2 h before departure to 2 min ahead of the server |
| `CONFIRMED` → `NO_SHOW` | Driver after grace period at pickup, by device time | Seats released. Flagged for review when recorded more than 300 m from the stop, without a location, or when the vehicle has passed a stop where no arrival was recorded |
| `BOARDED` → `COMPLETED` | Drop-off confirmation or ride completion | Cash booking requires `cash_collection_status ∈ {COLLECTED, NOT_COLLECTED}`; the driver may correct one to the other until the ride completes. Seats are not released |

Payment status (`payment_status`): `NOT_REQUIRED` (cash), `PENDING`, `PAID`, `PARTIALLY_REFUNDED`, `REFUNDED`, `FAILED`.
Cash collection status: `NOT_APPLICABLE`, `PENDING`, `COLLECTED`, `NOT_COLLECTED`, `DISPUTED`.
Participation type: `ADVANCE` or `EN_ROUTE`.

Every change goes through `BookingTransitions`: ride locked first, conditional update, seats, history row, outbox event, and a realtime hint to the passenger (for requests to join also to the driver). Completing a ride (`RideCompletions`) is one transaction in `booking`, because the bookings decide whether it can end; it calls `RideRuns.complete` for the ride itself.

### 8.3 En-route booking rules

For a ride already in progress with `en_route_booking_enabled = true` whose driver is online:

- Pickup still ahead: `RideRuns.progress` says which stops are passed and when the vehicle reaches the others. It may ask Redis and the routing provider, and marks passed stops under the ride's lock, so it is read **before** the booking transaction locks the ride. Under the lock the ride's status and the stored `ride_stops.departed_at` are checked again: a stop passed in between refuses the request.
- Pickup and drop-off must be enabled/permitted and in forward order on the remaining route.
- Use the segment inventory check across the en-route passenger's full section.
- Pickup and drop-off are the route's own stops, so nobody causes a detour and no added time or distance is calculated. The limits (`DETOUR_LIMIT_EXCEEDED`) come with exact pins.
- The advance cutoff does not apply once the ride has started. Before that a late booking stays `BOOKING_CUTOFF_PASSED`.
- `pickup_at` and `dropoff_at` hold the estimates at the time of the request and are what the overlap check uses. The fare is priced with the **planned** times: a late ride costs what it costs everybody else.
- Create the booking as `PENDING_DRIVER_APPROVAL`. Driver acceptance is mandatory for en-route bookings.
- Record participation type `EN_ROUTE`. A booking made before the ride starts is always `ADVANCE`.
- Require pickup ETA ≥ `condoride.ride.en-route.min-pickup-lead` (default 180 s; staff can change it, §22), else `PICKUP_NOT_REACHABLE`.
- Driver deadline: `min(now + 120 s, pickupEta − 60 s)` (`condoride.booking.run`: `driver-response`, `answer-lead`; staff can change the 120 s, §22). With the rule `joining` switched off, rides on their way are neither shown nor joinable; requests already sent can still be answered.
- Acceptance checks again, under the ride's lock: own request, still pending, before its deadline, ride under way, position fresh, stop ahead, pickup ETA ≥ 60 s, cash eligibility. When the pickup can no longer be reached, the booking becomes `EXPIRED` and its seats are released (committed), and the call answers `PICKUP_NOT_REACHABLE`. Accepting, rejecting, expiring and withdrawing exclude each other: exactly one wins.
- To pay after acceptance: `min(now + 2 min, pickupEta)` (`condoride.booking.online-payments.hold-to-join`). Two minutes because the driver has to know before the stop whether to stop there. Acceptance needs 60 s to the pickup in any case, so there is always at least that much.
- When the vehicle passes the pickup while a booking is `PENDING_DRIVER_APPROVAL` or `HELD`, expire it at once and release the seats (`StopPassedListener` on `RideStopPassed`); do not wait for the deadline job. A payment that succeeds later goes back, also when the vehicle has not passed yet: a ride on its way is not booked late.
- No driver location for more than `condoride.ride.en-route.max-location-age` (default 60 s): hide the ride from *On the way* and refuse new requests, because reachability cannot be checked.
- Whether the pickup is still ahead, and its ETA, come from `RideRuns.progress` (§15). It reads the database only, so it may be called with or without the ride locked. `ride_stops.departed_at` is written with the ride locked, so checking it again under the lock is final.
- **Online and offline** is a switch of the driver (Figma D02, `ride.driver_join_pauses`; online unless they changed it). Offline, their rides on the way are neither shown nor joinable (`RIDE_NOT_BOOKABLE`, also for a quote from before). It changes nothing else: published rides can be booked, bookings stay, and requests already sent can still be answered. It stays as set until the driver changes it. `Rides.Ride.enRouteBookingEnabled` contains it, so search, details, quote and booking follow one rule.
- One request per passenger and ride, whatever became of it (declined, timed out, withdrawn): afterwards `JOIN_REQUEST_CLOSED`. A partial unique index backs it.

### 8.4 Payment intent

States: `CREATED`, `PENDING`, `SUCCEEDED`, `FAILED`, `EXPIRED`, `CANCELLED`, `UNDER_REVIEW`. `SUCCEEDED` and `UNDER_REVIEW` are final; money that arrives after the other ends still counts. Verification sources: `WEBHOOK`, `POLL`, `RECONCILIATION`. `payment` knows no other module: who wants money calls `Payments.open` in its own transaction and then `begin`, and implements `PaymentReceiver`, which books the money in the transaction that makes the intent `SUCCEEDED`. Drivers pay through `settlement.OnlinePayments` and `OnlineReceipts`, passengers through `booking.SeatPayments` and `SeatReceipts`; `settlement.HeldFares` keeps the fare in the ledger until the ride ends. A receiver first takes its locks (`PaymentReceiver.lock`; for a booking the passenger, then the ride), only then is the intent locked. Money for a booking that cannot be used is owed back as a row of `payment.refunds`. Full detail is in the payments document.

### 8.5 Commission liability

`OPEN` → `PARTIALLY_SETTLED` → `SETTLED`; `OPEN`/`PARTIALLY_SETTLED`/`SETTLED` → `REVERSED` (ride invalidated or dispute upheld; what had been paid becomes prepaid balance) and `OPEN`/`PARTIALLY_SETTLED` → `WRITTEN_OFF`, both by finance with dual control.

### 8.6 Driver verification

`APPLICANT` → `SUBMITTED` → `UNDER_REVIEW` → `APPROVED` | `CHANGES_REQUESTED` (→ `SUBMITTED`) | `REJECTED` (final). `APPROVED` → `SUSPENDED` (document expiry, safety, finance) → `APPROVED`. Any state → `DEACTIVATED` (no endpoint yet). Every move writes a `driver_status_history` row and publishes `DriverStatusChanged` through the outbox; staff moves also write an audit row.

- **Requirements** come from configuration (`condoride.driver.operator-types`: enabled, vehicle categories, required documents), validated at startup.
- **Approval and reinstatement** need every required driver document approved and unexpired, and one approved vehicle whose own documents are too. The first approval grants the `DRIVER` role.
- **`CAN_PUBLISH_RIDES`** has the same conditions plus status `APPROVED`. It is evaluated on every call against today's date in Addis Ababa, so an expired document blocks publishing from midnight, before the daily job runs (AC-22). `expires_on` is the last valid day.
- **Vehicles** (`PENDING` → `APPROVED` | `REJECTED`) are decided in the driver module, which owns the documents, and stored by fleet. A vehicle document reviewed before the vehicle's `detailsChangedAt` counts as `PENDING` everywhere.
- **Shared vehicles:** the vehicle's own documents come from the driver who registered it and count for all its drivers. `OWNER_AUTHORISATION` belongs to one driver and one vehicle.
- **Uploads:** the presigned `PUT` writes to `uploads/<random>`. Submitting copies the object to `documents/<random>`, checks size and file signature on the copy, and only then makes the document `PENDING`, so a file cannot be swapped with a URL that is still valid.
- **Daily job** (`DocumentExpiryJob`, 00:10 Addis Ababa, idempotent): marks documents `EXPIRED`; suspends approved drivers when a required driver document has expired, or when expired vehicle documents leave them no usable vehicle; records `DocumentExpiring` once each at 30, 14 and 3 days (sent from M5); deletes upload objects after 24 hours. A driver suspended for expiry can upload a new document; an officer reinstates them.
- **The photo for passengers** (`DriverPhotos`): when an officer approves a `PHOTO`, the server draws a square JPEG of 256 by 256 pixels from it and keeps it in `driver.driver_photos`. It carries nothing of the original's metadata, and the file itself is never shown. Passengers get a random `photoId` with the driver's first name, and any signed-in person can load `GET /v1/driver-photos/{photoId}`. It is shown only while the document and the driver are `APPROVED`, asked on every call; a new photo gets a new id. A PDF, a file that cannot be read, or one below 120 or above 30 million pixels gives no picture: the app shows the first letter, as it does until the picture is loaded. An hourly job (`DriverPhotoJob`) makes what is missing. The page of a shared trip does not show it.
- **Lock order:** driver profile, then vehicle, then document. The same licence or ID number submitted by two drivers at once is serialised by an advisory lock on its hash.

### 8.7 Pickup from the passenger's block

Beside the stop, never instead of it (founder, 2026-12-31). The driver offers it per ride or schedule (`block_pickup_enabled`, "Doorstep pickups" on D03, off unless switched on); the passenger chooses it on the ride's details (P06) and pays an amount on top of the fare.

- **Rule `block_pickup`** (§22): allowed at all; amount (10 ETB) once per booking, whatever the seats; distance from the pickup stop at most 500 m, as the crow flies; at most two bookings per ride; the driver comes 4 minutes before the stop. `booking.application.BlockPickups` answers for ride details, quote and booking, so all three follow one rule.
- **Only booked ahead:** a ride on its way collects at its stops, also when the quote is from before the start. Repeating bookings stay at the stop for now.
- **Quote and booking** both carry the block. The quote keeps the amount but not the place; the booking checks the block again with the ride locked (§10), so the limit per ride holds under concurrency. Active bookings count; a cancelled one frees its place.
- **Seats** are those of the pickup stop's section: `pickup_seq` and `pickup_place_id` stay the stop, `pickup_at` is the time at the block. The minutes are a fixed allowance; no route to the block is calculated and the other passengers' planned times do not change.
- **Money:** the amount is outside the fare. No commission is taken from it and the driver keeps all of it (§12).
- **At the pickup** the PIN or QR code is checked as at a stop. The driver waits at the stop as usual; somebody who was missed at the block can still get on there.
- **Who sees the block** (§20.3): its driver, while the passenger is booked or on board. The manifest leaves it out afterwards. The app asks for site and block, never the house number.

## 9. Search, matching and route alerts

### 9.1 Principles

- Three passenger discovery paths, one engine **[AGREED]**: Browse and Smart Search share the candidate generator; Smart Search adds ranking explanations; Route Alerts notify passengers when matching rides are published. All three lead to direct booking — there is no offer/counter-offer lifecycle or driver dispatch.
- Recommendation is not assignment **[AGREED]**.
- Route compatibility is a hard constraint. A score must never cause an incompatible route or opposite-direction result to be proposed.
- Hard filters run before scoring; a score never overrides failed eligibility, safety, capacity, cutoff, pickup-distance or detour rules.
- Matching is deterministic, explainable and configurable. No machine-learning dependency is introduced in the MVP.
- Every search result carries a candidate type: `PUBLISHED_RIDE` or `EN_ROUTE_RIDE`.
- Use road-network distance/time from the routing provider where available. Straight-line distance may be used as a coarse prefilter and as a clearly labelled degraded fallback, never as the sole final measure when routing is available.

### 9.2 Place resolution and pickup consent

1. Origin and destination arrive as `placeId` or as a point (`lat,lng`).
2. For a point, find candidate places within the passenger's walking distance: `ST_DWithin(place.location, :point, :maxWalkMeters)` on `geography`, ordered by distance (GiST index). Include pickup-zone membership as grouping metadata, not as a replacement for the exact place.
3. Walking distance is straight-line × a configurable detour factor (default 1.3) in MVP; routed walking distance in P2. The UI labels it as approximate when not routed.
4. If a passenger's exact point cannot be served, alternative nearby pickup locations may be returned with walking distance/time. They are advisory until the passenger explicitly selects one. Never rewrite the passenger's pickup silently.
5. The limit is on the walking distance, so the search radius is `maxWalkMeters` divided by the factor. A `placeId` finds that stop (0 m) and the stops around it. A stop within reach of both ends serves only the nearer end: otherwise two such stops could match a ride going the opposite way.
6. If the passenger accepts an exact pin pickup, store both the requested point and final boarding point. For inventory, conservatively allocate the complete route sections overlapped by the point-to-point journey; finer sub-section inventory is P2.

### 9.3 Route-compatibility hard filters

For every candidate ride, evaluate in this order:

| # | Filter | Implementation notes |
|---|---|---|
| 1 | Route and direction compatibility | Passenger pickup/drop-off project onto the ride's route in forward order. Reverse/opposite direction fails. |
| 2 | Driver-to-pickup distance/time (en-route) | For in-progress rides, road-network distance/time from live location to pickup must be within the platform cap. |
| 3 | Pickup still reachable (en-route) | Route fraction/offset must be ahead of current vehicle position plus safety margin, and ETA must be before the passenger's latest acceptable pickup. |
| 4 | Destination compatibility | Drop-off must be after pickup on the remaining route, permitted for drop-off and within enabled service rules. |
| 5 | Road-network travel time | Use routing provider for ETA/duration and cache bounded matrix results. Planned stop times are fallback for registered-route locations. |
| 6 | Pickup and drop-off detours (en-route) | Additional distance/time versus the current journey plan must be within the platform cap. The inserted stop must not delay any existing passenger's confirmed pickup or drop-off beyond the policy snapshots attached to their bookings. |
| 7 | Segment seats | Required seats must be available on every affected `ride_segment` (Section 10). |
| 8 | Time/waiting window | Pickup/departure must satisfy the passenger window and maximum waiting time. |
| 9 | Driver state | Driver approved, vehicle valid, documents valid, cash eligibility where needed, no overlapping active journey commitments. |

The limit family is resolved as `driver setting if stricter, otherwise scoped platform policy`:

- `matching.max_pickup_distance_m` / `matching.max_pickup_travel_time_s`

Policy scopes are driver > route > category > community > global. Drivers can tighten but never loosen platform caps.

### 9.4 Published-ride candidate generation

```sql
-- conceptual; implemented with jOOQ in ride.infrastructure.RideSearchStore
SELECT r.id, ps.seq AS pickup_seq, ds.seq AS dropoff_seq, ...
FROM ride.rides r
JOIN ride.ride_stops ps ON ps.ride_id = r.id AND ps.place_id = ANY(:originPlaceIds)
JOIN ride.ride_service_locations pl ON pl.ride_id = r.id AND pl.place_id = ps.place_id AND pl.pickup_enabled   -- the ride's own choice
JOIN ride.ride_stops ds ON ds.ride_id = r.id AND ds.place_id = ANY(:destPlaceIds)
JOIN ride.ride_service_locations dl ON dl.ride_id = r.id AND dl.place_id = ds.place_id AND dl.dropoff_enabled
WHERE r.status IN ('PUBLISHED','READY_TO_DEPART')
  AND ps.seq < ds.seq
  AND ps.planned_departure_at BETWEEN :windowStart AND :windowEnd
  AND r.booking_cutoff_at > now()
  AND r.driver_id <> :passenger
  AND (:category IS NULL OR r.vehicle_category_code = :category)
  AND (:payment <> 'CASH' OR r.cash_allowed)                 -- driver cash eligibility is checked afterwards, for all drivers at once
  AND (
    SELECT min(seg.capacity_seats - seg.seats_reserved)
      FROM ride.ride_segments seg
     WHERE seg.ride_id = r.id
       AND seg.seq >= ps.seq
       AND seg.seq <  ds.seq
  ) >= :seats;
```

Indexes: `ride_stops (place_id, planned_departure_at)`, partial index on `rides (status, departure_at)` where bookable, and `ride_segments (ride_id, seq)`. Point-based searches first resolve candidate places or compute route offsets and then apply the same segment check.

Two things keep the query fast with many rides (found with the load test, §25): the place ids are said of the stops **and** of `ride_service_locations`; and the query does not say that the departure lies ahead, which follows from the cutoff (`rides_times_check`). Bound times cannot be estimated, so with that condition PostgreSQL read all open rides of all routes for each search. A driver's punctuality comes from `rides_driver_completed_idx` alone.

The pairs nearest to the wanted time come first, at most `condoride.demand.max-sections` (1000). Each step after the query reads for all candidates at once, so the number of statements does not depend on the number of rides:

1. `PublishEligibility.checkAll`: driver, this vehicle and every required document valid on the departure day in Addis Ababa; route `ACTIVE`.
2. `Fares.priceAvailable`: one read of the rules in effect over the whole time span, then each section is priced at its own pickup time. A section without a fare is left out and logged.
3. The best pair per ride (least walking, then earliest), then the ranking of §9.5.

The ranked ride ids are stored with the search (`demand.match_searches`), at most `max-results` (100). Later pages follow that order and run the same checks again for those rides only.

**En-route candidate generation** uses the same structure for rides in `IN_PROGRESS` with `en_route_booking_enabled` (partial index `rides_en_route_idx`), without the cutoff and without a time window in SQL: the planned times say little about a ride under way. It runs after the query for published rides, so a ride that starts in between is found by one of the two; one found by both counts as started. `booking.application.JoinableRides` then answers for all sections at once, with the rules of `Bookability` (§9.8) that quotes and requests follow: own ride, already asked or booked, eligibility and route, reachability (§8.3) and seats. What remains needs an estimate inside the window: at the pickup, or at the drop-off for *arrive by*. Fares, best pair and ranking are the same as above, with the estimates in place of the planned times. The number of statements does not grow with the number of rides.

Stops are on the route, so filters 2 and 6 of §9.3 have nothing to measure until exact pins (P2). A pickup from the block (§8.7) does not change what is found: search, times and ranking are those of the stop. Passengers get the vehicle's position rounded to three decimals, and only while they can join.

Time semantics: the pickup lies inside the window for *leave after* (target: its start) and *around* (target: its middle, so |pickup − target| ≤ half window); for *arrive by* the planned arrival at the drop-off does (target: its end).

### 9.5 Ranking (Smart Search and Browse; the default order)

`score = Σ wᵢ · sᵢ`, each `sᵢ ∈ [0,1]`. Weights are the rule `ranking` (§22; usual values `condoride.demand.weights`), are versioned, and the version is stored with each search for analysis.

| Factor | Signal `sᵢ` | Default weight |
|---|---|---|
| Time fit | `1 − min(|pickup − target| / halfWindow, 1)` | 0.25 |
| Route fit | Prefer exact route/direction and fewer off-route insertions | 0.15 |
| Origin walk | `1 − min(walk_o / maxWalk, 1)` | 0.15 |
| Destination walk | `1 − min(walk_d / maxWalk, 1)` | 0.10 |
| Fare | `(maxFare − fare) / (maxFare − minFare)` within the result set (1 if all equal) | 0.15 |
| Reliability | `0.7 · onTime + 0.3 · rating`. `onTime = (onTimeRides + 8) / (rides + 10)`; `rating = (average − 1) / 4`, where the average counts 10 more ratings of 4.5 | 0.10 |
| Occupancy fill | Rewards rides close to minimum conditions or with confirmed passengers | 0.10 |

Browse and Smart Search use the same factors: time, both walks, fare, reliability and occupancy fill. Route fit is the same for every ride, on its way or not, and is left out. The score shown is divided by the sum of the weights used. Reliability counts the driver's completed rides of the last 90 days; on time means that the ride started at most 5 minutes after its planned departure. For *arrive by*, time fit compares the drop-off. Occupancy fill is the share of the minimum already reached for a conditional ride (of both minimums, the lower share), otherwise, and once a ride has started, confirmed passengers ÷ offered seats.

Each result returns `reasons[]` (for example `PICKUP_IN_WINDOW`, `SAME_ROUTE`, `WALK_250M`, `CHEAPEST`, `FILLS_MINIMUM`) and `tradeOffs[]` (for example `LEAVES_12_MIN_LATER`, `ADDS_4_MIN_DETOUR`). Ties are broken by earlier departure, then a stable random seed per search, to avoid always favouring the same driver. **[AGREED fairness]**

The passenger can choose another order: earliest pickup, cheapest, best rated driver or most free seats (API §3.2). It is applied to the ranked list, so equal rides keep the order above, and it changes neither the scores nor which ride is the best match. The app opens the results with the earliest first (Figma P05).

### 9.6 Route alert matching

An alert is matched by the search engine itself, so a message never promises what the results do not show. `demand` listens to `RidePublished`, `RideStarted` and the booking events that free seats:

1. The ride's pickup and drop-off places, widened by the longest walk (2000 m), select the enabled alerts whose two ends lie within reach. Day and window are compared in Addis Ababa.
2. The engine reads what this ride offers once; ends, seats, walk, day and window of each alert are then compared in memory, with the engine's own choice of stops. Rules that depend on the passenger (own ride, already booked, overlapping booking) are checked per passenger.
3. What fits is stored in `demand.route_alert_matches`; `UNIQUE (saved_route_id, ride_id)` makes repeating harmless. A `SKIPPED` match is `PENDING` again when the ride is found again, for example after a seat became free.
4. The job `route-alert-dispatch` (every 30 s) takes `PENDING` matches older than 20 s, checks the alert as it is now and that the rides can still be booked, and sends one message per alert, however many rides were found together. A ride of a schedule that this alert was told about before is `SKIPPED`.

There is no separate catch-up: the outbox delivers an event again until its listener succeeds (§11.1). Matching runs after commit, at most two rides at a time per instance, and never delays publishing.

### 9.7 Demand and supply in peak hours (MVP)

Peak hours belong to a route, which is one direction: its own (`geo.route_peak_windows`) or the usual ones (`condoride.peak-hours.usual`). For each ACTIVE route and peak window of a day, `demand.application.PeakDemand` compares:

- **Demand:** people who searched (the first page of Browse or Smart search) or have an enabled route alert for that time. A search stores every ACTIVE route that goes its way within its walk, whether or not there was a ride (`demand.search_routes`); alerts are compared in memory by the same rule. A search or alert belongs to the first peak window it touches, so "any time today" is not counted twice. A person counts once per route and window with the most seats they asked for, and not at all once they have a booking, active or completed, that overlaps the window. Where several routes serve a way, each of them counts the person.
- **Supply:** rides of the route, on any of its versions, that depart in the window and are not cancelled. Free seats are those of the fullest segment, so a seat free only on a part of the way does not hide a shortage.
- **Short** = seats wanted − seats free, at least 0.

**In the apps** the numbers of today and tomorrow come from a board that each instance keeps for `board-age` (60 s); the caller is left out of them, and below `fewest-shown` (3) people nothing is shown. **In the console** they are read afresh, for 30 days back to 14 ahead, and only as numbers. Drivers are shown a shortage on Today and may publish; no message is sent and no driver is assigned (product requirements §10.8). An earnings estimate uses the pricing engine with the riders that are short, at most the seats of the vehicle.

**Unmet alerts** are enabled alerts that no ride of the next 7 days suits, compared with the search engine's offers as in §9.6. **Searches without a route** are those with `route_count = 0` in the last 30 days, unless a route has been opened since.

### 9.8 Revalidation at booking

Re-check: ride bookable; driver and vehicle eligible; no conflicting journey; route/direction still compatible; pickup still reachable (en-route); detours within limits (en-route); segment seats free (atomic allocation); fare quote not expired, re-quoting if it is and requiring consent if the fare increased; cash eligibility under lock. Stale results fail gracefully with refreshed alternatives. **[AGREED]**

`booking.application.Bookability` does this for quotes (no locks) and bookings (under the ride lock). Its rules for rides on their way also decide what search, ride details and the timeline show (`JoinableRides`), so a passenger is not offered what the quote refuses. Exception, for every kind of ride: an overlapping booking is only checked by the quote and the booking. Driver, vehicle, documents and route are read without locks: publishing locks driver → vehicle → ride, so taking them after the ride could deadlock. Nothing is lost: suspending a driver cancels the rides under the ride lock, and a booking that got in just before is cancelled with the ride. Cash eligibility is the port `CashEligibility` of the booking module, implemented by settlement, so that booking does not depend on it. `mayTakeCash` locks the driver's cash position until the end of the transaction (booking, and accepting a request to join); `restricted` reads many drivers at once without a lock (quotes, search, details, timeline). A ride that can only be paid in cash and whose driver may not take it is left out of search and timeline; its details say `CASH_NOT_AVAILABLE`.

## 10. Seat inventory and booking consistency

Segment-aware inventory is the MVP model. A journey-level count is not authoritative.

- `rides.seats_total` (≤ approved vehicle capacity) is the maximum simultaneous occupancy.
- When a ride is published, the ride service generates `ride.ride_segments` for consecutive planned route locations. Segment `seq` runs from the first location index to the penultimate location index.
- `ride_segments.seats_reserved` counts the seats of active and completed bookings on that section. It never represents the whole journey by itself.
- `booking.booking_segment_allocations` records exactly which segments each booking occupies. It is the audit and release source.

### 10.1 Atomic reservation algorithm

One database transaction:

```text
take the passenger's advisory transaction lock
lock the ride row FOR UPDATE
validate active booking duplication, quote, bookability, cutoff, stops, overlapping bookings, payment method
determine segment range [firstSegment, lastSegment]
lock affected ride_segments rows in ascending seq order
for each row:
  if seats_reserved + requestedSeats > capacity_seats: rollback / no rows committed
increment each segment's seats_reserved by requestedSeats
insert booking in HELD / PENDING_DRIVER_APPROVAL / CONFIRMED
insert booking_segment_allocations(booking_id, segment_seq, seats, ACTIVE)
write history + outbox event
```

Because rows are always locked in ascending `seq`, concurrent overlapping reservations serialise without deadlock. A multi-segment, multi-seat reservation is all-or-nothing. The passenger's lock comes first so that one person cannot book two overlapping rides at the same moment. The order everywhere is passenger → ride → bookings → segments → the driver's cash position → commission liabilities (`created_at`, `id`) → ledger balances (by account id). An approval row is locked before all of them.

The ride module offers these steps to booking through `ride.application.Rides`:

- `lock(rideId)`: the ride row `FOR UPDATE`, returned with stops and segments. Always before the segments; several rides in ascending id order.
- `reserve(rideId, fromStopSeq, toStopSeq, seats)`: locks segments `fromStopSeq … toStopSeq − 1` in ascending `seq`, checks each against its `capacity_seats`, and increments all of them or fails with `SEATS_UNAVAILABLE`. It returns the segment numbers for the allocation rows. The failure marks the transaction for rollback, so look for alternatives in a new one.
- `release(…)` with the same arguments: decrements them, and refuses to go below zero.

All three need an active transaction (`MANDATORY`).

### 10.2 Release exactly once

- Release happens in the same transaction as the booking transition from an active state (`HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED`, `BOARDED`) to `CANCELLED`, `EXPIRED`, `REJECTED` or `NO_SHOW`. **`COMPLETED` releases nothing**: its sections have been driven, and a past ride keeps its seat counts and `ACTIVE` allocations.
- The transition uses `UPDATE … WHERE id = :booking AND status = :from`; a duplicate finds no row and releases nothing.
- The same transaction marks allocation rows `RELEASED` and decrements segment counters.
- Seat holds expire through a Quartz job every 30 seconds (`hold-expiry`, `HELD`), 1 minute after `hold_expires_at` (`online-payments.grace`): the provider is asked once more exactly at the end, so whoever paid in the last moment gets the seat; requests to join through another every 15 seconds (`driver-response-expiry`, `PENDING_DRIVER_APPROVAL`). Each finds up to 100 rides with lapsed bookings without locking, then handles each ride in its own transaction: the ride row first, then its lapsed bookings `FOR UPDATE SKIP LOCKED`. Locking bookings before the ride would deadlock with a cancellation.
- `RideCancelled` and `RideNotOperated` cancel the ride's active bookings (`RideCancellationListener`), without a fee. The consumer is idempotent, and takes the ride lock. A booking that races with the cancellation is either refused with `RIDE_NOT_BOOKABLE` or committed before it, and then found by the consumer.

### 10.3 Section reuse and points

- A booking from location/offset A to location/offset B allocates only segments intersecting `[A,B)`. Later segments remain free for other passengers, enabling Ayat → Megenagna and Megenagna → Bole to share the same physical seat at different times.
- Platform locations use their route offsets exactly. Pin-based pickups/drop-offs conservatively allocate the complete segments containing their projected offsets in MVP; sub-segment splitting is P2.
- When a passenger is marked dropped off, the booking completes. No additional inventory mutation is needed for later segments because they were never allocated; the event is still recorded for analytics and driver manifest correctness.

### 10.4 Repeating seat bookings

One class books days (`RepeatedDays`), whoever asks: creating, resuming, taking back a skip, the outbox listener on `RidePublished` with a schedule, and the hourly round `repeat-round` for whatever failed or was full.

- **One transaction per day**, with the locks and rules of §10.1 (passenger first). Under the passenger's lock it reads the repeating booking again and does nothing when it is not active, the day is not chosen, skipped or outside its validity, or the ride has an active booking of the passenger. So repeating a round changes nothing.
- **Only what was agreed:** a ride at another time than `agreed_departure_time`, or dearer than `agreed_payable_minor`, is not booked. When the schedule itself has the agreed time, the ride is an older one and its day is `MISSED` with `OTHER_TIME`. Otherwise the repeating booking is paused with `TIME_CHANGED` or `FARE_CHANGED`, its other days stay booked, and the passenger is asked once.
- A day that cannot be booked for another reason is `MISSED`: told once, tried again every round until the booking cutoff. All misses of one round are one message. The `RidePublished` listener tells at once only when the missed day is today or tomorrow, else the next round does; what the answer to a request shows is not told again.
- **Release** (pause, end, days taken out, no-shows): each booked day in its own transaction through the usual cancellation, and only while it is free under the booking's own policy.
- **No-shows:** `consecutive_no_shows` counts up with `PassengerNoShow` and goes to 0 with a completed ride. At `condoride.booking.repeat.no-show-limit` (2) the booking is paused with `NO_SHOWS`, and its days are released.
- **The driver ends the schedule** (`ScheduleEnded`): the repeating booking ends with `DRIVER`; rides that exist already stay booked. A paused schedule just publishes nothing.
- On `RidePublished`, passengers who repeat are served in the order in which they started repeating.
- `BookingConfirmed` and `BookingCancelled` are published for each day as usual. `BookingNotices` is silent for days made or released together; the repeating booking sends one message to the passenger and one to the driver.

### 10.5 Other consistency rules

- **Duplicate booking guard:** a partial unique index on `(ride_id, booker_user_id)` where the status is active.
- **Idempotency keys** are required on booking creation, cancellation, driver approval and payment initiation (API specification §1.4).
- Seat numbers are not assigned; capacity units only. **[AGREED]**

## 11. Background processing and events

### 11.1 Transactional outbox

Every state change that has side effects writes an event in the same transaction:

- Spring Modulith (adopted in M0): events published inside the transaction are stored in `platform.event_publication`; `@ApplicationModuleListener` handlers run after commit, asynchronously, in their own transaction. Completed publications are deleted. A clustered Quartz job (`outbox-resubmission`, every minute) re-submits publications that are still incomplete after one minute, so delivery is at least once.

Consumers are idempotent: `platform.processed_events(consumer, event_id)` has a primary key on both columns, and financial consumers additionally use ledger idempotency keys.

### 11.2 Scheduled jobs (Quartz, clustered JDBC store)

| Job | Frequency | Notes |
|---|---|---|
| Recurring ride generation (`schedule-generation`) | Hourly | Details below the table |
| Repeating seat bookings (`repeat-round`) | Hourly | §10.4. Books days that were missed or never tried; ends the ones past `valid_until` or the schedule's last day; finishes releases and ends that a crash interrupted |
| Seat-hold expiry (`hold-expiry`) | 30 s | §10.2 |
| Driver response deadline expiry (`driver-response-expiry`) | 15 s | §10.2. For en-route bookings awaiting driver approval |
| Route alert messages (`route-alert-dispatch`) | 30 s | §9.6 |
| Message delivery (`message-delivery`) | 15 s | §16. Sends due pushes and SMS; also right after the message is stored |
| Push receipts (`push-receipts`) | 5 min | Asks the push provider what became of pushes sent 15 min to 2 h ago: removes dead tokens, starts the SMS fallback |
| Message purge (`message-purge`) | Daily | Messages older than 12 months, with their deliveries |
| Ride transitions (`ride-transitions`) | 1 min | Ready to depart, conditional deadline, not operated, warnings about late and overdue rides (§8.1). One transaction per ride with `FOR UPDATE SKIP LOCKED`: a ride somebody holds waits for the next round |
| SMS of calls for help (`help-texts`) | 10 s | §15.1. Also right after the call |
| Safety purge (`safety-purge`) | Daily | Share links 30 days after they expired; SMS rows of calls for help, with the contacts' numbers, after 90 days |
| Chat purge (`chat-purge`) | Daily | §15.3. Conversations of passenger and driver whose last message is older than `condoride.contact.retention` (90 days) |
| Leave-now reminders (`leave-reminders`) | 1 min | §16. Bookings that board within the next 3 hours |
| Driver arriving (`arrival-notices`) | 30 s | §16. Bookings that board within the next 10 minutes or should have |
| Reminders for tomorrow (`tomorrow-reminders`) | Daily, 19:00 Addis Ababa | §16. One job in `booking` for passengers, one in `ride` for drivers; one message each |
| Payment checks (`payment-checks`) | 30 s | Asks the provider about payments that are due (payments document §5); right after a webhook without the job. One claim per payment with a lease, so several instances share the work |
| Provider settlement import and reconciliation | Daily (configurable) | |
| Payout batch | Weekly (configurable) | Requires finance approval above a threshold |
| Cash position upkeep (`cash-position-upkeep`) | 5 min | Records overrides that ended (they stop counting at once, without the job) and applies changed default limits |
| Finance checks (`finance-checks`) | Daily, 02:30 Addis Ababa | Payments document §10. Repairs cash positions, never the ledger; findings are logged as `ERROR` with ids only |
| Approval expiry (`approval-expiry`) | Hourly | Requests nobody decided within `condoride.approvals.open-for` (14 days). A new request also closes overdue ones first |
| Transfer evidence clean-up (`evidence-cleanup`) | Daily, 03:10 in Addis Ababa | Upload objects older than a day, and receipts that never became part of a request |
| Reward upkeep (`reward-upkeep`) | Hourly, at :20 | Free journeys and credit whose time is over (the unused part goes back to the budget), and programmes two hours after their last day. Awards need no job: the ride that reaches the goal gives them |
| Document expiry reminders and suspension | Daily | |
| Search log purge (`search-purge`) | Daily | `demand.match_searches` older than `condoride.demand.search-retention` (90 days) |
| Location trail partitions (`location-partitions`) | Daily, and at every start | Creates the partitions of the coming months, drops those older than `condoride.ride.run.trail-retention` (90 days), and deletes leftover positions of ended rides |
| Analytics aggregates | — | Not built: reports are counted when they are read, at most 92 days at a time. To be added when that becomes slow |

**Recurring ride generation** (`ScheduleGenerator`): today and the next `condoride.ride.generation-days` (14) calendar days in Addis Ababa, for every `ACTIVE` schedule; also right after a schedule is created or changed.

- Each day has its own transaction with the locks and rules of §8.1, reads the schedule again under lock, and is published at most once (check under lock, plus `UNIQUE (schedule_id, occurrence_date)`). A cancelled day counts as published. A departure time that has already passed is ignored.
- A day that breaks a rule, or fails unexpectedly, is skipped and never stops the others. `last_skip_reason` keeps the error code of the first skipped day of the round; the next round tries the day again and clears the reason when nothing is skipped.
- When the route has a newer current version, that one is used if every place the driver chose is still on it, otherwise the day is skipped with `ROUTE_INCOMPATIBLE`. A schedule without chosen places always follows the route.

### 11.3 Event catalogue (initial)

`RidePublished`, `RideReadyToDepart`, `RideStarted`, `RideStopPassed`, `RideCompleted`, `RideCancelled`, `RideNotOperated`, `ScheduleEnded`, `ScheduleInstancesGenerated`, `BookingHeld`, `BookingPendingDriverApproval`, `BookingDriverAccepted`, `BookingDriverRejected`, `BookingConfirmed`, `BookingCancelled`, `BookingExpired`, `PassengerBoarded`, `PassengerDroppedOff`, `PassengerNoShow`, `CashCollectionRecorded`, `CashCollectionDisputed`, `RouteAlertMatched`, `RouteAlertNotified`, `DriverApproved`, `DriverSuspended`, `DriverDocumentExpiring`, `DriverDocumentExpired`, `PaymentSucceeded`, `PaymentFailed`, `RefundCompleted`, `PayoutCompleted`, `PayoutFailed`, `DriverDepositPosted`, `CommissionLiabilityCreated`, `CommissionLiabilitySettled`, `DriverCashEligibilityChanged`, `ProgrammeResumed`, `SosTriggered`, `IncidentReported`.

Each event has `eventId` (UUID), `type`, `version`, `occurredAt`, `aggregateId`, `correlationId`, `actor` and a payload. Treat event schemas as versioned contracts.

`RideStopPassed` is published once for each stop, in the transaction that sets `departed_at`: when the driver starts, when the vehicle is seen beyond the stop, or when a stop event reports it. Leaving a stop also leaves every earlier one.

The events of the booking module carry ids, seats, statuses, reason codes and, for `CashCollectionRecorded`, the amount; never a PIN, a QR payload, a position, or the passenger's or driver's words. `BookingDriverAccepted` is followed by `BookingConfirmed` for a cash booking. `PassengerBoarded`, `PassengerNoShow` (with `flagged`), `PassengerDroppedOff` and `CashCollectionRecorded` have both `recordedAt` (the driver's phone) and `at` (the server); a second `CashCollectionRecorded` for a booking corrects the first.

`DriverCashEligibilityChanged` is the only settlement event published so far (M4): `driverId`, `eligible`, the restriction, what caused it, the unpaid rides and the amount owed. `CommissionLiabilityCreated` and `CommissionLiabilitySettled` follow when something consumes them.

## 12. Pricing engine

- **Inputs:** route version/direction and pickup/drop-off locations or offsets, road-network distance/duration for the passenger section, vehicle category, seats, departure/pickup time, time band, campaign context and the passenger's promotions.
- **Reference fare:** fare-table entry for (fare table version, from location, to location, category) → else the distance rule `max(min, base + perKm·km + perMin·min)` capped at the maximum → directional/time-band adjustment rule → rounding to the configured step. Without a fare table entry and a distance rule, or without a commission rule, in effect at the pickup time the answer is `FARE_NOT_AVAILABLE`.
- **Platform control:** administrators own fare tables, distance rules, directional rules and min/max limits. There is no driver fare adjustment band. The platform controls all pricing. **[AGREED]**
- **Rule life cycle** (fare tables, distance rules, commission rules): `DRAFT` → `PENDING_APPROVAL` → `ACTIVE` → `RETIRED`, or back to `DRAFT` with a reason. `FINANCE_OFFICER` edits and submits; `FINANCE_APPROVER` approves or returns, but never a version they created, edited or submitted (checked by the service and by the database). Approval takes an advisory lock on the rule's scope, never starts in the past, ends the version in effect at the new start and runs until the next one already scheduled, so exactly one version applies at any instant once a scope has its first one. The change-over is exact to the microsecond: `effective_from <= pickup < effective_to`.
- **Directional rules:** `pricing.directional_pricing_rules` supports route/direction, origin community, time period and vehicle category. One rule applies: the highest priority, then the most specific, then the newest. Its percentage and fixed amount, limited by its own min/max fares, are one visible `DIRECTIONAL` line. It applies after the distance rule's limits, so only its own limits bound the result. **[OPEN]** There are no admin endpoints for these rules yet.
- **Discounts:** platform-funded only (reduce what the passenger pays, not the driver's fare or the commission base) **[RECOMMENDATION, D-09]**.
- **Commission:** the most specific `commission_rules` row in effect (route > category > global); `rate_bps` of the driver's total fare, rounded half-up to the santim, plus `fixed_minor` once per priced booking, never more than the fare. Driver-programme and direction scopes, another base and tax lines (`D-14`) are not built yet.
- **Pickup surcharge:** what a pickup from the block costs (§8.7), once per booking. It is a member of its own on quote and booking, not a line of the fare: payable = total − platform discount + tax + surcharge. It is outside the commission base. How it is taxed is part of `D-14`.
- **Driver economics estimate:** for a ride, the pricing service returns total passenger fares, estimated commission, applicable taxes/fees, expected driver net and reward effects. These are estimates, not guarantees. They never create ledger postings, liabilities, receivables or reward qualifications before the underlying booking/ride completion events.
- **Quote:** stored in `pricing.fare_quotes` with a full breakdown (`lines jsonb`), rule versions and expiry (`condoride.pricing.quote-ttl`, 10 minutes). Later rule changes never alter a stored quote. The booking copies the totals and references the quote **[AGREED snapshot]**.
- **Money:** `bigint` minor units (santim), with currency on every amount. Integer arithmetic only; percentages are basis points; the fare per seat is rounded once, at the end, half-up to the configured step. Breakdown lines are whole santim and the `ROUNDING` line closes the difference, so they always add up to the fare. Typed-in fares and limits must be multiples of the step.
- **For other modules:** `pricing.application.Fares` prices sections and stores quotes. Callers pass the section; pricing depends on neither `ride` nor `booking`.
- **Margin reporting:** quotes and completed rides carry enough rule/campaign references for finance to report promotion and reward expenditure against commission revenue, gateway costs and contribution margin by route, direction and period.

## 13. Financial architecture (summary)

The full design is in the payments document. Key decisions:

- Double-entry, append-only ledger; balances materialised and reconciled. **[AGREED principles]**
- Separate accounts for passenger deposited balance, passenger promotional balance, driver prepaid balance, driver earnings payable, driver commission receivable, booking funds held, gateway clearing per provider, platform revenue, incentive expense, taxes and payout clearing.
- Gateway payments are captured at booking and held as a liability until completion or refund.
- Cash commission liabilities are created at ride completion, settled FIFO from three sources, and drive the cash-eligibility row (`settlement.driver_cash_positions`), which is locked during cash booking confirmation.
- Payouts of driver earnings go through the provider payout API or a manual bank batch.

**Dual control** (`admin.application.Approvals`, payments §11):

- A module asks with a type, a target and a payload; the `admin` module knows nothing about their meaning. The module's `ApprovalHandler` for that type carries the change out. `ApprovalTargets` and `StaffNames` are ports for the names that are shown, implemented by the module that owns the target and by `identity`.
- Approving locks the request, checks that somebody else asked, runs the handler and closes the request in one transaction. There is no state between approved and done. If the handler refuses, all of it is rolled back and the request stays open.
- **Lock order:** approval request, cash position, liabilities, ledger balances. No external call under these locks.
- **Evidence** takes the path of driver documents (§20.3): a presigned upload, then a copy to a key without an upload URL, checked for size and content before the transaction. Two requests with one bank reference are serialised by an advisory lock on it, with a unique index behind.
- Bank references are in the request only. Neither logs nor the audit trail repeat them.

## 14. Rewards engine

Built in M7c (module `reward`). A programme has a kind: `CASH_REWARD` or `COMMISSION_FREE_JOURNEY` for drivers (exactly these two, also by `CHECK` **[AGREED]**), `CASHBACK` or `REFERRAL` for passengers.

- **What counts:** rides completed after the start of the programme, on its days, routes, vehicle categories and, if asked for, in peak hours, with at least `min_riders` travellers who **paid**. A driver's own booking counts for nothing. Rides while a programme is paused do not count. The day is that of the completion in Addis Ababa; weeks start on Monday. "On time" is the rule of the ranking (§9.5).
- **After a ride:** the listener of `RideCompleted` (outbox, at least once) inserts `qualifying_rides (programme_id, ride_id)`, adds to the progress of the period and gives the award when the goal is reached: `UNIQUE (programme_id, driver_id, period_key)`. With `stackable` off, a ride counts for no second programme. Cashback and invitations are settled in the same transaction.
- **Budget:** a conditional update (`budget_used + amount ≤ budget`). Free journeys set aside the most they can cost; what they did not need goes back when they are used, end or are taken back. If the next reward does not fit, the programme pauses by itself (`out_of_budget`). Whoever had reached the goal waits; raising the budget publishes `ProgrammeResumed`, and they get their reward. Cashback is not made up for. The console warns while a programme still runs but cannot pay another reward.
- **Free journeys:** at completion, before the commission is posted, the settlement takes one from the award that ends first (`FOR UPDATE`), writes `commission_waivers` (`ride_id` is the primary key) and posts only the rest of the commission. They are used without being asked for.
- **Invitations:** a code per person, made when it is first needed. A new passenger (30 days, no ride yet) may enter one; not that of an account on the same phone. Both get credit after N paid rides of the friend; rides driven by the inviter do not count. The terms are those of the campaign that ran when the code was entered, also when it has ended since.
- **Four eyes:** starting, raising a budget and taking back go through approval requests (payments document §11). Pausing and ending take effect at once: they only save money.
- **Lock order:** cash position, award, programme, ledger balances. The listener: programmes by id, progress, the new award, ledger.
- **Taking back** is a decision of finance about one person. A ride whose commission is corrected later changes nothing by itself. Credit for a refunded ride is taken back with refunds (M6, AC-17).

## 15. Real-time tracking

- **Driver location** is sent while the driver is en route to a pickup or on an active ride. Interval: 15 s when moving on a ride, 30 s when stationary. Updates are batched over HTTPS (or WebSocket when connected) to keep data use low.
- **Mobile:** from "ready" until the ride ends, also behind another app (directions open the map app) and with the screen locked: `startLocationUpdatesAsync` of `expo-location` with a task of `expo-task-manager` (`src/running/background.ts`). Permission "while using the app" is enough, because sharing starts with the app open; the app never asks for "always".
  - The driver sees it all the time: a line on the trip's screen, on Android a notification (foreground service), on iOS the blue location sign.
  - Closing the app ends it, and so do signing out and the end of the ride, also when the server ended it: the next batch is refused, and the app reads the ride again. A task left behind by an app that was killed is ended at its next start.
  - Points that the phone hands over together are dated by their distance in time from the newest one, not by the phone's clock.
  - In the background the app sends positions and asks nothing regularly. Requests to join arrive there as a push (§16).
  - Google Play wants the foreground service of the type "location" declared, with a short video. Some Android phones stop background apps to save battery; then the position grows stale and says so, as without a network.
- **Latest position:** one row per running ride in `ride.ride_positions` (PostgreSQL, not Redis). En-route booking needs the position while the ride is locked, where Redis may not be called, and there is one source instead of two. The row has no foreign key and is not part of the ride row, so storing a position never waits for a booking. Batches of one ride take turns through an advisory lock.
  - It is deleted in the transaction that completes, cancels or closes the ride. That transaction takes the same advisory lock, and a batch reads the ride's status again under it, so a late batch cannot create the row again.
  - It is ignored `position-ttl` (2 h) after it was recorded, and stale after `en-route.max-location-age` (60 s).
- **Which points count:** recorded after boarding opened, at most 24 h ago and at most 2 minutes ahead of the server. A point older than the known position never moves the vehicle back; one less accurate than 100 m goes only into the trail. Repeating a batch changes nothing.
- **Trail:** `ride.ride_location_points`, monthly partitions, at most one point per 30 s. **[ASSUMPTION]** Deleted after 90 days (`D-21` data retention).
- **Passing stops:** the position is projected onto the route line, forward only, at most 200 m from the line and no further than a vehicle can have come since it was last seen on it. A stop is passed when the vehicle is more than 100 m beyond it, or has arrived at or left a later one. Before the ride starts nothing is passed.
- **ETA updates:** a new position asks the routing provider for the driving times to the stops ahead, at most every 30 s per ride, outside any transaction. ETA = time of that position + driving time + 60 s for every stop served in between. Without a fresh position it is the plan shifted by the last known delay. Such ETAs, and those from straight lines, are marked `approximate`.
- **Waiting for passengers:** a driver waits from the arrival, and never before the planned time, for the grace period of the vehicle category (usually car and minivan 3 minutes, minibus 5; staff can make it longer, §22). The apps get it with the live ride (`waitMinutes`).
- **Fan-out:** STOMP over WebSocket at `/ws`, with an in-memory broker on every instance and Redis pub/sub between them. Messages are sent after the commit; a slow or missing Redis costs messages, never a request.
- **Who may listen:** a connection signs in with the user's access token in the `CONNECT` frame and is closed when that token expires. Only the exact destinations of API specification §3.12 can be subscribed to. A ride's topics are for its driver and for passengers the booking module confirms; for positions this is checked again every 30 s, because a subscription can outlive a booking. Clients cannot send. Whoever follows a shared trip on the website polls instead (§15.1).
- **Fallback:** if the WebSocket connection fails, poll `GET /v1/rides/{id}/live` every 10–15 s (half as often in low-data mode, §17). Push notifications carry important state changes. WebSocket delivery is never the source of truth.

### 15.1 Following a trip, and calls for help

`safety` owns both. It reads trips through `booking` (`FollowedTrips`) and rides through `ride`; neither knows of `safety`. Settings: `condoride.safety`. Contracts: API specification §2.1, §2.4, §2.6, §2.7, §2.9.10.

- **Share links:** `<website>/t/<token>` with 256 random bits; only the SHA-256 is stored, so a link cannot be shown again, and making another is cheap (10 per trip). Whoever has the link sees one trip: first names, vehicle with plate, the person's own stops, and the position while they are in the ride. Never a phone number, a surname or another passenger. When the person has got off, the link says only that; it stops working 12 h after the planned end (`link-grace`), or at once when the passenger stops sharing.
- **The page** (`condo-website` `/t/{token}`) is public and asks the API from the visitor's browser every 15 s, so the address the rate limit sees is the visitor's. Polling and not `/ws`: no second kind of sign-in for one position every few seconds. It sends no referrer, is not indexed or cached, and its title and preview say nothing about the trip, because messaging apps fetch previews.
- **A call for help** is one row per person and ride (`safety.incidents`), written with the SMS to send in one transaction. Nothing refuses it (API specification §2.6). There is no event: nobody but `safety` acts on it.
- **Three ways to the safety desk:** a red bar on every page of the console, asked for every 10 s, also in a tab in the background (its title changes), and which says so when it cannot ask; an SMS to `CONDO_SAFETY_DESK_PHONES` (`D-20`); an `ERROR` log line that starts with `SOS:`, with ids only, for monitoring to page on (§24).
- **SMS to trusted contacts** in the caller's language: name, vehicle, link, police number. `incident_texts` is the outbox: sent right after the commit, then by the job `help-texts` every 10 s, 5 attempts (pauses 10 s, 20 s, 1 min, 2 min). They do not go through `Notifier`: the people have no account, and its daily limits must not apply. Each contact gets a link of their own, made at the moment of sending because only its hash is stored.
- **Those links** also show the call for help and where the phone was last, and work until the safety desk closes the call, 12 h at most. A link the passenger made shows neither: whoever they sent it to before may not be somebody who should know.
- **In the app** the call does not depend on the network: calling 991, 907 and 939 comes first and their numbers are built in; the SOS is repeated every 5 s until it is answered. It is kept in memory only: a call that arrived is found again after a restart, one that never got through has to be sent again. The position follows every 10 s while the app is open, until "closed". Missing permission or position never delays the call.
- **Closing** is for staff only, after somebody took it. "I am safe" tells the contacts, but could also be said under pressure, so the safety desk still checks.

### 15.2 Asking for help and reporting something

One way for everything that is not an emergency: lost items, payments, trips, accounts, and reports of accidents, harassment and unsafe driving. All are conversations between a user and staff (`safety.support_cases`, `support_entries`). Settings: `condoride.support`. Contracts: API specification §2.6, §2.9.11.

- **The topic decides who reads it.** `SupportTypes.Topic` names the desk. Every read and write of the staff passes the desks of the caller's roles, and a case of another desk does not exist for them: a report of harassment is not for everybody who answers questions about payments. A wrongly chosen topic is changed by staff; the case then leaves their desk.
- **Who waits** is a column, not a guess: `waiting_since` is set by the first message without an answer and cleared by an answer. The queue is sorted by it, so writing again neither helps nor harms.
- **Users see messages only.** No names of staff, no notes, not the reason for closing. Nothing tells a driver that somebody reported them, and the app says so before one writes.
- **A trip goes along by its booking or ride**, checked to be the user's. The app offers "Get help" on every trip; Help itself has no list of trips to choose from.
- **Ratings start nothing by themselves.** After a rating with "Unsafe driving" or "Rude" the app offers to tell what happened, with the trip filled in. A case that nobody meant to open has nothing to act on and nobody to ask.
- **Payment problems** ("I paid", "I did not get the money") are cases with the topic `PAYMENT`. Finance corrects what was booked with the corrections of payments design; the case is only the conversation.
- **Not in it:** pictures. They would need the storage, checks and retention of the driver's documents; staff call instead (phone numbers on request, audited).
- **Limits:** 5 open cases and 20 messages in 10 minutes per user. Closed cases can be opened again by writing for 14 days.
- **No alarm:** the console shows how many wait and asks every 20 s. An emergency is an SOS (§15.1); the report form shows the number of the police.

### 15.3 Passenger and driver reach each other

`contact` owns it. It reads bookings (`FollowedTrips`), rides and accounts through their application services; `safety` reads chats through `ReportedChats`. Settings: `condoride.contact`. Contracts: API specification §2.10, §2.9.10, §2.9.11. Decided by the founder on 2026-12-31 (D-21).

- **One conversation per booking,** not per person: the next trip starts a new one, and nobody can write to somebody they no longer ride with. The driver has one per booking on the ride, never a group.
- **When:** in writing from the confirmation (`CONFIRMED`, `BOARDED`) until `open-after` (1 h) after the passenger got off. By phone from `calls-before` (30 min) before the ride departs, until the same end. A cancellation or a no-show ends both at once. A trip that nobody ended closes `lost-after` (12 h) after its planned arrival. Afterwards the app leads to Help (§15.2), also for lost items.
- **Calls** go through the phone's own dialler, so they work without internet, and both see the real number. The server sends the number only inside the window, never from an endpoint with an idempotency key (its answers are stored), and never writes it to a log. The app keeps the numbers it has seen on the phone until the window ends or somebody signs out, so that a call needs no connection. Nobody can take back a number that was seen: masked calling needs a telephone provider and stays open in D-21.
- **Chat** is stored first and then asked for: the open chat polls. No WebSocket topic: a push says that there is something, and a chat lasts minutes.
- **Announced** by push for the first unread message and again after `tell-again-after` (2 min), not for every line. The push does not say what was written or by whom, because it passes through Google and Apple and shows on a locked phone. No SMS.
- **Staff** read a chat only through a call for help or a case of the safety desk that names the trip: the one booking when the passenger reported, all of the ride when the driver did. Each reading is in the audit log. There is no search and no list of chats, and support staff do not see them. This is what the privacy policy promises: change both together.
- **Kept** until 90 days after the last message of the conversation, also when one of the two deletes the account: whoever threatens somebody could otherwise delete what they wrote. The copy of a person's data (§20.3) holds both sides of their chats.
- **Limits:** 500 characters, 40 messages in 10 minutes per user. Text only.

## 16. Notifications

**Who does what.** `notification` knows nothing about rides or bookings. The module that owns an event listens to it, decides who should hear of it, and calls `notification.application.Notifier.send(Notice)`: type, user, parameters, target, dedupe key. Language, time display, phone number and devices come through the port `Recipients`, which `identity` implements, because `identity` already depends on `notification` for sign-in codes.

- **In-app always.** `send` stores the message in the caller's transaction (an outbox listener, so after the change has committed). Text is rendered when it is read, from `messages*.properties` (`notify.<TYPE>.title`, `.body`, `.push`, `.sms`), in the user's language, and with Ethiopian or international time as they chose. A missing key fails a test, not a user.
- **Push** to every device with a token, for each category that is on. The provider is a port (`PushSender`): Expo in staging and production, an inbox in memory locally (`GET /dev/v1/push-inbox?phone=`). A token the provider calls unregistered is removed.
- **Android channels** (created by the app, sent as `channelId`): `trips` for `BOOKING`, `DRIVING` and `REMINDER`; `alerts` for `ROUTE_ALERT`; `default` for `ACCOUNT` and `NEWS`.
- **SMS** only for critical types (`BOOKING_CONFIRMED`, `JOIN_ACCEPTED`, `JOIN_PAY_NOW`, `RIDE_CANCELLED`, `RIDE_NOT_OPERATED`, `DRIVER_ARRIVING`, `DRIVER_HERE`, `ROUTE_ALERT_MATCHED`), and only when no device can be reached: no token, not seen for more than 7 days, or every push failed. At most 5 a day per user, one of them a route alert, and a platform-wide ceiling. Segments are counted per type for cost.
- **Retries:** 5 attempts with growing pauses, until the message is no longer useful: each type has a time to live (a join request: until its deadline). Delivery is at least once; the app replaces a push that has the same message id.
- **Quiet hours** 21:30–05:30 in Addis Ababa: `ROUTE_ALERT`, `NEWS` and document reminders wait until the morning, unless the ride departs before 08:00 that morning. Everything else is sent at once.
- **Reminders** (API specification §3.15) are decided by `booking` (passengers) and `ride` (drivers). `LEAVE_NOW` is due `walk_minutes` + `condoride.booking.reminders.leave-buffer` (5 min) before the pickup: the planned time before the ride starts, the live estimate afterwards. `leave_reminded_at` is set in the transaction that sends it, so it is sent once. It is no longer useful at the pickup time. A reminder that is more than 10 minutes late (`latest`, after a standstill) is not sent.
  - A vehicle that is early moves the reminder forward. Whether it is too late, or the passenger booked after its time, counts from the later of plan and estimate, so an estimate that jumps forward loses no reminder.
  - Changing `walk_minutes` clears `leave_reminded_at`; the message's dedupe key (`leave-now:<booking>`) still allows only one.
  - The reminders for tomorrow have the person and the day as dedupe key, so a second round tells only those the first did not reach. A missed round is made up for until midnight in Addis Ababa; after that it does nothing, because "tomorrow" would be another day.
- **The driver is arriving** (`DRIVER_ARRIVING`, or `DRIVER_HERE` when the driver has already tapped that they are at the stop): one of the two, once per booking (`arrival_told_at`). Settings: `condoride.booking.arrival`.
  - Due `within` (3 min) before the vehicle gets to the passenger, by the estimate of §15. Without a fresh position nothing is said: the plan alone never makes this message.
  - Before the ride starts, not before the planned time minus `within`: many drivers live next to the first stop, and being near does not mean that they come. However early the vehicle is, never more than `earliest` (10 min) before the time the passenger was told.
  - For a pickup from the block (§8.7) the time is that of the block, and the text says "your block", never the label the passenger typed.
  - Not for somebody the driver accepted with the vehicle already that near: `JOIN_ACCEPTED` has just told them to go. Not once the vehicle has passed, or the passenger is on board.
- Sending never happens inside a database transaction. Logs carry ids, types and error codes, never text, tokens or phone numbers.

## 17. Mobile application architecture

- **Structure:** Expo Router with route groups `(auth)`, `(passenger)`, `(driver)` and a role switch; the driver group is enabled only for approved drivers (the server-provided capabilities list drives this).
- **Data layer:** a generated TypeScript API client; TanStack Query (or equivalent) for caching with persisted cache for reference data; secure token storage (`expo-secure-store`).
- **Offline queue:** driver actions (board, no-show, cash collected, complete, location batch) are stored locally with an idempotency key and device timestamp and replayed in order. The server accepts them if they are consistent with the ride state and the timestamps are plausible. Each event has its own transaction and is decided once (API specification §3.7): after a lost answer the whole batch is sent again. A rejected event is final, so a corrected one needs a new id.
- **Offline boarding:** the manifest includes the server's Ed25519 public key and, per booking, `pinCheck` = SHA-256 of `<bookingId>:<pin>`; never the PIN or the QR payload. The passenger's phone shows the QR payload (`bookingId`, `rideId`, `seats`, `exp`, signature), and the driver app verifies it, or the typed PIN, without a connection. `pinCheck` keeps PINs off the driver's screen but is no secret (four digits), so the server checks the code itself when the event arrives.
- **i18n:** all strings externalised (Amharic and English in MVP); Ethiopic fonts verified on low-end devices; numbers, currency (`ETB 120` / `120 ብር`) and dates through a single formatting utility.
- **Ethiopian time and calendar:** one well-tested utility. Ethiopian hour = `(hour24 − 6) mod 12` (0 shown as 12), with day-period words (ጠዋት morning, ከሰዓት afternoon, ማታ evening, ሌሊት night). Ethiopian-calendar conversion uses a vetted algorithm (13 months; the new year falls on 11 or 12 September depending on the leap year), with unit tests against reference dates. The backend never stores Ethiopian-format times.
- **Payments UX:** open the checkout URL in an in-app browser (`expo-web-browser`) and ask the server about the booking meanwhile, also behind the page; close the page when the seat is booked. Never treat a return URL as success. `condoride://` from the return page keeps the screen (`+native-intent.tsx`). The time left counts down to `holdExpiresAt`; after that the app says that it is checking until the server has decided.
- **Low-data mode ("Use less data"):** a switch in the account of passengers and drivers, off at first, kept on the phone and not in the account. Maps load no tiles and no letters: the way, the stops with their names, the cars and the person's own position are drawn on a plain ground. Exception: the map on which a passenger places their block (§8.7) loads its streets, because nobody finds a place without them. What the app asks again by itself every 10 s or more is asked half as often. Unchanged, because somebody waits for it or safety depends on it: a driver's answer to a request to join, requests that reach the driver, calls for help, and how often a driver's phone sends its position.
- **Release:** EAS Build; OTA updates (`eas update`) for JavaScript fixes; a minimum supported version is enforced via `/v1/app-config`: an older app is replaced by one screen that leads to the store [P01c], or to the website while the store address is not set, with a button to call the police. Looked at on every start and when the app comes to the front. It waits while they need the app: on a trip, while a driver is asked, and in the hour before a departure. Without an answer from the server the app is not called too old.

## 18. Admin console and public website

- **`condo-admin`:** separate hostname, staff authentication with MFA (TOTP), short sessions, optional IP allowlisting for finance roles. It uses `/admin/v1` endpoints only. Every page that shows personal data logs access.
- **`condo-website`** (Next.js; settings in its `README.md`):
  - **Public pages** in both languages below `/en` and `/am`: start page, `/routes`, `/drive`, `/terms`, `/privacy`. An address without a language goes to the one the browser asks for first, otherwise English. They are informational; booking and applying are in the app. Routes and lowest fares come from `GET /public/v1/routes`, at most 5 minutes old; without an answer the pages do without them.
  - **Pages that stand alone**, language chosen in the page, not in search engines: the shared trip `/t/{token}` (§15.1) with driver first name, vehicle, stops with expected times, and the position with a link to a map app; and `/payment-return`, which leads back to the app and says nothing about the payment.
  - **Terms and privacy policy** are texts in the repository (`lib/legal`), so every version is on record. The apps open them from the sign-in and the account. Their versions must equal `condoride.app.terms-version` and `privacy-version`, and the first day of a new one (`APPLIES_FROM`, shown on the page) that of `terms-change` or `privacy-change`; a test compares them, and the numbers in the texts with the settings. A version ending in `-draft` is marked as not in force and kept out of search engines.
  - `NEXT_PUBLIC_API_URL` is the API as browsers reach it; the API in turn needs the website's own address in `CONDO_WEBSITE_URL`, for the links it makes and as the only origin that may read `/public/v1` from a browser.

## 19. Maps, routing and places

- **Interfaces:** `RoutingProvider` (route, ETA, matrix), `GeocodingProvider` (search, reverse), `MapTileProvider` (client configuration). Provider DTOs stay in adapters.
- **[RECOMMENDATION]** Self-host OSRM (car profile) or Valhalla on the OSM Ethiopia extract, refreshed monthly. Validate ETAs on pilot routes at peak hours against real trips, and apply route-level time-of-day multipliers learned from ride trails (P2).
- **Route geometry:** created by operations, routed by the provider, adjusted by hand where needed, and stored as `geometry(LineString, 4326)` in a route version with stop offsets.
- **jOOQ and PostGIS:** **[ASSUMPTION — verify]** the open-source jOOQ edition does not provide built-in PostGIS types. Use a custom `Binding` to JTS `Geometry` (WKB), or keep spatial predicates in SQL fragments and views. Use `geography` for distance predicates in metres and `geometry` (SRID 4326, or a projected SRID such as UTM 37N) for line-locate operations. **[VERIFIED, M1]** jOOQ types `geometry` columns as its own `org.jooq.Geometry`, so they use `JtsGeometryColumnBinding`; `geography` columns use `JtsGeometryBinding`.
- **Failure handling:** if routing is unavailable, registered-route search still works using planned location times; ETAs are marked "approximate". ETAs are never fabricated as precise.
- **OSRM adapter (M1):** `RoutingProvider.route(points)` (OSRM `route` service: GeoJSON geometry, distance, duration, leg durations) and `matrix(sources, destinations)` (`table` service). Spring `RestClient` with a 1 s connect and 3 s read timeout (`condoride.routing.*`; base URL `CONDO_OSRM_URL`, locally `http://127.0.0.1:55000`). Any failure, timeout or unusable answer falls back to great-circle distance × 1.3 at 22 km/h, labelled `STRAIGHT_LINE` and stored as `route_versions.routing_source`; clients show such values as approximate. `condoride.routing.provider=straight-line` uses the fallback alone (tests, environments without OSRM).
- **Route offsets:** when a route version is created, each location's `offset_m` = `ST_LineLocatePoint` fraction × `distance_m`, located on the remainder of the line after the previous location so offsets never decrease; `typical_offset_s` comes from the OSRM leg durations, or in proportion to distance on the fallback. The geometry is stored as `geometry(LineString, 4326)` (line-locate operations), points as `geography(Point, 4326)`.

## 20. Identity, security and privacy

### 20.1 Authentication

- **Passengers and drivers:** phone number + 6-digit OTP via SMS (5-minute expiry, 5 attempts, rate-limited per phone, device and IP). Then an access JWT (15 min, signed ES256 by the backend with a P-256 key supplied as a JWK in `CONDO_JWT_SIGNING_JWK`; the `oauth2-resource-server` starter validates it; audience `condo-ride-app`, staff tokens `condo-ride-admin`) and a rotating refresh token (30 days, stored hashed, bound to the device, with token-family reuse detection). Codes are stored as HMAC-SHA256 with a server pepper (`CONDO_OTP_PEPPER`) and are valid only from the device that requested them. ES256 rather than EdDSA: Nimbus needs Google Tink for Ed25519 signing, and ES256 is supported by every JWT library without extra dependencies.
  - **Code requests:** the new code is stored and sent first; the phone's older open codes are invalidated only after the SMS went out, so a failed send (`SERVICE_UNAVAILABLE`) leaves the code the user already has working and clears the 60-second cooldown. A platform-wide ceiling on sign-in SMS (`condoride.identity.rate-limits.sms-global`, 500 per 10 min) limits SMS pumping (toll fraud); past it requests get `RATE_LIMITED`.
  - **Residual risk — code replacement:** because a new code replaces the open one, anyone who knows a phone number can invalidate that person's code once per cooldown (60 s, at most 5 per hour per phone). It is a nuisance, not a takeover: the attacker never sees a code, and the victim can request a new one when the limits allow. Accepted for the MVP; revisit (for example keep the two newest codes valid) if support sees it.
  - **Consents at sign-in:** `termsVersion` and `privacyVersion` must equal the current `condoride.app` policy versions served by `/v1/app-config`; otherwise `VALIDATION_FAILED`, so a stale or forged client cannot record consent to a document that is not in force. `POST /v1/me/consents` checks TERMS and PRIVACY grants the same way.
  - **A new version** of the terms or the privacy policy is told in the app before it applies, as both texts promise: `/v1/me` lists it (`newPolicies`) for whoever agreed to an earlier one, with the day and the change from `condoride.app.terms-change` or `privacy-change`. A sheet on the passenger's Home and the driver's Today shows it [P22a, P22b]; OK records the consent, "Later" brings it back when the app starts the next time. Not during a trip, nor in the hour before a driver's one. Whoever does not press OK is not locked out: somebody may need the app to get home, or to call for help.
  - **Refresh rotation:** every refresh exchanges the token for a new one (`identity.refresh_tokens.replaced_by` links them). Reuse of a rotated token, use from another device, or presenting a revoked token revokes the whole family. **Retry grace:** a retry from the same device within `condoride.identity.refresh-retry-grace` (60 s) of the rotation, while the replacement is still unused, is a lost response rather than theft: it gets a fresh token and the unused replacement is revoked, so the family keeps exactly one live token. If whoever held the revoked replacement presents it later, the family ends. Concurrent refreshes of one token serialise on the row lock and end with one live token. A suspended or closed account gets `ACCOUNT_DISABLED` and its family is revoked.
  - **Client address:** rate limits and sign-in records use the address Tomcat reports. `server.forward-headers-strategy: native` takes it from `X-Forwarded-For` only when the connection comes from a proxy in `condoride.network.trusted-proxies` (`CONDO_TRUSTED_PROXIES`: CIDR blocks or a regex; empty by default, so the header cannot be spoofed). Set it to the load balancer's addresses in staging and production.
- **Staff:** separate realm (`identity.staff_users`); email + password + TOTP MFA, or SSO later; 8-hour sessions. API in API specification §2.9.
  - **Passwords:** Argon2id (salt 16 B, hash 32 B, m = 19 MiB, t = 2, p = 1; Spring Security with Bouncy Castle) behind a `DelegatingPasswordEncoder`, so every hash carries its algorithm id (`{argon2}…`) and older hashes are re-hashed at the next sign-in. At least 12 characters wherever a password is set. Unknown emails are checked against a dummy hash, so they fail like wrong passwords (`INVALID_CREDENTIALS`) and take as long; `ACCOUNT_DISABLED` only after a correct password. Rate limits per email (hashed key, 10 per 15 min) and per IP (30 per 15 min).
  - **Two steps:** a correct password returns a random `mfaToken` (stored as SHA-256 in `identity.staff_mfa_challenges`, 5 minutes, 5 wrong codes, single use). It is not a JWT and is accepted only by the MFA endpoints.
  - **TOTP (RFC 6238):** HMAC-SHA1, 6 digits, 30-second steps, 160-bit secret; issuer "Condo Ride", label = email. The previous, current and next step are accepted; the last accepted step is stored (`totp_last_step`) and a step at or before it is refused, so a code works only once. Codes are compared in constant time. Enrolment keeps the new secret on the challenge row until the first code confirms it.
  - **Encryption at rest:** the TOTP secret is stored in `totp_secret_enc` with AES-256-GCM (`platform.crypto.FieldCipher`: version byte, 96-bit random nonce, ciphertext, 128-bit tag; the table, column and row id are bound as associated data, so a value copied elsewhere does not decrypt). The key is `CONDO_DATA_ENCRYPTION_KEY` (base64 of 32 bytes, `openssl rand -base64 32`); the application does not start without it, and refuses the fixed development key (application-local.yaml and tests only) under `staging` and `prod`. Driver document numbers use the same cipher (§20.3); payout account numbers will too.
  - **Sessions:** the MFA step opens an `identity.staff_sessions` row (8 hours, IP, user agent) and returns a staff JWT (`aud=condo-ride-admin`) that lives as long as the session and carries its id as `sid` and the distinct role names as `roles` (`ROLE_<role>` authorities). The `/admin/v1` chain checks on every request that the session is neither revoked nor expired and the staff member is `ACTIVE` (one indexed query; staff traffic is low). Logout revokes the session. There is no staff refresh token.
  - **Roles and scopes:** `identity.staff_role_assignments` (`GLOBAL` or `COMMUNITY` + community id). Other modules check them through `identity.application.StaffAccess` (`hasRole(staffId, role, communityId)`, `require(…)`), which reads the current assignments. Roles do not imply each other, not even `PLATFORM_ADMIN`, so separation of duties holds.
  - **Staff management** (`StaffManagement`, API §2.9.3): only a GLOBAL `PLATFORM_ADMIN`, checked in the database on every call. Each change takes one PostgreSQL advisory lock, checks the administrator's role again and then locks the account, so of two administrators removing each other at once the second is refused and one active `PLATFORM_ADMIN` always remains. Nobody can change their own roles, disable themselves, or reset their own password or MFA through it (that would bypass the current password). A role change, disable or reset revokes the person's sessions and consumes open `mfaToken`s in the same transaction. Sign-in locks the staff row before the challenge and compares the password hash again under that lock, so an old password cannot finish a sign-in after a reset.
  - **Temporary passwords:** 20 random characters (about 99 bits), returned once with `no-store`, stored only as a hash, never logged or audited. While `must_change_password` is set, a filter after authorisation (`StaffPasswordGate`) refuses every `/admin/v1` call except `me`, `me/password` and `auth/*`; new endpoints are closed by default. Changing one's own password needs the current one, is limited to 5 attempts per person per 15 minutes and ends the person's other sessions.
  - **Audit:** `STAFF_USER_CREATED`, `STAFF_MFA_ENROLLED`, `STAFF_SIGNED_IN` and `STAFF_SIGNED_OUT` are written to `admin.audit_logs` in the same transaction. Failed attempts on a known account are SYSTEM entries `STAFF_SIGN_IN_FAILED` with the reason (`WRONG_PASSWORD`, `ACCOUNT_DISABLED`, `WRONG_MFA_CODE`, `MFA_ATTEMPTS_EXHAUSTED`); attempts on unknown emails are only logged, with the email redacted (`h***@domain`). Passwords, codes, secrets, `mfaToken`s and tokens are never logged or audited.
  - **Bootstrap:** with `CONDO_BOOTSTRAP_ADMIN_EMAIL`, `CONDO_BOOTSTRAP_ADMIN_PASSWORD` and `CONDO_BOOTSTRAP_ADMIN_FULL_NAME` set, startup creates a global `PLATFORM_ADMIN` while there are no staff users (under a PostgreSQL advisory lock). The `local` profile uses this to seed `admin@condoride.local` / `condo-ride-local-admin`, and adds `officer@condoride.local` (VERIFICATION_OFFICER), `finance@condoride.local` (FINANCE_OFFICER) and `approver@condoride.local` (FINANCE_APPROVER); the admin password is refused under `staging` and `prod`. New accounts enrol MFA at their first sign-in.
- Changing the phone number requires OTP on both the old and new numbers or a support identity check.
- **[OPEN D-16]** Fayda (national digital ID) verification for drivers if authorised relying-party access is obtainable; otherwise manual document review.

### 20.2 Authorisation

- Role-based (`PASSENGER`, `DRIVER`, staff roles with scope) plus resource ownership checks in every application service. This prevents IDOR/BOLA: every access to a booking, ride, wallet or document checks the caller's relationship to it.
- Driver capabilities are evaluated server-side: approved, documents valid, vehicle approved, cash-eligible.

### 20.3 Data protection [see regulatory review, D-21]

- **Data minimisation:** exact home locations are stored only as private saved places; drivers see stops and the passenger's first name only. Exception: a passenger who chooses a pickup from the block (§8.7) shows that ride's driver the block they typed and its point, until they got off or the booking ended. It is erased with the account and in the copy of a person's data.
- **The driver's photo** (§8.6) is shown to signed-in people only, as a small picture without metadata. It is deleted with the account at once, also for a driver whose papers stay for the authority. The app keeps loaded pictures on the phone until signing out.
- Phone numbers are masked in the UI and revealed only within the contact window (§15.3).
- **Encryption:** TLS 1.2+ everywhere; encrypted database storage and backups; field-level encryption (application-managed keys in a KMS or secret manager) for national ID numbers, licence numbers, payout account numbers and document metadata. Document files live in private object storage with short-lived signed URLs.
  - **Document numbers:** AES-256-GCM through `FieldCipher`, bound to the row. Uniqueness uses `FieldCipher.keyedHash` (HMAC-SHA256 with a key derived from `CONDO_DATA_ENCRYPTION_KEY`), so rotating that key also means recomputing the hashes. Numbers are never logged or audited; only the officer's driver detail returns them.
  - **Boarding codes:** the PIN is encrypted with `FieldCipher`, bound to the booking. QR payloads are signed with Ed25519 (API specification §3.5) using `CONDO_BOARDING_SIGNING_KEY`: 32 random bytes in base64 (`openssl rand -base64 32`). Under `local` and `test` a missing key is replaced by a throwaway one; elsewhere the application does not start without it. Neither code appears in logs or events.
  - **Stored idempotent responses** (`platform.idempotency_records`) are encrypted with `FieldCipher` too, because a booking response contains the codes.
  - **Object storage** (`platform.storage.ObjectStorage`, S3 adapter, path-style): one private bucket, random keys without personal data. Configure it with `CONDO_S3_ENDPOINT`, `CONDO_S3_PUBLIC_ENDPOINT` (the host phones and browsers reach, used in signed URLs; defaults to the endpoint), `CONDO_S3_REGION` (default `us-east-1`), `CONDO_S3_BUCKET`, `CONDO_S3_ACCESS_KEY` and `CONDO_S3_SECRET_KEY`. The application does not start without endpoint, bucket and keys. Only the `local` profile creates the bucket (`condoride-private` on SeaweedFS).
- **Retention (proposed, `D-21`):** ride location trails 90 days; KYC documents for the duration of the driver relationship plus the legally required period; financial records for the statutory period (assume 10 years until confirmed); chats of passenger and driver 90 days after the last message (decided by the founder, 2026-12-31); OTP logs 30 days. A daily job (`OtpPurgeJob`) deletes sign-in codes and staff MFA challenges older than 30 days, refresh-token families whose every token expired more than 30 days ago (rotated and revoked tokens of a live family stay for reuse detection), and staff sessions expired more than 30 days ago.
- **Data subject rights (M8b).** The app gives a copy and deletes the account; staff log what comes in another way (API §2.9.16).
  - `platform.privacy.PersonalData` is a port that every module with personal data implements: what is still open, what is lost, what to pause, what to erase, what belongs in the copy. `identity` asks all of them and knows none. A new table with personal data needs its module to answer here; the tests search every table of the database for what is left of a deleted person (`Traces`).
  - **Copy:** made when asked, not stored on the server; the log says only that it was made. The app hands it to the phone's share sheet and removes its own file.
  - **Deleting:** closed at once, erased by a daily job (`AccountErasureJob`) after `condoride.identity.time-to-change-mind` (14 days). A sign-in before then restores it. A suspended account can neither be deleted nor restored by its owner. The job asks again whether something is open (a late correction of a balance, for example); then it logs a warning and tries again the next day.
  - **Erased:** phone, names and date of birth; sessions, devices and sign-in codes; trusted contacts, saved routes and alerts, searches; messages; share links; names of fellow travellers, reasons typed when cancelling, comments of ratings; ride credit and the invitation code. A driver who was never approved: papers with their files, profile and vehicles.
  - **Kept, without a phone number:** bookings, rides, ledger and receipts; stars; requests for help and calls for help; the audit log; chats of passenger and driver until their 90 days are over (§15.3). A driver who was approved: papers, licence and ID numbers (encrypted), and the name that passengers see on past trips (D-21).
  - **Known gap:** somebody who deletes the account and signs up again with the same number is new to us and could earn an invitation reward again, within the budget of the programme.
- **Consent records** for location sharing, marketing, trusted contacts and terms versions. Trusted contacts: granted by adding the first one, withdrawn by removing the last. Drivers and other passengers never see them; the safety desk sees the numbers on request, which is audited.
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
  - Built in M7f: the log of requests with the day until which each has to be answered, and the register of breaches with the 72 hours (API §2.9.16). Copying and erasing the data of a person is still work by hand; the endpoints for it are not built.

### 20.4 Application security

- Validate all input; the server owns fares, capacity, roles, rewards and payment results.
- Rate limits (Redis fixed-window counters) on OTP, login, search, booking, payments, referrals and location. One Lua script per hit (`INCR`, `PEXPIRE` on the first hit, re-applied if a key has no TTL), so a counter always expires and `Retry-After` is the time left. Keys hold no personal data in clear: phone numbers, device ids, emails and addresses are HMAC-SHA256 with the server pepper. IP limits count per IPv4 address or per IPv6 /64.
- **Development endpoints** (the dev SMS inbox) exist only when configured and only under the `local` or `test` profile (an allow-list: any other profile refuses to start). They are public exactly when their bean exists (`DevOnlyEndpoint`).
- **Database errors:** pgjdbc runs with `logServerErrorDetail=false`, so exception messages never carry the failing row. A violated constraint is answered as a problem (`VALIDATION_FAILED` for check and not-null, `INVALID_STATE` for unique, foreign-key and exclusion conflicts) and only its SQLState and constraint name are logged.
- **Webhooks:** provider signature verification, a timestamp/replay window where supported, an idempotent event store, and an allowlist of provider IPs if published.
- **Secrets:** in a secret manager or environment, never in the repository or the mobile bundle. The mobile app holds only public keys and configuration.
- **Scans in CI** (`.github/workflows/security.yml`: pull requests, `main`, every Monday): known vulnerabilities in dependencies (OSV-Scanner), static analysis of the code (Semgrep), secrets in the files and the whole git history (Gitleaks). The same scans run locally with `infra/security/scan.sh [dependencies|code|secrets]`. A finding fails the check; an exception needs a reason and an end date in `infra/security/osv-scanner.toml`. Scanner images and GitHub actions are pinned by hash.
- **Access list:** `src/test/resources/endpoint-access.txt` names who may call each endpoint. `EndpointAccessTests` calls all of them without a token, with a token of the wrong side and as every role that is not listed. A new endpoint fails the test until it is on the list.
- **Other people's records:** `SomebodyElsesRecordsTests` calls every passenger and driver endpoint that takes an id with somebody else's id. The answer is 404, the record stays as it was, and the owner still succeeds. Endpoints that count attempts count them before they look the record up.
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

- **Rules that staff change in the console** (M7f, API §2.9.14): cancellation, waiting at the pickup, joining a ride on its way, pickup from the block (§8.7), cash, booking cutoff, ranking weights. The module that a rule belongs to declares it as a bean (`admin.application.Rule`: key, and for each value its unit, usual value and limits) and reads it with `Rules.current(key)`; `admin` stores, checks, versions and audits it. A new rule is one bean and its texts in the console.
  - The usual values stay in `application.yaml`. `admin.policy_settings` holds one row per change, append-only; the newest version counts, for everybody (no scopes per route or community, no start in the future: nothing needs them yet).
  - Rules are read from the database when they are used, once per request, so a change counts at once on every server.
  - What the terms of use promise is a limit, not only a usual value: cancellation can only become cheaper and waiting only longer. Something stricter needs new terms, and with them a new usual value in `application.yaml`; the website's test compares the two.
  - What a rule did stays with what it did it to: a booking keeps the version and the values of its cancellation policy, a search the version of its weights, a join request its deadline.
  - Cash (`D-35`) is the rule `cash`, off as delivered. `payment.application.CashPayment.on()` is asked wherever a ride says how it can be paid: publishing, search (once for all results, in `OfferedSections`), details, quote, booking, accepting a request, repeating bookings. A ride takes cash while the switch is on **and** its driver agreed (`rides.cash_allowed`, `recurring_schedules.cash_allowed`); these columns hold the driver's word only and do not change with the switch.
- Feature flags (`admin.feature_flags`) for: exact-pin service, the passenger deposited wallet, promotion redemption on cash rides, waitlist, ArifPay availability, passenger credit (kill switch, off in every environment until `D-07` is approved). Segment inventory is core schema, not an optional flag. None of these features is built yet, and no code reads the flags except `GET /v1/app-config`; whoever builds one makes the server ask for its flag. Joining rides on their way is the rule `joining`, and per ride `en_route_booking_enabled`.
- Deployment configuration that is not a policy setting stays in `application.yaml` and the environment: operator types and required documents (`condoride.driver.*`) and object storage (`condoride.storage.*`, §20.3).
- Configuration changes are audited; finance-relevant changes (commission, cash thresholds) require an approver.

## 23. Performance, scalability and resilience

**Pilot sizing assumption [ASSUMPTION]:** fewer than 2,000 daily rides, 10,000 daily active users, 500 concurrent drivers sending location every 15–30 s (about 30 writes/s). A single PostgreSQL instance and two backend instances comfortably handle this. Re-evaluate at 10× this level.

- Search: p95 < 300 ms on indexed queries; paginate results.
- **Redis lost:** commands fail at once (`REJECT_COMMANDS`, 1 s at most). Limits that only keep order let everybody pass (`RateLimiter.hit`); limits that protect codes, passwords and SMS money refuse with `503` (`hitOrRefuse`). Live messages are lost, and phones see the change when they next ask.
- **Overload:** a request waits at most 5 s for a database connection (`CONDO_DB_WAIT_MS`, pool of `CONDO_DB_POOL_SIZE` 20) and is then answered `503` with `Retry-After`. The server does not keep working for people who have given up. A general limit of requests per address belongs in the reverse proxy; the API limits only what is worth abusing (§20.4).
- Routing matrix calls are bounded and cached briefly per area.
- Timeouts, retries with jitter and circuit breakers on every external call (payments, SMS, routing, push).
- Degraded modes: payments unavailable → cash only where platform and driver allow it, with a banner; routing unavailable → registered-route search continues using planned times while ETAs are labelled approximate; push unavailable → SMS for critical events.
- Backups: continuous WAL archiving with point-in-time recovery; a monthly restore drill (`infra/backup/drill.sh` rehearses the method; steps and records in the [runbooks](CONDO_RIDE_RUNBOOKS.md) §4).
- Scale path: read replica for reporting → partitioning → extract location ingestion into separate deployables only if measured load requires it.

## 24. Observability and operations

- What to do when something breaks: [runbooks](CONDO_RIDE_RUNBOOKS.md).
- Correlation ID per request, propagated to events, journals and provider calls.
- **Logs and numbers** (`infra/deploy/monitoring`): Loki and Prometheus for 30 days on the server, alerts through Alertmanager to Telegram without personal data, two Grafana dashboards: the server, and rides and messages.
- **Numbers of the API** (`platform.metrics`, `GET /actuator/prometheus`): only the monitoring reads them, inside the server and with a token of its own (`CONDO_METRICS_TOKEN`; without one the page is closed). The proxy does not lead there, and no sign-in opens it.
  - What happened (`Tally`, counted once the transaction has committed, per instance: add them up): `condoride.bookings {from, to}`, `condoride.refusals {code}`, `condoride.sms {kind, outcome}`, `condoride.push {outcome}`, `condoride.locations {outcome}`, `condoride.route.alerts.sent`, `condoride.payments {purpose, outcome}`, `condoride.payment.webhooks {provider, outcome}`; `condoride.jobs {name, outcome}` with the time each run took, `condoride.jobs.misfired {name}`; requests by pattern of the address, never the address itself.
  - What waits now (`Level`, read from the database every 15 seconds, the same for every instance: take the greatest): `condoride.outbox.waiting`, `condoride.outbox.oldest.seconds`, `condoride.messages.late.seconds`, `condoride.bookings.lapsed`, `condoride.rides.in.progress`, `condoride.rides.overdue`, `condoride.payment.exceptions`. One that cannot be read has no value.
  - Labels are short lists of codes. Never an id, a person, a phone number, a place or a text. The library's own numbers of outgoing requests are off, because their label would hold the coordinates sent to the road network.
- **Dashboards** (payments, webhooks and reconciliation come with M6): API latency and errors; booking conflicts; hold expiries; payment success rate per provider and method; webhook lag; outbox backlog; Quartz misfires; SMS delivery rate; location ingestion rate; reconciliation exceptions; route alert match rate; en-route booking acceptance rate.
- **Alerts** (`alerts.yml`, `log-alerts.yml`; those for payments come with M6): payment success rate drop, outbox backlog above threshold, reconciliation mismatch, ledger imbalance (must never happen), stale in-progress rides, calls for help (log lines that start with `SOS:`, paged to the safety desk, §15.1).
- Logs never contain OTPs, tokens, full phone numbers, ID numbers or payout account numbers.

## 25. Testing strategy

- **Unit:** pricing and directional rules; rounding; commission and waivers; state machines (ride, booking, payment, liability); route compatibility filters; ranking; cash thresholds; FIFO allocation; reward qualification and budget; Ethiopian time/calendar conversion.
- **Integration (Testcontainers with PostGIS and Redis):** spatial queries; constraints; concurrent last-seat booking on overlapping segments (N threads); seat reuse on non-overlapping segments; concurrent cash bookings at the threshold; en-route booking with driver approval; outbox redelivery; webhook duplicates and replays; late payment after hold expiry; ledger balancing per journal; recurring generation idempotency; route alert matching.
- **Provider contract tests:** against the Chapa and ArifPay sandboxes (recorded fixtures for CI).
- **End-to-end (staging):** every acceptance criterion in product requirements Section 25, including offline boarding (airplane mode) and SMS fallback.
- **Non-functional:** authorisation/IDOR suite and rate limits (§20.4); load test of search, booking bursts at morning peak and location ingestion; low-end Android performance; accessibility; restore drill.
- **Financial invariants (run continuously in staging and nightly in production):** every journal balances; materialised balances equal the sum of postings; liability outstanding equals amount minus allocations; the cash position equals the recomputation from liabilities.

**Load test** (`infra/load/run.sh`, k6): a database of its own with 600 drivers, 10,000 passengers, 74,000 rides and 130,000 bookings; for one minute 500 vehicles report their position and are followed, while people search, open rides and book; in the middle 60 people want the last four seats of one ride. It fails when an answer is wrong, when p95 is above 300 ms (quotes and bookings 500 ms), when the burst sells anything but four seats, or when the data is inconsistent afterwards (`check.sql`: seats, allocations, double bookings, undelivered events). `SCALE=0.2` is a fifth of these rates.

Measured on 2026-12-27, one API instance and the database on one laptop that was busy with other work, so the times are an upper bound and have to be measured again on the staging machine:

| | A fifth (`SCALE=0.2`, 50 requests/s) | Full (237 requests/s, API already warm) |
|---|---|---|
| Right answers | 3,974 of 3,974 | 19,065 of 19,065 |
| Usual time (median) | 10–125 ms | 45–450 ms |
| p95 | 125–350 ms; search 550 ms | 0.4–1.6 s; search 2.8 s |
| Seats sold in the burst | 4 | 4 |
| Consistency rules broken | 0 | 0 |

One instance answers about 400 mixed requests a second, whether 64 or 800 wait at once. The p95 goals are **not yet shown** for the full rates.

## 26. Deployment and environments

- **Environments:** `local` (docker-compose: PostgreSQL+PostGIS, Redis, OSRM with an Addis extract, mock SMS, provider sandboxes), `staging` (provider sandboxes; anonymised data), `production`.
- **CI:** build, unit and integration tests, jOOQ codegen check, OpenAPI diff check, migration dry-run, container image, deploy to staging; production deployment requires manual approval.
- Flyway migrations run as a separate step before rollout (`MigrateDatabase`, in the image of the API).
- **Server** (`infra/deploy`, how to use it: its README): staging and production are one Linux server with Docker Compose. Traefik is the only way in; two API instances, replaced one after the other, the one being replaced without requests; the monitoring of §24; backups to another machine (§23). `rehearse.sh` checks all of it on one machine, also in CI. A second server for availability comes when the pilot needs it.
- **Reachable from outside:** `/v1`, `/public/v1`, `/ws` and readiness of the API; the website; the console; signed reads and uploads of the object storage. `/admin/v1` is only for the console, inside the server. The console passes on the address of the member of staff (`X-Forwarded-For`), so that sign-in limits and the audit log see the person and not the console.
- **Limit per address** in the proxy: 100 requests a second (300 at once) for the API. Generous, because a mobile network can stand behind one address.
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
