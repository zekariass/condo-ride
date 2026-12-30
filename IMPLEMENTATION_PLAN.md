# Condo Ride — Implementation Plan (working plan)

**Owner of this file:** Claude (the implementing agent). Updated at the end of every work session.
**Created:** 2026-12-24 · **Baseline:** docs v3.0 (commit `7541f75`) + Figma designs (file `JF5ua71Lp0QpCaSaQte2sj`)

This is the build order and the progress tracker. The documents in `docs/` remain the contracts (what and how);
this file says **in which order, in which slices, and how each slice is proven done**. When code and a contract
disagree, fix one of them in the same change — never leave them drifting.

---

## 0. How I use this plan

1. At the start of a session: read this file, find the first unchecked task in the current milestone, and re-read the doc sections it cites.
2. Work in **vertical slices**: migration → domain/service → API → client screen → tests, for one capability at a time.
3. A task is checked only when its tests pass and the screen (if any) has been run and looked at (simulator, Expo web or browser).
4. At the end of a session: tick boxes, add notes under "Session log", record any new decision in §3.
5. Commit only when the user asks. Never push without being asked.

## 1. Non-negotiable rules (from the docs and the founder)

- **Route-based, schedule-first.** No instant/on-demand matching, no flexible destinations, no driver dispatch. Every ride has a platform route and a departure time. **Not only scheduled:** passengers can join a ride that has already started when seats are free going their way and the driver accepts. (Founder, 2026-12-25; TDR §1.7, §8.3; PRD §10.7)
- **Pricing is platform-controlled.** Minimum + distance, or fixed fare per route/section. No driver fare adjustment. (TDR §12, D-34)
- **Modular monolith**, one Spring Boot artifact, one PostgreSQL schema per module, cross-module access only through application services or events. (TDR §6)
- **jOOQ, not JPA.** Flyway forward-only migrations. jOOQ classes generated from the migrated schema.
- **Money** in `bigint` santim + currency; integer maths only; basis points for rates. **Times** UTC `timestamptz`; Ethiopian time is display-only.
- **Seats** are segment inventory with the atomic reservation algorithm (TDR §10). Never a journey-level counter.
- **Idempotency-Key** on every (I) endpoint; transactional outbox for every side effect; consumers idempotent.
- **No real money, real SMS or real personal data** until the matching decision gates are closed. Adapters + mocks first.
- **UI follows the Figma designs** (Option A: teal `#0D7377`, amber `#F5A623`, Inter, 12–16 px radius, Uber-like map + bottom sheet). Any screen not yet in Figma gets designed there first, then built.
- **Expo SDK 58 / Next.js 16.5 / Spring Boot 4.2 are newer than my training data.** Read the versioned docs (see each app's `AGENTS.md`) before using an API; pin every library and check compatibility before adding it.

## 2. Current state (2026-12-27, M8b done)

| Area | State |
|---|---|
| `condo-backend-api` | M0 foundations plus M1: phone OTP sign-in, ES256 JWT, rotating refresh tokens with reuse detection, `/v1/me`, devices, consents, dev SMS inbox (V5); `admin.audit_logs` + `AuditTrail` (V6); geo (communities, places with trigram search, pickup zones, routes → versions → ordered locations with offsets, service windows), `fleet.vehicle_categories`, OSRM `RoutingProvider` with a labelled straight-line fallback, public reads + admin CRUD, local dev seed (V7); staff realm: email + Argon2id password + TOTP MFA, 8-hour revocable sessions, `FieldCipher` (AES-GCM), bootstrap admin (V8); security review fixes (V9). M2: driver applications, documents with pre-signed S3 uploads, review and status history, daily expiry job, live `CAN_PUBLISH_RIDES` (V10); vehicles, shared vehicles, staff management with temporary passwords, protection of places used by active routes (V11). M3a: platform pricing (V12), rides with seat segments and recurring schedules (V13). M3b: cash booking with quotes, seat allocations, encrypted boarding PIN and signed QR, cancellation (V14); ride search, ride details and route timeline (V15). M3c: ready, start, stop events, cash, completion and automatic endings, live position, ETAs and WebSocket (V16); manifest with offline PIN/QR checks, join requests on started rides with the driver's answer (V17); ratings, rides on the way in search and details, admin live rides (V18). 626 tests green. Runs on port **8095**. M4: `ledger` and `settlement` (V19, V20), two-person approvals and transfer receipts (V21), cash limits enforced in booking, search and join requests. M5a: `notification` with inbox, pushes, SMS fallback, quiet hours and settings (V22); Smart search with reasons, trade-offs and driver reliability, saved routes and route alerts (V23). M5b: repeating seat bookings with skips, pauses and agreement to a new time or price (V24); reminders for tomorrow and to leave (V25). 909 tests green. |
| `condo-mobile` | Brand theme, base components, i18n AM/EN, Ethiopian time/calendar utility, `(auth)`/`(passenger)`/`(driver)` shells, real phone sign-in (P01 → P02a → P02) with session restore (8 s timeout, offline profile) and token refresh (single-flight, sign-out epoch, server-clock expiry). Driver onboarding D01, D08–D12 (application, vehicle, documents, status, re-upload) and driver tabs once approved. M3a: publish a trip, Today, trips, trip detail with cancel, repeating trips with a way back; a publish whose answer was lost is repeated with the same key. M3b: Home with departures, search, results, ride details, confirm with a held price, booking with PIN and QR (kept on the phone for use offline, cleared at sign-out), cancel, My rides. M3c: driver runs a trip (D04–D06, D05a) with an offline queue for check-ins and cash; passenger asks to join, waits for the answer, follows the vehicle by polling, shows PIN/QR, rates the driver and sees a receipt (P09–P12b). 291 unit tests. Checked on the iOS simulator. M4: Earnings tab, commission to pay, how to pay, notices when cash is paused. M5a: Smart search as the first tab of the results, route alerts, message inbox for riding and driving, message settings, push registration. M5b: repeat a ride (form, detail, My Rides section), reminder to leave with the walking time. 442 unit tests. |
| `condo-website` | Public pages in Amharic and English (start, routes from the API, drive with us, terms and privacy as drafts), shared trip, way back from a payment, 404, sitemap. Port 3101. |
| `condo-admin` | A01 sidebar shell; staff sign-in with MFA; A03 routes & stops editor; A04 places; types generated from the API (`npm run api:types`). M2: A02 driver approvals with document viewer, A05 vehicles, A06 staff, own password; CSP and security headers. M3a: route pricing (fixed-fare matrix per category), A07 pricing (approvals, distance rules, commission) with draft → submit → approve. M3c: Live map (running rides with attention marks, refreshed every 15 s) and Trips (filters by status, route, date). Other sections are placeholders. Port 3100. M4: Payments (driver balances, approvals, limits, checks). M5–M7: peak hours, safety, support, rewards, dashboard, reports, settings (rules, audit log, data protection). |
| Infra / CI | `infra/docker-compose.yml` (PostGIS, Redis, SeaweedFS S3, OSRM); GitHub Actions for backend, jOOQ drift, OpenAPI drift, mobile and web — green on the first push (`5aba0c6`). |
| Design | Figma: passenger P01–P20 with their states; driver D01–D12 + D01b–D01d, D05a, D15; admin A00a–A00d, A01–A14b; website W01–W07. |

**Local machine prerequisites found:**
- [x] JDK **25** — Homebrew `openjdk@25` (keg-only): `export JAVA_HOME=/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home`.
- [x] Docker 29 + Compose v5 (Testcontainers and docker-compose OK).
- [x] Node 26 / npm 11, `psql`, `gh`.
- [x] Apple silicon (arm64): `imresamu/postgis:18-3.6.1-bookworm` and `osrm-backend:v26.11.0-debian` run natively.
- [ ] Android emulator: the SDK is present but no emulator binary — needed for W-9 and the Ethiopic font check on Android.
- Ports in use by other projects on this machine: 8080, 8090, 3000, 8081, 8082, 8083, 5432, 6379, 8333 — hence 8095 (API), 55432/56379/58333/55000 (infra), 3100/3101 (admin/website), 8084 (Metro).

## 3. Working decisions (my defaults — the founder can override any of them)

| # | Topic | Default I will use | Why / when to revisit |
|---|---|---|---|
| W-1 | Admin placement (D-15) | Separate **`condo-admin`** Next.js app; `condo-website` stays public-only (landing, legal, payment return, trip-share page) | Security separation per TDR §18. The founder said "website = admin console + informational site" — confirm separate hostnames are fine. |
| W-2 | Module boundaries + outbox | **Adopted:** Spring Modulith 2.2 (verification + JDBC event publication registry in `platform`) + ArchUnit own-schema rule | Worked with Boot 4.2 in M0. TDR §4, §11.1 |
| W-3 | jOOQ codegen | **Changed:** `scripts/jooq-codegen.sh` migrates a throwaway DB and regenerates `src/main/jooq`; generated code **is committed**; CI regenerates and fails on drift | Normal builds need no database; reviewers see schema changes in the diff |
| W-4 | PostGIS in jOOQ | Custom `Binding` to JTS geometries; spatial predicates as typed SQL helpers | TDR §19 assumption: no built-in PostGIS in jOOQ OSS |
| W-5 | API contract | springdoc (or the Boot-4-compatible equivalent) → `api/openapi.json`, checked in; TS types via `openapi-typescript` + `openapi-fetch` for mobile and admin | TDR §4 |
| W-6 | Auth tokens | **ES256**-signed JWT (15 min) issued by the backend, validated by the resource-server starter; rotating hashed refresh tokens bound to the device, with family reuse detection. Changed from EdDSA in M1: Nimbus needs Google Tink for Ed25519. Key: P-256 JWK in `CONDO_JWT_SIGNING_JWK` (`scripts/generate-signing-key.sh`) | TDR §20.1 |
| W-7 | SMS / OTP | `SmsProvider` interface; `LoggingSmsProvider` locally (OTP printed to the log in `local` only) | D-24 still open |
| W-8 | Routing | `RoutingProvider` interface; OSRM container with an Ethiopia/Addis OSM extract locally; straight-line fallback clearly labelled | D-23 |
| W-9 | Mobile maps | **MapLibre React Native 11.5** with OpenStreetMap vector tiles, styled as in Figma P03 (`condo-mobile/src/map/style.ts`). Not react-native-maps: Google Maps on Android needs a key and a billing account, and its look is Google's | Decided 2026-12-30 on iOS. The app no longer runs in Expo Go: `condo-mobile/scripts/ios-dev-build.sh <udid>`. Android still to be tried on a device |
| W-10 | Admin web maps | MapLibre GL JS | Same tiles/geometry as mobile |
| W-11 | Object storage | **SeaweedFS** S3 gateway locally (MinIO stopped publishing images), S3-compatible API everywhere, pre-signed URLs | TDR §4 |
| W-12 | Push | Expo push service behind `PushProvider` (payloads carry no personal data) | TDR §4, §20.3 |
| W-13 | Mobile data layer | TanStack Query, `expo-secure-store` for tokens, i18n with AM/EN catalogues, `jest-expo` for unit tests | TDR §17 |
| W-14 | One mobile app, two roles | Route groups `(auth)`, `(passenger)`, `(driver)`; driver tabs appear only when `/v1/me` capabilities allow. Figma's driver screens become the `(driver)` group | TDR §17 |
| W-16 | Database version | PostgreSQL **18** + PostGIS 3.6 | Open-source jOOQ supports only the latest PostgreSQL; hosting (D-25) must offer 18 |
| W-17 | Dev preview sign-in | Removed. Passenger preview went in M1 (`…/--/phone?phone=…` signs in for real), driver preview in M2 (`…/--/drive?fixture=<name>` shows sample onboarding states in dev builds only) | Done |
| W-15 | Seed data | Dev-only seed (Ayat, CMC, Megenagna, Meskel Sq., Bole, Summit, Piassa; routes R-12/R-07/R-15/R-03) with **sample** coordinates, loaded by a `local` profile, never in production | Real gazetteer comes from Phase 0 (D-02) |
| W-18 | Staff roles | `PLATFORM_ADMIN` does **not** include other roles; finance and similar roles are granted explicitly | Confirmed by the founder, 2026-12-25 |
| W-19 | Browsing before sign-in | The app needs a signed-in user. The website shows the active routes with stops and lowest fare since M7e (`GET /public/v1/routes`), never departures, places or positions | The app starts with sign-in; visitors want to know whether we go their way |
| W-20 | Pickup radius | Fixed 150 m circle in the admin editor, display only | Add a field per place if operations needs it |
| W-21 | Production map tiles | The app uses OpenFreeMap (free, commercial use allowed, no promise of availability); the console the public OSM tiles in development only. For production a hosted provider or our own tiles, chosen with hosting (D-23/D-25) | Two settings in the app: `EXPO_PUBLIC_MAP_TILES_URL`, `EXPO_PUBLIC_MAP_GLYPHS_URL`. Must be settled before the pilot |

## 4. Target repository layout

```text
condo-ride/
├── IMPLEMENTATION_PLAN.md      this file
├── CLAUDE.md                   pointers + conventions for agent sessions
├── docs/                       contracts (PRD, TDR, DB, API, payments, regulatory, roadmap)
├── api/openapi.json            generated, checked in, diffed in CI
├── infra/
│   ├── docker-compose.yml      postgis, redis, seaweedfs (S3), osrm
│   ├── deploy/                 staging and production on one server; its rehearsal
│   └── osrm/                   extract download + preprocessing script
├── condo-backend-api/          Spring Boot modular monolith (com.condoride.api.<module>)
├── condo-mobile/               Expo app: passenger + driver
├── condo-admin/                Next.js staff console (new)
├── condo-website/              Next.js public site
└── .github/workflows/          backend, mobile, admin, website pipelines
```

## 5. Definition of done (every slice)

- [ ] Flyway migration reviewed: constraints, `CHECK` state lists, indexes from DB design.
- [ ] Application service owns the transaction, authorisation and ownership checks (no IDOR).
- [ ] Endpoint matches the API spec (paths, RFC 9457 errors, idempotency, money object, cursor paging) and appears in `api/openapi.json`.
- [ ] Unit tests for rules/state machines; integration tests (Testcontainers PostGIS + Redis) for SQL, locking and events.
- [ ] Client screen matches its Figma frame, in English **and** Amharic, with loading, empty and error states.
- [ ] No secrets, OTPs, tokens or full phone numbers in logs.
- [ ] Contract docs updated in the same change if behaviour differs.
- [ ] Backend `./mvnw verify`, mobile `tsc` + lint + tests, web `lint` + `build` all green.

---

## 6. Milestones

Order follows the roadmap (cash first, then digital). Each milestone ends with a demo I can run locally.
Figma screen IDs are in brackets.

### M0 — Foundations

**Infra**
- [x] `infra/docker-compose.yml`: PostgreSQL 18 + PostGIS 3.6 (native arm64), Redis 8, SeaweedFS S3, OSRM (profile `routing`).
- [x] `infra/osrm/prepare.sh`: download the Ethiopia OSM extract, run `osrm-extract/partition/customize` (whole country: 1 GB, 0.7 GB RAM, so no clipping needed). Ayat → Megenagna: 13.0 km / 11.7 min.

**Backend**
- [x] JDK 25 toolchain; `application.yaml` with `local`, `test`, `staging`, `prod` profiles; secrets only from the environment.
- [x] Flyway V1 extensions + schemas, V2 `platform.event_publication` / `processed_events` / `idempotency_records`, V3 Quartz, V4 `admin.feature_flags` (seeded).
- [x] jOOQ codegen (W-3) + JTS binding (W-4), round-trip tested against PostGIS.
- [x] Module package skeleton for all 17 MVP modules (TDR §6.1/§6.2) + Modulith/ArchUnit verification test (W-2).
- [x] Shared kernel: UUIDv7 ids, `Money`, `Clock`, correlation-ID filter, RFC 9457 problem handler with error codes (API §4), idempotency filter, cursor pagination, JSON logging with redaction.
- [x] Outbox publisher + idempotent consumer base; Quartz clustered JDBC store in the `quartz` schema.
- [x] OpenAPI export to `api/openapi.json`; Actuator health/readiness. Plus `GET /v1/app-config` (client-visible flags, versions, emergency numbers).

**Mobile**
- [x] `app.json`: name "Condo Ride", scheme `condoride`, teal splash/icon placeholders; remove template screens.
- [x] Theme tokens from Figma (colours, type scale, radii, shadows); base components: Button, Chip, Card, Avatar, SeatIndicator, StatusPill, RouteLine, Plate, ListRow, EmptyState. (BottomSheet and Toggle move to M3/M1 where first used.)
- [x] Route groups `(auth)` / `(passenger)` / `(driver)` with placeholder tabs (Home, My Rides, Alerts, Account / Today, Trips, Earnings, Account).
- [ ] i18n (AM/EN) done and checked on iOS; **Ethiopic font check on Android still open** (no emulator).
- [x] **Ethiopian time + calendar utility** with reference-date tests (TDR §17).
- [x] API client generation script + TanStack Query provider + secure token storage.
- [x] Map decision (W-9): MapLibre React Native, tried on iOS (2026-12-30).
- [ ] The map on Android. **Blocked:** no Android emulator on this machine (install the emulator via Android Studio, or use a device).

**Web**
- [x] Scaffold `condo-admin` (Next.js 16.5, Tailwind 4, same tokens): sidebar shell from [A01].
- [x] `condo-website`: tokens + layout shell.

**CI**
- [x] GitHub Actions: backend verify (Testcontainers), jOOQ drift, OpenAPI diff, mobile typecheck/lint/test + API types drift, admin + website lint/typecheck/build. Green on the first push.

**Done when:** `docker compose up` + `./mvnw verify` pass; the app boots with the brand theme and an AM/EN toggle; time-utility tests pass; CI is green.

### M1 — Identity and reference data

**Backend**
- [x] `identity`: OTP challenges (hashed code, 5 min expiry, 5 attempts), Redis rate limits per phone/device/IP, user creation on first verify, JWT issue (W-6), refresh rotation + reuse detection, logout, `/v1/me` with roles + capabilities, devices, consents, `/v1/app-config`. SMS behind a `SmsSender` port: `none` (default, 503) or `dev-inbox` (local/test). Capabilities stay empty until M2.
- [x] Staff realm: email + password (Argon2id) + TOTP MFA with replay guard, 8-hour sessions checked per request (`sid`), staff roles/scopes (`StaffAccess`), `admin.audit_logs` on every admin mutation, first-admin bootstrap from env. Local dev login `admin@condoride.local` / `condo-ride-local-admin`. No staff-management endpoints yet.
- [x] `geo`: communities, places (`HUB|LANDMARK|DESTINATION|STOP`), aliases with trigram search (AM/EN/transliteration), pickup zones, routes → versions → ordered locations with pickup/drop-off permissions and offsets (`ST_LineLocatePoint`), reverse-route link, hub-compliance flag.
- [x] `RoutingProvider` + OSRM adapter (route geometry, duration, matrix) with timeouts and the labelled fallback.
- [x] Public read APIs (signed-in users; public access needs a security decision): `/v1/communities`, `/v1/places`, `/v1/pickup-zones`, `/v1/routes`, `/v1/routes/{id}/locations`, `/v1/vehicle-categories`.
- [x] Admin CRUD for communities, places, zones, routes/versions/locations (`PLATFORM_ADMIN`/`OPERATIONS_MANAGER`; community-scoped roles TODO in `geo/api/StaffActor.java`).
- [x] Dev seed (W-15): 3 communities, 7 places, R-12↔R-07 and R-15↔R-03 with service windows; `local` profile only, sample coordinates.

**Mobile**
- [x] [P01] Welcome (language picker), [P02a] phone + [P02] OTP with resend timer and iOS/Android SMS autofill, token refresh with single-flight rotation, session restore (offline: last profile), sign-out.
- [x] Profile settings: language, time display (Ethiopian/international), calendar — applied at once and saved to `/v1/me`. Sign-out and the settings PATCH not yet exercised on the simulator (no tap automation); covered by backend tests.

**Admin**
- [x] Staff login + MFA enrolment (Figma A00a–A00c; the staff token stays on the Next.js server).
- [x] Places screen [A04, A04a]: create and edit a place, aliases, compliance check, allow pickup.
- [x] (moved to M2) Staff management: create, disable, reset password/MFA, revoke sessions, assign roles (backend + screen, **design in Figma first**).
- [x] (moved to M2) Block suspending a place, or removing its pickup permission, while an active route version uses it.
- [x] [A03] Routes & stops editor: route list, MapLibre map with stops and pickup radius, ordered stop table (drag to reorder), service hours. (Pricing panel is wired in M3.)

**Tests:** OTP expiry/attempts/rate limit; refresh-token reuse revokes the family; place search finds Amharic and transliterated names; route offsets increase along the route.
**Done when:** a user signs in by OTP in Amharic or English; an admin creates a directional route with ordered stops (AC per roadmap M1).

### M2 — Drivers, vehicles and verification

**Backend**
- [x] `driver`: application `{operatorType}`, profile, verification case state machine (TDR §8.6), document metadata + pre-signed upload/submit (SeaweedFS locally), expiry dates, field-level encryption for licence/ID numbers with keyed hashes.
- [x] `fleet`: vehicle categories, vehicles, owner authorisation, approved capacity.
- [x] Daily document-expiry job → reminders and suspension; status history rows.
- [x] Capabilities (`CAN_PUBLISH_RIDES`, …) computed server-side and returned by `/v1/me`.
- [x] Admin: driver queue, review, request changes, approve/reject, suspend; vehicle approval.

**Mobile**
- [x] Entry from [P15] "Drive with Condo Ride" → application steps (personal, licence, vehicle, libre, insurance, photos) with camera/image picker.
- [x] [D01] Application status with per-step state and re-upload.
- [x] Role switch: driver tabs appear once approved.

**Admin**
- [x] [A02] Driver approvals: queue tabs, application detail, documents with signed previews, reviewer note, request info / reject / approve (approve disabled until all documents are verified).

**Done when:** AC-22 passes — an officer approves a driver and a vehicle end to end, and the approved driver sees driver tabs.

### M3 — Rides, Browse, booking and segment inventory (cash)

Split into three slices; each is demoable.

**M3a — Fares, ride publishing, schedules**
- [x] `pricing`: fare tables (draft → approve → activate), distance rule (minimum + per km), fixed fare per route section, rounding, commission rules; fare quotes with lines, rule versions and 10-min expiry (`POST /v1/fare-quotes` itself comes with booking in M3b).
- [ ] Doorstep surcharge: not built, waiting for the founder to say whether it is still wanted.
- [x] Admin [A03] pricing panel wired to fare tables (minimum + distance / fixed fare, preview of full-route fare).
- [x] `ride`: publish on a route version (TDR §8.1 preconditions), ride stops with planned times, **segment generation**, service locations, en-route toggle (doorstep: see above).
- [x] Recurring schedules + hourly Quartz generation (idempotent on `(schedule_id, occurrence_date)`).
- [x] Driver earnings estimate endpoint.
- [x] Mobile [D03] Publish a trip, [D02] Today (next trip card, later trips; the peak banner comes with M5), trips list, trip detail with cancel, repeating trips.

**M3b — Browse, ride details, cash booking, cancellation**
- [x] `demand`/search: candidate SQL (TDR §9.4) with tabs (NEW, SCHEDULED, DEPARTING_SOON, ON_THE_WAY, AVAILABLE_SEATS), default ranking, place resolution by walking radius (§9.2).
- [x] `/v1/rides/{id}`, `/stops`, `/v1/routes/{id}/timeline`.
- [x] `booking`: fare quotes, **atomic multi-segment reservation** (§10.1), release exactly once (§10.2), duplicate guard, idempotency; cash booking → `CONFIRMED`; hold-expiry job (30 s, `SKIP LOCKED`); cancellation preview token + cancel with policy.
- [x] Mobile (without the map at first, rebuilt with it in MU; no block pickup) [P03] Home (map, Where to?, departing soon), [P04] Search, [P05] Results, [P06] Ride details (pickup at stop vs block), [P07] Confirm (cash only for now), [P08] Booking confirmed (code + QR), [P13] My Rides.
- [x] **Concurrency tests:** N threads racing for the last seat on overlapping segments → no overbooking; non-overlapping sections reuse the same seat.

**M3c — Ride lifecycle, manifest, boarding, live tracking, en-route**
- [x] Ready / start / events (board, no-show, drop-off, cash collected) / complete / cancel / not-operated transitions with history + outbox.
- [x] Manifest with Ed25519-signed QR payload + PIN; offline queue on the driver app with replay via idempotency keys.
- [x] Driver location batches → latest position as one Postgres row per ride (not Redis, so it commits with the ride state and is deleted at the end) + sampled trail; WebSocket `/ws` with authorised `/topic/rides/{id}/location` subscriptions; polling fallback `/v1/rides/{id}/live`.
- [x] ETA recompute while `IN_PROGRESS`; waiting time per stop.
- [x] En-route booking (TDR §8.3): reachability + detour checks, `PENDING_DRIVER_APPROVAL`, accept/reject, 15 s response-deadline job, deadlines capped by pickup ETA, expiry when the vehicle passes the stop, stale-location guard. Turn on the `ON_THE_WAY` tab and mixed results from M3b.
- [x] **Tests:** accept, decline, no answer, stop passed while pending, two passengers racing for the last seat on a started ride.
- [x] Mobile driver: [D04] Manifest, [D05] Navigation, [D05a] join request with large Accept/Decline (in-app map + next stop; hand-off to external turn-by-turn), [D06] Stop check-in (grace timer, PIN/QR verify, no-show after grace). At first a stop list without a map, rebuilt with it in MU; turn-by-turn stays with the maps app.
- [x] Mobile passenger: [P09] Live tracking (ETA, leave-now, driver waits until), [P10] On trip, [P11] Rate & receipt, [P12] Ask to join a ride on its way, [P12a] waiting for the driver, [P12b] driver could not accept. [P03] shows rides on the way beside scheduled ones.
- [x] Admin [A01] first cut: live map + rides by status (KPIs and charts filled in M7).

**Done when:** AC-01–04, AC-10, AC-21, AC-24, AC-28, AC-29 pass; a full cash trip runs locally: publish → book → board offline → en-route join → complete.

### M4 — Cash commission control

- [x] `ledger`: accounts, journals, postings (append-only, triggers), materialised balances, invariant checks.
- [x] `settlement`: ride earnings and commission liability at completion (J4), cash position with both thresholds, enforcement locked inside cash booking confirmation, FIFO allocation.
- [x] Driver wallet API + mobile [D07] Earnings (week chart, breakdown, payout card comes with M6; until then: what is owed and how to pay).
- [x] Admin finance pages (liabilities, cash positions, overrides through dual-control approvals) — designed first: A08–A08d and dialogs.
- [x] Nightly invariant job + soak test with simulated rides.

**Done when:** AC-12, AC-13, AC-14 pass and the invariants hold through a soak run.

### M5 — Smart search, route alerts, peak hours, notifications

Built in three slices, each usable on its own.

**M5a — Messages, smart search, route alerts** *(done)*
- [x] `notification` (V22): inbox, push adapter, SMS fallback, retries, quiet hours, settings; every module turns its own events into messages (TDR §16, API §3.13).
- [x] Smart search with `reasons[]` / `tradeOffs[]`, driver reliability and versioned weights (§9.5, API §3.3).
- [x] Route alerts (V23): saved ways with days and window, matched by the search engine, one message for rides found together (§9.6, API §3.4).
- [x] Mobile [P05d, P05e] results, [P14a–P14c] alerts, [P14d, D15] messages, [P15a] settings, [D02d] bell; push registration.

**M5b — Repeating seat bookings and reminders** *(done; API §3.14, §3.15)*
- [x] Repeating seat bookings (V24; [P16a–P16d], from [P06a], [P08b], [P13e]), skips, pause, pause after no-shows.
- [x] Reminders for tomorrow and "leave now" from walk time (V25; [P08b]).

**M5c — Peak hours and demand** *(done; TDR §9.7, API §2.9.9, §3.16)*
- [x] Peak-hour config per route (V26; admin [A09b]) → [P03b] peak hours and quick rebook, [D02e] demand prompt.
- [x] Console [A09, A09a]: demand and supply in peak hours by route and direction, unmet alerts, searches without a route.

**Done when:** AC-05–07, AC-09, AC-25, AC-27, AC-29, AC-30, AC-33 pass.

### M6 — Digital payments, deposits, payouts *(blocked on merchant sandboxes — see §7)*

- [ ] `PaymentProvider` port; payment intents and state machine (TDR §8.4); webhook endpoints with verification; polling job; late-success handling.
- [ ] Chapa adapter first (driver deposits + direct settlement, then passenger telebirr checkout, refunds, transfers); then ArifPay.
- [ ] Mobile [P07] telebirr / CBE Birr options, "waiting for confirmation" state, [P15] wallet card; driver deposits and payout destination with OTP step-up.
- [ ] Payout batches with approval; reconciliation imports and exception queue (admin; design in Figma first).
- [ ] Spend ride credit (M7c) on rides paid in the app; take it back when the ride is refunded (rest of AC-17).

**Done when:** AC-10, AC-15, AC-18 pass in sandbox; a small live-money test is run by the founder.

### M7 — Rewards, safety, analytics, public website

Built in slices, each usable on its own.

**M7a — Trusted contacts, trip sharing, SOS** *(done; TDR §15.1, API §2.1, §2.4, §2.6, §2.7, §2.9.10)*
- [x] Trusted contacts, share links, calls for help with SMS outbox (V27).
- [x] `condo-website` share page `/t/{token}` ([W02–W02c]), Amharic and English.
- [x] Mobile, both modes: [P17a–P17d] emergency and trusted contacts, [P15b, P15c] share my trip.
- [x] Console: red bar on every page, safety desk [A10, A10a].

**M7b — Support cases and reports** *(done; TDR §15.2, API §2.6, §2.9.11)*
- [x] Support cases as a conversation with staff (V28): lost items, payment, a trip, the account; accident, harassment and unsafe driving go to the safety officers.
- [x] Mobile, both modes: Help, a new request, the conversation [P18a–P18c]; "Get help" on a trip; after a rating with a serious complaint the app offers to write about it (the rating alone opens no case).
- [x] Console: support desk [A11, A11a].

**M7c — Rewards** *(done; TDR §9.5, §14, API §2.9.12, §3.17, payments §6.8)*
- [x] Programmes with budget and second-person approval (V29): cash rewards and commission-free journeys for drivers, cashback and invitations for passengers; ratings count in the reliability of a driver.
- [x] Mobile: driver rewards and paying commission from earnings [D16, D07e], ride credit and invitation code [P19a, P19b].
- [x] Console: rewards [A12, A12a, A12b], three new kinds of approval.

**M7d — Analytics** *(done; TDR §6.1 module 17, API §2.9.13)*
- [x] Console dashboard [A01]: key figures against last week, live map with the most urgent trip, seats by hour with peak hours, routes today. Staff who do not read figures get a start page with their own sections.
- [x] Reports by route and direction [A13], also as CSV. (Demand against supply and unmet alerts: M5c.)
- [x] Files for the Transport Bureau, the Ministry and the revenue office [A13a], each recorded and audited (V30).

**M7e — Public website** *(done; TDR §18, API §2.1, §2.7)*
- [x] `condo-website` in Amharic and English: start page [W01], routes [W03] from the new public endpoint, drive with us [W04], terms and privacy policy [W05], way back from a payment [W06], page not found.
- [x] Mobile: terms and privacy policy open from the sign-in and the account.
- [ ] Before the terms and the privacy policy come into force (they are my drafts, `2026-12-draft`): lawyer, native Amharic review, company details (§7). They promise three things that are not built yet: a notice in the app when a version changes, copies and erasure of one's data (staff keep the log since M7f; the doing is by hand), and storage in Ethiopia (D-25).
- [ ] Passengers and drivers cannot call each other: the reveal of phone numbers around the ride (D-21, product §20) was never built. The privacy policy says so; change both together. The driver's photo is not shown to passengers either, although the application form says so.

**M7f — Settings and audit log** *(done; TDR §22, API §2.9.14–2.9.16)* (the rest of AC-21; found in M7d)
- [x] Matching weights and policies (cancellation, waiting, joining, booking times) changeable in the console [A14], versioned (V31). What the terms of use promise can only become kinder.
- [x] Reading the audit log in the console [A14a].
- [x] Log of data-protection requests and register of breaches (REG-08) [A14b].

**Done when:** AC-16, AC-17, AC-21, AC-26, AC-30 pass. *(The part of AC-17 about refunds comes with M6.)*

### MU — The app looks as designed (before the rest of M8)

The founder saw the app on 2026-12-30: it must look like a ride-hailing app, as the approved Figma screens do. Several screens were built from "no map yet" variants (P03a, P05a, P06a and others) that were never approved. The approved frames count; the behaviour built since then stays. **One step at a time: the founder looks at each in the simulator before the next begins.**

- [x] [P03] Home: live map with stops, cars that can be joined and the passenger; sliding sheet; Home and Work; ride cards with driver, car and seats. Approved by the founder on 2026-12-30.
- [x] [P05] Results. Approved by the founder on 2026-12-30, who then asked for all the others in one go. With its states P05f (which rides) and P05g (none), new in Figma; P05a–P05e are replaced.
- [x] Passenger: [P04] Search with "Repeat on weekdays", [P06] Ride details, [P07] Confirm, [P08] Booked, [P09] Live tracking, [P10] On trip, [P11] Arrived, [P12] Joining on the way, [P13] My Rides. Built; the founder has not seen them yet.
- [x] Driver: [D02] Today, [D03] Publish, [D04] Manifest, [D05] Navigation with map, [D05a] Join request, [D06] At the stop. Built; the founder has not seen them yet.
- [x] The switch "You're online" of [D02], offline [D02f] (V34, `/v1/driver/availability`, TDR §8.3): offline, nobody new can ask to join the driver's trips on their way; published trips stay bookable, booked riders keep their seats. The recommended behaviour, chosen by the founder on 2026-12-30.
- [ ] Low-data mode: the app without map tiles (PRD §11, TDR §17).
- [ ] To ask the founder one by one: pickup from the block, driver photos, chat and calls with the driver, number of ratings and first letter of the last name on ride cards (the server keeps both back on purpose, API §2.2).

### M8 — Hardening and pilot readiness

- [x] Authorisation/IDOR test suite; rate-limit tests; dependency scanning, SAST and secret scanning in CI (TDR §20.4).
- [x] Load test at simulated morning peak (search, booking bursts, location ingestion): `infra/load/run.sh`, results in TDR §25.
- [ ] The same load test on the staging machine: the p95 goals are shown for a fifth of the rates only, and there not for search (busy laptop).
- [ ] Low-end Android pass (performance, offline boarding in airplane mode, SMS fallback).
- [x] Backup/restore drill with sample data (`infra/backup/drill.sh`); runbooks (`docs/CONDO_RIDE_RUNBOOKS.md`, names and numbers open).
- [x] Container images and a deployment that runs on any Linux server (`infra/deploy`, rehearsed with `rehearse.sh`): API, console, website, reverse proxy with a request limit per address, database with archived log, monitoring of the log lines in runbooks §2.
- [ ] Numbers from the API itself for the dashboards of TDR §24 (bookings, outbox, jobs, SMS): it exports none yet.
- [ ] Staging on Ethiopian hosting (D-25), with a restore of a real backup there.
- [ ] Pen test against INSA requirements (D-27) — external.
- [x] A person's own data: a copy, and deleting the account, in the app [P20a–P20c, P01b]; the web address that the app stores ask for [W07]. What is kept: TDR §20.3, to be confirmed with counsel (D-21).

**Done when:** TDR §27 checklist is complete.

---

## 7. What I need from the founder (blockers by milestone)

| Needed for | Item |
|---|---|
| M0 | OK to install JDK 25; OK for a separate `condo-admin` app (W-1); a GitHub remote for CI |
| M0 (map spike) | An Android phone or emulator for a dev build; later Google Maps API key **only if** react-native-maps wins |
| M1 | SMS aggregator choice + test account (D-24) — until then codes go to the local dev SMS inbox (`GET /dev/v1/sms-inbox`), never to logs |
| M1/M3 | Pilot gazetteer: real hub/stop coordinates and route list (D-02) — until then sample seed data |
| M3 | Fare values, cancellation/no-show/wait values (D-09, D-10) — until then the PRD defaults |
| M4 | Commission rate and cash-limit thresholds (D-09, D-28) |
| M6 | Chapa and ArifPay sandbox keys and webhook secrets (D-08) |
| M5 | Expo/EAS account with an Android (FCM) and an Apple push key, to send real pushes; SMS aggregator (D-24) for the SMS fallback |
| M7 | Safety desk (D-20): who watches the console and when, the phones that get an SMS for every SOS (`CONDO_SAFETY_DESK_PHONES`), and 991, 907, 939 confirmed locally. SOS messages also need the SMS aggregator (D-24) |
| M7 | What the Transport Bureau, the Ministry and the revenue office want to receive: fields, format, how often (D-01) — until then the files hold what the review found (REG-01/02/13) |
| M7e | For the website and the terms: legal name, address, contact e-mail and phone of the company, the data protection officer, a lawyer for the terms and the privacy policy, the web address, and the store links once the app is there (settings: `condo-website/README.md`) |
| M7f | Days to answer a request about personal data (30 is my assumption), and how long the log and the register are kept (D-21) |
| M8 | Ethiopian hosting account (D-25): a server (about 8 processors, 16 GB, 200 GB) and a backup machine in another building; the domain; a Telegram bot with two groups for alerts; Apple/Google developer + Expo/EAS accounts for store builds |
| Any | Figma review of the 26 screens; new screens I design for finance/support/settings |

## 8. Screens still to design in Figma before they are built

- Passenger: cancellation flow with fee preview, payment "waiting for telebirr" state, receipt detail, saved places editor, empty/error/offline states, Amharic versions of key screens.
- Driver: vehicle & documents management, trip history list, cash collection prompt at drop-off, deposits/settlement payment, payout destination.
- Admin: bookings, passengers, payments & payouts, reconciliation exceptions, liabilities & cash positions, approvals inbox.

## 9. Main risks

| Risk | Mitigation |
|---|---|
| New framework versions break remembered APIs | Read versioned docs first (AGENTS.md); pin versions; small spikes before adoption |
| Spring Modulith / springdoc / jOOQ codegen not yet compatible with Boot 4.2 | Resolved in M0: all three work |
| PostGIS / OSRM images on arm64 | Use multi-arch images or emulation; CI runs on amd64 anyway |
| Segment-inventory race conditions | Locking order fixed by `seq`; N-thread integration tests in M3b before any UI work depends on it |
| Maps cost and quality in Addis | W-9 spike; OSM + self-hosted OSRM; degraded labelled ETAs |
| Payments blocked by onboarding | Cash-first plan; M6 isolated behind the `PaymentProvider` port |

---

## Session log

- **2026-12-24** — Plan created from docs v3.0 and the Figma designs. Nothing implemented yet. Next: M0 prerequisites (JDK 25), then `infra/docker-compose.yml`.
- **2026-12-24 (M0)** — Foundations built (see §2). Decisions: W-2 Modulith adopted, W-3 generated code committed, W-11 SeaweedFS, W-16 PostgreSQL 18, W-17 dev preview sign-in. Contracts updated: DB design §15 (event_publication, idempotency_records, feature_flags), TDR §4 + §11.1, API §1.4/§1.5/§2.1/§4. Found and fixed during the simulator run: an i18n setter loop (setters now stable and no-op on unchanged values). **Open in M0:** W-9 map spike and Android Ethiopic check (need an Android emulator), first CI run (needs a push), Amharic catalogue review by a native speaker (mobile `src/i18n/am.ts`; backend `messages_am` not written yet, so problem texts fall back to English). Next: M1 identity (OTP, JWT, `/v1/me`) once the open M0 items are cleared or explicitly deferred.
- **2026-12-25 (M1, slices 1–2)** — Identity backend and mobile sign-in. Backend: Flyway V5 `identity` (users, roles, OTP challenges, refresh tokens, devices, consents, staff tables); jOOQ bindings for `inet` and `citext`; ES256 JWT (W-6 changed); Redis fixed-window rate limits with `Retry-After`; `SmsSender` port with dev inbox; OTP purge job (30 days). Mobile: device id in the secure store, fetch wrapper with refresh-and-retry, session restore behind the splash, P02a phone and P02 code screens, display settings synced to the account. Figma: P02a phone entry added (node 40:2). Contracts updated: API §2.1 and §4 (auth shapes, new error codes, dev inbox), TDR §20.1 (ES256, OTP pepper, device binding), DB design §3 (staff role assignments: unique index instead of a primary key, because `scope_id` is NULL for GLOBAL). Checked on the iOS simulator: Amharic sign-in creates the account, a cold restart restores the session with one refresh rotation. Found and fixed: a stale closure in the dev autofill. **Open:** native review of the new Amharic strings (`am.ts` signIn, `messages_am.properties`); simulator check of sign-out and settings PATCH. Next: geo backend (V6, places with trigram search, routes and offsets, OSRM adapter), then the staff realm and A03.
- **2026-12-25 (M1, slices 3–4, parallel agents)** — V6 `admin.audit_logs` + `AuditTrail` (one row per admin mutation, same transaction). V7 geo + `fleet.vehicle_categories`: trigram place search (EN/AM/`am-Latn` aliases), offsets via `ST_LineLocatePoint` on the remaining line (never decreasing), `route_versions.routing_source`, `geo.route_service_windows`, OSRM adapter (1 s/3 s timeouts, ×1.3 / 22 km/h fallback), admin geo API (API §2.9.1), local seed checked against the real OSRM. V8 staff realm (API §2.9 staff auth, TDR §20.1): Argon2id, TOTP with replay guard, AES-GCM `FieldCipher` (`CONDO_DATA_ENCRYPTION_KEY`, reused in M2), sessions revoked at once, bootstrap admin from `CONDO_BOOTSTRAP_ADMIN_*`. `scripts/jooq-codegen.sh` takes `CODEGEN_DB`. A read-only security review of slices 1–2 found 13 issues; mobile ones fixed (sign-out vs refresh race, device-clock expiry, restore timeout, cached device-id failure, restore overwriting account preferences); backend ones fixed too, V9 (proxy IP + IPv6 /64, refresh grace window, atomic rate limiter, blank-name 500 leaking a phone into logs, dev inbox allow-list, refresh-token purge, code-request ordering + global SMS cap, consent versions, If-Match). **Open:** staff-management endpoints; suspending a place used by an active route version is not checked; Amharic review of new `messages_am` texts; restarting the 8095 API applies V7/V8 and seeds the local database.
- **2026-12-25 (joining started rides)** — The founder confirmed that passengers must be able to join a ride that has already started, with the driver's acceptance. The docs had it, but the designs contradicted it: D05 showed "Auto-added" and P12 never mentioned acceptance. Fixed in Figma: P03, P12, D05; new P12a waiting (46:7), P12b not accepted (46:203), D05a driver request (46:399). Rules tightened in PRD §10.7/§13.2, TDR §8.3/§9.6, API §3.10/§3.11. No backend code yet: it belongs to M3c. Mobile and website text no longer says rides are only scheduled. W-18 to W-21 recorded.
- **2026-12-25 (M1 wrap-up)** — Backend review fixes: trusted-proxy client IP (`CONDO_TRUSTED_PROXIES` must be set in staging/prod), 60 s refresh retry window, atomic rate limiter, hashed rate-limit keys, constraint errors no longer log row data, dev inbox only under `local`/`test`, token and session purge, global SMS cap. Checked against the running API: staff login, MFA enrolment, seeded routes over OSRM, creating a route with ordered stops, logout revoking the session.
- **2026-12-25 (M1 done)** — Admin console driven in a headless browser (production build) against the real API: MFA enrolment, route map, new route version, Amharic place search, place → compliance check → pickup, sign-out. M1's "done when" is met. **Open:** staff management and the in-use place block (moved to M2), a place's community cannot be cleared once set, no simulator check of mobile sign-out, native review of Amharic, W-9 map spike and Android font check.
- **2026-12-25 (M2, parallel agents)** — V10 `driver` (application, profile, documents, status history, daily expiry job at 00:10 Addis time), V11 vehicles and staff management. `CAN_PUBLISH_RIDES` is computed live through the `CapabilityProvider` SPI; `driver` depends on `fleet`, never the reverse. Documents go straight to S3 storage with pre-signed uploads. A vehicle document approved before the vehicle's details changed must be approved again. Active routes now protect their places. Mobile: D01, D08–D12. Admin: A02 approvals, vehicles, staff, own password. Contracts: API §2.5, §2.9.2–2.9.4; DB §5; TDR §8.6, §20.1, §20.3. **Checked live** against the real API: apply → upload → officer approves documents, vehicle and driver → driver tabs on the simulator; a lapsed licence or insurance removes the capability (AC-22); staff create, temporary password, disable. The same officer and staff flows pass in the browser on the admin production build. **Found and fixed there:** `GET /v1/me` had an `ETag` made only from the profile version, so iOS revalidated, got 304 and never saw the new DRIVER role; the read has no `ETag` now. **Dev note:** Metro may miss file changes on this machine ("Could not confirm … is being watched"): restart with `npx expo start --port 8084 --clear` before trusting the simulator. **Open:** PDF documents in the admin viewer not checked in a real browser; camera, pickers and Android untested; uploads from a real phone need `CONDO_S3_PUBLIC_ENDPOINT` and storage reachable on the LAN; Amharic texts and plate region codes need local review; iOS permission texts are English only; community-scoped staff roles are not enforced; a REJECTED driver cannot apply again; when the driver who registered a shared vehicle leaves, nobody can renew its papers; route versions scheduled for the future do not protect places yet; operator types need legal confirmation (D-01, D-03); set `CONDO_TRUSTED_PROXIES` in production. Next: M3, when the founder says so.
- **2026-12-25 (M3a, parallel agents)** — V12 `pricing`: fare tables, distance, directional and commission rules, all versioned, one rule per scope in effect at any time (exclusion constraints), separation of duties also as a database check; quotes copy everything they were priced with. V13 `ride`: publishing, stops, seat segments with ordered locking, schedules with linked return trips, generated 14 days ahead by the hourly job; suspending a driver cancels their future rides and pauses their schedules. New local staff: finance officer and finance approver. Contracts: API §2.5, §2.9.1, §2.9.5, §3.10; DB §7, §10, §17; TDR §8.1, §10–§12, §20.1. **Checked live** on the merged code: estimate, publish, replay with the same key, overlap, seat, payment and ownership refusals, weekly schedule with return trip, cancelling one day, fare draft → submit → approve (never one's own) changing the driver's estimate; the fare flow also in the browser on the admin production build. **Choices to confirm:** cash only until M6; rides at most 30 days ahead; sample commission 10 %; a fixed commission is once per booking; finance roles are not limited to a community. **Open for M3b:** bookability must check the vehicle, the shared-driver link and the route again, because suspending a vehicle, revoking a shared driver or pausing a route does not cancel published rides. **Open:** rides nobody starts stay PUBLISHED until M3c; directional rules have no admin endpoints; a route or category commission cannot simply be ended; pricing drafts cannot be withdrawn; approving has no version check in the API (the console compares first); expired quotes are not purged; the hourly trigger was tested only through its job; the hosted database must allow `btree_gist`; Figma pricing frames lag behind some final wording; new Amharic texts need native review. **Phone checked live** on the iOS simulator: one trip, an overlap refusal, and a Monday–Friday trip with its way back (10 days each); cancel, pause and end were seen there only with sample data, their API calls are covered by the live script and the backend tests. The `Idempotency-Key` header is now part of the OpenAPI contract. **Dev links** (signed in, dev builds): `…/--/drive?then=drive` enters driving mode, `…/--/today?draft=route:<id>,days:12345,back:17:30,time:06:30` fills the form, then `…/--/driving/publish?press=publish` publishes for real; `trips=<scenario>` uses sample data instead (`condo-mobile/src/dev/trips-fixture.ts`). Next: M3b.
- **2026-12-25 (M3b, parallel agents)** — V14 `booking`: fare quotes, cash booking on per-segment seats, signed QR and PIN, cancellation with terms frozen at booking, a ride's cancellation cancels its bookings. V15 `demand`: search with walkable stops, results and ride details. Bookability checks driver, vehicle and route again at booking. Stored idempotent replies are encrypted because they can hold a PIN. Mobile: P03–P08 and P13. **Checked:** 429 backend and 207 mobile tests; search → book → cancel through the live API by script and from the iOS simulator (seats held, then released), screens in English and Amharic. **New setting:** `CONDO_BOARDING_SIGNING_KEY` (`openssl rand -base64 32`), required outside `local`/`test`. **Choices to confirm:** 50 % late-cancellation fee is a placeholder (D-10) and is never charged on cash; the doorstep surcharge is not built. **Open:** no map (W-9) and nothing "nearby" on Home (no device location); Home opens on the first route even when only another route has departures; the On the way tab stays hidden until M3c; the 30 s hold-expiry trigger was not exercised live; suspending a vehicle or pausing a route stops new bookings but keeps existing ones; Figma P07c still shows the "Price held" pill; recurring seat bookings are not built; Android and real taps untested; nine Expo packages are behind the expected SDK 58 patches and `npm audit` lists three moderate findings; native review of the new Amharic. Next: M3c.
- **2026-12-25 (M3c, parallel agents)** — V16 `ride` operations, V17 boarding and join requests, V18 ratings. `ride` never depends on `booking`: the passengers of a ride come through the SPI `RidePassengers`. The latest position is a Postgres row, not Redis. Search, details and booking use one answer to "can this ride still be joined". The full plate is sent only once a booking is confirmed, so a join request cannot be used to collect plates. Mobile: D04–D06, D05a, P09–P12b, rides on the way on P03 and P05; new packages `@noble/curves`, `@noble/hashes`, `expo-camera`, `expo-location`, `expo-keep-awake`. Admin: Live map and Trips; fixed: pins vanished when a map page was left and opened again. **Checked:** 626 backend and 291 mobile tests; a whole cash trip on the live API with OSRM times (ready → QR boarding → start → position → found on the way → asked → accepted → PIN boarding → cash → completed → rated); the running ride on the console's map; accepted, declined and unanswered requests from the iOS simulator; screens in English and Amharic. **Open:** the driver's position is shared only while the app is open (background location needs a development build and an Android foreground service); no push, so a request is seen only with the app open, and it makes no sound; the phone polls instead of using the WebSocket; no in-app map (W-9); no call, message, SOS or trip sharing; the QR camera, vibration, the directions buttons, Android, screen readers, large text and real taps are untested; withdrawing a request was tested in the backend only; the plan of the en-route query was not examined on large data; the production database user needs CREATE on schema `ride` and must own the position trail table (daily partitions); the published audit of `@noble/curves` covers 2.3.0, not the version in use; Live map and Trips have no Figma frames; new Amharic needs native review. Next: M4, when the founder says so.
- **2026-12-25 (M4, parallel agents)** — V19 `ledger` (double entry, append-only by triggers), V20 `settlement`, V21 approvals and transfer receipts. Completing a ride settles it in the same transaction, last, under a fixed lock order (approval → ride → booking → cash position → liabilities → balances). `booking` never depends on `settlement`: it asks through the ports `CashEligibility` and `RideSettlement`. A driver at a limit gets no new cash booking and their cash-only rides leave search and timeline (details: `CASH_NOT_AVAILABLE`); confirmed bookings stay, and passengers are not told why. In M4 the only way to pay is a transfer that a finance officer records with a receipt and a finance approver confirms; what is paid too much becomes prepaid balance and pays the next commission. Reversal, write-off, override and limits need two people as well (also a database check). Contracts: API §2.9.7, §2.9.8, §3.8, §3.9; DB §12, §13, §15, §17; TDR §8–§11, §13; payments §6.5a, §8, §10. New package `expo-clipboard`. **Checked:** 731 backend, 303 mobile and 9 console tests; soak run of 45 s with 12 threads and clean finance checks; on the live API: limit reached → quote refused and ride gone → payment approved → cash back at once, prepaid first, reversal, write-off, override; receipt uploaded from the browser to real storage and approved in the console (production build); iOS simulator in English and Amharic. **To set before launch:** `condoride.settlement.pay-to` is empty outside `local` (the app then tells drivers to get in touch), and how drivers send receipts. **To confirm:** 10 rides / ETB 1,000 (D-28), fixed commission per booking or per seat, no cap on the prepaid balance (D-06). **Open:** a digitally paid booking makes completion fail until M6; Quartz firing of the new jobs not watched live; receipts as PDF not seen in a real browser; new staff messages in English only; native review of the Amharic texts; no Android check. Next: M5.
- **2026-12-26 (M5a, parallel agents)** — V22 `notification`, V23 `passenger.saved_routes` and `demand.route_alert_matches`. `notification` knows no other module: each module turns its own events into a `Notice` and calls `Notifier.send` in the same transaction; `identity` supplies language, phone and devices through the port `Recipients`. Delivery is a job with retries; SMS only for critical messages when no push arrived. Browse and Smart search share one engine (`RideMatcher`) and one order; the driver's on-time rate now counts (weights version 2), so the order of Browse changed too. Alerts store two places, not a route; a new ride is compared with the alerts in memory, found rides wait 20 s and become one message; a schedule is announced once per alert. Contracts: API §2.1, §3.3, §3.4, §3.13; DB §4, §9, §15; TDR §9.5–§9.7, §11, §16. New package `expo-notifications`. **Checked:** 837 backend, 395 mobile and 9 console tests (one alert test counted other modules' messages after the merge; the test was corrected and all search and alert tests run again); on the live API: alert → ride published → one message, schedule of 10 rides → one message, booking and cancellation messages with push in the dev inbox, read marks, paging, versions; iOS simulator with real data in English and Amharic. **Not checked:** a real push to a phone (needs the Expo/EAS account), a real SMS, taps by hand, Android. **To confirm:** at most 5 SMS per person and day and 1,000 per hour in all; quiet hours 21:30–05:30. **Known limits:** a ride published more than 14 days ahead is not announced later; rides that exist already when an alert is made are shown in the alert, not sent; `route_alert_matches` has no purge yet; nine Expo packages are behind the SDK 58 patch versions (from before M5). Native review of the Amharic texts is open. Next: M5b.
- **2026-12-26 (M5b, parallel agents)** — V24 `recurring_seat_bookings` and their days, V25 `walk_minutes` and `leave_reminded_at`. A repeating booking books each day as an ordinary booking under the passenger's lock, on the driver's schedule only, never on a started ride and never at another time or a higher price than agreed: then it pauses and asks once. `booking` learns of schedules through the port `RideSchedules`; an hourly round makes up for what a crash or a full day left open. Cancelling any booking now takes the passenger's lock first. The walking time set on one day holds for the later days, booked already or not. Contracts: API §3.14, §3.15; DB `booking`; TDR §10.4, §16. Figma: P16a–P16d, P08b, P13e. **Checked:** 909 backend, 442 mobile and 9 console tests; on the live API: full day missed and booked once free, replay with the same key, skip and undo, pause and resume, stale version, the driver changing the time and ending the schedule, "time to leave" sent once; iOS simulator with real data in English and Amharic. **Found while testing:** Modulith cannot tell two equal events apart while both are under way, so tests that deliver an event twice must wait in between (the app publishes each event once). Added after the merge: `scheduleValidUntil`, because the app said "until you stop it" although the driver's schedule had an end. **Not checked:** the 19:00 round firing by itself, real pushes, taps by hand, Android, VoiceOver. **Known limits:** when a ride has not started by its departure time the reminder to leave follows the plan and can come too early; a booking made after 19:00 gets no reminder for tomorrow; if the process stops between saving a change and booking its days, the days are made up for but the message can be lost. Native review of the new Amharic is open. Next: M5c.
- **2026-12-26 (M5c)** — V26: peak hours per route (`geo.route_peak_windows`, or the usual ones from `condoride.peak-hours.usual`) and `demand.search_routes`, the routes that went the way of each search. `demand` compares people still waiting with free seats per route and peak window; the apps read a board that is at most a minute old and show a number only from three people on, the console reads afresh. Quick rebook offers the usual ride and opens the confirmation; the driver's card opens the publishing form. Nothing is booked, assigned or sent by itself. Contracts: API §2.9.9, §3.16; DB §6, §9; TDR §9.7; product §10.8. Figma: P03b, D02e, A09, A09a, A09b. **Checked:** 940 backend, 446 mobile and 14 console tests; on the live API: own and usual peak hours, roles, four people counted once each, the caller left out, a driver prompt with estimate, a usual ride; the console in a browser and the app on the iOS simulator in English and Amharic, both with sample data. **Not checked:** the console pages against the live API, taps by hand, Android. **To confirm:** the usual peak hours (Monday–Friday 06:30–09:00, 17:00–19:30) and the threshold of three people. **Known limits:** searches from before V26 are not counted; somebody who fits several routes counts in each of them (the total counts them once); the usual ride repeats the latest trip of a morning or afternoon, also if it was an exception; unmet alerts look at the 100 ways with the most people. Native review of the new Amharic is open. M5 is complete. Next: M6 when merchant sandboxes are there, otherwise M7.
- **2026-12-26 (M7a)** — V27: `passenger.trusted_contacts`, `safety.incidents` with entries and SMS, `safety.trip_share_links`. A passenger sends a link that shows their trip until they get off. A passenger or driver who calls for help reaches the safety desk (red bar on every console page) and up to three trusted contacts by SMS with a link of their own; the call is never refused and is repeated until it arrives; only staff closes it. Decided: no idempotency keys on these endpoints (the stored answer would hold the link or the numbers; all are safe to repeat); the share page polls and does not use `/ws`; `auto_share` dropped; a link the passenger made never shows a call for help. New settings: `CONDO_WEBSITE_URL` (the only origin that may read `/public/v1` from a browser, and the address in the links), `CONDO_SAFETY_DESK_PHONES`, and `NEXT_PUBLIC_API_URL` for the website. Contracts: TDR §15.1; API §2.1, §2.4, §2.6, §2.7, §2.9.10; DB §4, §15, §18; product §20. Figma: P17a–P17d, P15b, P15c, A10, A10a, W02–W02c. **Checked:** 958 backend, 460 mobile, 17 console and 4 website tests; on the live API: contact, link, SOS, SMS in the dev inbox within 3 s, position, "I am safe", stopped link, a foreign website refused; the share page in a browser against the live API and in all its states; the console in a browser with sample data, from the bar to closing; the app on the iOS simulator with sample data in both modes. **Not checked:** the console's safety pages against the live API, a real SMS, real calls, the phone's share dialog, taps by hand, Android. **Known limits:** the position is sent only while the app is open; an SOS that never got through is lost when the app is closed; how long incidents are kept is open (D-21). **To confirm:** D-20 (§7). Native review of the new Amharic is open. Next: M7b.
- **2026-12-26 (M7b)** — V28: `safety.support_cases` and their entries. "Get help" is one flow: a conversation with staff, about a trip or not. Three topics (accident, harassment, unsafe driving) are seen only by the safety officers, the rest by the support desk; staff can move a case between them. The user gets a message for each answer, may write again within 14 days of closing, and never sees staff names, notes or the closing reason; somebody who is reported is not told. Decided: no separate incident or cash-dispute endpoints (a payment problem is a case, without a 24-hour limit); a rating opens no case by itself; at most five open cases per person and 20 messages in 10 minutes; no attachments. Contracts: TDR §15.2; API §2.4, §2.6, §2.9.11, §3.13; DB §15, §17, §18; product §16.7, §20, §22. Figma: P18a–P18c, A11, A11a. **Checked:** 965 backend, 466 mobile and 19 console tests; on the live API: opening, the same key twice, somebody else's booking refused, search, taking, note, answer, moving, closing, writing again, the sixth open case refused, no staff name or note in what the user gets; the console in a browser with sample data in four staff roles, and against the live API (also the safety page, open since M7a); the app on the iOS simulator in both modes, English and Amharic, with sample data, and a passenger's requests against the live API. **Not checked:** a real push, taps by hand, Android. **Known limits:** pictures cannot be attached; Help does not offer a list of trips, one starts from the trip; how long cases are kept is open (D-21). Native review of the new Amharic is open. Next: M7c.
- **2026-12-26 (M7c)** — V29: schema `reward` (programmes, progress, awards, commission waivers, ride credit, invitations). Finance or operations write a programme, a finance officer asks to start it, a finance approver agrees; the same for a higher budget and for taking a reward back. A ride that reaches the goal gives the reward once. A free journey takes the commission off the next ride by itself, up to a limit. Decided: one table for driver programmes and passenger campaigns; only travellers who paid count, and never the driver's own booking; a used-up budget pauses the programme, and whoever had reached the goal gets the reward when it is raised; no codes of accounts on the same phone; credit of passengers is collected now and spent from M6 on; drivers can pay commission with reward money (`pay-from-earnings`), because payouts come with M6. The ranking weights are now version 3: reliability is 70 % on time and 30 % rating. Contracts: TDR §9.5, §11.2, §14; API §2.4, §2.5, §2.9.7, §2.9.12, §3.8, §3.9, §3.13, §3.17; DB §14, §17; payments §6.8, §8.3; product §18.3, §19. Figma: P19a, P19b, D16, D07e, A12, A12a, A12b. **Checked:** 996 backend, 476 mobile and 28 console tests; on the live API with a copy of the development data: four programmes from draft to approval, wrong roles and the own approval refused, two trips from booking to completion (cash reward, a free journey that waived the commission, cashback, both sides of an invitation), commission paid from the reward and not twice, taking back credit, refusing to take back money already used, a higher budget, the month's summary, a balanced ledger; the built console in a browser against that API and with sample data in four roles; the app on the iOS simulator with sample data, English and Amharic. **Not checked:** a real push, taps by hand, Android. **Known limits:** spending credit and taking it back after a refund come with M6 (rest of AC-17); communities are no condition of a programme (routes are). Native review of the new Amharic is open. Next: M7d.
- **2026-12-26 (M7d)** — V30: `reporting.exports`. The console's dashboard, reports by route and direction (also as CSV), and files for the authorities. Decided: reports are counted when they are read (no aggregate tables), at most 92 days at a time; a trip belongs to its planned departure in Addis Ababa; seats filled are measured by distance; today is compared with the same weekday last week at the same time; every file is recorded with receiver, reason and SHA-256 before it leaves, and is not kept; positions at most 7 days per file; no passenger, driver phone or licence number in any file; driver earnings only for finance; analysts may read the communities. Contracts: TDR §6.1, API §2.9.1, §2.9.13; DB §15, §18; product §22, §23. Figma: A01, A13, A13a. **Checked:** 1014 backend and 35 console tests; on the live API with a copy of the development data: the figures of 25 Dec against direct counts in the database, all five files, wrong roles and too many days refused, the record and the audit; the built console in a browser against that API and with sample data in five roles. **Not checked:** speed with a pilot's worth of trips. **Known limits:** no figures yet for repeat usage, conversion or reward cost against the margin; what the authorities want is open (D-01). **Found:** AC-21 is not fully met (M7f). Next: M7e.
- **2026-12-26 (M7e)** — No migration. The public website in Amharic and English, the public list of routes, and `websiteUrl` in the app's configuration. Decided: the language is part of the address; W01 showed figures that nobody had measured (number of drivers, punctuality, weekly earnings) and invited private cars, so both went out of the design, and the pages now say only what is built; store buttons and contact details appear when they are set, until then "coming soon"; no endpoint for the way back from a payment. The picture in the hero is the real ride screen with sample data. The website's test compares the versions and the numbers in the terms with `application.yaml`, and CI now runs the tests of both web apps. Contracts: API §1.1, §2.1, §2.7; TDR §18. Figma: W01 corrected, W03–W06. **Checked:** 1017 backend, 476 mobile, 35 console and 11 website tests; the built website in a browser, 320 to 1280 px wide, both languages, with the live API on a copy of the development data, without the API, and with store links and contacts set; the links in the app on the iOS simulator. **Not checked:** Android, other browsers than Chromium. **Next:** M7f (settings, audit log).
- **2026-12-27 (M7f)** — V31: `admin.policy_settings`, `data_requests`, `data_breaches`. Staff change the rules for cancelling, waiting, joining, booking times and ranking in the console; platform admins read the audit log; support and platform admins keep the log of data-protection requests, platform admins the register of breaches. Decided: each module declares its rules with usual value and limits, `admin` only keeps them; what the terms of use promise can only become kinder; a change counts at once and for everybody (no scopes, no start in the future); operations managers read the rules, platform admins change them, one person is enough because no rule moves money by itself; no phone or ID number may be written into the data-protection log; 30 days to answer is my assumption (D-21). The flag `en_route_booking` is gone: nothing read it. Contracts: TDR §8.3, §9.5, §15, §20.3, §22; API §2.3, §2.9.14–2.9.16; DB §15, §18; product §22. Figma: A14, A14a, A14b with their dialogs. **Checked:** 1066 backend, 478 mobile, 44 console and 11 website tests; on the live API with a copy of the development data: limits, a change by two people at once, wrong roles, all 289 audit entries read in order; the console in a browser with sample data in four roles and against that API. **Not checked:** the new waiting time on the simulator (unit tests only). **Found and corrected:** the app had its own fixed waiting times; it now uses the server's. **Found:** the other feature flags are not asked by any code (the features do not exist yet), and deleting an account is not built (M8). **Next:** M6 when the sandbox keys are there, otherwise M8.
- **2026-12-27 (M8a)** — V32: one index (`rides_driver_completed_idx`). **CI:** the backend check on GitHub had been red since M7a; causes were a clock with nanoseconds on Linux, fixtures without segments and an ERROR frame that Spring drops when the connection closes at the same moment (the code is now also the close reason, API §3.12). **Security:** a list of who may call each of the 251 endpoints, tested against every role; every passenger and driver endpoint that takes an id is called with somebody else's; rate limits tested; scans of dependencies, code and secrets in CI and with `infra/security/scan.sh`; Spring Boot 4.2.1. **Load test** (`infra/load`), results in TDR §25. **Found and corrected with it:** each search read all open rides of all routes; punctuality was counted from thousands of rows; a request waited 30 s for a database connection and then failed (now 5 s and `503`); without Redis, search, quotes, positions and staying signed in failed and could hang (now they go on uncounted, and only codes and staff login are refused). **Backup:** `infra/backup/drill.sh` passed (16 s to the database, 37 s to the API); runbooks written. **Checked:** 1094 backend tests, all scans, Redis stopped under a running API. **Not checked:** p95 goals at full rates (busy laptop), a restore of a real backup or of money entries, the new CI workflow on GitHub (runs after the push). **Found:** the repository on GitHub is public. **Next:** M8b, a person's own data (screens in Figma first), then images and deployment.
- **2026-12-27 (M8b)** — V33: `identity.account_closures`; a phone number can be empty once an account is erased. **A person's own data:** under Account, Your data, the app makes one page with everything we keep about somebody, and deletes the account. Deleting closes it at once, ends all sessions and pauses what repeats; signing in within 14 days brings it back; then a daily job erases it. It is refused while something is open (seats, planned rides, commission, money held, a call for help), and the app leads to each. Each module answers for its own data through `platform.privacy.PersonalData`. Decided: bookings, rides, ledger, stars and cases stay without a phone number; an approved driver's papers and first name stay (D-21); an unapproved applicant leaves nothing; ride credit is lost; the copy names nobody else and shows only the end of paper numbers. Website: `/delete-account` for the app stores, privacy policy brought in step. Console: says when a number is gone because the account was deleted. Contracts: API §2.1, §4; DB §3, §18; TDR §20.3; product §20.1; runbooks §2. Figma: P20a–P20c, P01b, P15 row, W07. New package `expo-sharing`. **Found and corrected:** after every sign-out the app opened on the phone number instead of the welcome screen; four backend tests of earlier milestones depended on the time of day or on chance, which made GitHub red for M8a. **Checked:** 1116 backend, 484 mobile, 44 console and 11 website tests; scans; on the simulator against the real API: copy into the share sheet, delete, restart, sign in again. **Not checked:** Android's share sheet; the console's text for a deleted account in a browser. **Open:** counsel on what is kept and for how long; native review of the Amharic. **Next:** images and deployment (M8c).
- **2026-12-30 (MU, Home)** — No migration. The founder saw the app: it has to look as designed. Home is now P03: a live map (MapLibre with OpenFreeMap tiles and our own style, D-23; W-9 is decided), a sheet that slides, Home and Work, ride cards with driver, car, rating and seats, and "See all" to the departures. `RouteDeparture` carries places, driver, car, seats and position (API §3.2.1); a route's own timeline goes from the first pickup to the last drop-off that is open. Decided: only cars that can be joined are on the map; Home and Work stay on the phone; a ride that is already booked is not offered again on the cards; the driver's last-name initial and the number of ratings stay with the server. The app needs a development build now, no Expo Go (`condo-mobile/scripts/ios-dev-build.sh`; it builds outside the Desktop folder, which iCloud marks). **Checked:** 1117 backend tests (one failed in the full run and passed by itself after its correction), 493 mobile tests, console types; the app on the iOS simulator with touches: sample data in four states, English and Amharic, and the real API. **Found and corrected:** a test of the evening reminder had a fixed date and failed from 2026-12-28 on. **Not checked:** a small phone, the location permission refused, touching a car on the map, Android. One crash of the app on the simulator came from Apple's test library that the touch tool loads into it (`XCTAutomationSupport`), not from the app (seen in a debugger with the next one). Native review of the new Amharic is open. **Next:** the founder's opinion on Home, then P05.
- **2026-12-30 (MU, Results)** — No migration. The results are P05 now: the way of the first ride on the map with pickup, drop-off and the cars that can be joined, the rides in a sheet, the order as chips. Search takes `sort` and answers `rideCount`; results carry `seatsTotal`, `waitMinutes` and `position` (API §3.2, §3.3; TDR §9.5). One ride card for Home, the results and "Other rides" on a booking. Decided: earliest first in the app, best match by default in the API; "Best match" is a fifth chip at the end; the tabs of before (on the way, departing soon, scheduled, new) are behind the slider button; at most one label beside the departure, a difference from the search before praise. **Checked:** 1118 backend and 501 mobile tests, types of app and console; on the iOS simulator with touches: orders, sheet, filter, moving the map, a car, back, changing the search; none, offline, Amharic; the real API. **Not checked:** a small phone, Android. Native review of the new Amharic is open. The founder approved it. **Next:** P06–P13 and D02–D06 in one go.
- **2026-12-30 (M8c, the server)** — No migration. In parallel with MU, in a session of its own. `infra/deploy`: images of the API, console, website and database, and one Linux server with Docker Compose for staging and production; `README.md` there says how. Traefik as the only way in with limits per address, two API instances that are replaced one after the other, nightly encrypted backups and the database's log on another machine (SFTP), Loki, Prometheus, Alertmanager (Telegram) and Grafana, with an alert for each line of runbooks §2. Decided: one server for the pilot, no takeover by a second one; `/admin/v1` is not reachable from outside; IPv4 only; the migration is a command of its own in the API's image (`MigrateDatabase`); images are not published anywhere. **Found and corrected:** behind a proxy all staff would have shared one sign-in limit and one address in the audit log (the console now passes the address on); a restore to a moment within the last minute failed; after a first restore, no later moment could be restored until the next nightly backup. **Checked:** `rehearse.sh`, 42 checks from a clean start, on an Apple-silicon Mac; a broken migration stops the rollout; everything comes back after a restart; module tests, console 44 and website 11 tests, code and secret scans. On GitHub (Intel/AMD) as well, for every change to the server. **Not checked:** Let's Encrypt, a message to Telegram, a real server, a move to a new one, load. **Next:** the server and the backup machine (D-25).
- **2026-12-30 (MU, all other screens)** — P04, P06–P13 and D02–D06 are built as drawn: one frame for every screen about a ride (`components/map/map-screen.tsx`: map, sheet, what to do), the driver's Today with the way of the next trip, the driver's trip on the map with stops, position, join requests and check-in. The search has "Repeat on weekdays", which leads to the repeating booking with Monday to Friday chosen. Decided: directions open the phone's maps app, there is no turn-by-turn; the year is left out of near dates; "open on the way" counts the seats free to the end of the route, as on Today. **Found and corrected:** the map library works zoom out of the map's size, which is none behind another screen, so every move is worked out in `map/geo.ts` (`cameraFor`) and looked at again until it is right (`city-map.tsx`); names on the map are written towards the middle of what is seen. **Checked:** 519 mobile tests, types, lint; iOS simulator with touches in English and Amharic, on an iPhone 17 Pro and an iPhone SE (3rd generation), mostly with sample answers, Home and Today also with the real API. **Not checked:** Android, a real phone, a whole trip of a driver and a passenger on the new screens with the real API. Native review of the new Amharic is open. **Next:** the founder looks at all of them; the open lines of MU; then the rest of M8.
- **2026-12-30 (MU, the driver's switch)** — V34: `ride.driver_join_pauses`; a row is a driver who is offline. The switch on D02 works: `GET` and `PUT /v1/driver/availability`. Offline, the driver's trips on their way are not offered and nobody new can ask to join; published trips stay bookable, booked riders keep their seats, and requests already sent can still be answered. It stays as set until the driver changes it. Contracts: TDR §8.3, API §2.5, DB §7, product §10.7. Figma: D02f. **Found and corrected:** three tests of "book again" (M5c) failed between 00:00 and 01:00 in Addis Ababa, because "an hour ago" was yesterday then. **Checked:** 1121 backend tests in three parts, 519 mobile tests, types of app and console, lint; on the iOS simulator with sample answers in English and Amharic, and with the real API: off, still off after a restart of the app, on again. **Not checked:** a passenger's app while a real trip is running and its driver goes offline (only backend tests), Android. **Known limit:** route alerts are not looked at again when a driver comes back online during a trip. Search needs one more query for it, whatever the number of rides. Native review of the new Amharic is open. **Next:** the open lines of MU; then the rest of M8.
