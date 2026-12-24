# Condo Ride — Technical Design Specification

**Document:** Technical architecture and engineering design
**Version:** 2.1
**Status:** Reviewed baseline — implementation-ready for the MVP scope, subject to the open decisions in the decision register
**Date:** 2026-12-09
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
| Database | PostgreSQL 17+ with PostGIS 3.5+ and `pg_trgm` | **[RECOMMENDATION]** Pin to the managed/host-supported versions. |
| Module boundaries + outbox | **Spring Modulith** (module verification, event publication registry as a transactional outbox) | **[RECOMMENDATION]** Adopt if compatible with Boot 4.2; otherwise implement the outbox table described in Section 11. |
| Scheduling | Quartz with JDBC job store (clustered) | In repo. |
| Cache / transient state | Redis (latest driver locations, rate limits, short-lived caches, WebSocket fan-out) | In repo. Never authoritative for money, seats or eligibility. |
| Real-time | Spring WebSocket (STOMP), with push notifications and polling fallback | In repo. |
| Auth | Backend-issued JWT access tokens (asymmetric signing) + rotating refresh tokens; phone OTP | Resource-server starter in repo. See Section 20. |
| Routing / ETA / matrix | **Self-hosted OSRM or Valhalla on the OpenStreetMap Ethiopia extract** behind a `RoutingProvider` interface | **[RECOMMENDATION, OPEN D-23]** Lower cost and no foreign-currency per-request fees; validate accuracy on pilot routes. |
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
| 5 | `geo` | Communities, memberships, places/hubs, pickup zones, aliases, service areas, routes, route versions and ordered route locations; routing/geocoding adapters | MVP |
| 6 | `ride` | Driver operating sessions/journeys, recurring schedules, rides, collection/service locations, route locks, ride stops, segment inventory, ride lifecycle, location trail | MVP |
| 7 | `booking` | Bookings, travellers, segment allocations, seat holds, recurring seat bookings, boarding, attendance, waitlist (P2) | MVP |
| 8 | `demand` | Searches, ride requests, dispatch batches, ride offers, demand aggregation, journey opportunities, matching and ranking | MVP |
| 9 | `pricing` | Fare tables, distance rules, directional pricing rules, commission rules, quotes, driver earnings estimates, policies | MVP |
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
DriverProfile 1─* DriverModeSetting (one per operating mode)
Community 1─* Place(HUB/LANDMARK) ; PickupZone *─* Place
Route 1─* RouteVersion 1─* RouteLocation *─1 Place ; Route 0..1─1 reverse Route
RecurringSchedule 1─* Ride
Ride *─0..1 RouteVersion, Vehicle, Driver
Ride 1─* RideServiceLocation (initial collection points and driver-enabled pickup/drop-off)
Ride 1─* RideStop (ordered planned locations after route establishment)
Ride 1─* RideSegment 1─* BookingSegmentAllocation *─1 Booking
Ride 1─* Booking 1─* BookingTraveller ; Booking *─1 FareQuote
RecurringSeatBooking 1─* Booking (one per generated ride)
RideRequest 1─* RideOffer ; RideOffer 0..1─1 Ride ; RideRequest 0..1─1 Booking
JourneyOpportunity *─* RideRequest ; JourneyOpportunity 1─* JourneyOpportunityDispatch ; JourneyOpportunity 0..1─1 Ride
PaymentIntent *─1 Booking|DriverDeposit|Settlement ; PaymentIntent 1─* ProviderEvent ; Refund *─1 PaymentIntent
LedgerJournal 1─* LedgerPosting *─1 LedgerAccount
Ride(cash, completed) 1─0..1 CommissionLiability 1─* SettlementAllocation
DriverRewardProgramme 1─* DriverRewardAward 1─* CommissionWaiver 1─1 Ride
```

A ride stores its operating mode (`SCHEDULE`/`INSTANT`), route-selection strategy/status, optional route version and route direction (`OUTBOUND`/`RETURN`/`OTHER`), driver-configured limits and departure policy. Bookings store their own boarding/alighting details and segment allocations; passenger bookings never duplicate the route entity. The intended route, driver-enabled locations, passenger-specific pickup/drop-off and the actual GPS route trail are separate concepts.

## 8. State machines

All transitions run in backend application services, inside a database transaction that also writes a history row (actor, actor type, reason, correlation ID, timestamp) and an outbox event. Clients request transitions; they never set states.

### 8.1 Ride lifecycle

States: `DRAFT`, `MATCHING`, `PUBLISHED`, `READY_TO_DEPART`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`, `NOT_OPERATED`, `EXPIRED`.

`MATCHING` means the driver is open to requests but the journey is not yet directly bookable: an Instant Mode availability session, or a Schedule Mode journey published under `FIRST_ACCEPTED_REQUEST` without an established route. `PUBLISHED` means a concrete route/departure or pickup commitment exists and compatible passengers may book subject to the rules below.

| From → To | Trigger / actor | Preconditions | Side effects | Reversible |
|---|---|---|---|---|
| (new) → `DRAFT` | Driver saves without publishing; offer proposal | Approved driver | — | — |
| `DRAFT` → `MATCHING` | Driver enables instant availability; driver publishes route-undecided schedule journey | Driver/vehicle approved; mode enabled; no conflicting active journey | `DriverAvailabilityChanged` or `RideMatchingOpened`; location sharing starts for instant | Yes, to `EXPIRED`/`CANCELLED` |
| `DRAFT` → `PUBLISHED` | Driver publishes a concrete scheduled journey; schedule generator | Driver approved, documents valid, vehicle approved, seats ≤ capacity, fare within platform rules, departure in future/horizon, at least one collection point | `RidePublished`; route alerts evaluated | Yes, to `CANCELLED` |
| `MATCHING` → `PUBLISHED` | First booking confirmed or concrete proposed ride accepted | Route selected/locked; booking confirmation completed | Compatible remaining seats become bookable | No |
| `MATCHING` → `EXPIRED` | Matching/availability window or schedule departure horizon ends without a confirmed booking | No active booking or pending confirmation | Pending offers expire; route lock released | No |
| `PUBLISHED` → `READY_TO_DEPART` | Driver “Ready” or system at T-15 min (configurable) | Schedule Mode | Manifest refreshed; passengers notified | No |
| `MATCHING`/`PUBLISHED`/`READY_TO_DEPART` → `IN_PROGRESS` | Driver starts pickup navigation or ride | Required bookings are boarded, no-show or still pending at later pickups; conflict check passes | `RideStarted`; live tracking on; route status `ACTIVE` | No |
| `IN_PROGRESS` → `COMPLETED` | Driver “Complete”; operations on behalf with evidence | Every booking is `COMPLETED`, `NO_SHOW` or `CANCELLED`; cash collection recorded for each cash booking | `RideCompleted` → earnings, liabilities, waivers, reward progress, cashback | No (corrections via adjustments) |
| `DRAFT`/`MATCHING`/`PUBLISHED`/`READY_TO_DEPART` → `CANCELLED` | Driver, operations, system (driver suspended) | Not started | Active bookings cancelled with applicable refunds; driver reliability event when at fault; route selection `RELEASED` | No |
| `PUBLISHED`/`READY_TO_DEPART` → `NOT_OPERATED` | Conditional departure deadline or departure grace passes | Minimum passengers/revenue not met and driver declines to operate | Bookings cancelled without passenger fault; full digital/wallet refunds or explicit alternatives; no ride earnings or cash commission liability | No |
| `IN_PROGRESS` (stale) | Not completed by planned arrival + 3 h | — | Operations alert; **no automatic completion** (protects cash-liability accuracy) | — |

**Bookability** (computed): `PUBLISHED` or `READY_TO_DEPART` before cutoff with enough seats on every requested section; `IN_PROGRESS` when joining is enabled and the pickup is still ahead. `MATCHING` journeys receive requests/offers but are not directly bookable.

**Discovery filters** (computed, never stored as states) **[AGREED]**: Newly published (`published_at > now − N h`), Scheduled (`departure_at > now + departing_soon_window`), Departing soon (`departure_at ≤ now + window`), On the way (`IN_PROGRESS` or en route with joining enabled), Available seats (minimum available capacity over the requested sections ≥ n).

### 8.2 Route-selection lifecycle

Fields on `ride.rides`: `operating_mode`, `route_selection_strategy`, `route_selection_status`, `route_version_id`, `route_lock_pending_confirmation`, `route_locked_at`, `route_released_at`, `route_release_reason`.

Statuses: `UNDECIDED`, `SELECTED`, `LOCKED`, `ACTIVE`, `COMPLETED`, `RELEASED`.

| From → To | Trigger | Rules |
|---|---|---|
| (new) → `UNDECIDED` | Journey created with `FIRST_ACCEPTED_REQUEST` | `route_version_id` is null |
| (new) → `SELECTED` | Journey created with `DRIVER_SELECTED` | `route_version_id` required |
| `SELECTED` → `SELECTED` | Driver changes route before any pending/confirmed passenger commitment | Revalidate service locations, fares and matching; write history |
| `UNDECIDED` → `LOCKED` | Driver accepts/submits the first concrete request response or accepts a journey opportunity | System selects a compatible registered route (if several serve the request, the driver chooses one in the proposal); `route_lock_pending_confirmation = true` |
| `SELECTED` → `LOCKED` | First driver/ passenger commitment becomes pending or confirmed | Route can no longer change |
| `LOCKED` → `LOCKED` | First passenger booking confirms | `route_lock_pending_confirmation = false` |
| `LOCKED` → `UNDECIDED` | All contingent first offers/bookings fail, expire or are declined and no active commitment exists | Only for `FIRST_ACCEPTED_REQUEST`; clear `route_version_id`, planned stops and unbooked segments |
| `LOCKED` → `SELECTED` | Same failure case for `DRIVER_SELECTED` | Retain the driver's originally selected route |
| `LOCKED` → `ACTIVE` | Ride enters pickup operation or `IN_PROGRESS` | Route immutable except operations-managed emergency correction |
| `ACTIVE` → `COMPLETED` | Ride completes | Terminal |
| `UNDECIDED`/`SELECTED`/`LOCKED`/`ACTIVE` → `RELEASED` | Journey expires, is cancelled or is not operated before completion | Terminal for route selection |

The transition that creates or destroys the first route lock must run in the same database transaction as the offer/booking transition that caused it. A background reconciliation job scans for `LOCKED` journeys with `route_lock_pending_confirmation = true` whose dependent offers are all terminal and releases invalid locks exactly once.

### 8.3 Booking

The booking `status` tracks reservation and attendance only. Payment, cash collection and refunds have their own fields and tables. **[AGREED]**

States: `HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED`, `BOARDED`, `COMPLETED`, `NO_SHOW`, `CANCELLED`, `EXPIRED`, `REJECTED`.

Active states for seat inventory are `HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED` and `BOARDED`.

| From → To | Trigger | Notes |
|---|---|---|
| (new) → `HELD` | Standard passenger chooses a digital/wallet method | Segment seats reserved; `hold_expires_at = now + 10 min` |
| (new) → `CONFIRMED` | Standard passenger chooses cash and driver is cash-eligible | Segment seats reserved; cash eligibility checked in same transaction |
| (new) → `PENDING_DRIVER_APPROVAL` | Joining an existing/imminent journey or approval-required ride | Segment seats temporarily reserved; `driver_response_expires_at` set; no payment intent created |
| `PENDING_DRIVER_APPROVAL` → `HELD` | Driver accepts and payment is digital/wallet | Normal payment window starts |
| `PENDING_DRIVER_APPROVAL` → `CONFIRMED` | Driver accepts and payment is cash | Cash eligibility rechecked under lock |
| `PENDING_DRIVER_APPROVAL` → `REJECTED` | Driver rejects | Seats released exactly once; passenger offered alternatives |
| `PENDING_DRIVER_APPROVAL` → `EXPIRED` | Driver response deadline passes | Seats released exactly once |
| `HELD` → `CONFIRMED` | Payment verified | `BookingConfirmed` |
| `HELD` → `EXPIRED` | Hold-expiry job | Segment seats released exactly once |
| `EXPIRED` → `CONFIRMED` | Late payment success and segment seats still free | Otherwise automatic refund (Section 8.5) |
| `CONFIRMED` → `CANCELLED` | Passenger, driver (ride cancelled), operations, system | Cancellation policy computes refund; segment seats released |
| `CONFIRMED` → `BOARDED` | Driver/assistant verifies PIN/QR (online or offline) | Offline events carry device time and are accepted if within ride window |
| `CONFIRMED` → `NO_SHOW` | Driver after grace period at pickup | Driver must be within configured distance of pickup, else flagged for review |
| `BOARDED` → `COMPLETED` | Drop-off confirmation or ride completion | Cash booking requires `cash_collection_status ∈ {COLLECTED, NOT_COLLECTED}` |

Payment status (`payment_status`): `NOT_REQUIRED` (cash), `PENDING`, `PAID`, `PARTIALLY_REFUNDED`, `REFUNDED`, `FAILED`.
Cash collection status: `NOT_APPLICABLE`, `PENDING`, `COLLECTED`, `NOT_COLLECTED`, `DISPUTED`.
Participation type: `SCHEDULED`, `INSTANT` or `JOINING_EXISTING`.

### 8.4 Ride request, ride offer and route locking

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

- An offer stores an immutable snapshot (vehicle, route version or proposed route, pickup/drop-off, departure or pickup ETA, seats, fare quote, detour metrics, expiry, journey opportunity if any) and either `ride_id` (existing ride) or the proposed ride fields.
- Submitting an offer from a route-undecided journey is a driver acceptance for route-selection purposes. It locks the inferred route in the same transaction and prevents the driver from making an incompatible first offer. A `DRIVER_SELECTED` journey may offer only its selected route.
- Acceptance (single transaction, locking the request row `FOR UPDATE`): request in `OPEN`/`OFFERED` and not expired → offer `PENDING` and not expired → revalidate driver, vehicle, journey conflicts, segment seats, route compatibility, detour and fare → if proposed, create and publish the ride → create the booking (`HELD`, `PENDING_DRIVER_APPROVAL` or `CONFIRMED` according to the flow) → request `ACCEPTED` → other pending offers `SUPERSEDED`. Any failure marks the offer `FAILED` with a reason and returns refreshed alternatives.
- If the passenger declines, the offer expires or booking creation fails, evaluate the route lock in the same transaction. Release it when no active commitment depends on it.
- A driver may have at most one pending offer per request, and a configurable maximum of concurrent pending offers overall (default 3), so they cannot over-commit seats. A route-undecided journey may have only one pending first-route offer.
- Idempotency: accepting the same offer twice with the same key returns the same booking.

### 8.5 Journey opportunity lifecycle

Opportunity states: `DRAFT`, `OPEN`, `DRIVER_ACCEPTED`, `PASSENGER_CONFIRMATION`, `CONFIRMED`, `PARTIALLY_CONFIRMED`, `EXPIRED`, `CANCELLED`, `FAILED`.

```text
DRAFT → OPEN ──(driver accepts)──> DRIVER_ACCEPTED ──(passenger proposals issued)──> PASSENGER_CONFIRMATION
OPEN ──(no driver accepts by deadline)──> EXPIRED
PASSENGER_CONFIRMATION ──(required quorum confirms)──> CONFIRMED
PASSENGER_CONFIRMATION ──(subset confirms and driver accepts revised economics)──> PARTIALLY_CONFIRMED
PASSENGER_CONFIRMATION ──(insufficient confirmations/no driver reconfirm)──> FAILED or CANCELLED
Any open state ──(all member requests expire/cancel)──> EXPIRED
```

Rules:

- Grouping is deterministic and auditable. The opportunity stores the grouping algorithm version, criteria, included requests, sequence, route, detour metrics, fare totals, commission and estimated driver net earnings.
- Driver dispatches have their own status (`NOTIFIED`, `ACCEPTED`, `REJECTED`, `EXPIRED`, `SUPERSEDED`). The first valid driver acceptance locks the opportunity row and supersedes other dispatches.
- Driver acceptance creates or attaches a ride and one concrete ride offer per included request. Passenger confirmation then follows the normal offer/booking lifecycle.
- No member request becomes a booking before explicit passenger acceptance.
- When some passengers do not confirm, a recalculation job/service recomputes seats, detours, fares, minimum conditions and driver net earnings. If conditions remain satisfied, the journey can proceed; otherwise the driver must explicitly accept the revised opportunity or decline without penalty before the deadline.
- Failed opportunities return still-open member requests to the matching pool and release contingent route locks.

### 8.6 Payment intent

States: `CREATED`, `PENDING`, `SUCCEEDED`, `FAILED`, `EXPIRED`, `CANCELLED`. Verification sources: `WEBHOOK`, `POLL`, `RECONCILIATION`. A `SUCCEEDED` intent for an `EXPIRED` booking triggers late-confirmation handling: confirm if segment seats are free, otherwise refund automatically. Full detail is in the payments document.

### 8.7 Commission liability

`OPEN` → `PARTIALLY_SETTLED` → `SETTLED`; `OPEN`/`PARTIALLY_SETTLED` → `REVERSED` (ride invalidated or dispute upheld) or `WRITTEN_OFF` (finance approver, dual control).

### 8.8 Driver verification

`APPLICANT` → `SUBMITTED` → `UNDER_REVIEW` → `APPROVED` | `CHANGES_REQUESTED` (→ `SUBMITTED`) | `REJECTED`. `APPROVED` → `SUSPENDED` (document expiry, safety, finance) → `APPROVED`. Any state → `DEACTIVATED`. Vehicles follow the same pattern independently. Expired mandatory documents block new publishing, instant availability and offers.

## 9. Search, matching, dispatch and demand aggregation

### 9.1 Principles

- Three passenger paths, one engine **[AGREED]**: Browse and Find me a ride share the candidate generator; Find me a ride adds ranking explanations and driver dispatch; Request a ride reuses dispatch with a longer expiry; demand aggregation groups open requests but still uses the same offer/booking lifecycle.
- Recommendation is not assignment **[AGREED]**.
- Route compatibility is a hard constraint. A score must never cause an incompatible route or opposite-direction request to be proposed.
- Hard filters run before scoring; a score never overrides failed eligibility, safety, capacity, cutoff, pickup-distance, detour or journey-conflict rules.
- Matching is deterministic, explainable and configurable. No machine-learning dependency is introduced in the MVP.
- Every result carries a candidate type: `PUBLISHED_RIDE`, `DRIVER_OFFER` (concrete, from a driver), `JOURNEY_OPPORTUNITY` (driver-side grouped demand), and for passenger display only `DRIVERS_BEING_ASKED` (a count, no identities).
- Use road-network distance/time from the routing provider where available. Straight-line distance may be used as a coarse prefilter and as a clearly labelled degraded fallback, never as the sole final measure when routing is available.

### 9.2 Place resolution and pickup consent

1. Origin and destination arrive as `placeId` or as a point (`lat,lng`).
2. For a point, find candidate places within the passenger's walking distance: `ST_DWithin(place.location, :point, :maxWalkMeters)` on `geography`, ordered by distance (GiST index). Include pickup-zone membership as grouping metadata, not as a replacement for the exact place.
3. Walking distance is straight-line × a configurable detour factor (default 1.3) in MVP; routed walking distance in P2. The UI labels it as approximate when not routed.
4. If a passenger's exact point cannot be served, alternative nearby pickup locations may be returned with walking distance/time. They are advisory until the passenger explicitly selects one. Never rewrite the passenger's pickup silently.
5. If the passenger accepts an exact pin pickup, store both the requested point and final boarding point. For inventory, conservatively allocate the complete route sections overlapped by the point-to-point journey; finer sub-section inventory is P2.

### 9.3 Route-compatibility hard filters

For every candidate ride, request or opportunity, evaluate in this order:

| # | Filter | Implementation notes |
|---|---|---|
| 1 | Route and direction compatibility | Passenger pickup/drop-off project onto the selected/locked route in forward order. For route-undecided journeys, at least one registered route must serve the request from an enabled collection area. Reverse/opposite direction fails. |
| 2 | Driver-to-pickup distance/time | Road-network distance/time from live location or planned route to pickup must be within the driver's `max_pickup_*` and platform cap. |
| 3 | Pickup still reachable | For operating journeys, route fraction/offset must be ahead of current vehicle position plus safety margin, and ETA must be before the passenger's latest acceptable pickup. |
| 4 | Destination compatibility | Drop-off must be after pickup on the remaining route, permitted for drop-off and within enabled service rules. |
| 5 | Road-network travel time | Use routing provider for ETA/duration and cache bounded matrix results. Planned stop times are fallback for registered-route locations. |
| 6 | Pickup and drop-off detours | Additional distance/time versus the current journey plan must be within `max_route_detour_*` and platform cap. Evaluate both pickup and drop-off insertion. The inserted stop must not delay any existing passenger's confirmed pickup or drop-off beyond the policy snapshots attached to their bookings. |
| 7 | Segment seats | Required seats must be available on every affected `ride_segment` (Section 10). |
| 8 | Time/waiting window | Pickup/departure must satisfy the passenger window and maximum waiting time. Instant matching window is separate from pickup ETA. |
| 9 | Driver state and conflicts | Driver approved, mode enabled, vehicle valid, documents valid, cash eligibility where needed, no overlapping active/pending journey commitments. |

The two limit families are independent and resolved as `driver setting if stricter, otherwise scoped platform policy`:

- `matching.max_pickup_distance_m` / `matching.max_pickup_travel_time_s`
- `matching.max_route_detour_distance_m` / `matching.max_route_detour_travel_time_s`

Policy scopes are driver > route > category > community > global. Drivers can tighten but never loosen platform caps.

### 9.4 Published-ride candidate generation

```sql
-- conceptual; implemented with jOOQ
SELECT r.id, ps.seq AS pickup_seq, ds.seq AS dropoff_seq, ...
FROM ride.rides r
JOIN ride.ride_stops ps ON ps.ride_id = r.id AND ps.place_id = ANY(:originPlaceIds) AND ps.pickup_allowed
JOIN ride.ride_stops ds ON ds.ride_id = r.id AND ds.place_id = ANY(:destPlaceIds) AND ds.dropoff_allowed
WHERE r.status IN ('PUBLISHED','READY_TO_DEPART')
  AND ps.seq < ds.seq
  AND ps.planned_departure_at BETWEEN :windowStart AND :windowEnd
  AND (r.booking_cutoff_at IS NULL OR r.booking_cutoff_at > now())
  AND (:category IS NULL OR r.vehicle_category_code = :category)
  AND (:payment <> 'CASH' OR (r.cash_allowed AND driver_cash_eligible(r.driver_id)))
  AND (
    SELECT min(seg.capacity_seats - seg.seats_reserved)
      FROM ride.ride_segments seg
     WHERE seg.ride_id = r.id
       AND seg.seq >= ps.seq
       AND seg.seq <  ds.seq
  ) >= :seats;
```

Indexes: `ride_stops (place_id, planned_departure_at)`, partial index on `rides (status, departure_at)` where bookable, and `ride_segments (ride_id, seq)`. Point-based searches first resolve candidate places or compute route offsets and then apply the same segment check.

Time semantics: *leave after* — pickup ≥ window start; *arrive by* — planned arrival at drop-off ≤ target; *around* — |pickup − target| ≤ half window.

### 9.5 Ranking (Find me a ride; also the default Browse sort)

`score = Σ wᵢ · sᵢ`, each `sᵢ ∈ [0,1]`. Weights live in configuration (`matching.weights.*`), are versioned, and the version is stored with each search for analysis.

| Factor | Signal `sᵢ` | Default weight |
|---|---|---|
| Time fit | `1 − min(|pickup − target| / halfWindow, 1)` | 0.25 |
| Route fit | Prefer exact route/direction and fewer off-route insertions | 0.15 |
| Origin walk | `1 − min(walk_o / maxWalk, 1)` | 0.15 |
| Destination walk | `1 − min(walk_d / maxWalk, 1)` | 0.10 |
| Fare | `(maxFare − fare) / (maxFare − minFare)` within the result set (1 if all equal) | 0.15 |
| Reliability | Bayesian on-time rate: `(onTime + α) / (rides + α + β)`, prior α=8, β=2 | 0.10 |
| Occupancy fill | Rewards rides close to minimum conditions or with confirmed passengers | 0.10 |

Each result returns `reasons[]` (for example `PICKUP_IN_WINDOW`, `SAME_ROUTE`, `WALK_250M`, `CHEAPEST`, `FILLS_MINIMUM`) and `tradeOffs[]` (for example `LEAVES_12_MIN_LATER`, `ADDS_4_MIN_DETOUR`). Ties are broken by earlier departure, then a stable random seed per search, to avoid always favouring the same driver. **[AGREED fairness]**

### 9.6 Driver dispatch

**Eligibility filters (all must pass):** driver `APPROVED` with valid documents; the relevant mode enabled; instant-matching opt-in (instant) or request-notification opt-in (scheduled); no conflicting active/pending journey; approved vehicle with capacity ≥ seats and allowed category; cash-eligible if the passenger chose cash; under notification cooldown and request limits; not blocked by or blocking the passenger.

**Instant Mode dispatch:**

1. Candidates from active `INSTANT` rides/presence where state is available, location is fresh (`updated_at > now − 3 min`) and within a coarse radius of pickup.
2. Apply route/direction compatibility:
   - `DRIVER_SELECTED`: must match the driver's selected route/intended direction.
   - `FIRST_ACCEPTED_REQUEST`: at least one registered route can serve pickup → destination and starts within the driver's enabled pickup area or reachable current location.
3. Calculate road-network ETA for at most the top 20 coarse candidates; drop candidates above the smaller of driver and platform pickup limits (default platform cap 15 min).
4. Notify the best K (default 5) at once with a response window (default 90 s). If there are no offers, send a second batch until request expiry.

**Schedule Mode and in-progress dispatch:** candidates are published or operating journeys whose route/direction, remaining pickup reachability, segment seats, detour and booking cutoff pass. Include drivers who can receive a compatible instant request while operating a scheduled journey.

**Scheduled future requests:** candidates whose availability windows overlap the requested window, whose service area or route covers origin and destination, and who pass eligibility; rank by route match and reliability; notify in batches (default 10) and list in the driver request inbox.

**Anti-spam:** per-driver cooldown per passenger (default 10 min), maximum notifications per hour (default 20), deduplication by `(request_id, driver_id)`, and separate driver-facing quiet hours/configuration.

### 9.7 First-accepted-request route inference

When a `FIRST_ACCEPTED_REQUEST` journey has no route:

1. Build candidate registered routes that can serve the request in forward order and satisfy permissions.
2. Score candidates by pickup proximity, destination fit, expected duration, detour and expected driver earnings.
3. If exactly one strong candidate exists, present it as the proposed route. If several remain, present the best candidate and allow the driver to choose among the compatible alternatives before acceptance.
4. On driver acceptance, write `route_version_id`, generate planned stops and segments, set `LOCKED` with `route_lock_pending_confirmation = true`, and prevent incompatible offers.
5. On passenger confirmation, clear the pending flag. On decline/expiry/failure with no other active commitment, reverse step 4 in the same transaction (`UNDECIDED` for first-accepted, `SELECTED` for driver-selected).

### 9.8 Joining existing scheduled journeys

For a ride already published, ready or in progress:

- Route geometry check: `ST_LineLocatePoint(route, pickup) > currentFraction + safetyMargin` for in-progress pickups.
- Pickup and drop-off must be enabled/permitted and in forward order on the remaining route.
- Use the segment inventory check across the joining passenger's full section.
- Calculate added pickup/drop-off time and distance with the routing provider; reject when either limit fails or any existing passenger's committed arrival is delayed beyond the configured tolerance. MVP does not offer material-change consent flows; it simply rejects such insertions.
- Create the booking as `PENDING_DRIVER_APPROVAL` (or a ride offer requiring driver acceptance, depending on entry path). Driver acceptance is mandatory.
- Record participation type `JOINING_EXISTING`.

### 9.9 Demand aggregation

The MVP aggregator is deterministic and bounded:

```text
every minute (and on request creation):
  load OPEN/OFFERED requests not already in an active opportunity
  bucket by candidate route + direction + pickup zone (or nearby pickup cluster) + overlapping time-window bucket
  within each bucket:
    sort by window start, then destination offset
    greedily build groups that satisfy vehicle capacity, destination order,
    max pickup distance, max route detour and maximum group size
    score the group using configured weights
  persist opportunities above the minimum group score/size
```

Configuration includes minimum group size (default 2), maximum group size/seats, time-window tolerance, same/nearby pickup radius or zone usage, maximum detour, maximum candidates, offer batch size, driver response expiry and passenger confirmation deadline. The grouping algorithm version is stored on every opportunity.

Driver suitability uses actual location for Instant Mode, published/available Schedule Mode journeys, selected route, vehicle capacity, preferences, cash eligibility and journey conflicts. The first valid driver acceptance is transactional. Passenger confirmations use the normal offer lifecycle.

This is intentionally not a dynamic vehicle-routing solver. Advanced multi-zone clustering is P2; arbitrary insertion optimisation is P3.

### 9.10 Revalidation at acceptance

Re-check: ride bookable or offer pending and unexpired; driver and vehicle eligible; no conflicting journey; route/direction still compatible; pickup still reachable; detours within limits; segment seats free (atomic allocation); fare quote not expired, re-quoting if it is and requiring consent if the fare increased; cash eligibility under lock. Stale results fail gracefully with refreshed alternatives. **[AGREED]**

### 9.11 Route overlap for route alerts and admin demand analysis (MVP)

For saved routes and open requests, a ride matches if both the origin and destination lie within a buffer (default 800 m) of the route geometry and `ST_LineLocatePoint(origin) < ST_LineLocatePoint(destination)`. This also powers the admin request-clustering view and directional demand aggregates.

## 10. Seat inventory and booking consistency

Segment-aware inventory is the MVP model. A journey-level count is not authoritative.

- `rides.seats_total` (≤ approved vehicle capacity) is the maximum simultaneous occupancy.
- When a route is selected/locked, the ride service generates `ride.ride_segments` for consecutive planned route locations. Segment `seq` runs from the first location index to the penultimate location index.
- `ride_segments.seats_reserved` counts seats in active booking states on that section. It never represents the whole journey by itself.
- `booking.booking_segment_allocations` records exactly which segments each booking occupies. It is the audit and release source.

### 10.1 Atomic reservation algorithm

One database transaction:

```text
lock the ride row FOR UPDATE
validate bookability, cutoff, route compatibility and active booking duplication
determine segment range [firstSegment, lastSegment]
lock affected ride_segments rows in ascending seq order
for each row:
  if seats_reserved + requestedSeats > seats_total: rollback / no rows committed
insert booking_segment_allocations(booking_id, segment_seq, seats, ACTIVE)
increment each segment's seats_reserved by requestedSeats
insert booking in HELD / PENDING_DRIVER_APPROVAL / CONFIRMED
write history + outbox event
```

Because rows are always locked in ascending `seq`, concurrent overlapping reservations serialise without deadlock. A multi-segment, multi-seat reservation is all-or-nothing.

### 10.2 Release exactly once

- Release happens in the same transaction as the booking transition from an active state (`HELD`, `PENDING_DRIVER_APPROVAL`, `CONFIRMED`, `BOARDED`) to an inactive one.
- The transition uses `UPDATE … WHERE id = :booking AND status IN (active) RETURNING`; a duplicate cancellation finds no row and releases nothing.
- The same transaction marks allocation rows `RELEASED` and decrements segment counters.
- Seat holds expire through a Quartz job every 30 seconds (`HELD`/`PENDING_DRIVER_APPROVAL` with expired deadlines), processed in batches with `FOR UPDATE SKIP LOCKED`.

### 10.3 Section reuse and points

- A booking from location/offset A to location/offset B allocates only segments intersecting `[A,B)`. Later segments remain free for other passengers, enabling Ayat → Megenagna and Megenagna → Bole to share the same physical seat at different times.
- Platform locations use their route offsets exactly. Pin-based pickups/drop-offs conservatively allocate the complete segments containing their projected offsets in MVP; sub-segment splitting is P2.
- When a passenger is marked dropped off, the booking completes. No additional inventory mutation is needed for later segments because they were never allocated; the event is still recorded for analytics and driver manifest correctness.

### 10.4 Other consistency rules

- **Duplicate booking guard:** a partial unique index on `(ride_id, booker_user_id)` where the status is active.
- **Route regeneration:** unbooked stops/segments may be regenerated when a contingent route lock is released. Once any allocation exists, route/segment structure is immutable except through an operations-controlled correction transaction that preserves booking offsets.
- **Idempotency keys** are required on booking creation, cancellation, driver approval, offer acceptance and payment initiation (API specification §1.4).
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
| Request/offer expiry and next dispatch batch | 15 s | Includes driver response deadlines |
| Demand aggregation | 1 min and on request creation | Builds bounded deterministic journey opportunities |
| Journey opportunity expiry and confirmation recalculation | 30 s | Handles driver offer expiry, passenger confirmation deadlines, partial confirmation and failure recovery |
| Contingent route-lock reconciliation | 1 min | Releases locks whose dependent offers/bookings all failed; emits alerts on drift |
| Ride transitions (ready-to-depart, conditional-departure deadline, not-operated, matching expiry, stale ride alerts) | 1 min | |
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

`RidePublished`, `RideMatchingOpened`, `RideReadyToDepart`, `RideStarted`, `RideCompleted`, `RideCancelled`, `RideNotOperated`, `RideExpired`, `RouteLockChanged`, `ScheduleInstancesGenerated`, `BookingHeld`, `BookingPendingDriverApproval`, `BookingDriverAccepted`, `BookingDriverRejected`, `BookingConfirmed`, `BookingCancelled`, `BookingExpired`, `PassengerBoarded`, `PassengerDroppedOff`, `PassengerNoShow`, `CashCollectionRecorded`, `CashCollectionDisputed`, `RideRequestCreated`, `RideRequestDispatched`, `RideOfferSubmitted`, `RideOfferAccepted`, `RideOfferDeclined`, `RideOfferExpired`, `RideRequestFulfilled`, `RideRequestExpired`, `JourneyOpportunityCreated`, `JourneyOpportunityDispatched`, `JourneyOpportunityDriverAccepted`, `JourneyOpportunityDriverRejected`, `JourneyOpportunityPassengerConfirmed`, `JourneyOpportunityRecalculated`, `JourneyOpportunityFailed`, `DriverAvailabilityChanged`, `DriverModeSettingsChanged`, `DriverApproved`, `DriverSuspended`, `DriverDocumentExpiring`, `DriverDocumentExpired`, `PaymentSucceeded`, `PaymentFailed`, `RefundCompleted`, `PayoutCompleted`, `PayoutFailed`, `DriverDepositPosted`, `CommissionLiabilityCreated`, `CommissionLiabilitySettled`, `DriverCashEligibilityChanged`, `DriverRewardQualified`, `DriverRewardAwarded`, `CommissionWaived`, `PassengerRewardAwarded`, `PassengerRewardReversed`, `SosTriggered`, `IncidentReported`.

Each event has `eventId` (UUID), `type`, `version`, `occurredAt`, `aggregateId`, `correlationId`, `actor` and a payload. Treat event schemas as versioned contracts.

## 12. Pricing engine

- **Inputs:** route version/direction and pickup/drop-off locations or offsets, road-network distance/duration for the passenger section, vehicle category, seats, operating mode (`SCHEDULE`/`INSTANT`), departure/pickup time, time band, campaign context and the passenger's promotions.
- **Reference fare:** fare-table entry for (fare table version, from location, to location, category) → else the distance rule `max(min, base + perKm·km + perMin·min)` capped at the maximum → directional/time-band adjustment rule → bounded driver adjustment if enabled → rounding to the configured step.
- **Platform control:** administrators own fare tables, distance rules, directional rules, min/max limits and the driver-adjustment band. The band can be zero. There is no open bidding or arbitrary driver price input.
- **Directional rules:** `pricing.directional_pricing_rules` supports route/direction, time period, vehicle category and journey type. Every adjustment is visible as a quote line and constrained by min/max fares.
- **Discounts:** driver-funded (reduce the fare inside the permitted band) and platform-funded (reduce what the passenger pays, not the driver's fare or the commission base) **[RECOMMENDATION, D-09]**.
- **Commission:** the matching `commission_rules` row by priority (driver programme > route/direction > category > global) and effective date; `rate_bps` and/or `fixed_minor` on the configured base; optional tax lines (`D-14`).
- **Driver economics estimate:** for a ride, offer or journey opportunity, the pricing service returns total passenger fares, estimated commission, applicable taxes/fees, expected driver net, reward effects and assumptions. These are estimates, not guarantees. They never create ledger postings, liabilities, receivables or reward qualifications before the underlying booking/ride completion events.
- **Quote:** stored in `pricing.fare_quotes` with a full breakdown (`lines jsonb`), rule versions and expiry (default 10 minutes). The booking copies the totals and references the quote **[AGREED snapshot]**.
- **Money:** `bigint` minor units (santim), with currency on every amount. Integer arithmetic only; percentages are basis points; rounding is half-up to the configured step and documented in tests.
- **Margin reporting:** quotes and completed rides carry enough rule/campaign references for finance to report promotion and reward expenditure against commission revenue, gateway costs and contribution margin by route, direction and period.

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

- **Driver location** is sent only while the driver is available in Instant Mode, en route to a pickup or on an active ride. Interval: 15 s when moving on a ride, 30–60 s when available, with no send when stationary. Updates are batched over HTTPS (or WebSocket when connected) to keep data use low.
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
- **[RECOMMENDATION]** Self-host OSRM (car profile) or Valhalla on the OSM Ethiopia extract, refreshed monthly. Validate ETAs on pilot routes at peak hours against real trips, and apply route-level time-of-day multipliers learned from ride trails (P2).
- **Route geometry:** created by operations, routed by the provider, adjusted by hand where needed, and stored as `geography(LineString)` in a route version with stop offsets.
- **jOOQ and PostGIS:** **[ASSUMPTION — verify]** the open-source jOOQ edition does not provide built-in PostGIS types. Use a custom `Binding` to JTS `Geometry` (WKB), or keep spatial predicates in SQL fragments and views. Use `geography` for distance predicates in metres and `geometry` (SRID 4326, or a projected SRID such as UTM 37N) for line-locate operations.
- **Failure handling:** if routing is unavailable, registered-route search still works using planned location times; instant dispatch may use straight-line ETA only as a coarse degraded fallback with a clear "approximate" label, and hard route-compatibility rules still apply. ETAs are never fabricated as precise.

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

- `admin.policy_settings(key, scope_type, scope_id, value jsonb, version, effective_from, created_by, approved_by)`, resolved from the most specific scope (driver > route > category > community > global). Every booking or quote stores the policy versions it used.
- Feature flags (`admin.feature_flags`) for: Instant Mode dispatch, Schedule Mode route-undecided publishing, demand aggregation, in-progress joining (per route), exact-pin service, the passenger deposited wallet, promotion redemption on cash rides, waitlist, ArifPay availability, passenger credit (kill switch, off in every environment until `D-07` is approved). Segment inventory is core schema, not an optional flag.
- Configuration changes are audited; finance-relevant changes (commission, cash thresholds) require an approver.

## 23. Performance, scalability and resilience

**Pilot sizing assumption [ASSUMPTION]:** fewer than 2,000 daily rides, 10,000 daily active users, 500 concurrent drivers sending location every 15–30 s (about 30 writes/s). A single PostgreSQL instance and two backend instances comfortably handle this. Re-evaluate at 10× this level.

- Search: p95 < 300 ms on indexed queries; paginate results.
- Routing matrix calls are bounded (at most 20 candidates per dispatch) and cached briefly per area.
- Timeouts, retries with jitter and circuit breakers on every external call (payments, SMS, routing, push).
- Degraded modes: payments unavailable → cash only, with a banner; routing unavailable → registered-route search continues using planned times while instant ETAs are labelled approximate; push unavailable → SMS for critical events.
- Backups: continuous WAL archiving with point-in-time recovery; a monthly restore drill.
- Scale path: read replica for reporting → partitioning → extract matching or location ingestion into separate deployables only if measured load requires it.

## 24. Observability and operations

- Correlation ID per request, propagated to events, journals and provider calls.
- **Dashboards:** API latency and errors; booking conflicts; hold expiries; payment success rate per provider and method; webhook lag; outbox backlog; Quartz misfires; SMS delivery rate; dispatch-to-first-offer time; location ingestion rate; reconciliation exceptions.
- **Alerts:** payment success rate drop, outbox backlog above threshold, reconciliation mismatch, ledger imbalance (must never happen), stale in-progress rides, SOS events (paged to the safety desk).
- Logs never contain OTPs, tokens, full phone numbers, ID numbers or payout account numbers.

## 25. Testing strategy

- **Unit:** pricing and directional rules; rounding; commission and waivers; state machines (ride, route selection, booking, request, offer, opportunity, payment, liability); route compatibility filters; ranking; dispatch eligibility; demand grouping; journey-conflict rules; cash thresholds; FIFO allocation; reward qualification and budget; Ethiopian time/calendar conversion.
- **Integration (Testcontainers with PostGIS and Redis):** spatial queries; constraints; concurrent last-seat booking on overlapping segments (N threads); seat reuse on non-overlapping segments; concurrent cash bookings at the threshold; concurrent offer and opportunity acceptance; contingent route-lock release; opportunity confirmation expiry/recalculation; outbox redelivery; webhook duplicates and replays; late payment after hold expiry; ledger balancing per journal; recurring generation idempotency.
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
